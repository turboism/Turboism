package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginZipValidationCliTest {

    @TempDir
    Path tempDir;

    @Test
    void returnsUsageErrorWhenNoArgumentsProvided() {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();

        final int code = PythonPluginZipValidationCli.run(
                new String[0],
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertEquals(2, code);
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("Usage:"));
    }

    @Test
    void acceptsValidPythonPluginZip() throws IOException {
        final Path zip = tempDir.resolve("valid-plugin.zip");
        final String manifest = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "com.example.valid-py",
                  "name": "Valid Py Plugin",
                  "version": "1.0.0",
                  "description": "Valid test plugin",
                  "language": "py",
                  "entry": "main.py:StarterPlugin",
                  "turboismApi": "[0.70.17,)",
                  "authors": [{"name": "Test Author"}],
                  "license": "MIT",
                  "category": "workflow",
                  "environment": {"requiresCubism": true, "ui": "swing"},
                  "lifecycle": {"hotReload": true},
                  "python": {"requiresPython": ">=3.10", "vendorDir": "vendor"}
                }
                """;
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("plugin.json"));
            zos.write(manifest.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("main.py"));
            zos.write("class StarterPlugin:\n    pass\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("vendor/"));
            zos.closeEntry();
        }

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int code = PythonPluginZipValidationCli.run(
                new String[] {zip.toString()},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertEquals(0, code, () -> "stderr: " + err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("PASS valid-plugin.zip (com.example.valid-py 1.0.0"));
    }

    @Test
    void rejectsPathTraversalArchiveWithStructuredCode() throws IOException {
        final Path zip = tempDir.resolve("traversal.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("../escape.py"));
            zos.write("print('nope')\n".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int code = PythonPluginZipValidationCli.run(
                new String[] {zip.toString()},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertEquals(1, code);
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("FAIL "));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("PYTHON_PLUGIN_ZIP_INVALID"));
    }
}
