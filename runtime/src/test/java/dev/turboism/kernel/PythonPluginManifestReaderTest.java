package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.host.PythonPluginManifestReader;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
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
        try {
            Files.createSymbolicLink(symlinkPlugin.resolve("vendor"), outsideDir);
        } catch (FileSystemException | UnsupportedOperationException unsupported) {
            Assumptions.assumeTrue(
                    false, "Filesystem does not allow creating symbolic links: " + unsupported.getMessage());
        }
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

    @Test
    void parsesLegacyV2ManifestWithShorthandPermissionsDependenciesAndTopLevelHotReload() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginDir = pluginsRoot.resolve("legacy-py");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.legacy-py",
                  "name": "Legacy Python Plugin",
                  "version": "1.2.3",
                  "language": "py",
                  "entry": "main.py:PluginEntry",
                  "authors": ["Alice", {"name": "Bob", "email": "bob@example.com"}],
                  "hotReload": true,
                  "permissions": [
                    "turboism.cubism.model.read",
                    {"id": "turboism.cubism.edit", "scope": "user"}
                  ],
                  "dependencies": [
                    {"id": "dev.turboism.dep.one", "versionRange": "[1.0.0,2.0.0)", "optional": true},
                    {"id": "dev.turboism.dep.two", "version": "[2.0.0,3.0.0)", "type": "required", "ordering": "before", "reason": "needs api"}
                  ]
                }
                """, StandardCharsets.UTF_8);

        final PythonPluginManifestReader.ParsedPythonPlugin parsed =
                PythonPluginManifestReader.read(pluginsRoot, pluginDir);
        final PluginDescriptor d = parsed.descriptor();

        assertEquals("dev.turboism.test.legacy-py", d.id());
        assertEquals("Legacy Python Plugin", d.name());
        assertEquals("1.2.3", d.version());
        assertEquals(List.of("main.py:PluginEntry"), d.entrypoints());
        assertEquals(
                pluginDir.resolve("main.py").toAbsolutePath().normalize(),
                parsed.spec().entryFile());
        assertEquals("PluginEntry", parsed.spec().entrySymbol());
        assertTrue(d.hotReload());
        assertEquals(Optional.empty(), d.website());
        assertEquals("", d.i18n().baseName());
        assertEquals(List.of(), d.i18n().locales());
        assertEquals(List.of("python"), d.tags());
        assertEquals(2, d.authors().size());
        assertEquals("Alice", d.authors().get(0).name());
        assertEquals(Optional.of("bob@example.com"), d.authors().get(1).email());

        assertEquals(2, d.permissions().size());
        assertEquals(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ, d.permissions().get(0).id());
        assertEquals("application", d.permissions().get(0).scope());
        assertEquals(PermissionIds.TURBOISM_CUBISM_EDIT, d.permissions().get(1).id());
        assertEquals("user", d.permissions().get(1).scope());

        assertEquals(2, d.dependencies().size());
        final PluginDescriptor.DependencyRef legacyDep = d.dependencies().get(0);
        assertEquals("dev.turboism.dep.one", legacyDep.id());
        assertEquals("optional", legacyDep.type());
        assertEquals("[1.0.0,2.0.0)", legacyDep.version());
        assertEquals("after", legacyDep.ordering());

        final PluginDescriptor.DependencyRef javaDep = d.dependencies().get(1);
        assertEquals("dev.turboism.dep.two", javaDep.id());
        assertEquals("required", javaDep.type());
        assertEquals("[2.0.0,3.0.0)", javaDep.version());
        assertEquals("before", javaDep.ordering());
        assertEquals(Optional.of("needs api"), javaDep.reason());
    }

    @Test
    void parsesSchemaV4ManifestWithCapabilitiesI18nResourcesCategoryTagsAndEvents() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginDir = pluginsRoot.resolve("modern-py");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 4,
                  "id": "dev.turboism.test.modern-py",
                  "name": "Modern Python Plugin",
                  "version": "2.0.0",
                  "description": "Full parity Python plugin",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "authors": [{"name": "Turboism"}],
                  "license": "MIT",
                  "website": "https://turboism.dev/plugins/modern-py",
                  "resources": ["assets/"],
                  "i18n": {
                    "baseName": "i18n/messages",
                    "locales": ["en", "ja"]
                  },
                  "capabilities": [
                    "cubism.mesh.tools",
                    "cubism.parameters.read"
                  ],
                  "lifecycle": {
                    "hotReload": true
                  },
                  "dependencies": [
                    {
                      "id": "dev.turboism.dep.provider",
                      "version": "[1.0.0,2.0.0)",
                      "type": "required",
                      "ordering": "after",
                      "reason": "consumes provider events"
                    }
                  ],
                  "permissions": [
                    {
                      "id": "turboism.cubism.edit",
                      "scope": "application",
                      "reason": "Edits mesh tools"
                    }
                  ],
                  "environment": {
                    "requiresCubism": true,
                    "ui": "swing"
                  },
                  "category": "mesh-tools",
                  "tags": ["mesh", "python-sdk"],
                  "eventExports": [
                    {
                      "id": "modern.mesh.updated",
                      "contractVersion": "1.0.0",
                      "eventType": "dev.turboism.events.MeshUpdatedEvent"
                    }
                  ],
                  "eventImports": [
                    {
                      "provider": "dev.turboism.dep.provider",
                      "eventId": "provider.ready",
                      "contractVersion": "[1.0.0,2.0.0)",
                      "eventType": "dev.turboism.events.ProviderReadyEvent",
                      "required": false
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        final PythonPluginManifestReader.ParsedPythonPlugin parsed =
                PythonPluginManifestReader.read(pluginsRoot, pluginDir);
        final PluginDescriptor d = parsed.descriptor();

        assertEquals("dev.turboism.test.modern-py", d.id());
        assertEquals(Optional.of("https://turboism.dev/plugins/modern-py"), d.website());
        assertEquals(List.of("assets/"), d.resources());
        assertEquals("i18n/messages", d.i18n().baseName());
        assertEquals(List.of("en", "ja"), d.i18n().locales());
        // Retired capability alias cubism.parameters.read canonicalizes to cubism.parameter.read
        assertEquals(List.of("cubism.mesh.tools", "cubism.parameter.read"), d.capabilities());
        assertTrue(d.hotReload());
        assertEquals(Optional.of("mesh-tools"), d.category());
        assertEquals(List.of("mesh", "python-sdk"), d.tags());
        assertEquals(1, d.eventExports().size());
        assertEquals("modern.mesh.updated", d.eventExports().get(0).id());
        assertEquals(1, d.eventImports().size());
        assertEquals("dev.turboism.dep.provider", d.eventImports().get(0).providerId());
        assertFalse(d.eventImports().get(0).required());
    }

    @Test
    void enforcesSizeCapSchemaRangeAndEntryConfinement() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path oversizedDir = pluginsRoot.resolve("oversized");
        Files.createDirectories(oversizedDir);
        Files.writeString(oversizedDir.resolve("main.py"), "pass\n", StandardCharsets.UTF_8);
        Files.writeString(oversizedDir.resolve("plugin.json"), " ".repeat(65 * 1024), StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, oversizedDir));

        final Path badVersionDir = pluginsRoot.resolve("v6");
        Files.createDirectories(badVersionDir);
        Files.writeString(badVersionDir.resolve("main.py"), "pass\n", StandardCharsets.UTF_8);
        Files.writeString(badVersionDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 6,
                  "id": "dev.turboism.test.v6",
                  "name": "V6",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "category": "tools"
                }
                """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, badVersionDir));

        final Path topLevelHotReloadV3 = pluginsRoot.resolve("v3-legacy-hotreload");
        Files.createDirectories(topLevelHotReloadV3);
        Files.writeString(topLevelHotReloadV3.resolve("main.py"), "pass\n", StandardCharsets.UTF_8);
        Files.writeString(topLevelHotReloadV3.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.turboism.test.v3-hotreload",
                  "name": "V3",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "category": "tools",
                  "hotReload": true
                }
                """, StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.read(pluginsRoot, topLevelHotReloadV3));

        final Path escapingEntry = pluginsRoot.resolve("escaping-entry");
        Files.createDirectories(escapingEntry);
        Files.writeString(pluginsRoot.resolve("outside.py"), "pass\n", StandardCharsets.UTF_8);
        Files.writeString(escapingEntry.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.escaping",
                  "name": "Escaping",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "../outside.py"
                }
                """, StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, escapingEntry));
    }

    @Test
    void validateInMemoryMatchesOnDiskValidationAndRejectsInvalidPaths() throws Exception {
        final byte[] validManifest = """
                {
                  "schemaVersion": 4,
                  "id": "dev.turboism.test.in-memory",
                  "name": "In Memory Plugin",
                  "version": "1.2.3",
                  "language": "py",
                  "entry": "pkg/main.py:PluginEntry",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "python": {
                    "requiresPython": ">=3.10",
                    "vendorDir": "libs/vendor"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        final PythonPluginManifestReader.ValidatedPythonManifest validated =
                PythonPluginManifestReader.validateInMemory(
                        validManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "pkg/main.py", "libs/vendor/dep.py"),
                        java.util.Set.of("pkg", "libs", "libs/vendor"));
        final PluginDescriptor descriptor = validated.descriptor();
        assertEquals("dev.turboism.test.in-memory", descriptor.id());
        assertEquals("1.2.3", descriptor.version());
        assertEquals(List.of("pkg/main.py:PluginEntry"), descriptor.entrypoints());
        assertEquals(Optional.of(">=3.10"), validated.requiresPython());

        // Missing entry file
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        validManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json"),
                        java.util.Set.of("pkg", "libs", "libs/vendor")));

        // Entry pointing to a directory instead of a regular file
        final byte[] dirEntryManifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.dir-entry",
                  "name": "Dir Entry",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "pkg"
                }
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        dirEntryManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json"),
                        java.util.Set.of("pkg")));

        // Escaping entry path
        final byte[] escapingEntryManifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.escape-entry",
                  "name": "Escape Entry",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "../outside.py"
                }
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        escapingEntryManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "outside.py"),
                        java.util.Set.of()));

        // Missing explicit vendorDir
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        validManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "pkg/main.py"),
                        java.util.Set.of("pkg", "libs")));

        // Default vendor path present as a file instead of a directory
        final byte[] defaultVendorManifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.default-vendor-file",
                  "name": "Default Vendor File",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        defaultVendorManifest,
                        "test.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "main.py", "vendor"),
                        java.util.Set.of()));

        // Oversized manifest bytes
        final byte[] oversized =
                " ".repeat(PythonPluginManifestReader.MAX_MANIFEST_BYTES + 1).getBytes(StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        oversized, "test.zip!/plugin.json", java.util.Set.of("plugin.json"), java.util.Set.of()));
    }

    @Test
    void acceptsEmptyExplicitVendorDirectoryInMemory() throws Exception {
        final byte[] manifest = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.empty-vendor",
                  "name": "Empty Vendor",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "python": {
                    "requiresPython": ">=3.10,<3.14",
                    "vendorDir": "vendor"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        final PythonPluginManifestReader.ValidatedPythonManifest validated =
                PythonPluginManifestReader.validateInMemory(
                        manifest,
                        "empty-vendor.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "main.py"),
                        java.util.Set.of("vendor"));
        final PluginDescriptor descriptor = validated.descriptor();
        assertEquals("dev.turboism.test.empty-vendor", descriptor.id());
        assertEquals(Optional.of(">=3.10,<3.14"), validated.requiresPython());
    }

    @Test
    void validatesRequiresPythonPep440SyntaxOnDiskAndInMemory() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path pluginDir = pluginsRoot.resolve("spec-check");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);

        for (String validSpec : List.of(">=3.10", ">=3.10,<3.14", "~=3.11", "==3.12.*", ">=3.10, !=3.11.*")) {
            final String json = """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.spec-valid",
                      "name": "Valid Spec",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "requiresPython": "%s"
                      }
                    }
                    """.formatted(validSpec);
            Files.writeString(pluginDir.resolve("plugin.json"), json, StandardCharsets.UTF_8);
            final var parsed = PythonPluginManifestReader.read(pluginsRoot, pluginDir);
            assertEquals(Optional.of(validSpec), parsed.spec().requiresPython());
            final var inMemory = PythonPluginManifestReader.validateInMemory(
                    json.getBytes(StandardCharsets.UTF_8),
                    "spec.zip!/plugin.json",
                    java.util.Set.of("plugin.json", "main.py"),
                    java.util.Set.of());
            assertEquals(Optional.of(validSpec), inMemory.requiresPython());
        }

        for (String invalidSpec : List.of("3.10", ">=3.10,", ",>=3.10", "~=3", ">=3.10.*", "invalid-spec", ">=abc")) {
            final String json = """
                    {
                      "schemaVersion": 2,
                      "id": "dev.turboism.test.spec-invalid",
                      "name": "Invalid Spec",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "python": {
                        "requiresPython": "%s"
                      }
                    }
                    """.formatted(invalidSpec);
            Files.writeString(pluginDir.resolve("plugin.json"), json, StandardCharsets.UTF_8);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PythonPluginManifestReader.read(pluginsRoot, pluginDir),
                    "Expected disk manifest read to reject malformed requiresPython: " + invalidSpec);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PythonPluginManifestReader.validateInMemory(
                            json.getBytes(StandardCharsets.UTF_8),
                            "spec.zip!/plugin.json",
                            java.util.Set.of("plugin.json", "main.py"),
                            java.util.Set.of()),
                    "Expected in-memory manifest validation to reject malformed requiresPython: " + invalidSpec);
        }
    }

    @Test
    void turboismApiRequiredForV3PlusAndLegacyV2EmitsDeprecationWarning() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins");
        final Path v2Dir = pluginsRoot.resolve("legacy-v2");
        Files.createDirectories(v2Dir);
        Files.writeString(v2Dir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        final String v2Json = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.legacy-v2",
                  "name": "Legacy V2",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py"
                }
                """;
        Files.writeString(v2Dir.resolve("plugin.json"), v2Json, StandardCharsets.UTF_8);

        final var parsedV2 = PythonPluginManifestReader.read(pluginsRoot, v2Dir);
        assertEquals("[0.70.0,1.0.0)", parsedV2.descriptor().turboismApi());
        assertEquals(1, parsedV2.warnings().size());
        assertTrue(parsedV2.warnings().get(0).contains("turboismApi"));

        final var inMemoryV2 = PythonPluginManifestReader.validateInMemory(
                v2Json.getBytes(StandardCharsets.UTF_8),
                "legacy.zip!/plugin.json",
                java.util.Set.of("plugin.json", "main.py"),
                java.util.Set.of());
        assertEquals("[0.70.0,1.0.0)", inMemoryV2.descriptor().turboismApi());
        assertEquals(1, inMemoryV2.warnings().size());

        for (int schemaVersion : List.of(3, 4)) {
            final Path dir = pluginsRoot.resolve("v" + schemaVersion + "-missing-api");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
            final String json = """
                    {
                      "schemaVersion": %d,
                      "id": "dev.turboism.test.v%d-missing-api",
                      "name": "Missing API",
                      "version": "1.0.0",
                      "language": "py",
                      "entry": "main.py",
                      "category": "tools"
                    }
                    """.formatted(schemaVersion, schemaVersion);
            Files.writeString(dir.resolve("plugin.json"), json, StandardCharsets.UTF_8);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PythonPluginManifestReader.read(pluginsRoot, dir),
                    "Expected schemaVersion " + schemaVersion + " without turboismApi to be rejected on disk");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> PythonPluginManifestReader.validateInMemory(
                            json.getBytes(StandardCharsets.UTF_8),
                            "missing.zip!/plugin.json",
                            java.util.Set.of("plugin.json", "main.py"),
                            java.util.Set.of()),
                    "Expected schemaVersion " + schemaVersion + " without turboismApi to be rejected in memory");
        }
    }

    @Test
    void turboismApiCrossVersionMatrixMatchesContractForSchemas2Through5() throws Exception {
        final Path pluginsRoot = tempDir.resolve("plugins-matrix");
        final List<String> cases = List.of("omitted", "null", "blank", "non-string", "valid");
        for (int schemaVersion : List.of(2, 3, 4, 5)) {
            for (String inputCase : cases) {
                final String caseId = "v" + schemaVersion + "-" + inputCase;
                final Path dir = pluginsRoot.resolve(caseId);
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);

                final String apiLine =
                        switch (inputCase) {
                            case "omitted" -> "";
                            case "null" -> "  \"turboismApi\": null,\n";
                            case "blank" -> "  \"turboismApi\": \"   \",\n";
                            case "non-string" -> "  \"turboismApi\": 123,\n";
                            case "valid" -> "  \"turboismApi\": \"[0.70.17,)\",\n";
                            default -> throw new AssertionError("Unexpected case: " + inputCase);
                        };
                final String categoryLine = schemaVersion >= 3 ? "  \"category\": \"workflow\",\n" : "";
                final String json = "{\n"
                        + "  \"schemaVersion\": " + schemaVersion + ",\n"
                        + "  \"id\": \"dev.turboism.test." + caseId + "\",\n"
                        + "  \"name\": \"Matrix " + caseId + "\",\n"
                        + "  \"version\": \"1.0.0\",\n"
                        + "  \"language\": \"py\",\n"
                        + "  \"entry\": \"main.py\",\n"
                        + categoryLine
                        + apiLine
                        + "  \"environment\": {\"requiresCubism\": false}\n"
                        + "}\n";
                Files.writeString(dir.resolve("plugin.json"), json, StandardCharsets.UTF_8);

                final boolean expectAccept = "valid".equals(inputCase)
                        || (schemaVersion == 2 && ("omitted".equals(inputCase) || "null".equals(inputCase)));

                if (expectAccept) {
                    final var parsedDisk = PythonPluginManifestReader.read(pluginsRoot, dir);
                    final var parsedMem = PythonPluginManifestReader.validateInMemory(
                            json.getBytes(StandardCharsets.UTF_8),
                            caseId + ".zip!/plugin.json",
                            java.util.Set.of("plugin.json", "main.py"),
                            java.util.Set.of());
                    final String expectedApi = "valid".equals(inputCase) ? "[0.70.17,)" : "[0.70.0,1.0.0)";
                    assertEquals(expectedApi, parsedDisk.descriptor().turboismApi(), caseId);
                    assertEquals(expectedApi, parsedMem.descriptor().turboismApi(), caseId);
                    if ("valid".equals(inputCase)) {
                        assertTrue(parsedDisk.warnings().isEmpty(), caseId);
                        assertTrue(parsedMem.warnings().isEmpty(), caseId);
                    } else {
                        assertEquals(1, parsedDisk.warnings().size(), caseId);
                        assertTrue(parsedDisk.warnings().get(0).contains("turboismApi"), caseId);
                        assertEquals(1, parsedMem.warnings().size(), caseId);
                        assertTrue(parsedMem.warnings().get(0).contains("turboismApi"), caseId);
                    }
                } else {
                    final IllegalArgumentException diskErr = assertThrows(
                            IllegalArgumentException.class,
                            () -> PythonPluginManifestReader.read(pluginsRoot, dir),
                            "Expected disk read to reject " + caseId);
                    assertTrue(diskErr.getMessage().contains("turboismApi"), caseId + ": " + diskErr.getMessage());
                    final IllegalArgumentException memErr = assertThrows(
                            IllegalArgumentException.class,
                            () -> PythonPluginManifestReader.validateInMemory(
                                    json.getBytes(StandardCharsets.UTF_8),
                                    caseId + ".zip!/plugin.json",
                                    java.util.Set.of("plugin.json", "main.py"),
                                    java.util.Set.of()),
                            "Expected in-memory validation to reject " + caseId);
                    assertTrue(memErr.getMessage().contains("turboismApi"), caseId + ": " + memErr.getMessage());
                }
            }
        }
    }

    @Test
    void acceptsUpTo100PermissionsIncludingAllKnownIdsAndRejectsDuplicatesAnd101() throws Exception {
        assertEquals(100, PythonPluginManifestReader.MAX_PERMISSIONS);
        final Path pluginsRoot = tempDir.resolve("plugins");
        final List<String> knownIds = new java.util.ArrayList<>(PermissionIds.KNOWN_IDS);
        java.util.Collections.sort(knownIds);
        assertTrue(knownIds.size() >= 70, "Expected at least 70 canonical PermissionIds, got " + knownIds.size());

        for (int count : List.of(65, 70, knownIds.size())) {
            final Path pluginDir = pluginsRoot.resolve("perms-" + count);
            Files.createDirectories(pluginDir);
            Files.writeString(pluginDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
            final String manifestJson = manifestWithPermissionCount(knownIds, count);
            Files.writeString(pluginDir.resolve("plugin.json"), manifestJson, StandardCharsets.UTF_8);

            final var onDisk = PythonPluginManifestReader.read(pluginsRoot, pluginDir);
            assertEquals(count, onDisk.descriptor().permissions().size());

            final var inMemory = PythonPluginManifestReader.validateInMemory(
                    manifestJson.getBytes(StandardCharsets.UTF_8),
                    "perms-" + count + ".zip!/plugin.json",
                    java.util.Set.of("plugin.json", "main.py"),
                    java.util.Set.of());
            assertEquals(count, inMemory.descriptor().permissions().size());
        }

        // Duplicate permission IDs must be rejected fail-closed (v5 object form and v2 string shorthand).
        final Path dupV5Dir = pluginsRoot.resolve("perms-dup-v5");
        Files.createDirectories(dupV5Dir);
        Files.writeString(dupV5Dir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        final String dupId = knownIds.get(0);
        final String dupV5Json = """
                {
                  "schemaVersion": 5,
                  "id": "dev.turboism.test.perms-dup-v5",
                  "name": "Duplicate Permission V5",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.19,)",
                  "category": "tools",
                  "permissions": [
                    {"id": "%s", "scope": "application", "reason": "First"},
                    {"id": "%s", "scope": "application", "reason": "Duplicate"}
                  ]
                }
                """.formatted(dupId, dupId);
        Files.writeString(dupV5Dir.resolve("plugin.json"), dupV5Json, StandardCharsets.UTF_8);
        final IllegalArgumentException dupV5DiskErr = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, dupV5Dir));
        assertTrue(dupV5DiskErr.getMessage().contains("Duplicate permission id"), dupV5DiskErr.getMessage());
        final IllegalArgumentException dupV5MemErr = assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        dupV5Json.getBytes(StandardCharsets.UTF_8),
                        "perms-dup-v5.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "main.py"),
                        java.util.Set.of()));
        assertTrue(dupV5MemErr.getMessage().contains("Duplicate permission id"), dupV5MemErr.getMessage());

        final Path dupV2Dir = pluginsRoot.resolve("perms-dup-v2");
        Files.createDirectories(dupV2Dir);
        Files.writeString(dupV2Dir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        final String dupV2Json = """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.perms-dup-v2",
                  "name": "Duplicate Permission V2",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.19,)",
                  "permissions": ["%s", " %s "]
                }
                """.formatted(dupId, dupId);
        Files.writeString(dupV2Dir.resolve("plugin.json"), dupV2Json, StandardCharsets.UTF_8);
        final IllegalArgumentException dupV2DiskErr = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, dupV2Dir));
        assertTrue(dupV2DiskErr.getMessage().contains("Duplicate permission id"), dupV2DiskErr.getMessage());

        final Path overLimitDir = pluginsRoot.resolve("perms-101");
        Files.createDirectories(overLimitDir);
        Files.writeString(overLimitDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        final String overLimitJson = manifestWithPermissionCount(knownIds, 101);
        Files.writeString(overLimitDir.resolve("plugin.json"), overLimitJson, StandardCharsets.UTF_8);

        final IllegalArgumentException diskErr = assertThrows(
                IllegalArgumentException.class, () -> PythonPluginManifestReader.read(pluginsRoot, overLimitDir));
        assertTrue(diskErr.getMessage().contains("at most 100 entries"), diskErr.getMessage());

        final IllegalArgumentException memErr = assertThrows(
                IllegalArgumentException.class,
                () -> PythonPluginManifestReader.validateInMemory(
                        overLimitJson.getBytes(StandardCharsets.UTF_8),
                        "perms-101.zip!/plugin.json",
                        java.util.Set.of("plugin.json", "main.py"),
                        java.util.Set.of()));
        assertTrue(memErr.getMessage().contains("at most 100 entries"), memErr.getMessage());
    }

    private static String manifestWithPermissionCount(final List<String> knownIds, final int count) {
        final StringBuilder perms = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                perms.append(",\n");
            }
            perms.append("    {\"id\": \"")
                    .append(knownIds.get(i % knownIds.size()))
                    .append("\", \"scope\": \"application\", \"reason\": \"Needed #")
                    .append(i + 1)
                    .append("\"}");
        }
        return """
                {
                  "schemaVersion": 5,
                  "id": "dev.turboism.test.perms-%d",
                  "name": "Permission Limit Test %d",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.19,)",
                  "category": "tools",
                  "permissions": [
                %s
                  ]
                }
                """.formatted(count, count, perms.toString());
    }
}
