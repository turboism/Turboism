package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginMarketAndStagingParityTest {

    @TempDir
    Path home;

    @Test
    void marketVerifiesAndStagesPythonZipThenAppliesAtomically() throws Exception {
        final String pluginId = "dev.turboism.py.demo";
        final byte[] zipV1 = pythonPluginZip(pluginId, "1.0.0", "v1-payload");
        final byte[] zipV2 = pythonPluginZip(pluginId, "2.0.0", "v2-payload");

        // Pre-install v1 into plugins/<sanitized-id>
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        final Path v1ZipFile = Files.write(home.resolve("v1.zip"), zipV1);
        PythonPluginZipInstaller.extractToDirectory(v1ZipFile, installedDir);
        assertEquals("v1-payload", Files.readString(installedDir.resolve("payload.txt")));

        final Path v2ZipFile = Files.write(home.resolve("v2.zip"), zipV2);
        final PreparedPluginJar preparedV2 = PythonPluginZipInstaller.prepareZip(v2ZipFile, home.resolve("prep"), home)
                .prepared();
        assertTrue(preparedV2.isPythonZip());

        final CatalogRelease releaseV2 = pythonRelease(
                "2.0.0",
                "https://github.com/turboism/py-demo/releases/download/v2/py-demo.zip",
                preparedV2.jarSha256(),
                preparedV2.descriptorSha256(),
                zipV2.length);
        final CatalogPlugin plugin = pythonPlugin(pluginId, List.of(releaseV2));

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        servingClient(zipV2),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            final var result = market.installOrUpdate(plugin, releaseV2)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertTrue(result.accepted(), result.toString());

            // Must be staged, NOT immediately mutating live plugins directory
            assertEquals("v1-payload", Files.readString(installedDir.resolve("payload.txt")));
            assertEquals(1, pending.operations().size());
            assertEquals(
                    PendingPluginOperations.ARTIFACT_TYPE_PYTHON_ZIP,
                    pending.operations().get(0).artifactType());
            assertTrue(pending.operations().get(0).isPythonZip());
            assertTrue(Files.exists(Path.of(pending.operations().get(0).stagedJar())));

            // Apply staged update -> replaces v1 with v2 cleanly
            final var applyResult = pending.apply();
            assertTrue(applyResult.applied(), applyResult.toString());
            assertEquals("v2-payload", Files.readString(installedDir.resolve("payload.txt")));
            assertTrue(pending.operations().isEmpty());
        }
    }

    @Test
    void marketRejectsPythonZipOnDescriptorShaPluginIdAndVersionMismatchLeavingLiveDirUntouched() throws Exception {
        final String pluginId = "dev.turboism.py.strict";
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        final Path existingZip = Files.write(home.resolve("existing.zip"), pythonPluginZip(pluginId, "1.0.0", "keep"));
        PythonPluginZipInstaller.extractToDirectory(existingZip, installedDir);

        final byte[] validZip = pythonPluginZip(pluginId, "2.0.0", "bad-candidate");
        final Path validZipFile = Files.write(home.resolve("candidate.zip"), validZip);
        final PreparedPluginJar prepared = PythonPluginZipInstaller.prepareZip(validZipFile, home.resolve("prep"), home)
                .prepared();

        // 1. descriptorSha256 mismatch
        final CatalogRelease wrongDescriptorHash = pythonRelease(
                "2.0.0",
                "https://github.com/turboism/py-strict/releases/download/v2/py.zip",
                prepared.jarSha256(),
                "0".repeat(64),
                validZip.length);
        // 2. plugin ID mismatch (ZIP has dev.turboism.py.strict, catalog claims dev.turboism.py.other)
        final CatalogRelease matchingHashes = pythonRelease(
                "2.0.0",
                "https://github.com/turboism/py-strict/releases/download/v2/py.zip",
                prepared.jarSha256(),
                prepared.descriptorSha256(),
                validZip.length);
        // 3. version mismatch (ZIP has 2.0.0, catalog claims 3.0.0)
        final CatalogRelease wrongVersion = pythonRelease(
                "3.0.0",
                "https://github.com/turboism/py-strict/releases/download/v3/py.zip",
                prepared.jarSha256(),
                prepared.descriptorSha256(),
                validZip.length);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        servingClient(validZip),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            final var r1 = market.installOrUpdate(
                            pythonPlugin(pluginId, List.of(wrongDescriptorHash)), wrongDescriptorHash)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(r1.accepted());
            assertEquals("DESCRIPTOR_SHA256_MISMATCH", r1.code());

            final var r2 = market.installOrUpdate(
                            pythonPlugin("dev.turboism.py.other", List.of(matchingHashes)), matchingHashes)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(r2.accepted());
            assertEquals("PLUGIN_ID_MISMATCH", r2.code());

            final var r3 = market.installOrUpdate(pythonPlugin(pluginId, List.of(wrongVersion)), wrongVersion)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(r3.accepted());
            assertEquals("PLUGIN_VERSION_MISMATCH", r3.code());

            assertTrue(pending.operations().isEmpty());
            assertEquals("keep", Files.readString(installedDir.resolve("payload.txt")));
        }
    }

    @Test
    void pendingOperationsRollsBackPythonPluginDirectoryOnApplyFailure() throws Exception {
        final String pluginId = "dev.turboism.py.rollback";
        final Path installedDir = home.resolve("plugins").resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
        final Path v1Zip = Files.write(home.resolve("v1.zip"), pythonPluginZip(pluginId, "1.0.0", "original-v1"));
        PythonPluginZipInstaller.extractToDirectory(v1Zip, installedDir);

        final Path v2Zip = Files.write(home.resolve("v2.zip"), pythonPluginZip(pluginId, "2.0.0", "broken-v2"));
        final Path stagingPackages = home.resolve("state/runtime/plugin-management/packages");
        final PreparedPluginJar preparedV2 = PythonPluginZipInstaller.prepareZip(v2Zip, stagingPackages, home)
                .prepared();

        final AtomicBoolean failOnApply = new AtomicBoolean(true);
        final PendingPluginOperations pending = new PendingPluginOperations(home, (src, dst, parent) -> {
            if (failOnApply.getAndSet(false)) {
                throw new IOException("simulated disk failure during staged apply");
            }
            Files.copy(src, dst);
        });

        assertTrue(pending.stage(preparedV2).accepted());
        assertEquals(1, pending.operations().size());

        final var applyResult = pending.apply();
        assertFalse(applyResult.applied());
        // Original plugin directory must remain completely intact!
        assertEquals("original-v1", Files.readString(installedDir.resolve("payload.txt")));
        assertTrue(PythonPluginZipInstaller.isPythonPluginDirectory(installedDir));
    }

    @Test
    void legacyPendingJsonWithoutArtifactTypeDefaultsToJar() throws Exception {
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.legacy.jar", "1.0.0");
        final Path stagedDir = home.resolve("state/runtime/plugin-management/packages");
        Files.createDirectories(stagedDir);
        final Path sourceJar = Files.write(home.resolve("legacy-source.jar"), jar);
        final PreparedPluginJar prepared =
                ((LocalPluginJarPreparer.Prepared) new LocalPluginJarPreparer().prepare(sourceJar, stagedDir)).value();

        // Legacy pending.json format omitting "artifactType"
        final String legacyJson = """
                {
                  "format": "turboism.plugin.pending",
                  "schemaVersion": 1,
                  "revision": 1,
                  "operations": [
                    {
                      "type": "INSTALL",
                      "pluginId": "dev.legacy.jar",
                      "stagedJar": "%s",
                      "version": "1.0.0",
                      "descriptorSha256": "%s",
                      "jarSha256": "%s",
                      "jarSize": %d
                    }
                  ]
                }
                """.formatted(
                        prepared.stagedJar().toString().replace("\\", "\\\\"),
                        prepared.descriptorSha256(),
                        prepared.jarSha256(),
                        prepared.jarSize());
        Files.writeString(home.resolve("state/runtime/plugin-management/pending.json"), legacyJson);

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        assertEquals(1, pending.operations().size());
        assertEquals(
                PendingPluginOperations.ARTIFACT_TYPE_JAR,
                pending.operations().get(0).artifactType());
        assertFalse(pending.operations().get(0).isPythonZip());
        final var apply = pending.apply();
        assertTrue(apply.applied(), apply.toString());
        assertTrue(Files.exists(home.resolve("plugins/dev.legacy.jar.jar")));
    }

    static byte[] pythonPluginZip(final String pluginId, final String version, final String payload)
            throws IOException {
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Demo",
                  "version": "%s",
                  "category": "integration",
                  "tags": ["official"],
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "permissions": []
                }
                """.formatted(pluginId, version);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("plugin.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("main.py"));
            zos.write("def init(ctx):\n    pass\ndef enable():\n    pass\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("payload.txt"));
            zos.write(payload.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private static CatalogRelease pythonRelease(
            final String version,
            final String url,
            final String zipSha256,
            final String descriptorSha256,
            final long sizeBytes) {
        final CatalogArtifact artifact =
                new CatalogArtifact("application/zip", "py-demo.zip", url, zipSha256, descriptorSha256, sizeBytes);
        return new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "macos-arm64", "linux-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/py-demo/releases/tag/v" + version,
                Optional.empty(),
                artifact,
                false);
    }

    private static CatalogPlugin pythonPlugin(final String pluginId, final List<CatalogRelease> releases) {
        return new CatalogPlugin(
                pluginId,
                "py-demo",
                "Python Demo",
                "Python plugin parity test",
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/py-demo",
                "https://github.com/turboism/py-demo/issues",
                Map.of(),
                releases);
    }

    private static PluginCatalogClient servingClient(final byte[] payload) {
        return new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                Duration.ofSeconds(5),
                uri -> new HttpURLConnection(uri.toURL()) {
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
                        return payload.length;
                    }

                    @Override
                    public InputStream getInputStream() {
                        return new ByteArrayInputStream(payload);
                    }
                });
    }

    private static PluginMetricsClient offlineMetricsClient() {
        final URI endpoint = URI.create("https://metrics.invalid/api/v2/metrics");
        return new PluginMetricsClient(endpoint, endpoint, endpoint, uri -> {
            throw new IOException("metrics offline in test");
        });
    }

    private static String sha256Hex(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
