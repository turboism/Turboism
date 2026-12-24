package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import dev.turboism.script.host.PythonHostConfiguration;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end parity tests for transactional Python plugin hot-apply, rollback, pending-operation
 * conflict gating, active-dependent gating, and restart fallback across
 * {@link PendingPluginOperations}, {@link PluginMarketService}, {@link RuntimePluginAutoUpdater},
 * and {@link RuntimePluginManagementService}.
 */
final class PythonPluginHotApplyParityIntegrationTest {

    private static final String TEST_KEY_ID = "test-py-hot-parity-v1";
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @TempDir
    Path temporary;

    @Test
    void pendingOperationsCanHotApplyAdmitsCanonicalPythonDirAndRejectsAmbiguousLayouts() throws Exception {
        final Path home = temporary.resolve("can-hot-apply-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final String pluginId = "dev.turboism.py.canonical";
        final Path canonicalDir = plugins.resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        final Path nonCanonicalDir = plugins.resolve("custom-folder-name");

        // 1. Empty -> allowed
        assertTrue(pending.canHotApply(pluginId));
        assertTrue(pending.canHotApply(pluginId, true));
        assertTrue(pending.canHotApply(pluginId, false));

        // 2. Single non-canonical Python plugin directory -> admitted for Python ZIP hot-apply,
        //    rejected for JAR format switch (needs startup consolidation)
        writePythonPluginDir(nonCanonicalDir, pluginId, "1.0.0", true, "v1", temporary.resolve("unused.txt"), false);
        assertTrue(pending.canHotApply(pluginId));
        assertTrue(pending.canHotApply(pluginId, true));
        assertFalse(pending.canHotApply(pluginId, false));

        // 3. Canonical + non-canonical duplicate -> rejected
        writePythonPluginDir(canonicalDir, pluginId, "1.0.0", true, "v1", temporary.resolve("unused.txt"), false);
        assertFalse(pending.canHotApply(pluginId));
        assertFalse(pending.canHotApply(pluginId, true));

        // 4. Only canonical Python plugin directory -> allowed for Python ZIP, rejected for JAR
        dev.turboism.update.UpdateFileSupport.deleteDirectoryTree(nonCanonicalDir);
        assertTrue(pending.canHotApply(pluginId));
        assertTrue(pending.canHotApply(pluginId, true));
        assertFalse(pending.canHotApply(pluginId, false));

        // 5. Mixed JAR + canonical Python directory -> rejected
        Files.write(
                plugins.resolve(pluginId + ".jar"), PluginManagementPackageFixture.pluginJarBytes(pluginId, "1.0.0"));
        assertFalse(pending.canHotApply(pluginId));
        assertFalse(pending.canHotApply(pluginId, true));
        assertFalse(pending.canHotApply(pluginId, false));

        // 6. Only canonical JAR -> rejected for Python ZIP format switch, allowed for JAR
        dev.turboism.update.UpdateFileSupport.deleteDirectoryTree(canonicalDir);
        assertTrue(pending.canHotApply(pluginId));
        assertFalse(pending.canHotApply(pluginId, true));
        assertTrue(pending.canHotApply(pluginId, false));
    }

    @Test
    void marketInstallsUpdatesRollsBackAndStagesPythonPluginsWithFullParity() throws Exception {
        final Path home = temporary.resolve("market-hot-parity-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.py.market";
        final Path stateFile = temporary.resolve("market-state.txt");
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));

        final byte[] zipV1 = pythonPluginZip(pluginId, "1.0.0", true, "market-v1", stateFile, false);
        final byte[] zipV2 = pythonPluginZip(pluginId, "2.0.0", true, "market-v2", stateFile, false);
        final byte[] zipV3Broken = pythonPluginZip(pluginId, "3.0.0", true, "market-v3-broken", stateFile, true);
        final byte[] zipV4NoHot = pythonPluginZip(pluginId, "4.0.0", false, "market-v4-nohot", stateFile, false);

        final PreparedPluginJar prepV1 = prepareForMetadata(zipV1, "v1.zip");
        final PreparedPluginJar prepV2 = prepareForMetadata(zipV2, "v2.zip");
        final PreparedPluginJar prepV3 = prepareForMetadata(zipV3Broken, "v3.zip");
        final PreparedPluginJar prepV4 = prepareForMetadata(zipV4NoHot, "v4.zip");

        final String urlV1 = "https://github.com/turboism/py-market/releases/download/v1.0.0/py-market-1.0.0.zip";
        final String urlV2 = "https://github.com/turboism/py-market/releases/download/v2.0.0/py-market-2.0.0.zip";
        final String urlV3 = "https://github.com/turboism/py-market/releases/download/v3.0.0/py-market-3.0.0.zip";
        final String urlV4 = "https://github.com/turboism/py-market/releases/download/v4.0.0/py-market-4.0.0.zip";

        final CatalogRelease relV1 = pythonRelease("1.0.0", urlV1, prepV1, zipV1.length, true);
        final CatalogRelease relV2 = pythonRelease("2.0.0", urlV2, prepV2, zipV2.length, true);
        final CatalogRelease relV3 = pythonRelease("3.0.0", urlV3, prepV3, zipV3Broken.length, true);
        final CatalogRelease relV4 = pythonRelease("4.0.0", urlV4, prepV4, zipV4NoHot.length, false);
        final CatalogPlugin plugin = pythonPlugin(pluginId, List.of(relV4, relV3, relV2, relV1));

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(URI.create(urlV1), zipV1);
        responses.put(URI.create(urlV2), zipV2);
        responses.put(URI.create(urlV3), zipV3Broken);
        responses.put(URI.create(urlV4), zipV4NoHot);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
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
                        offlineMetricsClient())) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            market.bindHotReloadCoordinator(coordinator);

            // 1. Fresh market install of hot-reloadable Python plugin -> PLUGIN_HOT_APPLIED
            final var r1 =
                    market.installOrUpdate(plugin, relV1).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertTrue(r1.accepted(), r1.toString());
            assertEquals("PLUGIN_HOT_APPLIED", r1.code());
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("1.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "market-v1",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertTrue(pending.operations().isEmpty());
            assertNoOrphanedTempDirs(home);

            // 2. Market update 1.0.0 -> 2.0.0 -> PLUGIN_HOT_APPLIED
            final var r2 =
                    market.installOrUpdate(plugin, relV2).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertTrue(r2.accepted(), r2.toString());
            assertEquals("PLUGIN_HOT_APPLIED", r2.code());
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "market-v2",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("market-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertTrue(pending.operations().isEmpty());
            assertNoOrphanedTempDirs(home);

            // 3. Market update to broken 3.0.0 -> PLUGIN_HOT_UPDATE_ROLLED_BACK, 2.0.0 restored
            final var r3 =
                    market.installOrUpdate(plugin, relV3).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertFalse(r3.accepted(), r3.toString());
            assertEquals("PLUGIN_HOT_UPDATE_ROLLED_BACK", r3.code());
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "market-v2",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("market-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertTrue(pending.operations().isEmpty());
            assertNoOrphanedTempDirs(home);

            // 4. Market update to non-hot-reloadable 4.0.0 -> staged for restart, live dir untouched
            final var r4 =
                    market.installOrUpdate(plugin, relV4).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertTrue(r4.accepted(), r4.toString());
            assertEquals("PLUGIN_INSTALL_PENDING", r4.code());
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals("market-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertEquals(1, pending.operations().size());
            assertTrue(pending.operations().get(0).isPythonZip());
            assertNoOrphanedTempDirs(home);

            // 5. Pending uninstall conflict rejects market update
            assertTrue(pending.stageUninstall(pluginId).accepted());
            final var r5 =
                    market.installOrUpdate(plugin, relV2).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertFalse(r5.accepted());
            assertEquals("PLUGIN_PENDING_CONFLICT", r5.code());
            assertEquals("market-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
        }
    }

    @Test
    void autoUpdaterHotAppliesAndRollsBackPythonPluginUpdates() throws Exception {
        final Path home = temporary.resolve("autoupdate-hot-parity-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.plugin.pyauto";
        final Path stateFile = temporary.resolve("autoupdate-state.txt");
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        writePythonPluginDir(installedDir, pluginId, "1.0.0", true, "auto-v1", stateFile, false);

        final byte[] zipV2 = pythonPluginZip(pluginId, "2.0.0", true, "auto-v2", stateFile, false);
        final PreparedPluginJar prepV2 = prepareForMetadata(zipV2, "auto-v2.zip");
        final String urlV2 = "https://github.com/turboism/pyauto/releases/download/v2.0.0/pyauto-2.0.0.zip";

        final byte[] zipV3Broken = pythonPluginZip(pluginId, "3.0.0", true, "auto-v3-broken", stateFile, true);
        final PreparedPluginJar prepV3 = prepareForMetadata(zipV3Broken, "auto-v3.zip");
        final String urlV3 = "https://github.com/turboism/pyauto/releases/download/v3.0.0/pyauto-3.0.0.zip";

        final KeyPair kp = generateEd25519KeyPair();
        final PluginCatalogVerifier verifier = testVerifier(kp);
        final RuntimeSettingsService settings = testSettings();
        final PluginWorkExecutorRegistry workRegistry =
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler =
                new RuntimeScheduler(new DefaultWorkBudgetPolicy(), workRegistry, ignored -> {});

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("1.0.0", loadedVersion(runtime, pluginId));

            // 1. Hot-apply 1.0.0 -> 2.0.0 via RuntimePluginAutoUpdater
            final byte[] catalogV2 = singlePythonCatalogJson(
                    2, pluginId, "2.0.0", urlV2, prepV2.jarSha256(), prepV2.descriptorSha256(), zipV2.length, true);
            final Map<URI, byte[]> responsesV2 = new LinkedHashMap<>();
            responsesV2.put(PluginCatalogClient.CATALOG_URI, catalogV2);
            responsesV2.put(PluginCatalogClient.SIGNATURE_URI, signEnvelope(catalogV2, kp.getPrivate(), TEST_KEY_ID));
            responsesV2.put(URI.create(urlV2), zipV2);

            final List<String> diagnosticsV2 = new ArrayList<>();
            try (RuntimePluginAutoUpdater updaterV2 = new RuntimePluginAutoUpdater(
                    home,
                    scheduler,
                    settings,
                    mapClient(responsesV2),
                    verifier,
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    FrameworkBuildInfo.Channel.STABLE,
                    Optional::empty,
                    PluginVersion.parse("0.67.0"),
                    Duration.ofHours(1),
                    Duration.ofHours(24),
                    diagnosticsV2::add)) {
                updaterV2.bindHotReloadCoordinator(coordinator);
                final var snapshot =
                        updaterV2.checkForPluginUpdates().toCompletableFuture().get(15, TimeUnit.SECONDS);
                assertTrue(
                        snapshot.stagedUpdates().isEmpty(),
                        "Hot-applied Python update must not leave stagedUpdates: " + snapshot + " diag="
                                + diagnosticsV2);
                assertTrue(new PendingPluginOperations(home).operations().isEmpty());
                assertTrue(coordinator.isLoaded(pluginId));
                assertEquals(
                        "2.0.0", loadedVersion(runtime, pluginId), "snapshot=" + snapshot + " diag=" + diagnosticsV2);
                assertEquals(
                        "auto-v2",
                        Files.readString(stateFile, StandardCharsets.UTF_8).trim());
                assertEquals("auto-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
                assertNoOrphanedTempDirs(home);
            }

            // 2. Broken 3.0.0 auto-update rolls back cleanly and clears staged journal entry
            final byte[] catalogV3 = singlePythonCatalogJson(
                    3,
                    pluginId,
                    "3.0.0",
                    urlV3,
                    prepV3.jarSha256(),
                    prepV3.descriptorSha256(),
                    zipV3Broken.length,
                    true);
            final Map<URI, byte[]> responsesV3 = new LinkedHashMap<>();
            responsesV3.put(PluginCatalogClient.CATALOG_URI, catalogV3);
            responsesV3.put(PluginCatalogClient.SIGNATURE_URI, signEnvelope(catalogV3, kp.getPrivate(), TEST_KEY_ID));
            responsesV3.put(URI.create(urlV3), zipV3Broken);

            final List<String> diagnosticsV3 = new ArrayList<>();
            try (RuntimePluginAutoUpdater updaterV3 = new RuntimePluginAutoUpdater(
                    home,
                    scheduler,
                    settings,
                    mapClient(responsesV3),
                    verifier,
                    Clock.fixed(NOW.plusSeconds(60), ZoneOffset.UTC),
                    FrameworkBuildInfo.Channel.STABLE,
                    Optional::empty,
                    PluginVersion.parse("0.67.0"),
                    Duration.ofHours(1),
                    Duration.ofHours(24),
                    diagnosticsV3::add)) {
                updaterV3.bindHotReloadCoordinator(coordinator);
                final var snapshot =
                        updaterV3.checkForPluginUpdates().toCompletableFuture().get(15, TimeUnit.SECONDS);
                assertTrue(snapshot.stagedUpdates().isEmpty(), snapshot.toString());
                assertTrue(
                        diagnosticsV3.contains("PLUGIN_UPDATE_HOT_ROLLED_BACK"),
                        "Expected PLUGIN_UPDATE_HOT_ROLLED_BACK in " + diagnosticsV3);
                assertTrue(new PendingPluginOperations(home).operations().isEmpty());
                assertTrue(coordinator.isLoaded(pluginId));
                assertEquals("2.0.0", loadedVersion(runtime, pluginId));
                assertEquals(
                        "auto-v2",
                        Files.readString(stateFile, StandardCharsets.UTF_8).trim());
                assertEquals("auto-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
                assertNoOrphanedTempDirs(home);
            }
        } finally {
            scheduler.shutdown();
            workRegistry.shutdownAll();
        }
    }

    @Test
    void localPythonZipInstallUpdateRollbackPendingConflictAndUninstallParity() throws Exception {
        final Path home = temporary.resolve("local-mgmt-hot-parity-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.py.local";
        final String dependentId = "dev.turboism.py.dependent";
        final Path stateFile = temporary.resolve("local-state.txt");
        final Path depStateFile = temporary.resolve("dep-state.txt");
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));

        final Path v1Zip = Files.write(
                temporary.resolve("local-v1.zip"),
                pythonPluginZip(pluginId, "1.0.0", true, "local-v1", stateFile, false));
        final Path v2Zip = Files.write(
                temporary.resolve("local-v2.zip"),
                pythonPluginZip(pluginId, "2.0.0", true, "local-v2", stateFile, false));
        final Path v3BrokenZip = Files.write(
                temporary.resolve("local-v3-broken.zip"),
                pythonPluginZip(pluginId, "3.0.0", true, "local-v3-broken", stateFile, true));
        final Path v4NoHotZip = Files.write(
                temporary.resolve("local-v4-nohot.zip"),
                pythonPluginZip(pluginId, "4.0.0", false, "local-v4-nohot", stateFile, false));
        final Path depZip = Files.write(
                temporary.resolve("dependent.zip"),
                pythonPluginZipWithDependency(dependentId, "1.0.0", true, "dep-v1", depStateFile, pluginId));

        try (LocalPluginRuntime runtime = createRuntime(home);
                RuntimePluginManagementService mgmt =
                        new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            mgmt.bindHotReloadCoordinator(coordinator);

            // 1. Local fresh install of hot-reloadable Python ZIP -> PLUGIN_HOT_APPLIED
            final var r1 = mgmt.installPythonZip(v1Zip);
            assertTrue(r1.accepted(), r1.toString());
            assertEquals("PLUGIN_HOT_APPLIED", r1.code());
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("1.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "local-v1",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertTrue(mgmt.pendingOperations().operations().isEmpty());
            assertNoOrphanedTempDirs(home);

            // 2. Local update 1.0.0 -> 2.0.0 -> PLUGIN_HOT_APPLIED
            final var r2 = mgmt.installPythonZip(v2Zip);
            assertTrue(r2.accepted(), r2.toString());
            assertEquals("PLUGIN_HOT_APPLIED", r2.code());
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "local-v2",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertTrue(mgmt.pendingOperations().operations().isEmpty());
            assertNoOrphanedTempDirs(home);

            // 3. Local update to broken 3.0.0 -> PLUGIN_HOT_UPDATE_ROLLED_BACK, 2.0.0 intact
            final var r3 = mgmt.installPythonZip(v3BrokenZip);
            assertFalse(r3.accepted(), r3.toString());
            assertEquals("PLUGIN_HOT_UPDATE_ROLLED_BACK", r3.code());
            assertTrue(coordinator.isLoaded(pluginId));
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals(
                    "local-v2",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("local-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
            assertNoOrphanedTempDirs(home);

            // 4. Active dependent blocks local uninstall -> stages PLUGIN_UNINSTALL_PENDING without deleting live dir
            final var depInstall = mgmt.installPythonZip(depZip);
            assertTrue(depInstall.accepted(), depInstall.toString());
            assertEquals("PLUGIN_HOT_APPLIED", depInstall.code());
            assertTrue(coordinator.isLoaded(dependentId));

            final var blockedUninstall = mgmt.uninstall(pluginId);
            assertTrue(blockedUninstall.accepted(), blockedUninstall.toString());
            assertEquals("PLUGIN_UNINSTALL_PENDING", blockedUninstall.code());
            assertTrue(Files.isDirectory(installedDir), "Live directory must remain intact when uninstall is staged");
            assertTrue(coordinator.isLoaded(pluginId), "Plugin with active dependent must remain loaded");

            // 5. Existing pending operation blocks local hot-apply update -> stages PLUGIN_INSTALL_PENDING
            final var pendingBlockedUpdate = mgmt.installPythonZip(v1Zip);
            assertTrue(pendingBlockedUpdate.accepted(), pendingBlockedUpdate.toString());
            assertEquals("PLUGIN_INSTALL_PENDING", pendingBlockedUpdate.code());
            assertEquals("2.0.0", loadedVersion(runtime, pluginId));
            assertEquals("local-v2", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));

            // Clear pending operations via discardPendingChanges so we can test clean uninstall
            final var pendingSnapshot = mgmt.pendingChanges();
            assertTrue(mgmt.discardPendingChanges(pendingSnapshot.snapshot()).accepted());

            // 6. Uninstall dependent first -> PLUGIN_HOT_APPLIED, then uninstall target -> PLUGIN_HOT_APPLIED
            final var depUninstall = mgmt.uninstall(dependentId);
            assertTrue(depUninstall.accepted(), depUninstall.toString());
            assertEquals("PLUGIN_HOT_APPLIED", depUninstall.code());
            assertFalse(coordinator.isLoaded(dependentId));

            final var targetUninstall = mgmt.uninstall(pluginId);
            assertTrue(targetUninstall.accepted(), targetUninstall.toString());
            assertEquals("PLUGIN_HOT_APPLIED", targetUninstall.code());
            assertFalse(coordinator.isLoaded(pluginId));
            assertFalse(Files.exists(installedDir));

            // 7. Non-hot-reloadable Python ZIP stages for restart without mutating plugins/
            final var noHotInstall = mgmt.installPythonZip(v4NoHotZip);
            assertTrue(noHotInstall.accepted(), noHotInstall.toString());
            assertEquals("PLUGIN_INSTALL_PENDING", noHotInstall.code());
            assertFalse(Files.exists(installedDir));
            assertEquals(1, mgmt.pendingOperations().operations().size());
        }
    }

    @Test
    void localUninstallOfNonHotReloadablePythonPluginStagesForRestartWithoutDeletingLiveFiles() throws Exception {
        final Path home = temporary.resolve("nohot-uninstall-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final String pluginId = "dev.turboism.py.static";
        final Path stateFile = temporary.resolve("static-state.txt");
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        writePythonPluginDir(installedDir, pluginId, "1.0.0", false, "static-v1", stateFile, false);

        try (LocalPluginRuntime runtime = createRuntime(home);
                RuntimePluginManagementService mgmt =
                        new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            mgmt.bindHotReloadCoordinator(coordinator);
            assertTrue(coordinator.isLoaded(pluginId));

            final var uninstall = mgmt.uninstall(pluginId);
            assertTrue(uninstall.accepted(), uninstall.toString());
            assertEquals("PLUGIN_UNINSTALL_PENDING", uninstall.code());
            assertTrue(coordinator.isLoaded(pluginId), "Non-hot-reloadable plugin must remain loaded");
            assertTrue(
                    Files.isDirectory(installedDir), "Live directory must not be deleted when hotUnload is rejected");
            assertEquals("static-v1", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));
        }
    }

    @Test
    void localInstallPythonZipRejectsWhenPendingRecoveryIsRequired() throws Exception {
        final Path home = temporary.resolve("recovery-required-home");
        final Path staging = home.resolve("state/runtime/plugin-management");
        Files.createDirectories(staging);
        Files.writeString(staging.resolve("pending.json"), "{corrupt-json", StandardCharsets.UTF_8);

        final Path v1Zip = Files.write(
                temporary.resolve("recovery-v1.zip"),
                pythonPluginZip("dev.turboism.py.rec", "1.0.0", true, "v1", temporary.resolve("rec.txt"), false));

        try (RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final var result = mgmt.installPythonZip(v1Zip);
            assertFalse(result.accepted());
            assertEquals("PLUGIN_PENDING_RECOVERY_REQUIRED", result.code());
            assertFalse(Files.exists(home.resolve("plugins/dev.turboism.py.rec")));
        }
    }

    private LocalPluginRuntime createRuntime(final Path home) throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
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

    private static void assertNoOrphanedTempDirs(final Path home) throws IOException {
        final Path stagingRoot = home.resolve("state/runtime/plugin-management");
        if (!Files.isDirectory(stagingRoot)) return;
        try (var entries = Files.list(stagingRoot)) {
            final List<Path> leftovers = entries.filter(p -> {
                        final String name = p.getFileName().toString();
                        return name.startsWith(".py-hot-extract-") || name.startsWith(".backup-");
                    })
                    .toList();
            assertTrue(leftovers.isEmpty(), "Found orphaned temporary directories: " + leftovers);
        }
    }

    private PreparedPluginJar prepareForMetadata(final byte[] zipBytes, final String fileName) throws IOException {
        final Path file = Files.write(temporary.resolve(fileName), zipBytes);
        return PythonPluginZipInstaller.prepareZip(file, temporary.resolve("prep-meta"), temporary)
                .prepared();
    }

    private static void writePythonPluginDir(
            final Path pluginDir,
            final String pluginId,
            final String version,
            final boolean hotReload,
            final String payload,
            final Path stateFile,
            final boolean failInit)
            throws IOException {
        Files.createDirectories(pluginDir);
        Files.writeString(
                pluginDir.resolve("plugin.json"),
                manifestJson(pluginId, version, hotReload, null),
                StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("main.py"), mainPyScript(payload, stateFile, failInit), StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("payload.txt"), payload, StandardCharsets.UTF_8);
    }

    private static byte[] pythonPluginZip(
            final String pluginId,
            final String version,
            final boolean hotReload,
            final String payload,
            final Path stateFile,
            final boolean failInit)
            throws IOException {
        return buildZip(
                manifestJson(pluginId, version, hotReload, null), mainPyScript(payload, stateFile, failInit), payload);
    }

    private static byte[] pythonPluginZipWithDependency(
            final String pluginId,
            final String version,
            final boolean hotReload,
            final String payload,
            final Path stateFile,
            final String requiredDependencyId)
            throws IOException {
        return buildZip(
                manifestJson(pluginId, version, hotReload, requiredDependencyId),
                mainPyScript(payload, stateFile, false),
                payload);
    }

    private static byte[] buildZip(final String manifest, final String mainPy, final String payload)
            throws IOException {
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

    private static String manifestJson(
            final String pluginId, final String version, final boolean hotReload, final String requiredDepId) {
        final String deps = requiredDepId == null
                ? "[]"
                : "[{\"id\": \"%s\", \"type\": \"required\", \"version\": \"[1.0.0,10.0.0)\"}]"
                        .formatted(requiredDepId);
        return """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Hot Parity Test",
                  "version": "%s",
                  "category": "integration",
                  "tags": ["official"],
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "lifecycle": {"hotReload": %s},
                  "dependencies": %s,
                  "permissions": [{"id": "turboism.file.write", "scope": "application", "reason": "Write test state"}],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(pluginId, version, hotReload, deps);
    }

    private static String mainPyScript(final String payload, final Path stateFile, final boolean failInit) {
        final String quotedState = "\""
                + stateFile.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        final String quotedPayload = "\"" + payload.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        return """
                from pathlib import Path

                def init(ctx):
                    if %s:
                        raise RuntimeError("intentional init failure")
                    Path(%s).write_text(%s, encoding="utf-8")

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(failInit ? "True" : "False", quotedState, quotedPayload);
    }

    private static CatalogRelease pythonRelease(
            final String version,
            final String url,
            final PreparedPluginJar prepared,
            final long sizeBytes,
            final boolean hotReload) {
        final CatalogArtifact artifact = new CatalogArtifact(
                "application/zip",
                "py-market-" + version + ".zip",
                url,
                prepared.jarSha256(),
                prepared.descriptorSha256(),
                sizeBytes);
        return new CatalogRelease(
                version,
                "stable",
                "active",
                NOW,
                "workflow",
                List.of(),
                "[0.67.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "macos-arm64", "linux-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/py-market/releases/tag/v" + version,
                Optional.empty(),
                artifact,
                hotReload);
    }

    private static CatalogPlugin pythonPlugin(final String pluginId, final List<CatalogRelease> releases) {
        return new CatalogPlugin(
                pluginId,
                "py-market",
                "Python Market Test",
                "Python market hot-apply test",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/py-market",
                "https://github.com/turboism/py-market/issues",
                Map.of(),
                releases);
    }

    private static byte[] singlePythonCatalogJson(
            final int catalogVersion,
            final String pyId,
            final String pyVersion,
            final String pyUrl,
            final String pySha,
            final String pyDescSha,
            final int pySize,
            final boolean hotReload) {
        final String fileName = pyUrl.substring(pyUrl.lastIndexOf('/') + 1);
        final String json = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": %d,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "%s",
                      "slug": "pyauto",
                      "name": "Py Auto",
                      "summary": "Official python plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pyauto",
                      "support": "https://github.com/turboism/pyauto/issues",
                      "localizations": {},
                      "releases": [
                        {
                          "version": "%s",
                          "channel": "stable",
                          "status": "active",
                          "publishedAt": "2026-10-01T00:00:00Z",
                          "category": "integration",
                          "tags": ["official"],
                          "turboismApi": "[0.67.0,2.0.0)",
                          "requiresCubism": false,
                          "cubismVersions": [],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "hotReload": %s,
                          "releaseUrl": "https://github.com/turboism/pyauto/releases/tag/v%s",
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
                catalogVersion, pyId, pyVersion, hotReload, pyVersion, fileName, pyUrl, pySha, pyDescSha, pySize);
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

    private static KeyPair generateEd25519KeyPair() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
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
