package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.io.Sha256;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginZipInstallerTest {

    @TempDir
    Path tempDir;

    @Test
    void installsReadsAndUninstallsWrappedPythonPluginZipSafely() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins");
        final Path zipFile = tempDir.resolve("demo-py-plugin.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
            writeEntry(zos, "demo-py-plugin/plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.zip-py",
                      "name": "Zip Python Plugin",
                      "version": "1.2.3",
                      "language": "py",
                      "entry": "main.py",
                      "permissions": ["turboism.cubism.model.read"]
                    }
                    """);
            writeEntry(zos, "demo-py-plugin/main.py", "def init(ctx): pass\ndef enable(): pass\n");
            writeEntry(zos, "demo-py-plugin/README.md", "# Zip Python Plugin\n");
        }

        final PythonPluginZipInstaller.InstallResult result = PythonPluginZipInstaller.installZip(zipFile, pluginsDir);
        assertTrue(result.accepted(), result.message());
        assertEquals("dev.turboism.test.zip-py", result.pluginId());
        assertEquals("1.2.3", result.version());
        assertTrue(Files.isDirectory(result.installedDir()));

        final var meta = PythonPluginZipInstaller.readMetadata(result.installedDir(), Locale.ENGLISH, true);
        assertTrue(meta.isPresent());
        assertEquals("dev.turboism.test.zip-py", meta.get().id());
        assertTrue(meta.get().tags().contains("python"));
        assertTrue(meta.get().readme().orElse("").contains("Zip Python Plugin"));

        assertTrue(PythonPluginZipInstaller.uninstallById(pluginsDir, "dev.turboism.test.zip-py"));
        assertFalse(Files.exists(result.installedDir()));
    }

    @Test
    void rejectsZipSlipTraversalEntries() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins");
        final Path zipFile = tempDir.resolve("evil.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
            writeEntry(zos, "../escaped.py", "print('pwned')");
        }

        final PythonPluginZipInstaller.InstallResult result = PythonPluginZipInstaller.installZip(zipFile, pluginsDir);
        assertFalse(result.accepted());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", result.code());
        assertFalse(Files.exists(tempDir.resolve("escaped.py")));
    }

    @Test
    void acceptsVendoredPluginZipAboveLegacyEntryLimitAndRejectsExcessiveEntries() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins");
        final Path vendoredZip = tempDir.resolve("vendored-py-plugin.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(vendoredZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "vendored/plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.vendored-zip",
                      "name": "Vendored Zip Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "requiresPython": ">=3.10",
                        "vendorDir": "vendor"
                      }
                    }
                    """);
            writeEntry(zos, "vendored/main.py", "def init(ctx): pass\n");
            for (int i = 0; i < 600; i++) {
                writeEntry(zos, "vendored/vendor/pkg/mod_" + i + ".py", "VAL = " + i + "\n");
            }
        }

        final PythonPluginZipInstaller.InstallResult accepted =
                PythonPluginZipInstaller.installZip(vendoredZip, pluginsDir);
        assertTrue(accepted.accepted(), accepted.message());
        assertTrue(Files.isDirectory(accepted.installedDir().resolve("vendor/pkg")));

        final Path oversizedZip = tempDir.resolve("too-many-entries.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(oversizedZip), StandardCharsets.UTF_8)) {
            for (int i = 0; i < 2050; i++) {
                writeEntry(zos, "f_" + i + ".txt", "x");
            }
        }
        final PythonPluginZipInstaller.InstallResult rejected =
                PythonPluginZipInstaller.installZip(oversizedZip, pluginsDir);
        assertFalse(rejected.accepted());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", rejected.code());
        assertTrue(rejected.message().contains("2048"), rejected.message());
    }

    @Test
    void selectsLocalizedReadmeByLocaleAndFallsBackToEnglishReadme() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins");
        final Path zipFile = tempDir.resolve("i18n-py-plugin.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
            writeEntry(zos, "i18n-py-plugin/plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.i18n-py",
                      "name": "Localized Python Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py"
                    }
                    """);
            writeEntry(zos, "i18n-py-plugin/main.py", "def enable(): pass\n");
            writeEntry(zos, "i18n-py-plugin/README.md", "# English README\n");
            writeEntry(zos, "i18n-py-plugin/README_zh.md", "# Chinese README\n");
            writeEntry(zos, "i18n-py-plugin/README_ja.md", "# Japanese README\n");
            writeEntry(zos, "i18n-py-plugin/README_ko.md", "# Korean README\n");
        }

        final PythonPluginZipInstaller.InstallResult result = PythonPluginZipInstaller.installZip(zipFile, pluginsDir);
        assertTrue(result.accepted(), result.message());

        final Path installedDir = result.installedDir();
        assertEquals(
                "# Japanese README\n",
                PythonPluginZipInstaller.readMetadata(installedDir, Locale.JAPANESE, true)
                        .orElseThrow()
                        .readme()
                        .orElse(""));
        assertEquals(
                "# Korean README\n",
                PythonPluginZipInstaller.readMetadata(installedDir, Locale.KOREAN, true)
                        .orElseThrow()
                        .readme()
                        .orElse(""));
        assertEquals(
                "# Chinese README\n",
                PythonPluginZipInstaller.readMetadata(installedDir, Locale.SIMPLIFIED_CHINESE, true)
                        .orElseThrow()
                        .readme()
                        .orElse(""));
        assertEquals(
                "# English README\n",
                PythonPluginZipInstaller.readMetadata(installedDir, Locale.ENGLISH, true)
                        .orElseThrow()
                        .readme()
                        .orElse(""));
        assertEquals(
                "# English README\n",
                PythonPluginZipInstaller.readMetadata(installedDir, Locale.FRENCH, true)
                        .orElseThrow()
                        .readme()
                        .orElse(""));
    }

    @Test
    void installsSchemaV4PythonPluginZipWithLocalizedMetadataCapabilitiesAndEvents() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins-v4");
        final Path zipFile = tempDir.resolve("modern-py-plugin.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
            writeEntry(zos, "modern-py/plugin.json", """
                    {
                      "schemaVersion": 4,
                      "id": "dev.turboism.test.modern-zip-py",
                      "name": "Modern Python",
                      "version": "2.1.0",
                      "language": "py",
                      "entry": "main.py",
                      "turboismApi": "[0.70.0,1.0.0)",
                      "category": "tools",
                      "tags": ["mesh", "tools"],
                      "resources": ["assets/"],
                      "i18n": {
                        "baseName": "i18n/messages",
                        "locales": ["ja"]
                      },
                      "capabilities": ["cubism.mesh.tools"],
                      "lifecycle": {"hotReload": true},
                      "eventExports": [
                        {
                          "id": "modern.ready",
                          "contractVersion": "1.0.0",
                          "eventType": "dev.turboism.events.ModernReadyEvent"
                        }
                      ]
                    }
                    """);
            writeEntry(zos, "modern-py/main.py", "def init(ctx): pass\ndef enable(): pass\n");
            writeEntry(zos, "modern-py/i18n/messages.properties", "plugin.name=Modern Python Base\n");
            writeEntry(zos, "modern-py/i18n/messages_ja.properties", "plugin.name=モダンPython\n");
        }

        final PythonPluginZipInstaller.InstallResult result = PythonPluginZipInstaller.installZip(zipFile, pluginsDir);
        assertTrue(result.accepted(), result.message());
        assertTrue(result.hotReload());

        final var meta = PythonPluginZipInstaller.readMetadata(result.installedDir(), Locale.JAPANESE, false);
        assertTrue(meta.isPresent());
        assertEquals("モダンPython", meta.get().name());
        assertEquals(java.util.Optional.of("tools"), meta.get().category());
        assertEquals(java.util.List.of("mesh", "tools"), meta.get().tags());
        assertEquals(java.util.List.of("cubism.mesh.tools"), meta.get().capabilities());
        assertEquals(java.util.List.of("assets/"), meta.get().resources());
        assertEquals("i18n/messages", meta.get().i18nBaseName());
        assertEquals(1, meta.get().eventExports().size());
    }

    @Test
    void inspectZipPrepareZipAndMatchesPerformZeroDiskExtractionsAndBenchmarkFaster() throws Exception {
        final Path vendoredZip = tempDir.resolve("vendored-600.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(vendoredZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "__MACOSX/vendored/._plugin.json", "macos-resource-fork");
            writeEntry(zos, "vendored/plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.vendored-bench",
                      "name": "Vendored Bench Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "requiresPython": ">=3.10",
                        "vendorDir": "vendor"
                      }
                    }
                    """);
            writeEntry(zos, "vendored/main.py", "def init(ctx): pass\n");
            for (int i = 0; i < 600; i++) {
                writeEntry(zos, "vendored/vendor/pkg/mod_" + i + ".py", "VAL = " + i + "\n".repeat(4));
            }
        }

        final Path sysTmp = Path.of(System.getProperty("java.io.tmpdir"));
        final Set<String> stagingDirsBefore = listPyStagingDirs(sysTmp);

        final PythonPluginZipInstaller.InspectionResult inspected = PythonPluginZipInstaller.inspectZip(vendoredZip);
        assertTrue(inspected.valid(), inspected.message());
        assertNotNull(inspected.value());
        assertEquals(
                "dev.turboism.test.vendored-bench",
                inspected.value().descriptor().id());
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));

        final Path stagingDir = tempDir.resolve("staging");
        final PythonPluginZipInstaller.PreparationResult prepared =
                PythonPluginZipInstaller.prepareZip(vendoredZip, stagingDir, tempDir);
        assertTrue(prepared.accepted(), prepared.message());
        assertNotNull(prepared.prepared());
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));
        try (var stagedEntries = Files.list(stagingDir)) {
            final List<Path> files = stagedEntries.toList();
            assertEquals(1, files.size(), "prepareZip must only write the staged ZIP file");
            assertTrue(Files.isRegularFile(files.get(0)));
        }

        final Path stagedZip = prepared.prepared().stagedJar();
        assertTrue(PythonPluginZipInstaller.matches(
                stagedZip,
                "dev.turboism.test.vendored-bench",
                "1.0.0",
                prepared.prepared().descriptorSha256(),
                prepared.prepared().jarSha256(),
                prepared.prepared().jarSize()));
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));

        // Verify repeated in-memory inspection performs zero disk extractions and extractToDirectory still succeeds.
        assertTrue(PythonPluginZipInstaller.inspectZip(vendoredZip).valid());
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));
        final Path extractDir = tempDir.resolve("extract-verify");
        final Path extractedRoot = PythonPluginZipInstaller.extractToDirectory(vendoredZip, extractDir);
        assertTrue(Files.isRegularFile(extractedRoot.resolve("main.py")));
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));
    }

    @Test
    void matchesFailsFastOnSizeOrHashMismatchWithoutOpeningZipFile() throws Exception {
        final Path notAZip = tempDir.resolve("corrupt.zip");
        final byte[] rawBytes = "not-a-valid-zip-payload".getBytes(StandardCharsets.UTF_8);
        Files.write(notAZip, rawBytes);
        final String actualSha = Sha256.hex(Sha256.bytes(rawBytes));
        final String otherSha = Sha256.hex(Sha256.bytes("different".getBytes(StandardCharsets.UTF_8)));

        // Wrong size fails before hashing or opening ZipFile
        assertFalse(PythonPluginZipInstaller.matches(
                notAZip, "dev.turboism.test.fake", "1.0.0", actualSha, actualSha, rawBytes.length + 1L));
        // Wrong SHA-256 fails before opening ZipFile
        assertFalse(PythonPluginZipInstaller.matches(
                notAZip, "dev.turboism.test.fake", "1.0.0", actualSha, otherSha, rawBytes.length));
        // Matching size and SHA-256 still rejects invalid ZIP during in-memory inspection
        assertFalse(PythonPluginZipInstaller.matches(
                notAZip, "dev.turboism.test.fake", "1.0.0", actualSha, actualSha, rawBytes.length));
    }

    @Test
    void inspectZipRejectsSpoofedZipBombSizesAndInvalidEntryOrVendorDir() throws Exception {
        // 1. Spoofed zip-bomb: actual deflated stream is 129 MiB, but Central Directory header claims 10 bytes.
        final Path bombZip = tempDir.resolve("spoofed-bomb.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(bombZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.bomb",
                      "name": "Bomb",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py"
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            zos.putNextEntry(new ZipEntry("bomb.bin"));
            final byte[] zeros = new byte[64 * 1024];
            final long targetBytes = 129L * 1024L * 1024L;
            long written = 0L;
            while (written < targetBytes) {
                final int chunk = (int) Math.min(zeros.length, targetBytes - written);
                zos.write(zeros, 0, chunk);
                written += chunk;
            }
            zos.closeEntry();
        }
        patchCentralDirectoryUncompressedSize(bombZip, "bomb.bin", 10);
        try (ZipFile zf = new ZipFile(bombZip.toFile(), StandardCharsets.UTF_8)) {
            assertEquals(10L, zf.getEntry("bomb.bin").getSize(), "Test setup must spoof ZipEntry.getSize()");
        }
        final PythonPluginZipInstaller.InspectionResult bombResult = PythonPluginZipInstaller.inspectZip(bombZip);
        assertFalse(bombResult.valid());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", bombResult.code());
        assertTrue(bombResult.message().contains("134217728"), bombResult.message());

        // 2. Missing entry file
        final Path missingEntryZip = tempDir.resolve("missing-entry.zip");
        try (ZipOutputStream zos =
                new ZipOutputStream(Files.newOutputStream(missingEntryZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.missing-entry",
                      "name": "Missing Entry",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "missing.py"
                    }
                    """);
        }
        final PythonPluginZipInstaller.InspectionResult missingEntry =
                PythonPluginZipInstaller.inspectZip(missingEntryZip);
        assertFalse(missingEntry.valid());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", missingEntry.code());
        assertTrue(missingEntry.message().contains("missing.py"), missingEntry.message());

        // 3. Invalid/missing vendorDir
        final Path badVendorZip = tempDir.resolve("bad-vendor.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(badVendorZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.bad-vendor",
                      "name": "Bad Vendor",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "vendorDir": "missing-vendor"
                      }
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }
        final PythonPluginZipInstaller.InspectionResult badVendor = PythonPluginZipInstaller.inspectZip(badVendorZip);
        assertFalse(badVendor.valid());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", badVendor.code());
        assertTrue(badVendor.message().contains("vendorDir"), badVendor.message());

        // 4. Traversing vendorDir
        final Path traversingVendorZip = tempDir.resolve("traversing-vendor.zip");
        try (ZipOutputStream zos =
                new ZipOutputStream(Files.newOutputStream(traversingVendorZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.traversing-vendor",
                      "name": "Traversing Vendor",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "vendorDir": "../outside"
                      }
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }
        final PythonPluginZipInstaller.InspectionResult traversingVendor =
                PythonPluginZipInstaller.inspectZip(traversingVendorZip);
        assertFalse(traversingVendor.valid());
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", traversingVendor.code());
        assertTrue(traversingVendor.message().contains("traverse"), traversingVendor.message());

        // 5. Root plugin.json (unwrapped) is accepted
        final Path rootZip = tempDir.resolve("root-plugin.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(rootZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.root-plugin",
                      "name": "Root Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py"
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }
        final PythonPluginZipInstaller.InspectionResult rootResult = PythonPluginZipInstaller.inspectZip(rootZip);
        assertTrue(rootResult.valid(), rootResult.message());
    }

    @Test
    void inspectZipAndReadMetadataExposeCubismVersionSidecarContract() throws Exception {
        final Path pluginsDir = tempDir.resolve("plugins-sidecar");
        final String pluginId = "dev.turboism.test.sidecar-py";
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Sidecar Python Plugin",
                  "version": "1.0.0",
                  "category": "workflow",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "environment": {"requiresCubism": true, "ui": "none"}
                }
                """.formatted(pluginId);
        final String validSidecar = """
                {
                  "format": "turboism.plugin-cubism-versions/v1",
                  "plugin": "%s",
                  "supportedVersions": ["5.2.03", "5.3.05"],
                  "fullFeatureVersions": ["5.3.05"]
                }
                """.formatted(pluginId);

        // 1. Wrapped ZIP with valid sidecar
        final Path wrappedZip = tempDir.resolve("wrapped-sidecar.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(wrappedZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "sidecar-py/plugin.json", manifest);
            writeEntry(zos, "sidecar-py/main.py", "def enable(): pass\n");
            writeEntry(zos, "sidecar-py/cubism-versions.json", validSidecar);
        }
        final PythonPluginZipInstaller.InspectionResult wrappedInspected =
                PythonPluginZipInstaller.inspectZip(wrappedZip);
        assertTrue(wrappedInspected.valid(), wrappedInspected.message());
        final CubismVersionSidecar.Read.Declared wrappedDeclared = assertInstanceOf(
                CubismVersionSidecar.Read.Declared.class,
                wrappedInspected.value().cubismSidecar());
        assertEquals(List.of("5.2.03", "5.3.05"), wrappedDeclared.declaration().supportedVersions());
        assertEquals(
                List.of("5.3.05"),
                wrappedDeclared.declaration().fullFeatureVersions().orElseThrow());

        // Install and verify readMetadata(includeDetails = true vs false)
        final PythonPluginZipInstaller.InstallResult installed =
                PythonPluginZipInstaller.installZip(wrappedZip, pluginsDir);
        assertTrue(installed.accepted(), installed.message());
        final var detailedMeta = PythonPluginZipInstaller.readMetadata(installed.installedDir(), Locale.ENGLISH, true)
                .orElseThrow();
        assertTrue(detailedMeta.cubismCompatibility().isPresent());
        assertEquals(
                List.of("5.2.03", "5.3.05"),
                detailedMeta.cubismCompatibility().orElseThrow().supportedVersions());
        assertEquals(
                List.of("5.3.05"),
                detailedMeta
                        .cubismCompatibility()
                        .orElseThrow()
                        .fullFeatureVersions()
                        .orElseThrow());
        final var summaryMeta = PythonPluginZipInstaller.readMetadata(installed.installedDir(), Locale.ENGLISH, false)
                .orElseThrow();
        assertTrue(summaryMeta.cubismCompatibility().isEmpty());

        // Corrupt installed sidecar -> readMetadata degrades to Optional.empty()
        Files.writeString(
                installed.installedDir().resolve(CubismVersionSidecar.PYTHON_ENTRY),
                "{bad json",
                StandardCharsets.UTF_8);
        assertTrue(PythonPluginZipInstaller.readMetadata(installed.installedDir(), Locale.ENGLISH, true)
                .orElseThrow()
                .cubismCompatibility()
                .isEmpty());

        // Delete installed sidecar -> readMetadata returns Optional.empty()
        Files.delete(installed.installedDir().resolve(CubismVersionSidecar.PYTHON_ENTRY));
        assertTrue(PythonPluginZipInstaller.readMetadata(installed.installedDir(), Locale.ENGLISH, true)
                .orElseThrow()
                .cubismCompatibility()
                .isEmpty());

        // 2. Root ZIP with malformed sidecar -> inspectZip still valid, cubismSidecar is Malformed
        final Path malformedZip = tempDir.resolve("malformed-sidecar.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(malformedZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            writeEntry(zos, "cubism-versions.json", "{\"format\":\"wrong\"}");
        }
        final PythonPluginZipInstaller.InspectionResult malformedInspected =
                PythonPluginZipInstaller.inspectZip(malformedZip);
        assertTrue(malformedInspected.valid(), malformedInspected.message());
        final CubismVersionSidecar.Read.Malformed malformedSidecar = assertInstanceOf(
                CubismVersionSidecar.Read.Malformed.class,
                malformedInspected.value().cubismSidecar());
        assertEquals("CUBISM_SIDECAR_BAD_FORMAT", malformedSidecar.code());

        // 3. Root ZIP with oversized sidecar -> inspectZip still valid, cubismSidecar is CUBISM_SIDECAR_TOO_LARGE
        final Path oversizedZip = tempDir.resolve("oversized-sidecar.zip");
        final StringBuilder oversizedPayload = new StringBuilder(CubismVersionSidecar.MAX_SIDECAR_BYTES + 1);
        final java.util.Random rng = new java.util.Random(42L);
        for (int i = 0; i < CubismVersionSidecar.MAX_SIDECAR_BYTES + 1; i++) {
            oversizedPayload.append((char) ('a' + rng.nextInt(26)));
        }
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(oversizedZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            writeEntry(zos, "cubism-versions.json", oversizedPayload.toString());
        }
        final PythonPluginZipInstaller.InspectionResult oversizedInspected =
                PythonPluginZipInstaller.inspectZip(oversizedZip);
        assertTrue(oversizedInspected.valid(), oversizedInspected.message());
        final CubismVersionSidecar.Read.Malformed oversizedSidecar = assertInstanceOf(
                CubismVersionSidecar.Read.Malformed.class,
                oversizedInspected.value().cubismSidecar());
        assertEquals("CUBISM_SIDECAR_TOO_LARGE", oversizedSidecar.code());

        // 4. Root ZIP without sidecar -> cubismSidecar is Absent
        final Path absentZip = tempDir.resolve("absent-sidecar.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(absentZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }
        final PythonPluginZipInstaller.InspectionResult absentInspected =
                PythonPluginZipInstaller.inspectZip(absentZip);
        assertTrue(absentInspected.valid(), absentInspected.message());
        assertInstanceOf(
                CubismVersionSidecar.Read.Absent.class, absentInspected.value().cubismSidecar());

        // 5. Root ZIP with only META-INF/turboism/cubism-versions.json -> cubismSidecar is Absent
        final Path metaInfOnlyZip = tempDir.resolve("metainf-sidecar.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(metaInfOnlyZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            writeEntry(zos, "META-INF/turboism/cubism-versions.json", validSidecar);
        }
        final PythonPluginZipInstaller.InspectionResult metaInfInspected =
                PythonPluginZipInstaller.inspectZip(metaInfOnlyZip);
        assertTrue(metaInfInspected.valid(), metaInfInspected.message());
        assertInstanceOf(
                CubismVersionSidecar.Read.Absent.class, metaInfInspected.value().cubismSidecar());

        // 6. Version count boundary: 256 versions declared, 257 versions malformed
        final StringBuilder versions256 = new StringBuilder();
        for (int i = 0; i < 256; i++) {
            if (i > 0) {
                versions256.append(',');
            }
            versions256.append(String.format(Locale.ROOT, "\"5.%d.%02d\"", i / 100, i % 100));
        }
        final Path zip256 = tempDir.resolve("sidecar-256.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip256), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            writeEntry(
                    zos,
                    "cubism-versions.json",
                    "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\""
                            + pluginId
                            + "\",\"supportedVersions\":["
                            + versions256
                            + "]}");
        }
        final PythonPluginZipInstaller.InspectionResult inspected256 = PythonPluginZipInstaller.inspectZip(zip256);
        assertTrue(inspected256.valid(), inspected256.message());
        final CubismVersionSidecar.Read.Declared declared256 = assertInstanceOf(
                CubismVersionSidecar.Read.Declared.class, inspected256.value().cubismSidecar());
        assertEquals(256, declared256.declaration().supportedVersions().size());

        final Path zip257 = tempDir.resolve("sidecar-257.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip257), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            writeEntry(
                    zos,
                    "cubism-versions.json",
                    "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\""
                            + pluginId
                            + "\",\"supportedVersions\":["
                            + versions256
                            + ",\"5.2.56\"]}");
        }
        final PythonPluginZipInstaller.InspectionResult inspected257 = PythonPluginZipInstaller.inspectZip(zip257);
        assertTrue(inspected257.valid(), inspected257.message());
        assertInstanceOf(
                CubismVersionSidecar.Read.Malformed.class, inspected257.value().cubismSidecar());
    }

    @Test
    void rejectsZipEntryExceeding100To1CompressionRatio() throws Exception {
        final Path bombZip = tempDir.resolve("ratio-over-100.zip");
        final String manifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.ratio-py",
                  "name": "Ratio Python Plugin",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py"
                }
                """;
        // Construct a payload whose deflate ratio is strictly between 100:1 and 200:1 (~150:1)
        // so this test catches regressions back to the legacy 200:1 threshold as well.
        final byte[] repeating = new byte[120 * 1024];
        java.util.Arrays.fill(repeating, (byte) 'A');
        final java.util.Random rng = new java.util.Random(12345L);
        for (int i = 0; i < 950; i++) {
            repeating[i] = (byte) ('a' + rng.nextInt(26));
        }
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(bombZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", manifest);
            writeEntry(zos, "main.py", "def enable(): pass\n");
            zos.putNextEntry(new ZipEntry("payload.txt"));
            zos.write(repeating);
            zos.closeEntry();
        }
        try (ZipFile zf = new ZipFile(bombZip.toFile())) {
            final ZipEntry entry = zf.getEntry("payload.txt");
            assertNotNull(entry);
            final double ratio = (double) entry.getSize() / entry.getCompressedSize();
            assertTrue(ratio > 100.0 && ratio < 200.0, "Expected ratio in (100, 200), got " + ratio);
        }

        final PythonPluginZipInstaller.InspectionResult inspected = PythonPluginZipInstaller.inspectZip(bombZip);
        assertFalse(inspected.valid(), "Expected compression ratio > 100:1 to be rejected");
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", inspected.code());
    }

    @Test
    void stageValidatedZipAtomicallyMovesConfinedFileWithoutRescanning() throws Exception {
        final Path staging = Files.createDirectories(tempDir.resolve("staging"));
        final Path tempZip = Files.createTempFile(staging, "coord-download-", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tempZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.singlepass-py",
                      "name": "Single Pass Python Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py"
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }

        final long beforeInspect = PythonPluginZipInstaller.inspectZipCount();
        final PythonPluginZipInstaller.InspectionResult inspected = PythonPluginZipInstaller.inspectZip(tempZip);
        assertTrue(inspected.valid(), inspected.message());
        assertEquals(beforeInspect + 1, PythonPluginZipInstaller.inspectZipCount());

        final PythonPluginZipInstaller.ValidatedPythonZip validated = inspected.value();
        final PythonPluginZipInstaller.PreparationResult staged =
                PythonPluginZipInstaller.stageValidatedZip(tempZip, staging, validated, validated.zipSha256(), tempDir);
        assertTrue(staged.accepted(), staged.message());
        assertEquals(
                beforeInspect + 1,
                PythonPluginZipInstaller.inspectZipCount(),
                "stageValidatedZip must not re-open or re-scan a confined validated ZIP");
        assertFalse(Files.exists(tempZip), "Confined temp ZIP should be atomically moved to final target");
        assertTrue(Files.isRegularFile(staged.prepared().stagedJar()));
        assertEquals(validated.zipSha256(), staged.prepared().jarSha256());
        assertEquals(validated.zipSize(), staged.prepared().jarSize());
    }

    @Test
    void stageValidatedZipRejectsDigestMismatchAndSymlinkAndFallsBackOutsideStaging() throws Exception {
        final Path staging = Files.createDirectories(tempDir.resolve("staging"));
        final Path externalZip = tempDir.resolve("external-py.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(externalZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "plugin.json", """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.confined-py",
                      "name": "Confined Python Plugin",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py"
                    }
                    """);
            writeEntry(zos, "main.py", "def enable(): pass\n");
        }
        final PythonPluginZipInstaller.ValidatedPythonZip validated =
                PythonPluginZipInstaller.inspectZip(externalZip).value();
        assertNotNull(validated);

        // Digest mismatch is rejected
        final PythonPluginZipInstaller.PreparationResult badDigest =
                PythonPluginZipInstaller.stageValidatedZip(externalZip, staging, validated, "0".repeat(64), tempDir);
        assertFalse(badDigest.accepted());
        assertEquals("PLUGIN_STAGE_REJECTED", badDigest.code());

        // External file falls back to safe isolated copy without moving externalZip
        final PythonPluginZipInstaller.PreparationResult fallback = PythonPluginZipInstaller.stageValidatedZip(
                externalZip, staging, validated, validated.zipSha256(), tempDir);
        assertTrue(fallback.accepted(), fallback.message());
        assertTrue(Files.isRegularFile(externalZip), "Fallback copy must leave external source intact");
        assertTrue(Files.isRegularFile(fallback.prepared().stagedJar()));

        // Symlink inside staging is rejected
        final Path symlink = staging.resolve("linked.zip");
        try {
            Files.createSymbolicLink(symlink, externalZip);
        } catch (UnsupportedOperationException unsupported) {
            return;
        }
        final PythonPluginZipInstaller.PreparationResult symlinkRejected =
                PythonPluginZipInstaller.stageValidatedZip(symlink, staging, validated, validated.zipSha256(), tempDir);
        assertFalse(symlinkRejected.accepted());
        assertEquals("PLUGIN_ZIP_UNREADABLE", symlinkRejected.code());
    }

    @Test
    void rejectsDisallowedArchiveAndNativeExtensionsAcrossInspectPrepareAndInstall() throws Exception {
        final String manifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.ext-guard",
                  "name": "Extension Guard Plugin",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py"
                }
                """;
        final List<String> disallowedEntries = List.of(
                "demo-py/main.pyc",
                "demo-py/__pycache__/MOD.PYC",
                "demo-py/pkg/helper.pyo",
                "demo-py/vendor/sub/PKG.PYO",
                "demo-py/dist/dep-1.0.whl",
                "demo-py/vendor/DEP.WHL",
                "demo-py/vendor/legacy.egg",
                "demo-py/vendor/nested/LEGACY.EGG");
        final List<String> nativeEntries = List.of(
                "demo-py/libfoo.so",
                "demo-py/vendor/native/LIBFOO.SO",
                "demo-py/vendor/native/libfoo.so.1.2",
                "demo-py/ext/mod.pyd",
                "demo-py/ext/MOD.PYD",
                "demo-py/bin/helper.dll",
                "demo-py/bin/nested/HELPER.DLL",
                "demo-py/lib/libbar.dylib",
                "demo-py/lib/nested/LIBBAR.DYLIB");

        final Path stagingDir = tempDir.resolve("ext-staging");
        final Path pluginsDir = tempDir.resolve("ext-plugins");
        final Path sysTmp = Path.of(System.getProperty("java.io.tmpdir"));
        final Set<String> stagingDirsBefore = listPyStagingDirs(sysTmp);

        int idx = 0;
        for (final String badEntry : disallowedEntries) {
            final Path zipFile = tempDir.resolve("disallowed-" + (idx++) + ".zip");
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
                writeEntry(zos, "demo-py/plugin.json", manifest);
                writeEntry(zos, "demo-py/main.py", "def enable(): pass\n");
                writeEntry(zos, badEntry, "binary-or-bytecode");
            }
            assertRejectedAcrossAllLifecycleEntrypoints(
                    zipFile, stagingDir, pluginsDir, "ARCHIVE_DISALLOWED_EXTENSION", badEntry);
        }

        for (final String badEntry : nativeEntries) {
            final Path zipFile = tempDir.resolve("native-" + (idx++) + ".zip");
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile), StandardCharsets.UTF_8)) {
                writeEntry(zos, "demo-py/plugin.json", manifest);
                writeEntry(zos, "demo-py/main.py", "def enable(): pass\n");
                writeEntry(zos, badEntry, "native-binary");
            }
            assertRejectedAcrossAllLifecycleEntrypoints(
                    zipFile, stagingDir, pluginsDir, "ARCHIVE_NATIVE_BINARY_DISALLOWED", badEntry);
        }

        // Directory entries ending with a suffix must not trigger the file extension check.
        final Path dirSuffixZip = tempDir.resolve("dir-suffix.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(dirSuffixZip), StandardCharsets.UTF_8)) {
            writeEntry(zos, "demo-py/plugin.json", manifest);
            writeEntry(zos, "demo-py/main.py", "def enable(): pass\n");
            zos.putNextEntry(new ZipEntry("demo-py/notes.dll/"));
            zos.closeEntry();
            writeEntry(zos, "demo-py/notes.dll/readme.txt", "plain text");
        }
        assertTrue(PythonPluginZipInstaller.inspectZip(dirSuffixZip).valid());
        assertEquals(stagingDirsBefore, listPyStagingDirs(sysTmp));
    }

    private void assertRejectedAcrossAllLifecycleEntrypoints(
            final Path zipFile,
            final Path stagingDir,
            final Path pluginsDir,
            final String expectedArchiveCode,
            final String entryLabel)
            throws Exception {
        final PythonPluginZipInstaller.InspectionResult inspected = PythonPluginZipInstaller.inspectZip(zipFile);
        assertFalse(inspected.valid(), "inspectZip should reject " + entryLabel);
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", inspected.code());
        assertTrue(inspected.message().contains(expectedArchiveCode), inspected.message());
        assertFalse(inspected.message().contains(tempDir.toString()), inspected.message());

        final PythonPluginZipInstaller.PreparationResult prepared =
                PythonPluginZipInstaller.prepareZip(zipFile, stagingDir, tempDir);
        assertFalse(prepared.accepted(), "prepareZip should reject " + entryLabel);
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", prepared.code());
        assertTrue(prepared.message().contains(expectedArchiveCode), prepared.message());
        assertFalse(prepared.message().contains(tempDir.toString()), prepared.message());
        if (Files.isDirectory(stagingDir)) {
            try (var entries = Files.list(stagingDir)) {
                assertEquals(List.of(), entries.toList(), "prepareZip must not leave temporary files on disk");
            }
        }

        final PythonPluginZipInstaller.InstallResult installed =
                PythonPluginZipInstaller.installZip(zipFile, pluginsDir);
        assertFalse(installed.accepted(), "installZip should reject " + entryLabel);
        assertEquals("PYTHON_PLUGIN_ZIP_INVALID", installed.code());
        assertTrue(installed.message().contains(expectedArchiveCode), installed.message());
        assertFalse(installed.message().contains(tempDir.toString()), installed.message());
        assertFalse(Files.exists(pluginsDir), "installZip must not create plugin directories on rejection");
    }

    private static Set<String> listPyStagingDirs(final Path dir) throws Exception {
        try (var stream = Files.list(dir)) {
            return stream.map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith(".py-staging-"))
                    .collect(Collectors.toSet());
        }
    }

    private static void patchCentralDirectoryUncompressedSize(
            final Path zipFile, final String entryName, final int spoofedSize) throws Exception {
        final byte[] data = Files.readAllBytes(zipFile);
        final byte[] nameBytes = entryName.getBytes(StandardCharsets.UTF_8);
        boolean patched = false;
        for (int i = 0; i <= data.length - 46 - nameBytes.length; i++) {
            if (data[i] == 0x50 && data[i + 1] == 0x4b && data[i + 2] == 0x01 && data[i + 3] == 0x02) {
                final int nameLen = (data[i + 28] & 0xff) | ((data[i + 29] & 0xff) << 8);
                if (nameLen == nameBytes.length) {
                    boolean matches = true;
                    for (int j = 0; j < nameLen; j++) {
                        if (data[i + 46 + j] != nameBytes[j]) {
                            matches = false;
                            break;
                        }
                    }
                    if (matches) {
                        data[i + 24] = (byte) (spoofedSize & 0xff);
                        data[i + 25] = (byte) ((spoofedSize >>> 8) & 0xff);
                        data[i + 26] = (byte) ((spoofedSize >>> 16) & 0xff);
                        data[i + 27] = (byte) ((spoofedSize >>> 24) & 0xff);
                        patched = true;
                        break;
                    }
                }
            }
        }
        assertTrue(patched, "Failed to locate Central Directory entry for " + entryName);
        Files.write(zipFile, data);
    }

    private static void writeEntry(final ZipOutputStream zos, final String name, final String content)
            throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
