package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import java.io.ByteArrayInputStream;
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
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginAutoUpdateParityTest {

    private static final String TEST_KEY_ID = "test-py-updater-v1";
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @TempDir
    Path home;

    @Test
    void runtimeAutoUpdaterDiscoversAndStagesPythonZipAlongsideJarInOneBatch() throws Exception {
        final String jarPluginId = "dev.turboism.plugin.jarone";
        final String pyPluginId = "dev.turboism.plugin.pyone";

        // Install v1.0.0 of both a Java JAR plugin and a Python directory plugin
        final Path pluginsDir = home.resolve("plugins");
        Files.createDirectories(pluginsDir);
        Files.write(
                pluginsDir.resolve(jarPluginId + ".jar"),
                PluginManagementPackageFixture.pluginJarBytes(jarPluginId, "1.0.0"));
        final Path pyDir = pluginsDir.resolve(PythonPluginZipInstaller.sanitizeDirName(pyPluginId));
        final Path pyV1Zip = Files.write(
                home.resolve("py-v1.zip"),
                PythonPluginMarketAndStagingParityTest.pythonPluginZip(pyPluginId, "1.0.0", "py-v1"));
        PythonPluginZipInstaller.extractToDirectory(pyV1Zip, pyDir);

        // Prepare v2.0.0 updates for both
        final byte[] jarV2Bytes = PluginManagementPackageFixture.pluginJarBytesV3(
                jarPluginId, "2.0.0", "integration", List.of("official"));
        final Path jarV2File = Files.write(home.resolve("jar-v2.jar"), jarV2Bytes);
        final PreparedPluginJar preparedJarV2 = ((LocalPluginJarPreparer.Prepared)
                        new LocalPluginJarPreparer().prepare(jarV2File, home.resolve("prep-jar")))
                .value();

        final byte[] pyV2Bytes = PythonPluginMarketAndStagingParityTest.pythonPluginZip(pyPluginId, "2.0.0", "py-v2");
        final Path pyV2File = Files.write(home.resolve("py-v2.zip"), pyV2Bytes);
        final PreparedPluginJar preparedPyV2 = PythonPluginZipInstaller.prepareZip(
                        pyV2File, home.resolve("prep-py"), home)
                .prepared();

        final String jarUrl = "https://github.com/turboism/jarone/releases/download/v2.0.0/jarone-2.0.0.jar";
        final String pyUrl = "https://github.com/turboism/pyone/releases/download/v2.0.0/pyone-2.0.0.zip";

        final KeyPair kp = generateEd25519KeyPair();
        final byte[] catalogBytes = dualCatalogJson(
                jarPluginId,
                "2.0.0",
                jarUrl,
                preparedJarV2.jarSha256(),
                preparedJarV2.descriptorSha256(),
                jarV2Bytes.length,
                pyPluginId,
                "2.0.0",
                pyUrl,
                preparedPyV2.jarSha256(),
                preparedPyV2.descriptorSha256(),
                pyV2Bytes.length);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(PluginCatalogClient.CATALOG_URI, catalogBytes);
        responses.put(PluginCatalogClient.SIGNATURE_URI, sigBytes);
        responses.put(URI.create(jarUrl), jarV2Bytes);
        responses.put(URI.create(pyUrl), pyV2Bytes);

        final PluginCatalogClient client = mapClient(responses);
        final PluginCatalogVerifier verifier = testVerifier(kp);
        final RuntimeSettingsService settings = new RuntimeSettingsService() {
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
        final PluginWorkExecutorRegistry workRegistry =
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler =
                new RuntimeScheduler(new DefaultWorkBudgetPolicy(), workRegistry, ignored -> {});
        final List<String> diagnostics = new java.util.ArrayList<>();
        try (RuntimePluginAutoUpdater updater = new RuntimePluginAutoUpdater(
                home,
                scheduler,
                settings,
                client,
                verifier,
                Clock.fixed(NOW, ZoneOffset.UTC),
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginVersion.parse("0.67.0"),
                Duration.ofHours(1),
                Duration.ofHours(24),
                diagnostics::add)) {
            final var snapshot =
                    updater.checkForPluginUpdates().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(2, snapshot.stagedUpdates().size(), snapshot + " diagnostics=" + diagnostics);

            final PendingPluginOperations pending = new PendingPluginOperations(home);
            assertEquals(2, pending.operations().size());
            assertTrue(pending.operations().stream()
                    .anyMatch(op -> op.pluginId().equals(jarPluginId)
                            && op.artifactType().equals(PendingPluginOperations.ARTIFACT_TYPE_JAR)));
            assertTrue(pending.operations().stream()
                    .anyMatch(op -> op.pluginId().equals(pyPluginId)
                            && op.artifactType().equals(PendingPluginOperations.ARTIFACT_TYPE_PYTHON_ZIP)));

            final var applyResult = pending.apply();
            assertTrue(applyResult.applied(), applyResult.toString());
            assertEquals("py-v2", Files.readString(pyDir.resolve("payload.txt")));
        } finally {
            scheduler.shutdown();
            workRegistry.shutdownAll();
        }
    }

    @Test
    void coordinatedUpdateServiceDiscoversAndCommitsPythonZipAlongsideJarInOneBatch() throws Exception {
        final String jarPluginId = "dev.turboism.plugin.coordjar";
        final String pyPluginId = "dev.turboism.plugin.coordpy";

        final Path pluginsDir = home.resolve("plugins");
        Files.createDirectories(pluginsDir);
        Files.write(
                pluginsDir.resolve(jarPluginId + ".jar"),
                PluginManagementPackageFixture.pluginJarBytes(jarPluginId, "1.0.0"));
        final Path pyDir = pluginsDir.resolve(PythonPluginZipInstaller.sanitizeDirName(pyPluginId));
        final Path pyV1Zip = Files.write(
                home.resolve("coord-py-v1.zip"),
                PythonPluginMarketAndStagingParityTest.pythonPluginZip(pyPluginId, "1.0.0", "coord-v1"));
        PythonPluginZipInstaller.extractToDirectory(pyV1Zip, pyDir);

        final byte[] jarV2Bytes = PluginManagementPackageFixture.pluginJarBytesV3(
                jarPluginId, "2.0.0", "integration", List.of("official"));
        final Path jarV2File = Files.write(home.resolve("coord-jar-v2.jar"), jarV2Bytes);
        final PreparedPluginJar preparedJarV2 = ((LocalPluginJarPreparer.Prepared)
                        new LocalPluginJarPreparer().prepare(jarV2File, home.resolve("prep-cjar")))
                .value();

        final byte[] pyV2Bytes =
                PythonPluginMarketAndStagingParityTest.pythonPluginZip(pyPluginId, "2.0.0", "coord-v2");
        final Path pyV2File = Files.write(home.resolve("coord-py-v2.zip"), pyV2Bytes);
        final PreparedPluginJar preparedPyV2 = PythonPluginZipInstaller.prepareZip(
                        pyV2File, home.resolve("prep-cpy"), home)
                .prepared();

        final String jarUrl = "https://github.com/turboism/coordjar/releases/download/v2.0.0/coordjar-2.0.0.jar";
        final String pyUrl = "https://github.com/turboism/coordpy/releases/download/v2.0.0/coordpy-2.0.0.zip";

        final KeyPair kp = generateEd25519KeyPair();
        final byte[] catalogBytes = dualCatalogJson(
                jarPluginId,
                "2.0.0",
                jarUrl,
                preparedJarV2.jarSha256(),
                preparedJarV2.descriptorSha256(),
                jarV2Bytes.length,
                pyPluginId,
                "2.0.0",
                pyUrl,
                preparedPyV2.jarSha256(),
                preparedPyV2.descriptorSha256(),
                pyV2Bytes.length);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);
        final PluginCatalog catalog = testVerifier(kp).verify(catalogBytes, sigBytes);

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(URI.create(jarUrl), jarV2Bytes);
        responses.put(URI.create(pyUrl), pyV2Bytes);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CoordinatedPluginUpdateService service = new CoordinatedPluginUpdateService(
                home,
                mapClient(responses),
                pending,
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginVersion.parse("0.67.0"));

        final List<CorePluginManagement.PluginInfo> installed = List.of(
                new CorePluginManagement.PluginInfo(
                        jarPluginId,
                        "Jar One",
                        "1.0.0",
                        "STARTED",
                        "OFFICIAL",
                        "",
                        false,
                        Optional.empty(),
                        "",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        pyPluginId,
                        "Py One",
                        "1.0.0",
                        "STARTED",
                        "OFFICIAL",
                        "",
                        false,
                        Optional.empty(),
                        "",
                        List.of()));
        final PluginVersion targetApi = PluginVersion.parse("0.68.0");
        final List<CoordinatedPluginUpdateService.PluginUpdateRow> rows =
                service.planCoordinatedUpdates(catalog, installed, Optional.of(targetApi));
        assertEquals(2, rows.size(), rows.toString());
        assertTrue(rows.stream()
                .anyMatch(r ->
                        r.pluginId().equals(pyPluginId) && r.targetVersion().equals("2.0.0")));
        assertTrue(rows.stream()
                .anyMatch(r ->
                        r.pluginId().equals(jarPluginId) && r.targetVersion().equals("2.0.0")));

        final var downloadResult = service.downloadAndPrepare(
                rows, Optional.of(targetApi), new PluginCatalogClient.DownloadControl(), ignored -> {});
        assertTrue(downloadResult.succeeded(), downloadResult.toString());
        assertEquals(2, downloadResult.prepared().size());

        final var commitResult = service.commitStagedBatch(downloadResult.prepared(), targetApi, installed);
        assertTrue(commitResult.succeeded(), commitResult.toString());
        assertEquals(2, commitResult.staged().size());

        final var applyResult = pending.apply();
        assertTrue(applyResult.applied(), applyResult.toString());
        assertEquals("coord-v2", Files.readString(pyDir.resolve("payload.txt")));
    }

    @Test
    void coordinatedUpdateServiceDownloadAndPrepareRejectsIncompatiblePythonAndLeavesInstalledUntouched()
            throws Exception {
        final String pyPluginId = "dev.turboism.plugin.coordpy-future";

        final Path pluginsDir = home.resolve("plugins");
        Files.createDirectories(pluginsDir);
        final Path pyDir = pluginsDir.resolve(PythonPluginZipInstaller.sanitizeDirName(pyPluginId));
        final Path pyV1Zip = Files.write(
                home.resolve("coord-future-v1.zip"),
                PythonPluginMarketAndStagingParityTest.pythonPluginZip(pyPluginId, "1.0.0", "coord-v1"));
        PythonPluginZipInstaller.extractToDirectory(pyV1Zip, pyDir);

        final byte[] pyV2FutureBytes = pythonPluginZipWithRequiresPython(pyPluginId, "2.0.0", ">=99.0", "coord-v2");
        final Path pyV2FutureFile = Files.write(home.resolve("coord-future-v2.zip"), pyV2FutureBytes);
        final var inspected = PythonPluginZipInstaller.inspectZip(pyV2FutureFile);
        assertTrue(inspected.valid(), inspected.code() + ": " + inspected.message());
        final var validated = inspected.value();

        final String pyUrl = "https://github.com/turboism/coordpy-future/releases/download/v2.0.0/coordpy-2.0.0.zip";
        final KeyPair kp = generateEd25519KeyPair();
        // Omit requiresPython in catalog JSON to exercise post-download preflight inside downloadAndPrepare
        final byte[] catalogBytes = singlePythonCatalogJson(
                pyPluginId,
                "2.0.0",
                pyUrl,
                validated.zipSha256(),
                validated.descriptorSha256(),
                pyV2FutureBytes.length,
                null);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);
        final PluginCatalog catalog = testVerifier(kp).verify(catalogBytes, sigBytes);

        final Map<URI, byte[]> responses = new LinkedHashMap<>();
        responses.put(URI.create(pyUrl), pyV2FutureBytes);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CoordinatedPluginUpdateService service = new CoordinatedPluginUpdateService(
                home,
                mapClient(responses),
                pending,
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginVersion.parse("0.67.0"));

        final List<CorePluginManagement.PluginInfo> installed = List.of(new CorePluginManagement.PluginInfo(
                pyPluginId, "Py Future", "1.0.0", "STARTED", "OFFICIAL", "", false, Optional.empty(), "", List.of()));
        final PluginVersion targetApi = PluginVersion.parse("0.68.0");
        final List<CoordinatedPluginUpdateService.PluginUpdateRow> rows =
                service.planCoordinatedUpdates(catalog, installed, Optional.of(targetApi));
        assertEquals(1, rows.size(), rows.toString());

        final var downloadResult = service.downloadAndPrepare(
                rows, Optional.of(targetApi), new PluginCatalogClient.DownloadControl(), ignored -> {});
        assertTrue(!downloadResult.succeeded(), "Expected downloadAndPrepare to reject incompatible requiresPython");
        assertTrue(downloadResult.prepared().isEmpty(), downloadResult.toString());
        assertTrue(pending.operations().isEmpty(), "Pending operations must remain empty on rejection");
        assertEquals("coord-v1", Files.readString(pyDir.resolve("payload.txt")));
    }

    @Test
    void coordinatedUpdateServiceSkipsIncompatibleCatalogRequiresPythonBeforeDownload() throws Exception {
        final String pyPluginId = "dev.turboism.plugin.coordpy-catalog-gate";

        final byte[] pyV2FutureBytes = pythonPluginZipWithRequiresPython(pyPluginId, "2.0.0", ">=99.0", "coord-v2");
        final Path pyV2FutureFile = Files.write(home.resolve("coord-gate-v2.zip"), pyV2FutureBytes);
        final var inspected = PythonPluginZipInstaller.inspectZip(pyV2FutureFile);
        assertTrue(inspected.valid(), inspected.code() + ": " + inspected.message());
        final var validated = inspected.value();

        final String pyUrl = "https://github.com/turboism/coordpy-gate/releases/download/v2.0.0/coordpy-2.0.0.zip";
        final KeyPair kp = generateEd25519KeyPair();
        final byte[] catalogBytes = singlePythonCatalogJson(
                pyPluginId,
                "2.0.0",
                pyUrl,
                validated.zipSha256(),
                validated.descriptorSha256(),
                pyV2FutureBytes.length,
                ">=99.0");
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);
        final PluginCatalog catalog = testVerifier(kp).verify(catalogBytes, sigBytes);

        // No HTTP responses registered: planning must reject before any download
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CoordinatedPluginUpdateService service = new CoordinatedPluginUpdateService(
                home,
                mapClient(Map.of()),
                pending,
                FrameworkBuildInfo.Channel.STABLE,
                Optional::empty,
                PluginVersion.parse("0.67.0"));

        final List<CorePluginManagement.PluginInfo> installed = List.of(new CorePluginManagement.PluginInfo(
                pyPluginId, "Py Gate", "1.0.0", "STARTED", "OFFICIAL", "", false, Optional.empty(), "", List.of()));
        final PluginVersion targetApi = PluginVersion.parse("0.68.0");
        final List<CoordinatedPluginUpdateService.PluginUpdateRow> rows =
                service.planCoordinatedUpdates(catalog, installed, Optional.of(targetApi));
        assertEquals(1, rows.size(), rows.toString());
        assertTrue(
                rows.get(0).plannedUpdate().isEmpty(),
                "Expected incompatible catalog requiresPython to have no planned update: " + rows);
        assertTrue(!rows.get(0).selected(), "Expected incompatible catalog requiresPython not to be selected: " + rows);
    }

    @Test
    void inspectDownloadedZipEnforcesCubismVersionSidecarParity() throws Exception {
        final String pyPluginId = "dev.turboism.plugin.pysidecar";

        // 1. Malformed sidecar -> INVALID
        final byte[] malformedZipBytes =
                pythonPluginZipWithCubismSidecar(pyPluginId, "2.0.0", true, "{\"format\":\"wrong\"}");
        final Path malformedZip = Files.write(home.resolve("py-malformed.zip"), malformedZipBytes);
        final var malformedUpdate = plannedPythonUpdate(pyPluginId, "2.0.0", true, malformedZip, malformedZipBytes);
        assertEquals(
                RuntimePluginAutoUpdater.JarCheckResult.INVALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        malformedUpdate, malformedZip, Optional.of("5.3.05"), home));

        // 2. Declared sidecar NOT containing active Cubism version -> CUBISM_SIDECAR_INCOMPATIBLE
        final String narrowSidecar = """
                {"format":"turboism.plugin-cubism-versions/v1","plugin":"%s","supportedVersions":["5.3.05"]}
                """.formatted(pyPluginId);
        final byte[] declaredZipBytes = pythonPluginZipWithCubismSidecar(pyPluginId, "2.0.0", true, narrowSidecar);
        final Path declaredZip = Files.write(home.resolve("py-declared.zip"), declaredZipBytes);
        final var declaredUpdate = plannedPythonUpdate(pyPluginId, "2.0.0", true, declaredZip, declaredZipBytes);
        assertEquals(
                RuntimePluginAutoUpdater.JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        declaredUpdate, declaredZip, Optional.of("5.2.03"), home));

        // 3. Declared sidecar with empty activeCubism -> CUBISM_SIDECAR_INCOMPATIBLE
        assertEquals(
                RuntimePluginAutoUpdater.JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE,
                RuntimePluginAutoUpdater.inspectDownloadedZip(declaredUpdate, declaredZip, Optional.empty(), home));

        // 4. Declared sidecar containing active Cubism version -> VALID
        assertEquals(
                RuntimePluginAutoUpdater.JarCheckResult.VALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(
                        declaredUpdate, declaredZip, Optional.of("5.3.05"), home));

        // 5. Absent sidecar with active Cubism version -> VALID (backward compatible)
        final byte[] absentZipBytes = pythonPluginZipWithCubismSidecar(pyPluginId, "2.0.0", true, null);
        final Path absentZip = Files.write(home.resolve("py-absent.zip"), absentZipBytes);
        final var absentUpdate = plannedPythonUpdate(pyPluginId, "2.0.0", true, absentZip, absentZipBytes);
        assertEquals(
                RuntimePluginAutoUpdater.JarCheckResult.VALID,
                RuntimePluginAutoUpdater.inspectDownloadedZip(absentUpdate, absentZip, Optional.of("5.2.03"), home));
    }

    private PluginAutoUpdatePlanner.PlannedUpdate plannedPythonUpdate(
            final String pluginId,
            final String version,
            final boolean requiresCubism,
            final Path zipFile,
            final byte[] zipBytes)
            throws Exception {
        final var inspected = PythonPluginZipInstaller.inspectZip(zipFile);
        assertTrue(inspected.valid(), inspected.code() + ": " + inspected.message());
        final var validated = inspected.value();
        final String url = "https://github.com/turboism/pysidecar/releases/download/v" + version + "/pysidecar.zip";
        final KeyPair kp = generateEd25519KeyPair();
        final String catalogJson = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 2,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "%s",
                      "slug": "pysidecar",
                      "name": "Py Sidecar",
                      "summary": "Official python plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pysidecar",
                      "support": "https://github.com/turboism/pysidecar/issues",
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
                          "requiresCubism": %s,
                          "cubismVersions": ["5.2.03", "5.3.05"],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "releaseUrl": "https://github.com/turboism/pysidecar/releases/tag/v%s",
                          "artifact": {
                            "mediaType": "application/zip",
                            "fileName": "pysidecar.zip",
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
                        pluginId,
                        version,
                        requiresCubism,
                        version,
                        url,
                        validated.zipSha256(),
                        validated.descriptorSha256(),
                        zipBytes.length);
        final byte[] catalogBytes = catalogJson.getBytes(StandardCharsets.UTF_8);
        final byte[] sigBytes = signEnvelope(catalogBytes, kp.getPrivate(), TEST_KEY_ID);
        final PluginCatalog catalog = testVerifier(kp).verify(catalogBytes, sigBytes);
        final PluginCatalog.CatalogPlugin plugin = catalog.plugins().get(0);
        return new PluginAutoUpdatePlanner.PlannedUpdate(
                plugin, plugin.releases().get(0), PluginVersion.parse("1.0.0"), PluginVersion.parse(version));
    }

    private static byte[] pythonPluginZipWithCubismSidecar(
            final String pluginId, final String version, final boolean requiresCubism, final String sidecarJson)
            throws IOException {
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Sidecar Test",
                  "version": "%s",
                  "category": "integration",
                  "tags": ["official"],
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "lifecycle": {"hotReload": true},
                  "permissions": [],
                  "environment": {"requiresCubism": %s, "ui": "none"}
                }
                """.formatted(pluginId, version, requiresCubism);
        final String mainPy = "def enable():\n    pass\n";
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(out, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new java.util.zip.ZipEntry("plugin.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new java.util.zip.ZipEntry("main.py"));
            zos.write(mainPy.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            if (sidecarJson != null) {
                zos.putNextEntry(new java.util.zip.ZipEntry("cubism-versions.json"));
                zos.write(sidecarJson.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] pythonPluginZipWithRequiresPython(
            final String pluginId, final String version, final String requiresPython, final String payload)
            throws IOException {
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Future Test",
                  "version": "%s",
                  "category": "integration",
                  "tags": ["official"],
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "lifecycle": {"hotReload": true},
                  "permissions": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "python": {"requiresPython": "%s"}
                }
                """.formatted(pluginId, version, requiresPython);
        final String mainPy = """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """;
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(out, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new java.util.zip.ZipEntry("plugin.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new java.util.zip.ZipEntry("main.py"));
            zos.write(mainPy.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new java.util.zip.ZipEntry("payload.txt"));
            zos.write(payload.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private static byte[] singlePythonCatalogJson(
            final String pyId,
            final String pyVersion,
            final String pyUrl,
            final String pySha,
            final String pyDescSha,
            final int pySize,
            final String requiresPython) {
        final String pyFileName = pyUrl.substring(pyUrl.lastIndexOf('/') + 1);
        final String requiresPythonField =
                requiresPython == null ? "" : "\n          \"requiresPython\": \"%s\",".formatted(requiresPython);
        final String json = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 2,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "%s",
                      "slug": "pyone",
                      "name": "Py One",
                      "summary": "Official python plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pyone",
                      "support": "https://github.com/turboism/pyone/issues",
                      "localizations": {},
                      "releases": [
                        {
                          "version": "%s",
                          "channel": "stable",
                          "status": "active",
                          "publishedAt": "2026-10-01T00:00:00Z",
                          "category": "integration",
                          "tags": ["official"],
                          "turboismApi": "[0.67.0,2.0.0)",%s
                          "requiresCubism": false,
                          "cubismVersions": [],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "releaseUrl": "https://github.com/turboism/pyone/releases/tag/v%s",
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
                        pyId, pyVersion, requiresPythonField, pyVersion, pyFileName, pyUrl, pySha, pyDescSha, pySize);
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] dualCatalogJson(
            final String jarId,
            final String jarVersion,
            final String jarUrl,
            final String jarSha,
            final String jarDescSha,
            final int jarSize,
            final String pyId,
            final String pyVersion,
            final String pyUrl,
            final String pySha,
            final String pyDescSha,
            final int pySize) {
        final String jarFileName = jarUrl.substring(jarUrl.lastIndexOf('/') + 1);
        final String pyFileName = pyUrl.substring(pyUrl.lastIndexOf('/') + 1);
        final String json = """
                {
                  "format": "turboism.plugin.catalog",
                  "schemaVersion": 2,
                  "catalogVersion": 2,
                  "publishedAt": "2026-10-01T00:00:00Z",
                  "plugins": [
                    {
                      "id": "%s",
                      "slug": "jarone",
                      "name": "Jar One",
                      "summary": "Official jar plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/jarone",
                      "support": "https://github.com/turboism/jarone/issues",
                      "localizations": {},
                      "releases": [
                        {
                          "version": "%s",
                          "channel": "stable",
                          "status": "active",
                          "publishedAt": "2026-10-01T00:00:00Z",
                          "category": "integration",
                          "tags": ["official"],
                          "turboismApi": "[0.67.0,1.0.0)",
                          "requiresCubism": false,
                          "cubismVersions": [],
                          "platforms": ["windows-x64"],
                          "dependencies": [],
                          "permissions": [],
                          "releaseUrl": "https://github.com/turboism/jarone/releases/tag/v%s",
                          "artifact": {
                            "mediaType": "application/java-archive",
                            "fileName": "%s",
                            "url": "%s",
                            "sha256": "%s",
                            "descriptorSha256": "%s",
                            "size": %d
                          }
                        }
                      ]
                    },
                    {
                      "id": "%s",
                      "slug": "pyone",
                      "name": "Py One",
                      "summary": "Official python plugin",
                      "trust": "official",
                      "author": "Turboism",
                      "license": "MIT",
                      "repository": "https://github.com/turboism/pyone",
                      "support": "https://github.com/turboism/pyone/issues",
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
                          "releaseUrl": "https://github.com/turboism/pyone/releases/tag/v%s",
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
                        jarId,
                        jarVersion,
                        jarVersion,
                        jarFileName,
                        jarUrl,
                        jarSha,
                        jarDescSha,
                        jarSize,
                        pyId,
                        pyVersion,
                        pyVersion,
                        pyFileName,
                        pyUrl,
                        pySha,
                        pyDescSha,
                        pySize);
        return json.getBytes(StandardCharsets.UTF_8);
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
