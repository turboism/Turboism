package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginManifestReaderTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsOptionalPythonConfigWithRequiresPythonAndVendorDir() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginDir = pluginsRoot.resolve("demo");
        final Path vendorDir = pluginDir.resolve("vendor");
        Files.createDirectories(vendorDir);
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(vendorDir.resolve("helper.py"), "VERSION = '1.0.0'\n", StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.vendored",
                  "name": "Vendored Demo",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10",
                    "vendorDir": "vendor"
                  }
                }
                """, StandardCharsets.UTF_8);

        final PythonPluginManifestReader.ParsedPythonPlugin parsed =
                PythonPluginManifestReader.read(pluginsRoot, pluginDir);
        assertEquals(Optional.of(">=3.10"), parsed.spec().requiresPython());
        assertEquals(
                Optional.of(vendorDir.toAbsolutePath().normalize()),
                parsed.spec().vendorDir());
    }

    @Test
    void defaultsVendorDirToVendorWhenPresentAndLeavesEmptyWhenAbsent() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginWithVendor = pluginsRoot.resolve("with-vendor");
        final Path defaultVendor = pluginWithVendor.resolve("vendor");
        Files.createDirectories(defaultVendor);
        Files.writeString(pluginWithVendor.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(pluginWithVendor.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.default-vendor",
                  "name": "Default Vendor",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10"
                  }
                }
                """, StandardCharsets.UTF_8);

        final var parsedWithVendor = PythonPluginManifestReader.read(pluginsRoot, pluginWithVendor);
        assertEquals(
                Optional.of(defaultVendor.toAbsolutePath().normalize()),
                parsedWithVendor.spec().vendorDir());

        final Path pluginWithoutVendor = pluginsRoot.resolve("no-vendor");
        Files.createDirectories(pluginWithoutVendor);
        Files.writeString(pluginWithoutVendor.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(pluginWithoutVendor.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.no-vendor",
                  "name": "No Vendor",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10"
                  }
                }
                """, StandardCharsets.UTF_8);

        final var parsedWithoutVendor = PythonPluginManifestReader.read(pluginsRoot, pluginWithoutVendor);
        assertTrue(parsedWithoutVendor.spec().vendorDir().isEmpty());
    }

    @Test
    void rejectsUnknownFieldsInsidePythonObject() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginDir = pluginsRoot.resolve("bad-field");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.bad-field",
                  "name": "Bad Field",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10",
                    "pipPackages": ["requests"]
                  }
                }
                """, StandardCharsets.UTF_8);

        final IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, pluginDir));
        assertTrue(error.getMessage().contains("Unknown python manifest field"), error.getMessage());
    }

    @Test
    void rejectsParentTraversalAndSymlinkedVendorDirectories() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path outsideDir = tempDir.resolve("outside-vendor");
        Files.createDirectories(outsideDir);

        final Path traversalPlugin = pluginsRoot.resolve("traversal");
        Files.createDirectories(traversalPlugin);
        Files.writeString(traversalPlugin.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(traversalPlugin.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.traversal",
                  "name": "Traversal",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "vendorDir": "../outside-vendor"
                  }
                }
                """, StandardCharsets.UTF_8);

        final IllegalArgumentException traversalErr = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, traversalPlugin));
        assertTrue(traversalErr.getMessage().contains("traverse"), traversalErr.getMessage());

        final Path symlinkPlugin = pluginsRoot.resolve("symlink-vendor");
        Files.createDirectories(symlinkPlugin);
        Files.writeString(symlinkPlugin.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.createSymbolicLink(symlinkPlugin.resolve("vendor"), outsideDir);
        Files.writeString(symlinkPlugin.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.symlink",
                  "name": "Symlink",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "vendorDir": "vendor"
                  }
                }
                """, StandardCharsets.UTF_8);

        final IllegalArgumentException symlinkErr = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, symlinkPlugin));
        assertTrue(symlinkErr.getMessage().contains("symbolic link"), symlinkErr.getMessage());
    }
}
