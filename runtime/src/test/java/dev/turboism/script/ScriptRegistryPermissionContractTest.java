package dev.turboism.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.descriptor.validation.PluginMetaValidator;
import dev.turboism.core.schema.permission.PermissionValidator;
import dev.turboism.sdk.permission.PermissionIds;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Locks the single-source-of-truth invariant for permission ids:
 * {@code ScriptRegistry.KNOWN_PERMISSIONS == PermissionIds.KNOWN_IDS},
 * every SDK id passes {@code PermissionValidator} and {@code PluginMetaValidator},
 * and every first-party {@code plugin.json} declaration stays inside the SDK set.
 */
final class ScriptRegistryPermissionContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void scriptPermissionsMatchTheFullSdkCatalog() {
        assertFalse(ScriptRegistry.KNOWN_PERMISSIONS.isEmpty());
        assertEquals(PermissionIds.KNOWN_IDS, ScriptRegistry.KNOWN_PERMISSIONS);
    }

    @Test
    void scriptRegistryAdmitsAllCanonicalPermissionsAndRejectsUnknown(@TempDir final Path home) throws Exception {
        final Path validDir = home.resolve("scripts/parity-valid");
        Files.createDirectories(validDir);
        Files.writeString(validDir.resolve("main.py"), "def run(ctx): return {}\n", StandardCharsets.UTF_8);
        Files.writeString(
                validDir.resolve("script.json"),
                """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.parity-script",
                  "name": "Parity Script",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "permissions": [
                    "%s",
                    "%s",
                    "%s",
                    "%s",
                    "%s"
                  ]
                }
                """.formatted(
                                PermissionIds.TURBOISM_CUBISM_EDIT,
                                PermissionIds.TURBOISM_UI_SETTINGS_CONTRIBUTE,
                                PermissionIds.TURBOISM_MCP_CONNECTION_READ,
                                PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE,
                                PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE),
                StandardCharsets.UTF_8);

        final Path invalidDir = home.resolve("scripts/parity-invalid");
        Files.createDirectories(invalidDir);
        Files.writeString(invalidDir.resolve("main.py"), "def run(ctx): return {}\n", StandardCharsets.UTF_8);
        Files.writeString(invalidDir.resolve("script.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.turboism.test.invalid-script",
                  "name": "Invalid Script",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "permissions": ["bogus.unknown.permission"]
                }
                """, StandardCharsets.UTF_8);

        final List<String> diagnostics = new ArrayList<>();
        final ScriptRegistry registry = new ScriptRegistry(home, diagnostics::add);
        final List<ScriptRegistry.InstalledScript> discovered = registry.discover();

        assertEquals(1, discovered.size());
        assertEquals(
                "dev.turboism.test.parity-script",
                discovered.get(0).descriptor().id().value());
        assertTrue(discovered.get(0).descriptor().permissions().contains(PermissionIds.TURBOISM_CUBISM_EDIT));
        assertTrue(
                discovered.get(0).descriptor().permissions().contains(PermissionIds.TURBOISM_UI_SETTINGS_CONTRIBUTE));
        assertTrue(discovered.get(0).descriptor().permissions().contains(PermissionIds.TURBOISM_MCP_CONNECTION_READ));
        assertTrue(
                discovered.get(0).descriptor().permissions().contains(PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE));
        assertTrue(diagnostics.stream()
                .anyMatch(msg -> msg.contains("Unknown script permission: bogus.unknown.permission")));
    }

    @Test
    void everySdkPermissionIdPassesThePermissionSchema() {
        final PermissionValidator validator = new PermissionValidator();
        for (final String id : PermissionIds.KNOWN_IDS) {
            assertTrue(
                    validator
                            .validate(permissionDocument(id), "permission.json")
                            .isEmpty(),
                    () -> id);
        }
        assertTrue(validator.validate(permissionDocument("bogus.permission"), "permission.json").stream()
                .anyMatch(error -> "PERMISSION_UNKNOWN_ID".equals(error.code())));
    }

    @Test
    void everySdkPermissionIdPassesThePluginMetaSchema() {
        final PluginMetaValidator validator = PluginMetaValidator.forSchemaVersion(3);
        for (final String id : PermissionIds.KNOWN_IDS) {
            assertTrue(
                    validator
                            .validate(manifestWithPermission(id), "plugin.json")
                            .isEmpty(),
                    () -> id);
        }
        assertTrue(validator.validate(manifestWithPermission("bogus.permission"), "plugin.json").stream()
                .anyMatch(error -> "PERMISSION_UNKNOWN_ID".equals(error.code())));
    }

    @Test
    void firstPartyManifestsOnlyDeclareKnownPermissionIds() throws Exception {
        final Path pluginsRoot = repositoryRoot().resolve("plugins");
        final Set<String> declared = new TreeSet<>();
        try (Stream<Path> manifests =
                Files.walk(pluginsRoot).filter(path -> path.endsWith("META-INF/turboism/plugin.json"))) {
            for (final Path manifest : manifests.collect(Collectors.toList())) {
                final JsonNode root = JSON.readTree(manifest.toFile());
                if (root == null || !root.path("permissions").isArray()) {
                    continue;
                }
                for (final JsonNode permission : root.path("permissions")) {
                    declared.add(permission.path("id").asText(""));
                }
            }
        }
        declared.remove("");
        assertFalse(declared.isEmpty());
        assertTrue(
                PermissionIds.KNOWN_IDS.containsAll(declared),
                () -> "Unknown ids: "
                        + declared.stream()
                                .filter(id -> !PermissionIds.KNOWN_IDS.contains(id))
                                .toList());
    }

    private static JsonNode permissionDocument(final String id) {
        final var node = JSON.createObjectNode();
        node.put("format", "turboism.permission");
        node.put("schemaVersion", 1);
        node.put("id", id);
        node.put("scope", "application");
        node.put("reason", "Contract probe");
        return node;
    }

    private static JsonNode manifestWithPermission(final String id) {
        final var node = JSON.createObjectNode();
        node.put("format", "turboism.plugin.meta");
        node.put("schemaVersion", 3);
        node.put("id", "dev.turboism.contract.probe");
        node.put("name", "Contract Probe");
        node.put("version", "0.1.0");
        node.putArray("entrypoints").add("dev.turboism.contract.Probe");
        node.put("turboismApi", "[0.67.0,1.0.0)");
        node.putArray("authors").addObject().put("name", "Turboism");
        node.put("website", "https://turboism.dev");
        node.putArray("resources");
        node.putObject("i18n")
                .put("baseName", "META-INF/turboism/i18n/messages")
                .putArray("locales");
        node.put("category", "probe");
        node.putArray("permissions")
                .addObject()
                .put("id", id)
                .put("scope", "application")
                .put("reason", "Contract probe");
        return node;
    }

    private static Path repositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("Cannot locate repository root from user.dir");
        }
        return current;
    }
}
