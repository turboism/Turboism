package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.host.PythonHostConfiguration;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end smoke test for {@code templates/python-plugin-template}: builds the starter ZIP via
 * {@code scripts/build.py}, validates it through {@link PythonPluginZipInstaller#inspectZip}, and
 * imports {@code main.py} against the generated Python SDK.
 */
final class PythonPluginTemplateSmokeTest {

    private static final String BUNDLED_SDK_INDEX = "/META-INF/turboism/python/sdk-files.txt";
    private static final String BUNDLED_SDK_PREFIX = "/META-INF/turboism/python/";

    @TempDir
    Path tempDir;

    @Test
    void starterTemplateBuildsValidZipAndImportsCleanlyAgainstGeneratedPythonSdk() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(tempDir.resolve("home"));
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for starter template smoke test");
        final Path pythonBin = config.pythonExecutable().orElseThrow();

        final Path repoRoot = locateRepoRoot();
        final Path templateSrc = repoRoot.resolve("templates/python-plugin-template");
        assertTrue(Files.isDirectory(templateSrc), "Starter template directory not found: " + templateSrc);

        final Path templateCopy = tempDir.resolve("python-plugin-template");
        copyDirectory(templateSrc, templateCopy);

        // 1. Run templates/python-plugin-template/scripts/build.py
        final ProcessResult buildResult = runProcess(
                templateCopy,
                List.of(
                        pythonBin.toString(),
                        templateCopy.resolve("scripts/build.py").toString()),
                null);
        assertEquals(0, buildResult.exitCode(), "build.py failed:\n" + buildResult.output());

        final Path builtZip = templateCopy.resolve("dist/com.example.my-python-plugin-0.1.0.zip");
        assertTrue(Files.isRegularFile(builtZip), "Expected built plugin ZIP at " + builtZip);

        // Verify the archive includes an explicit directory entry for empty vendor/
        try (ZipFile zip = new ZipFile(builtZip.toFile())) {
            final ZipEntry vendorEntry = zip.getEntry("vendor/");
            assertNotNull(vendorEntry, "Built starter ZIP must contain explicit 'vendor/' directory entry");
            assertTrue(vendorEntry.isDirectory(), "'vendor/' entry must be marked as a directory");
        }

        // 2. Validate generated ZIP via PythonPluginZipInstaller.inspectZip
        final PythonPluginZipInstaller.InspectionResult inspection = PythonPluginZipInstaller.inspectZip(builtZip);
        assertTrue(
                inspection.valid(),
                "Starter template ZIP failed PythonPluginZipInstaller.inspectZip: " + inspection.message());
        assertNotNull(inspection.value());
        assertNotNull(inspection.value().descriptor());
        assertEquals(
                "com.example.my-python-plugin", inspection.value().descriptor().id());
        assertEquals("0.1.0", inspection.value().descriptor().version());

        // 3. Materialize the bundled generated Python SDK and verify main.py imports cleanly
        final Path sdkDir = tempDir.resolve("generated-sdk");
        materializeBundledSdk(sdkDir);

        final String pythonPath = sdkDir.toAbsolutePath() + File.pathSeparator + templateCopy.toAbsolutePath();
        final String importCheck = String.join(
                "; ",
                "import main",
                "from turboism.action import ActionRegistry",
                "plugin = main.StarterPlugin()",
                "assert hasattr(ActionRegistry, 'Action')",
                "assert hasattr(ActionRegistry.Action, 'of')",
                "assert callable(plugin.init) and callable(plugin.enable)");
        final ProcessResult importResult =
                runProcess(templateCopy, List.of(pythonBin.toString(), "-c", importCheck), pythonPath);
        assertEquals(
                0,
                importResult.exitCode(),
                "Importing starter main.py against generated SDK failed:\n" + importResult.output());
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("templates/python-plugin-template"))
                    && Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Could not locate Turboism repository root from " + Path.of("").toAbsolutePath());
    }

    private static void copyDirectory(final Path source, final Path target) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            final List<Path> entries = walk.toList();
            for (Path entry : entries) {
                final Path relative = source.relativize(entry);
                final String relPosix = relative.toString().replace('\\', '/');
                if (relPosix.equals("dist")
                        || relPosix.startsWith("dist/")
                        || relPosix.equals("vendor")
                        || relPosix.startsWith("vendor/")
                        || relPosix.contains("__pycache__")) {
                    continue;
                }
                final Path dest = target.resolve(relative);
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(entry, dest);
                }
            }
        }
    }

    private static void materializeBundledSdk(final Path targetRoot) throws IOException {
        Files.createDirectories(targetRoot);
        try (InputStream indexStream = PythonPluginTemplateSmokeTest.class.getResourceAsStream(BUNDLED_SDK_INDEX)) {
            assertNotNull(indexStream, "Bundled Python SDK resource index is missing: " + BUNDLED_SDK_INDEX);
            final String indexText = new String(indexStream.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : indexText.split("\n")) {
                final String rel = line.trim();
                if (rel.isEmpty() || rel.contains("..") || rel.startsWith("/")) {
                    continue;
                }
                try (InputStream res =
                        PythonPluginTemplateSmokeTest.class.getResourceAsStream(BUNDLED_SDK_PREFIX + rel)) {
                    assertNotNull(res, "Missing bundled Python SDK file: " + rel);
                    final Path dest = targetRoot.resolve(rel).normalize();
                    assertTrue(dest.startsWith(targetRoot), "Invalid bundled Python SDK path: " + rel);
                    Files.createDirectories(dest.getParent());
                    Files.write(dest, res.readAllBytes());
                }
            }
        }
    }

    private static ProcessResult runProcess(final Path workingDir, final List<String> command, final String pythonPath)
            throws Exception {
        final ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command));
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        if (pythonPath != null) {
            pb.environment().put("PYTHONPATH", pythonPath);
        }
        pb.environment().put("PYTHONDONTWRITEBYTECODE", "1");
        final Process proc = pb.start();
        final String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(proc.waitFor(30L, TimeUnit.SECONDS), "Process timed out: " + command + "\n" + output);
        return new ProcessResult(proc.exitValue(), output);
    }

    private record ProcessResult(int exitCode, String output) {}
}
