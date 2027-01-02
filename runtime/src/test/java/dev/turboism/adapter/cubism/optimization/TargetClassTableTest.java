package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.internal.HostTableVersions;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class TargetClassTableTest {

    /** Tables that ship in the runtime jar and must resolve every reviewed version. */
    private static final List<String> SHIPPED_TABLES = List.of(
            "animation-loop-edit-assist",
            "animation-parameter-bookmark",
            "clip-mask-dedup",
            "clip-mask-probe",
            "edit-drag-responsiveness",
            "export-host-profile",
            "float-array-parse",
            "gl-error-elision",
            "image-archive-reuse",
            "incremental-update",
            "inspector-property-bypass",
            "matrix-scratch",
            "memory-leak-mitigation",
            "mesh-interpolation",
            "mesh-mirror",
            "mesh-triangulation-hash",
            "motionsync-native-engine",
            "optimization-animation-host-names",
            "optimization-atlas-host-names",
            "optimization-common-host-names",
            "optimization-deform-host-names",
            "optimization-mesh-host-names",
            "optimization-model-host-names",
            "optimization-persistence-host-names",
            "optimization-render-host-names",
            "ow-expression-pose",
            "ow-hitarea",
            "ow-motion",
            "ow-userdata",
            "ow-model-settings",
            "ow-preview-diagnostics",
            "model-update-skip",
            "deformer-tree-custom-object",
            "parts-tree-custom-object",
            "physics-editor",
            "physics-open",
            "physics-viewer",
            "project-lifecycle",
            "psd-pass-through-blend",
            "reinit-pair-elision",
            "shader-uniform",
            "skipped-frame-upload-elision",
            "startup-suppression",
            "texture-upload-preparation",
            "uniform-location-lifecycle",
            "warp-alt-mirror",
            "warp-deform-edit-acceleration",
            "warp-position-projection");

    @Test
    void loadsWellFormedResource() {
        // Uses an embedded test resource — see target-classes/test-fixture.json
        final Map<String, List<String>> table = TargetClassTable.load("test-fixture");
        assertEquals(2, table.size());
        assertTrue(table.containsKey("5.2.03"));
        assertTrue(table.containsKey("5.3.02"));
        assertEquals(List.of("com/example/ClassA", "com/example/ClassB"), table.get("5.2.03"));
        assertEquals(1, table.get("5.3.02").size());
    }

    @Test
    void missingResourceFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("nonexistent"));
    }

    @Test
    void duplicateClassEntryFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-bad-entry"));
    }

    @Test
    void duplicateVersionKeyFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-duplicate-version"));
    }

    @Test
    void emptyTableIsPermitted() {
        final Map<String, List<String>> table = TargetClassTable.load("test-empty");
        assertTrue(table.isEmpty());
    }

    @Test
    void classesReturnsDeclaredTargets() {
        assertEquals(
                List.of("com/example/ClassA", "com/example/ClassB"),
                TargetClassTable.classes("test-fixture", "5.2.03"));
    }

    @Test
    void classesMissingVersionFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.classes("test-fixture", "9.9.99"));
    }

    @Test
    void returnedMapsAreImmutable() {
        final Map<String, List<String>> table = TargetClassTable.load("test-fixture");
        assertThrows(UnsupportedOperationException.class, () -> table.put("x", List.of()));
        assertThrows(
                UnsupportedOperationException.class, () -> table.get("5.2.03").add("x"));
    }

    @Test
    void compactTableCoversEveryReviewedVersion() {
        final Map<String, List<String>> table = TargetClassTable.load("test-compact");
        assertEquals(ReviewedHostArtifacts.reviewedCubismVersions(), table.keySet());
        for (final var entry : table.entrySet()) {
            assertEquals(List.of("com/example/Shared"), entry.getValue(), entry.getKey());
        }
    }

    @Test
    void compactOverridesReplaceTheDefaultBlock() {
        final Map<String, List<String>> table = TargetClassTable.load("test-compact-override");
        assertEquals(List.of("com/example/Shared"), table.get("5.0.00"));
        assertEquals(List.of("com/example/Shared"), table.get("5.3.03"));
        assertEquals(List.of("com/example/Special"), table.get("5.3.04"));
    }

    @Test
    void compactTableWithoutDefaultFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-compact-no-default"));
    }

    @Test
    void compactTableMixingVersionKeysFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-compact-mixed"));
    }

    @Test
    void compactOverrideForUnreviewedVersionFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-compact-unreviewed"));
    }

    @Test
    void compactOverrideRepeatingDefaultFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-compact-redundant"));
    }

    @Test
    void compactBlankTargetFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-compact-blank"));
    }

    @Test
    void repeatedLoadReturnsTheSameCachedMap() {
        final Map<String, List<String>> first = TargetClassTable.load("test-fixture");
        assertSame(first, TargetClassTable.load("test-fixture"));
        assertSame(first.get("5.2.03"), TargetClassTable.load("test-fixture").get("5.2.03"));
    }

    @Test
    void concurrentLoadsAgreeOnOneCachedMap() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            final List<Callable<Map<String, List<String>>>> loads = new ArrayList<>();
            for (int index = 0; index < 64; index++) {
                loads.add(() -> TargetClassTable.load("warp-position-projection"));
            }
            final List<Future<Map<String, List<String>>>> futures = pool.invokeAll(loads);
            Map<String, List<String>> expected = null;
            for (final Future<Map<String, List<String>>> future : futures) {
                final Map<String, List<String>> loaded = future.get();
                if (expected == null) {
                    expected = loaded;
                }
                assertSame(expected, loaded);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Every shipped table resolves all reviewed versions in canonical order with non-empty targets. */
    @Test
    void shippedTablesCoverEveryReviewedVersionInOrder() {
        final List<String> reviewedOrder = ReviewedHostArtifacts.all().stream()
                .map(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                .toList();
        for (final String name : SHIPPED_TABLES) {
            final Map<String, List<String>> compact = TargetClassTable.load(name);
            assertEquals(reviewedOrder, List.copyOf(compact.keySet()), name);
            for (final var entry : compact.entrySet()) {
                assertTrue(!entry.getValue().isEmpty(), name + "@" + entry.getKey());
            }
        }
    }

    @Test
    void schemaV2SparseOverridesAndRangeSelectorsMergeCleanly() {
        final Map<String, List<String>> classes = TargetClassTable.load("test-v2-sparse");
        assertEquals(List.of("com/example/Legacy"), classes.get("5.0.00"));
        assertEquals(List.of("com/example/Legacy"), classes.get("5.1.03"));
        assertEquals(List.of("com/example/Modern"), classes.get("5.2.00"));
        assertEquals(List.of("com/example/Modern"), classes.get("5.3.05"));

        final Map<String, String> legacyValues = TargetClassTable.values("test-v2-sparse", "5.0.06");
        assertEquals("sharedVal", legacyValues.get("shared"));
        assertEquals("com/example/LegacyOwner", legacyValues.get("owner"));
        assertFalse(legacyValues.containsKey("onlyModern"));

        final Map<String, String> midValues = TargetClassTable.values("test-v2-sparse", "5.2.03");
        assertEquals("sharedVal", midValues.get("shared"));
        assertEquals("com/example/MidOwner", midValues.get("owner"));
        assertEquals("presentInModern", midValues.get("onlyModern"));

        final Map<String, String> modernValues = TargetClassTable.values("test-v2-sparse", "5.3.05");
        assertEquals("sharedVal", modernValues.get("shared"));
        assertEquals("com/example/ModernOwner", modernValues.get("owner"));
        assertEquals("presentInModern", modernValues.get("onlyModern"));

        final Set<String> supported = TargetClassTable.supportedVersions("test-v2-sparse");
        assertFalse(supported.contains("5.1.03"));
        assertTrue(supported.contains("5.2.00"));
        assertTrue(supported.contains("5.3.05"));
    }

    @Test
    void schemaV2MalformedMetadataFailsClosed() {
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-v2-bad-schema-version"));
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-v2-bad-format"));
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-v2-overlapping-range"));
        assertThrows(IllegalStateException.class, () -> TargetClassTable.load("test-v2-bad-supported-since"));
    }

    @Test
    void hostSymbolAndDeclarativeSupportedVersionsResolveFromV2Tables() {
        assertEquals(
                ReviewedResourceTable.hostSymbol("5.3.05", "viewerPanelMainGetter"),
                TargetClassTable.hostSymbol("5.3.05", "viewerPanelMainGetter"));
        assertFalse(ReviewedResourceTable.hostSymbol("5.3.05", "nativePhysicsParameterOverview.parameterPanelClass")
                .isBlank());
        final Set<String> modelTabVersions =
                ReviewedResourceTable.supportedVersions("host-symbols", "modelTabOperations.supportedSince");
        assertFalse(modelTabVersions.contains("5.2.03"));
        assertTrue(modelTabVersions.contains("5.3.00"));
        assertTrue(modelTabVersions.contains("5.3.05"));
    }

    @Test
    void generatedOptimizationHostNamesResolveCollapsedVersionVaryingSymbols() {
        assertNotEquals(
                OptimizationAtlasHostNames.classEdgeHelper("5.0.00"),
                OptimizationAtlasHostNames.classEdgeHelper("5.2.00"));
        assertNotEquals(
                OptimizationRenderHostNames.errorOwner("5.0.00"), OptimizationRenderHostNames.errorOwner("5.2.03"));
        assertNotEquals(
                OptimizationRenderHostNames.errorOwner("5.2.03"), OptimizationRenderHostNames.errorOwner("5.3.00"));
        assertNotEquals(
                OptimizationRenderHostNames.textureUploadPreparationTarget("5.2.00"),
                OptimizationRenderHostNames.textureUploadPreparationTarget("5.3.00"));
        assertNotEquals(
                OptimizationModelHostNames.docLoadDesc("5.0.00"), OptimizationModelHostNames.docLoadDesc("5.3.00"));
        assertNotEquals(
                OptimizationRenderHostNames.renderSystem("5.0.00"), OptimizationRenderHostNames.renderSystem("5.3.00"));
        assertNotEquals(
                OptimizationRenderHostNames.renderImplDescriptor("5.0.00"),
                OptimizationRenderHostNames.renderImplDescriptor("5.3.00"));
        assertNotEquals(
                OptimizationRenderHostNames.shaderHelper("5.0.00"), OptimizationRenderHostNames.shaderHelper("5.2.00"));
        assertNotEquals(
                OptimizationRenderHostNames.shaderHelper("5.2.00"), OptimizationRenderHostNames.shaderHelper("5.3.00"));
        assertNotEquals(OptimizationMeshHostNames.math("5.0.00"), OptimizationMeshHostNames.math("5.2.00"));
        assertNotEquals(
                OptimizationDeformHostNames.legacyOverlayMethod("5.0.00"),
                OptimizationDeformHostNames.legacyOverlayMethod("5.0.06"));
        assertEquals(
                ReviewedResourceTable.supportedVersions("host-symbols"),
                HostTableVersions.supportedVersions("host-symbols"));
        assertEquals(
                ReviewedResourceTable.supportedVersions("host-symbols", "modelingSelection.supportedSince"),
                HostTableVersions.supportedVersions("host-symbols", "modelingSelection.supportedSince"));
    }
}
