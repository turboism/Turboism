package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Snapshot and contract tests verifying that migrating target-classes tables to canonical
 * {@code @symbolId} references preserves exact resolved class lists for every snapshot-covered
 * table across every reviewed Cubism version.
 */
class HostClassCatalogSnapshotTest {

    /**
     * Exact SHA-256 of the sorted JSON serialization of all 66 snapshot-covered target-classes
     * tables (57 pre-migration tables - {@code optimization-host-names} + 8 split
     * {@code optimization-*-host-names} domain tables + {@code motionsync-presets-ow} +
     * {@code animation-parameter-bookmark}) across all reviewed Cubism versions.
     *
     * <p>A table added after the migration joins the snapshot as soon as its authored class
     * lists are reviewed, so a later migration of that table to {@code @symbolId} references
     * cannot change one resolved class unnoticed.</p>
     */
    private static final String PRE_MIGRATION_SNAPSHOT_SHA256 =
            "1478a0be8f2fc489a7639eaf42196a2c01f99d5ea195c8c32fb8ee72a727f16b";

    private static final Path TARGET_CLASSES_DIR =
            Path.of("src/main/resources/dev/turboism/adapter/cubism/target-classes");

    @Test
    void all56TablesResolveIdenticallyToPreMigrationSnapshot() throws Exception {
        final List<String> tableNames;
        try (Stream<Path> files = Files.list(TARGET_CLASSES_DIR)) {
            tableNames = files.filter(p -> p.toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString())
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .sorted()
                    .toList();
        }
        assertEquals(
                79,
                tableNames.size(),
                "Expected 79 target-classes tables (59 prior + ow-hitarea + ow-motion + ow-userdata"
                        + " + ow-model-settings + motion-import + ui-host-readiness + ow-preview-diagnostics"
                        + " + animation-parameter-bookmark + deformer-color + mirror-sync + external-app-callback"
                        + " + temporary-motion-sync + deformer-tree-custom-object"
                        + " + 7 from splitting optimization-host-names into 8 domain tables)");
        assertTrue(tableNames.contains("deformer-tree-custom-object"), "Expected deformer-tree-custom-object table");
        assertTrue(tableNames.contains("host-conflict-polygons"), "Expected host-conflict-polygons table");
        assertTrue(tableNames.contains("motionsync-presets-ow"), "Expected motionsync-presets-ow table");
        assertTrue(tableNames.contains("ow-hitarea"), "Expected ow-hitarea table");
        assertTrue(tableNames.contains("ow-motion"), "Expected ow-motion table");
        assertTrue(tableNames.contains("ow-userdata"), "Expected ow-userdata table");
        assertTrue(tableNames.contains("ow-model-settings"), "Expected ow-model-settings table");
        assertTrue(tableNames.contains("motion-import"), "Expected motion-import table");
        assertTrue(tableNames.contains("ui-host-readiness"), "Expected ui-host-readiness table");
        assertTrue(tableNames.contains("ow-preview-diagnostics"), "Expected ow-preview-diagnostics table");
        assertTrue(tableNames.contains("animation-parameter-bookmark"), "Expected animation-parameter-bookmark table");
        assertTrue(tableNames.contains("deformer-color"), "Expected deformer-color table");
        assertTrue(tableNames.contains("mirror-sync"), "Expected mirror-sync table");
        assertTrue(tableNames.contains("external-app-callback"), "Expected external-app-callback table");
        assertTrue(tableNames.contains("temporary-motion-sync"), "Expected temporary-motion-sync table");
        assertTrue(
                tableNames.contains("optimization-animation-host-names"),
                "Expected optimization-animation-host-names table");
        assertTrue(
                tableNames.contains("optimization-atlas-host-names"), "Expected optimization-atlas-host-names table");
        assertTrue(
                tableNames.contains("optimization-common-host-names"), "Expected optimization-common-host-names table");
        assertTrue(
                tableNames.contains("optimization-deform-host-names"), "Expected optimization-deform-host-names table");
        assertTrue(tableNames.contains("optimization-mesh-host-names"), "Expected optimization-mesh-host-names table");
        assertTrue(
                tableNames.contains("optimization-model-host-names"), "Expected optimization-model-host-names table");
        assertTrue(
                tableNames.contains("optimization-persistence-host-names"),
                "Expected optimization-persistence-host-names table");
        assertTrue(
                tableNames.contains("optimization-render-host-names"), "Expected optimization-render-host-names table");

        final Map<String, Map<String, List<String>>> resolved = new TreeMap<>();
        for (final String name : tableNames) {
            final Map<String, List<String>> loaded = ReviewedResourceTable.load(name);
            assertSame(loaded, ReviewedResourceTable.load(name), "Table must be cached: " + name);
            assertThrows(UnsupportedOperationException.class, () -> loaded.put("x", List.of()));
            if (!"host-conflict-polygons".equals(name)
                    && !"ow-hitarea".equals(name)
                    && !"ow-motion".equals(name)
                    && !"ow-userdata".equals(name)
                    && !"ow-model-settings".equals(name)
                    && !"motion-import".equals(name)
                    && !"ui-host-readiness".equals(name)
                    && !"ow-preview-diagnostics".equals(name)
                    && !"deformer-color".equals(name)
                    && !"mirror-sync".equals(name)
                    && !"external-app-callback".equals(name)
                    && !"temporary-motion-sync".equals(name)
                    && !"deformer-tree-custom-object".equals(name)) {
                final Map<String, List<String>> sortedVersions = new TreeMap<>(loaded);
                resolved.put(name, sortedVersions);
            }
        }

        // Match Python's json.dumps(snapshot, sort_keys=True) formatting (", " and ": ")
        final ObjectMapper mapper = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        final String canonicalJson = toPythonSortedJson(resolved, mapper);
        final byte[] digest =
                MessageDigest.getInstance("SHA-256").digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
        final String actualSha256 = HexFormat.of().formatHex(digest);
        assertEquals(
                PRE_MIGRATION_SNAPSHOT_SHA256,
                actualSha256,
                "Resolved target-classes tables diverged from pre-migration snapshot");
    }

    @Test
    void unknownSymbolicReferenceFailsClosed() {
        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> ReviewedResourceTable.load("test-v2-unknown-symbol"));
        assertTrue(failure.getMessage().contains("unknown host class catalog symbol"), failure.getMessage());
    }

    @Test
    void nativeBridgeObfuscatedMembersResolveFromHostSymbols() {
        assertEquals("h", ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowValueGetter"));
        assertEquals("e", ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataIdGetter"));
        assertEquals("d", ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowPanesField"));
        assertEquals("c", ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowDataField"));
        assertEquals("d", ReviewedResourceTable.hostSymbol("nativeDeformPathBridge.pointRefInitMethod"));
        assertEquals("f", ReviewedResourceTable.hostSymbol("nativeDeformPathBridge.pointRefClearMethod"));
    }

    private static String toPythonSortedJson(
            final Map<String, Map<String, List<String>>> data, final ObjectMapper mapper) throws Exception {
        final StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean firstTable = true;
        for (final var tableEntry : data.entrySet()) {
            if (!firstTable) {
                sb.append(", ");
            }
            firstTable = false;
            sb.append(mapper.writeValueAsString(tableEntry.getKey())).append(": {");
            boolean firstVer = true;
            for (final var verEntry : tableEntry.getValue().entrySet()) {
                if (!firstVer) {
                    sb.append(", ");
                }
                firstVer = false;
                sb.append(mapper.writeValueAsString(verEntry.getKey())).append(": [");
                final List<String> classes = verEntry.getValue();
                for (int i = 0; i < classes.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(mapper.writeValueAsString(classes.get(i)));
                }
                sb.append(']');
            }
            sb.append('}');
        }
        sb.append('}');
        return sb.toString();
    }
}
