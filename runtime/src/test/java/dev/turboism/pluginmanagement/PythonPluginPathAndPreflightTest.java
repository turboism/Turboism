package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.kernel.KernelLog;
import dev.turboism.kernel.LocalPluginRuntime;
import dev.turboism.kernel.PluginHotReloadCoordinator;
import dev.turboism.pluginmanagement.PluginAutoUpdatePlanner.PlannedUpdate;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import dev.turboism.pluginmanagement.RuntimePluginAutoUpdater.JarCheckResult;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies unified ID-based Python plugin path resolution, duplicate-folder deferral, symlink
 * rejection, ZIP preflight parity with JARs, and {@code python.requiresPython} enforcement before
 * staging across market, local ZIP, and auto-update flows.
 */
final class PythonPluginPathAndPreflightTest {

    private static final String TEST_KEY_ID = "test-py-preflight-v1";
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @TempDir
    Path temporary;

    @Test
    void nonCanonicalPythonPluginUpdatesInPlaceAcrossMarketLocalZipAndAutoUpdater() throws Exception {
        final Path home = temporary.resolve("non-canonical-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.plugin.py-noncanon";
        final Path stateFile = temporary.resolve("noncanon-state.txt");
        final Path customDir = home.resolve("plugins").resolve("my-custom-python-folder");
        final Path canonicalDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));

        // Pre-install v1.0.0 in a non-canonical directory
        final Path v1Zip = Files.write(
                temporary.resolve("v1.zip"),
                buildPythonZip(pluginId, "1.0.0", "integration", List.of("official"), false, null, "v1", stateFile));
        PythonPluginZipInstaller.extractToDirectory(v1Zip, customDir);

        final byte[] v2ZipBytes = buildPythonZip(
                pluginId, "2.0.0", "integration", List.of("official"), false, ">=3.10", "v2-market", stateFile);
        final byte[] v3ZipBytes = buildPythonZip(
                pluginId, "3.0.0", "integration", List.of("official"), false, ">=3.10", "v3-local", stateFile);
        final byte[] v4ZipBytes = buildPythonZip(
                pluginId, "4.0.0", "integration", List.of("official"), false, ">=3.10", "v4-auto", stateFile);

        final PreparedPluginJar prepV2 = prepareMetadata(v2ZipBytes, "v2.zip");
        final Path v3ZipFile = Files.write(temporary.resolve("v3-local.zip"), v3ZipBytes);
        final PreparedPluginJar prepV4 = prepareMetadata(v4ZipBytes, "v4.zip");

        final String urlV2 = "https://github.com/turboism/py-noncanon/releases/download/v2.0.0/py-noncanon-2.0.0.zip";
        final String urlV4 = "https://github.com/turboism/py-noncanon/releases/download/v4.0.0/py-noncanon-4.0.0.zip";

        final CatalogRelease relV2 =
                pythonRelease("2.0.0", "integration", List.of("official"), false, urlV2, prepV2, v2ZipBytes.length);
        final CatalogPlugin catalogPlugin = pythonPlugin(pluginId, List.of(relV2));

        final KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final byte[] catalogBytes = singleCatalogJson(
                pluginId,
                "4.0.0",
                "integration",
                List.of("official"),
                false,
                urlV4,
                prepV4.jarSha256(),
                prepV4.descriptorSha256(),
                v4ZipBytes.length);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(URI.create(urlV2), v2ZipBytes);
        responses.put(PluginCatalogClient.CATALOG_URI, catalogBytes);
        responses.put(PluginCatalogClient.SIGNATURE_URI, sigBytes);
        responses.put(URI.create(urlV4), v4ZipBytes);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final PluginWorkExecutorRegistry workRegistry =
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler =
                new RuntimeScheduler(new DefaultWorkBudgetPolicy(), workRegistry, ignored -> {});
        final List<String> diagnostics = new ArrayList<>();

        try (LocalPluginRuntime runtime = createRuntime(home);
                RuntimePluginManagementService mgmt =
                        new RuntimePluginManagementService(home, Optional::empty, List::of);
                PluginMarketService market = new PluginMarketService(
                        home,
                        mapClient(responses),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient());
                RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                        home,
                        scheduler,
                        testSettings(),
                        mapClient(responses),
                        testVerifier(kp),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        FrameworkBuildInfo.Channel.STABLE,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        Duration.ofHours(1),
                        Duration.ofHours(24),
                        diagnostics::add)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            mgmt.bindHotReloadCoordinator(coordinator);
            market.bindHotReloadCoordinator(coordinator);
            updater.bindHotReloadCoordinator(coordinator);

            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals(
                    "v1", Files.readString(stateFile, StandardCharsets.UTF_8).trim());

            // 1. PluginMarketService updates non-canonical folder in place (no PLUGIN_NOT_INSTALLED)
            final var marketRes = market.installOrUpdate(catalogPlugin, relV2)
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertTrue(marketRes.accepted(), marketRes.toString());
            assertEquals("PLUGIN_HOT_APPLIED", marketRes.code());
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "v2-market",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("v2-market", Files.readString(customDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertFalse(Files.exists(canonicalDir), "Must update non-canonical folder in place without duplicating");
            assertTrue(pending.operations().isEmpty());

            // 2. Local ZIP install via RuntimePluginManagementService updates non-canonical folder in place
            final var localRes = mgmt.installPythonZip(v3ZipFile);
            assertTrue(localRes.accepted(), localRes.toString());
            assertEquals("PLUGIN_HOT_APPLIED", localRes.code());
            assertEquals("3.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "v3-local",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("v3-local", Files.readString(customDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertFalse(Files.exists(canonicalDir), "Local ZIP install must not create duplicate canonical folder");
            assertTrue(pending.operations().isEmpty());

            // 3. RuntimePluginAutoUpdater hot-applies update into non-canonical folder in place
            final var snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertTrue(snapshot.stagedUpdates().isEmpty(), snapshot + " diagnostics=" + diagnostics);
            assertEquals("4.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "v4-auto",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("v4-auto", Files.readString(customDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertFalse(Files.exists(canonicalDir), "Auto-updater must not create duplicate canonical folder");
            assertTrue(pending.operations().isEmpty());
        } finally {
            scheduler.shutdown();
            workRegistry.shutdownAll();
        }
    }

    @Test
    void duplicateNonCanonicalFoldersDeferToStartupConsolidation() throws Exception {
        final Path home = temporary.resolve("duplicate-home");
        final String pluginId = "dev.turboism.py.dup";
        final Path stateFile = temporary.resolve("dup-state.txt");
        final Path dirA = home.resolve("plugins").resolve("dup-folder-a");
        final Path dirB = home.resolve("plugins").resolve("dup-folder-b");

        final Path v1Zip = Files.write(
                temporary.resolve("dup-v1.zip"),
                buildPythonZip(pluginId, "1.0.0", "integration", List.of("official"), false, null, "v1", stateFile));
        PythonPluginZipInstaller.extractToDirectory(v1Zip, dirA);
        PythonPluginZipInstaller.extractToDirectory(v1Zip, dirB);

        final byte[] v2ZipBytes =
                buildPythonZip(pluginId, "2.0.0", "integration", List.of("official"), false, null, "v2", stateFile);
        final Path v2ZipFile = Files.write(temporary.resolve("dup-v2.zip"), v2ZipBytes);
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        assertFalse(pending.canHotApply(pluginId));
        assertFalse(pending.canHotApply(pluginId, true));

        try (RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final var res = mgmt.installPythonZip(v2ZipFile);
            assertTrue(res.accepted(), res.toString());
            assertEquals("PLUGIN_INSTALL_PENDING", res.code());
            assertEquals(1, pending.operations().size());

            final var apply = pending.apply();
            assertTrue(apply.applied(), apply.toString());
            final Path canonicalDir =
                    home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
            assertEquals("v2", Files.readString(canonicalDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertFalse(Files.exists(dirA));
            assertFalse(Files.exists(dirB));
        }
    }

    @Test
    void installedPluginResolverRejectsSymlinkedPluginsDirectoryAndIgnoresSymlinkedEntries() throws Exception {
        final Path home = temporary.resolve("symlink-resolver-home");
        final Path outsidePlugins = temporary.resolve("outside-plugins");
        Files.createDirectories(outsidePlugins);
        Files.createDirectories(home);

        final Path symlinkedPlugins = home.resolve("plugins");
        try {
            Files.createSymbolicLink(symlinkedPlugins, outsidePlugins);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "symbolic links are not creatable on this platform");
        }

        final ConfinedPluginFiles files = new ConfinedPluginFiles(home);
        assertThrows(
                IOException.class,
                () -> InstalledPluginResolver.resolve(files, symlinkedPlugins, "dev.turboism.py.any"));

        // Replace symlinked plugins dir with a real directory containing a symlinked plugin folder
        Files.delete(symlinkedPlugins);
        Files.createDirectories(symlinkedPlugins);
        final Path realOutsidePlugin = temporary.resolve("outside-plugin-dir");
        final Path zip = Files.write(
                temporary.resolve("sym-plugin.zip"),
                buildPythonZip(
                        "dev.turboism.py.sym",
                        "1.0.0",
                        "integration",
                        List.of("official"),
                        false,
                        null,
                        "sym",
                        temporary.resolve("sym-state.txt")));
        PythonPluginZipInstaller.extractToDirectory(zip, realOutsidePlugin);
        Files.createSymbolicLink(symlinkedPlugins.resolve("linked-plugin"), realOutsidePlugin);

        final var resolved = InstalledPluginResolver.resolve(files, symlinkedPlugins, "dev.turboism.py.sym");
        assertTrue(resolved.isEmpty(), "Symlinked plugin folder inside plugins/ must not be admitted");
    }

    @Test
    void inspectDownloadedZipEnforcesCategoryTagsRequiresCubismAndRequiresPythonParity() throws Exception {
        final String pluginId = "dev.turboism.py.parity";
        final Path stateFile = temporary.resolve("parity-state.txt");

        final byte[] cubismZipBytes = buildPythonZip(
                pluginId, "2.0.0", "integration", List.of("official"), true, ">=3.10", "cubism-ok", stateFile);
        final Path cubismZip = Files.write(temporary.resolve("cubism-ok.zip"), cubismZipBytes);
        final PreparedPluginJar prepCubism = prepareMetadata(cubismZipBytes, "cubism-meta.zip");
        final String url = "https://github.com/turboism/py-parity/releases/download/v2.0.0/py-parity-2.0.0.zip";

        // 1. Exact match with activeCubism present -> VALID
        final CatalogRelease validRel = pythonRelease(
                "2.0.0", "integration", List.of("official"), true, url, prepCubism, cubismZipBytes.length);
        final PlannedUpdate validUpdate = new PlannedUpdate(
                pythonPlugin(pluginId, List.of(validRel)),
                validRel,
                PluginVersion.parse("1.0.0"),
                PluginVersion.parse("2.0.0"));
        assertEquals(
                JarCheckResult.VALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        validUpdate, cubismZip, Optional.of("5.3.04"), temporary));

        // 2. requiresCubism=true with empty activeCubism -> CUBISM_SIDECAR_INCOMPATIBLE
        assertEquals(
                JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE,
                RuntimePluginAutoUpdater.inspectDownloadedZip(validUpdate, cubismZip, Optional.empty(), temporary));

        // 3. Mismatched category -> INVALID
        final CatalogRelease wrongCatRel =
                pythonRelease("2.0.0", "workflow", List.of("official"), true, url, prepCubism, cubismZipBytes.length);
        final PlannedUpdate wrongCategory = new PlannedUpdate(
                pythonPlugin(pluginId, List.of(wrongCatRel)),
                wrongCatRel,
                PluginVersion.parse("1.0.0"),
                PluginVersion.parse("2.0.0"));
        assertEquals(
                JarCheckResult.INVALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        wrongCategory, cubismZip, Optional.of("5.3.04"), temporary));

        // 4. Mismatched tags -> INVALID
        final CatalogRelease wrongTagsRel = pythonRelease(
                "2.0.0", "integration", List.of("different-tag"), true, url, prepCubism, cubismZipBytes.length);
        final PlannedUpdate wrongTags = new PlannedUpdate(
                pythonPlugin(pluginId, List.of(wrongTagsRel)),
                wrongTagsRel,
                PluginVersion.parse("1.0.0"),
                PluginVersion.parse("2.0.0"));
        assertEquals(
                JarCheckResult.INVALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(wrongTags, cubismZip, Optional.of("5.3.04"), temporary));

        // 5. Mismatched requiresCubism -> INVALID
        final CatalogRelease wrongCubismRel = pythonRelease(
                "2.0.0", "integration", List.of("official"), false, url, prepCubism, cubismZipBytes.length);
        final PlannedUpdate wrongRequiresCubism = new PlannedUpdate(
                pythonPlugin(pluginId, List.of(wrongCubismRel)),
                wrongCubismRel,
                PluginVersion.parse("1.0.0"),
                PluginVersion.parse("2.0.0"));
        assertEquals(
                JarCheckResult.INVALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        wrongRequiresCubism, cubismZip, Optional.of("5.3.04"), temporary));

        // 6. Unsatisfied requiresPython (>=99.0) -> INVALID
        final byte[] futurePyZipBytes = buildPythonZip(
                pluginId, "2.0.0", "integration", List.of("official"), false, ">=99.0", "future-py", stateFile);
        final Path futurePyZip = Files.write(temporary.resolve("future-py.zip"), futurePyZipBytes);
        final PreparedPluginJar prepFuture = prepareMetadata(futurePyZipBytes, "future-meta.zip");
        final CatalogRelease futurePyRel = pythonRelease(
                "2.0.0", "integration", List.of("official"), false, url, prepFuture, futurePyZipBytes.length);
        final PlannedUpdate futurePyUpdate = new PlannedUpdate(
                pythonPlugin(pluginId, List.of(futurePyRel)),
                futurePyRel,
                PluginVersion.parse("1.0.0"),
                PluginVersion.parse("2.0.0"));
        assertEquals(
                JarCheckResult.INVALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        futurePyUpdate, futurePyZip, Optional.of("5.3.04"), temporary));
    }

    @Test
    void unsatisfiedRequiresPythonRejectsBeforeStagingInMarketLocalZipAndAutoUpdater() throws Exception {
        final Path home = temporary.resolve("requires-python-reject-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.plugin.py-future";
        final Path stateFile = temporary.resolve("future-state.txt");
        final Path installedDir = home.resolve("plugins").resolve("custom-future-folder");
        final Path v1Zip = Files.write(
                temporary.resolve("future-v1.zip"),
                buildPythonZip(
                        pluginId, "1.0.0", "integration", List.of("official"), false, ">=3.10", "v1", stateFile));
        PythonPluginZipInstaller.extractToDirectory(v1Zip, installedDir);

        final byte[] futureZipBytes = buildPythonZip(
                pluginId, "2.0.0", "integration", List.of("official"), false, ">=99.0", "v2-future", stateFile);
        final Path futureZipFile = Files.write(temporary.resolve("future-v2.zip"), futureZipBytes);
        final PreparedPluginJar prepFuture = prepareMetadata(futureZipBytes, "future-prep.zip");

        final String urlV2 = "https://github.com/turboism/py-future/releases/download/v2.0.0/py-future-2.0.0.zip";
        final CatalogRelease relV2 = pythonRelease(
                "2.0.0", "integration", List.of("official"), false, urlV2, prepFuture, futureZipBytes.length);
        final CatalogPlugin catalogPlugin = pythonPlugin(pluginId, List.of(relV2));

        final KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        final byte[] catalogBytes = singleCatalogJson(
                pluginId,
                "2.0.0",
                "integration",
                List.of("official"),
                false,
                urlV2,
                prepFuture.jarSha256(),
                prepFuture.descriptorSha256(),
                futureZipBytes.length);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(PluginCatalogClient.CATALOG_URI, catalogBytes);
        responses.put(PluginCatalogClient.SIGNATURE_URI, sigBytes);
        responses.put(URI.create(urlV2), futureZipBytes);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final Path packagesDir = home.resolve("state/runtime/plugin-management/packages");
        final PluginWorkExecutorRegistry workRegistry =
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler =
                new RuntimeScheduler(new DefaultWorkBudgetPolicy(), workRegistry, ignored -> {});
        final List<String> diagnostics = new ArrayList<>();

        try (RuntimePluginManagementService mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                PluginMarketService market = new PluginMarketService(
                        home,
                        mapClient(responses),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient());
                RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                        home,
                        scheduler,
                        testSettings(),
                        mapClient(responses),
                        testVerifier(kp),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        FrameworkBuildInfo.Channel.STABLE,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        Duration.ofHours(1),
                        Duration.ofHours(24),
                        diagnostics::add)) {

            // 1. Local ZIP install rejected before staging
            final var localRes = mgmt.installPythonZip(futureZipFile);
            assertFalse(localRes.accepted(), localRes.toString());
            assertEquals(PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE, localRes.code());
            assertTrue(pending.operations().isEmpty());
            assertNoStagedPackages(packagesDir);

            // 2. Market install/update rejected before staging
            final var marketRes = market.installOrUpdate(catalogPlugin, relV2)
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS);
            assertFalse(marketRes.accepted(), marketRes.toString());
            assertEquals(PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE, marketRes.code());
            assertTrue(pending.operations().isEmpty());
            assertNoStagedPackages(packagesDir);

            // 3. Auto-updater rejected before staging
            final var autoRes =
                    updater.checkForPluginUpdates().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertTrue(autoRes.stagedUpdates().isEmpty(), autoRes.toString());
            assertTrue(diagnostics.contains("PLUGIN_UPDATE_ZIP_REJECTED"), diagnostics.toString());
            assertTrue(pending.operations().isEmpty());
            assertNoStagedPackages(packagesDir);
        } finally {
            scheduler.shutdown();
            workRegistry.shutdownAll();
        }
    }

    @Test
    void pythonInterpreterPreflightDefinesExplicitMissingInterpreterContract() {
        // No requiresPython -> always compatible even with no interpreter
        assertTrue(PythonInterpreterPreflight.checkRequiresPython(Optional.empty(), Optional.empty())
                .compatible());

        // requiresPython declared with no interpreter -> explicit PYTHON_RUNTIME_UNAVAILABLE rejection
        final var missing = PythonInterpreterPreflight.checkRequiresPython(Optional.of(">=3.10"), Optional.empty());
        assertFalse(missing.compatible());
        assertEquals(PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE, missing.code());

        // Satisfied constraint -> compatible
        assertTrue(PythonInterpreterPreflight.checkRequiresPython(Optional.of(">=3.10,<3.14"), Optional.of("3.12.7"))
                .compatible());

        // Unsatisfied constraint -> PYTHON_VERSION_INCOMPATIBLE
        final var mismatch =
                PythonInterpreterPreflight.checkRequiresPython(Optional.of(">=3.13"), Optional.of("3.12.7"));
        assertFalse(mismatch.compatible());
        assertEquals(PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE, mismatch.code());
    }

    private static void assertNoStagedPackages(final Path packagesDir) throws IOException {
        if (!Files.exists(packagesDir)) {
            return;
        }
        try (var stream = Files.list(packagesDir)) {
            assertEquals(List.of(), stream.toList(), "No package must be staged when preflight rejects");
        }
    }

    private static LocalPluginRuntime createRuntime(final Path home) throws IOException {
        final PluginWorkExecutorRegistry work = new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler = new RuntimeScheduler(new DefaultWorkBudgetPolicy(), work, ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(
                home, scheduler, host.adapterAccess(), log, (dev.turboism.internal.core.ShellAdmission) null);
    }

    private static String loadedVersion(final LocalPluginRuntime runtime, final String pluginId) {
        return runtime.loadedPlugins().stream()
                .filter(p -> p.id().equals(pluginId))
                .findFirst()
                .orElseThrow()
                .version();
    }

    private PreparedPluginJar prepareMetadata(final byte[] zipBytes, final String fileName) throws IOException {
        final Path zipFile = Files.write(temporary.resolve(fileName), zipBytes);
        final var inspected = PythonPluginZipInstaller.inspectZip(zipFile);
        assertTrue(inspected.valid(), inspected.code() + ": " + inspected.message());
        final var validated = inspected.value();
        return new PreparedPluginJar(
                validated.descriptor(),
                validated.descriptorSha256(),
                zipFile,
                validated.zipSha256(),
                validated.zipSize(),
                PreparedPluginJar.ArtifactType.PYTHON_ZIP);
    }

    private static byte[] buildPythonZip(
            final String pluginId,
            final String version,
            final String category,
            final List<String> tags,
            final boolean requiresCubism,
            final String requiresPython,
            final String payload,
            final Path stateFile)
            throws IOException {
        final String tagsJson = tags.stream()
                .map(t -> "\"" + t + "\"")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        final String pythonSection = requiresPython == null
                ? ""
                : ",\n  \"python\": { \"requiresPython\": \"%s\" }".formatted(requiresPython);
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Preflight Test",
                  "version": "%s",
                  "category": "%s",
                  "tags": [%s],
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "lifecycle": {"hotReload": true},
                  "permissions": [{"id": "turboism.file.write", "scope": "application", "reason": "Write test state"}],
                  "environment": {"requiresCubism": %s, "ui": "none"}%s
                }
                """.formatted(pluginId, version, category, tagsJson, requiresCubism, pythonSection);
        final String quotedState = "\""
                + stateFile.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        final String quotedPayload = "\"" + payload.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        final String mainPy = """
                from pathlib import Path

                def init(ctx):
                    Path(%s).write_text(%s, encoding="utf-8")

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(quotedState, quotedPayload);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("plugin.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("main.py"));
            zos.write(mainPy.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("payload.txt"));
            zos.write(payload.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private static CatalogRelease pythonRelease(
            final String version,
            final String category,
            final List<String> tags,
            final boolean requiresCubism,
            final String url,
            final PreparedPluginJar prepared,
            final long sizeBytes) {
        final CatalogArtifact artifact = new CatalogArtifact(
                "application/zip",
                "py-" + version + ".zip",
                url,
                prepared.jarSha256(),
                prepared.descriptorSha256(),
                sizeBytes);
        return new CatalogRelease(
                version,
                "stable",
                "active",
                NOW,
                category,
                tags,
                "[0.67.0,2.0.0)",
                requiresCubism,
                List.of(),
                List.of("windows-x64", "macos-arm64", "linux-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/py/releases/tag/v" + version,
                Optional.empty(),
                artifact,
                true);
    }

    private static CatalogPlugin pythonPlugin(final String pluginId, final List<CatalogRelease> releases) {
        return new CatalogPlugin(
                pluginId,
                "py-test",
                "Python Test",
                "Python preflight test",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/py",
                "https://github.com/turboism/py/issues",
                Map.of(),
                releases);
    }

    private static byte[] singleCatalogJson(
            final String pyId,
            final String pyVersion,
            final String category,
            final List<String> tags,
            final boolean requiresCubism,
            final String pyUrl,
            final String pySha,
            final String pyDescSha,
            final int pySize) {
        final String fileName = pyUrl.substring(pyUrl.lastIndexOf('/') + 1);
        final String tagsJson = tags.stream()
                .map(t -> "\"" + t + "\"")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        final String json = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 2,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "%s",
                      "slug": "pytest",
                      "name": "Py Test",
                      "summary": "Official python plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pytest",
                      "support": "https://github.com/turboism/pytest/issues",
                      "localizations": {},
                      "releases": [
                        {
                          "version": "%s",
                          "channel": "stable",
                          "status": "active",
                          "publishedAt": "2026-10-01T00:00:00Z",
                          "category": "%s",
                          "tags": [%s],
                          "turboismApi": "[0.67.0,2.0.0)",
                          "requiresCubism": %s,
                          "cubismVersions": [],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "hotReload": true,
                          "releaseUrl": "https://github.com/turboism/pytest/releases/tag/v%s",
                          "artifact": {
                            "mediaType": "application/zip",
                            "fileName": "%s",
                            "url": "%s",
                            "sha256": "%s",
                            "descriptorSha256": "%s",
                            "size": %d
                          }
                        }
                      ]
                    }
                  ]
                }
                """.formatted(
                        pyId,
                        pyVersion,
                        category,
                        tagsJson,
                        requiresCubism,
                        pyVersion,
                        fileName,
                        pyUrl,
                        pySha,
                        pyDescSha,
                        pySize);
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static RuntimeSettingsService testSettings() {
        return new RuntimeSettingsService() {
            private RuntimeSettings value = new RuntimeSettings(false, "INFO", false, false, false);

            @Override
            public RuntimeSettings read() {
                return value;
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings next) {
                value = next;
                return value;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("done");
            }
        };
    }

    private static PluginCatalogClient mapClient(final Map<URI, byte[]> responses) {
        return new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    final byte[] body = responses.get(uri);
                    if (body == null) {
                        throw new IOException("No stub response for " + uri);
                    }
                    return new HttpURLConnection(uri.toURL()) {
                        @Override
                        public void connect() {}

                        @Override
                        public void disconnect() {}

                        @Override
                        public boolean usingProxy() {
                            return false;
                        }

                        @Override
                        public int getResponseCode() {
                            return 200;
                        }

                        @Override
                        public long getContentLengthLong() {
                            return body.length;
                        }

                        @Override
                        public InputStream getInputStream() {
                            return new ByteArrayInputStream(body);
                        }
                    };
                });
    }

    private static PluginMetricsClient offlineMetricsClient() {
        final URI endpoint = URI.create("https://metrics.invalid/api/v2/metrics");
        return new PluginMetricsClient(endpoint, endpoint, endpoint, uri -> {
            throw new IOException("metrics offline in test");
        });
    }

    private static PluginCatalogVerifier testVerifier(final KeyPair keyPair) {
        final String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        return new PluginCatalogVerifier(
                Map.of(TEST_KEY_ID, new TrustedKey(TEST_KEY_ID, pem, "test", keyPair.getPublic())), false);
    }

    private static byte[] signEnvelope(final byte[] catalogBytes, final PrivateKey privateKey, final String keyId)
            throws Exception {
        final String sha =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(catalogBytes));
        final Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(privateKey);
        sig.update(catalogBytes);
        final String sigB64 = Base64.getEncoder().encodeToString(sig.sign());
        final String env = """
                {
                  "format": "turboism.plugin.catalog.signature",
                  "schemaVersion": 2,
                  "algorithm": "Ed25519",
                  "keyId": "%s",
                  "catalogSha256": "%s",
                  "signature": "%s"
                }
                """.formatted(keyId, sha, sigB64);
        return env.getBytes(StandardCharsets.UTF_8);
    }
}
