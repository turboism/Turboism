package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.turboism.core.io.Sha256;
import dev.turboism.internal.HostTableVersions;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Snapshot and contract tests verifying that all {@code target-classes/*.json} tables resolve
 * deterministically through {@code host-class-catalog.json} without exemptions and that their
 * {@code values} blocks contain no undeclared raw {@code com/live2d/} paths.
 */
class HostClassCatalogSnapshotTest {

    /**
     * Exact SHA-256 of the sorted JSON serialization of all {@code target-classes/*.json}
     * tables (both resolved class lists and resolved {@code values} maps) across every reviewed
     * Cubism Editor version, with zero table exemptions.
     *
     * <p>Any addition, removal, or resolved-value drift in any target-classes table changes this
     * digest and requires an explicit reviewed snapshot update.</p>
     */
    private static final String ALL_TABLES_SNAPSHOT_SHA256 =
            "9bce73dd651e3304371d90ca6b64d6a8e71930196ab093d43ae2a75aefb6734e";

    private static final String RAW_LIVE2D_PREFIX = "com/live2d/";

    /**
     * Explicit, controlled allowlist of legitimate package-prefix keys in {@code values} blocks
     * (formatted as {@code "<tableFile>#<valueKey>"}). Every allowlisted entry must end with
     * {@code '/'} and remain actively present in its table; any other raw {@code com/live2d/}
     * value fails closed.
     */
    private static final Set<String> ALLOWED_VALUES_PACKAGE_PREFIX_KEYS = Set.of(
            "deformer-tree-custom-object.json#deformerTreeTablePrefix",
            "host-identity.json#topPackagePrefix",
            "off-canvas-background.json#appearanceSettingsPackage",
            "optimization-persistence-host-names.json#physicsIoPrefix",
            "parts-tree-custom-object.json#partsTreeTablePrefix");

    private static final Path TARGET_CLASSES_DIR =
            Path.of("src/main/resources/dev/turboism/adapter/cubism/target-classes");

    private static final ObjectMapper MAPPER =
            new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    @Test
    void allTargetClassesTablesResolveIdenticallyToSnapshot() throws Exception {
        final List<String> tableNames;
        try (Stream<Path> files = Files.list(TARGET_CLASSES_DIR)) {
            tableNames = files.filter(p -> p.toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString())
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .sorted()
                    .toList();
        }
        assertFalse(tableNames.isEmpty(), "Expected at least one target-classes table");

        final Map<String, TableSnapshot> resolved = new TreeMap<>();
        for (final String name : tableNames) {
            final Map<String, List<String>> loadedClasses = ReviewedResourceTable.load(name);
            assertSame(loadedClasses, ReviewedResourceTable.load(name), "Table must be cached: " + name);
            assertThrows(UnsupportedOperationException.class, () -> loadedClasses.put("x", List.of()));

            final Map<String, Map<String, String>> loadedValues = ReviewedResourceTable.resolvedValues(name);
            assertSame(loadedValues, ReviewedResourceTable.resolvedValues(name), "Values must be cached: " + name);
            assertThrows(UnsupportedOperationException.class, () -> loadedValues.put("x", Map.of()));

            final Map<String, List<String>> sortedClasses = new TreeMap<>(loadedClasses);
            final Map<String, Map<String, String>> sortedValues = new TreeMap<>();
            for (final var versionEntry : loadedValues.entrySet()) {
                sortedValues.put(versionEntry.getKey(), new TreeMap<>(versionEntry.getValue()));
            }
            resolved.put(name, new TableSnapshot(sortedClasses, sortedValues));
        }

        final String canonicalJson = toPythonSortedJson(resolved, MAPPER);
        final String actualSha256 = Sha256.hex(canonicalJson);
        assertEquals(
                ALL_TABLES_SNAPSHOT_SHA256,
                actualSha256,
                "Resolved target-classes tables (classes + values) diverged from canonical snapshot");
    }

    @Test
    void valuesBlockContainsNoUndeclaredRawLive2dPaths() throws Exception {
        final List<Path> tableFiles;
        try (Stream<Path> files = Files.list(TARGET_CLASSES_DIR)) {
            tableFiles =
                    files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(tableFiles.isEmpty(), "Expected at least one target-classes table");

        final List<String> violations = new ArrayList<>();
        final Set<String> matchedPrefixes = new LinkedHashSet<>();
        for (final Path file : tableFiles) {
            final String fileName = file.getFileName().toString();
            final JsonNode root = MAPPER.readTree(Files.readString(file));
            violations.addAll(
                    scanValuesForRawLive2dPaths(fileName, root, ALLOWED_VALUES_PACKAGE_PREFIX_KEYS, matchedPrefixes));
        }

        assertTrue(
                violations.isEmpty(),
                "Undeclared raw com/live2d/ path(s) found in target-classes values block:\n  - "
                        + String.join("\n  - ", violations));

        final Set<String> staleAllowlist = new LinkedHashSet<>(ALLOWED_VALUES_PACKAGE_PREFIX_KEYS);
        staleAllowlist.removeAll(matchedPrefixes);
        assertTrue(
                staleAllowlist.isEmpty(),
                "Stale package-prefix allowlist entries in HostClassCatalogSnapshotTest: " + staleAllowlist);
    }

    @Test
    void rawLive2dPathGuardRejectsUndeclaredClassResourceAndPrefixEntries() throws Exception {
        final JsonNode syntheticTable = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@cubism.CEAppCtrl"],
                  "values": {
                    "default": {
                      "validSymbolRef": "@cubism.CEAppCtrl",
                      "validEmbeddedResource": "@{cubism.CEAppCtrl}.class",
                      "allowedPackagePrefix": "com/live2d/cubism/",
                      "rawClassName": "com/live2d/cubism/CEAppCtrl",
                      "rawClassResource": "com/live2d/cubism/CEAppCtrl.class",
                      "undeclaredPackagePrefix": "com/live2d/cubism/view/"
                    },
                    "overrides": {
                      "5.3.05": {
                        "overrideRawClassName": "com/live2d/type/CColor"
                      }
                    }
                  }
                }
                """);
        final Set<String> allowlist = Set.of("synthetic.json#allowedPackagePrefix");
        final Set<String> matched = new LinkedHashSet<>();
        final List<String> violations =
                scanValuesForRawLive2dPaths("synthetic.json", syntheticTable, allowlist, matched);

        assertEquals(Set.of("synthetic.json#allowedPackagePrefix"), matched);
        assertEquals(4, violations.size(), "Expected 4 fail-closed violations, got: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("values.default.rawClassName")),
                "Missing rawClassName violation: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("values.default.rawClassResource")),
                "Missing rawClassResource violation: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("values.default.undeclaredPackagePrefix")),
                "Missing undeclaredPackagePrefix violation: " + violations);
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("values.overrides.5.3.05.overrideRawClassName")),
                "Missing overrideRawClassName violation: " + violations);
        assertFalse(
                violations.stream().anyMatch(v -> v.contains("valid") || v.contains("allowedPackagePrefix")),
                "Valid symbol refs and allowlisted prefixes must pass: " + violations);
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

    @Test
    void domainHostSymbolLookupMatchesAggregatedHostSymbols() {
        assertEquals(
                ReviewedResourceTable.hostSymbol("nativePhysicsParameterOverview.rowValueGetter"),
                ReviewedResourceTable.domainHostSymbol(
                        "physics-presets", "nativePhysicsParameterOverview.rowValueGetter"));
        assertEquals(
                ReviewedResourceTable.hostSymbol("5.3.05", "modelingGuide.cModelClass"),
                ReviewedResourceTable.domainHostSymbol("modeling-guide", "5.3.05", "modelingGuide.cModelClass"));
        assertTrue(ReviewedResourceTable.optionalDomainHostSymbol("modeling-guide", "5.3.05", "nonexistent.key")
                .isEmpty());
        assertEquals(
                ReviewedResourceTable.hostSymbolValues("sceneBlending.animationGetter"),
                ReviewedResourceTable.domainHostSymbolValues("scene-blending", "sceneBlending.animationGetter"));
    }

    @Test
    void v3ParentSupportedVersionsMatchGeneratedBindingsAndIncludedTablesDoNotNarrowParentRange() throws Exception {
        final Set<String> runtimeHostSymbolsVersions = ReviewedResourceTable.supportedVersions("host-symbols");
        assertEquals(
                runtimeHostSymbolsVersions,
                HostTableVersions.supportedVersions("host-symbols"),
                "Generated HostTableVersions must include host-symbols matching ReviewedResourceTable");
        assertFalse(
                HostTableVersions.supportedVersions("host-symbols", "modelingSelection.supportedSince")
                        .isEmpty(),
                "Generated HostTableVersions must include modelingSelection.supportedSince from included shards");

        final Path mappingDir = Path.of("src/main/resources/dev/turboism/mapping");
        final List<Path> v3Parents = new ArrayList<>();
        v3Parents.add(mappingDir.resolve("host-symbols.json"));
        try (Stream<Path> files = Files.list(TARGET_CLASSES_DIR)) {
            files.filter(p -> p.toString().endsWith(".json")).sorted().forEach(v3Parents::add);
        }
        for (final Path parentFile : v3Parents) {
            final JsonNode parentDoc = MAPPER.readTree(Files.readString(parentFile));
            final JsonNode includes = parentDoc.get("includes");
            if (includes == null || !includes.isArray()) {
                continue;
            }
            for (final JsonNode inc : includes) {
                final Path includedFile = mappingDir.resolve(inc.asText());
                final JsonNode includedDoc = MAPPER.readTree(Files.readString(includedFile));
                assertFalse(
                        includedDoc.has("supportedSince")
                                && !includedDoc.get("supportedSince").isNull(),
                        "Included table "
                                + inc.asText()
                                + " referenced by "
                                + parentFile.getFileName()
                                + " must not declare supportedSince (parent supportedVersions is not intersected)");
            }
        }
    }

    private static List<String> scanValuesForRawLive2dPaths(
            final String fileName,
            final JsonNode root,
            final Set<String> allowedPackagePrefixKeys,
            final Set<String> matchedPrefixes) {
        final List<String> violations = new ArrayList<>();
        final JsonNode valuesNode = root.get("values");
        if (valuesNode == null || !valuesNode.isObject()) {
            return violations;
        }
        final JsonNode defaultValues = valuesNode.get("default");
        if (defaultValues != null && defaultValues.isObject()) {
            scanValueMap(
                    fileName, "values.default", defaultValues, allowedPackagePrefixKeys, matchedPrefixes, violations);
        }
        final JsonNode overridesNode = valuesNode.get("overrides");
        if (overridesNode != null && overridesNode.isObject()) {
            overridesNode.fields().forEachRemaining(entry -> {
                final JsonNode overrideValues = entry.getValue();
                if (overrideValues != null && overrideValues.isObject()) {
                    scanValueMap(
                            fileName,
                            "values.overrides." + entry.getKey(),
                            overrideValues,
                            allowedPackagePrefixKeys,
                            matchedPrefixes,
                            violations);
                }
            });
        }
        return violations;
    }

    private static void scanValueMap(
            final String fileName,
            final String scopePath,
            final JsonNode mapNode,
            final Set<String> allowedPackagePrefixKeys,
            final Set<String> matchedPrefixes,
            final List<String> violations) {
        mapNode.fields().forEachRemaining(entry -> {
            final String key = entry.getKey();
            final JsonNode valueNode = entry.getValue();
            if (valueNode == null || !valueNode.isTextual()) {
                return;
            }
            final String value = valueNode.asText();
            if (!value.startsWith(RAW_LIVE2D_PREFIX)) {
                return;
            }
            final String allowKey = fileName + "#" + key;
            if (allowedPackagePrefixKeys.contains(allowKey) && value.endsWith("/")) {
                matchedPrefixes.add(allowKey);
                return;
            }
            violations.add(fileName + " " + scopePath + "." + key + " = \"" + value
                    + "\" (must use @symbolId / @{symbolId} or be explicitly allowlisted as a package prefix)");
        });
    }

    private static String toPythonSortedJson(final Map<String, TableSnapshot> data, final ObjectMapper mapper)
            throws Exception {
        final StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean firstTable = true;
        for (final var tableEntry : data.entrySet()) {
            if (!firstTable) {
                sb.append(", ");
            }
            firstTable = false;
            sb.append(mapper.writeValueAsString(tableEntry.getKey())).append(": {\"classes\": {");
            boolean firstClassVer = true;
            for (final var verEntry : tableEntry.getValue().classes().entrySet()) {
                if (!firstClassVer) {
                    sb.append(", ");
                }
                firstClassVer = false;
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
            sb.append("}, \"values\": {");
            boolean firstValVer = true;
            for (final var verEntry : tableEntry.getValue().values().entrySet()) {
                if (!firstValVer) {
                    sb.append(", ");
                }
                firstValVer = false;
                sb.append(mapper.writeValueAsString(verEntry.getKey())).append(": {");
                boolean firstKey = true;
                for (final var kv : verEntry.getValue().entrySet()) {
                    if (!firstKey) {
                        sb.append(", ");
                    }
                    firstKey = false;
                    sb.append(mapper.writeValueAsString(kv.getKey()))
                            .append(": ")
                            .append(mapper.writeValueAsString(kv.getValue()));
                }
                sb.append('}');
            }
            sb.append("}}");
        }
        sb.append('}');
        return sb.toString();
    }

    private record TableSnapshot(Map<String, List<String>> classes, Map<String, Map<String, String>> values) {}
}
