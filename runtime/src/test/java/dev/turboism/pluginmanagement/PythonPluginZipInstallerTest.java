package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.ZipEntry;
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

    private static void writeEntry(final ZipOutputStream zos, final String name, final String content)
            throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
