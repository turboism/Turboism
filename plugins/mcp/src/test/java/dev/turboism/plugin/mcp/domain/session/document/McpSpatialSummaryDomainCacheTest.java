package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpSpatialSummaryDomainCacheTest {

    @Test
    void fullPaginationOver800ItemModelHitsCacheAndMatchesUncachedOutputExactly() {
        final InstrumentedModelFixture fixture = new InstrumentedModelFixture(500, 100, 100, 100);
        final McpSpatialSummaryDomain cachedDomain =
                new McpSpatialSummaryDomain(new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context);
        final McpSpatialSummaryDomain uncachedDomain = new McpSpatialSummaryDomain(
                new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context, 0);
        final McpToolCatalog cachedTools = cachedDomain.tools();
        final McpToolCatalog uncachedTools = uncachedDomain.tools();

        // Traverse all 25 pages (800 items / default pageSize 32 = 25 pages) using the cached domain.
        final List<Map<String, Object>> cachedPages = new ArrayList<>(25);
        Map<String, Object> anchor = null;
        int page = 1;
        while (true) {
            final Map<String, Object> args = new LinkedHashMap<>();
            args.put("includeArtMeshes", true);
            args.put("includeDeformers", true);
            args.put("page", page);
            args.put("pageSize", 32);
            if (anchor != null) {
                args.put("expectedState", anchor);
            }
            final Map<String, Object> payload = structured(cachedTools.call(McpSpatialSummaryDomain.READ, args));
            assertEquals(Boolean.TRUE, payload.get("ok"), payload::toString);
            cachedPages.add(payload);

            if (page == 1) {
                anchor = object(payload.get("snapshotState"));
                assertNotNull(anchor);
                // Cold-start page 1 evaluates each drawable once (250 via evaluationSnapshot, 250 via vertexPositions).
                assertEquals(500, fixture.totalDrawableMeasurements());
                assertEquals(100, fixture.warpGridCalls.get());
                assertEquals(100, fixture.rotationFormCalls.get());
            } else {
                // Subsequent pages must NOT re-evaluate any drawable, warp grid, or rotation form.
                assertEquals(500, fixture.totalDrawableMeasurements(), "Page " + page + " must hit snapshot cache");
                assertEquals(100, fixture.warpGridCalls.get(), "Page " + page + " must not call WarpDeformer.grid()");
                assertEquals(
                        100,
                        fixture.rotationFormCalls.get(),
                        "Page " + page + " must not call RotationDeformer.form()");
            }

            final Map<String, Object> pagination = object(payload.get("pagination"));
            if (!Boolean.TRUE.equals(pagination.get("hasMore"))) {
                break;
            }
            page = ((Number) pagination.get("nextPage")).intValue();
        }

        assertEquals(25, cachedPages.size());
        // Regression guard: uncached 25-page traversal would invoke 12,500 drawable measurements.
        assertEquals(500, fixture.totalDrawableMeasurements());

        // Compare every single page field-for-field against an uncached baseline.
        fixture.resetCounters();
        for (int p = 1; p <= 25; p++) {
            final Map<String, Object> args = new LinkedHashMap<>();
            args.put("includeArtMeshes", true);
            args.put("includeDeformers", true);
            args.put("page", p);
            args.put("pageSize", 32);
            if (p > 1) {
                args.put("expectedState", anchor);
            }
            final Map<String, Object> uncachedPage = structured(uncachedTools.call(McpSpatialSummaryDomain.READ, args));
            assertEquals(uncachedPage, cachedPages.get(p - 1), "Mismatch on page " + p);
        }
        // Confirm uncached baseline indeed performs 12,500 drawable measurements across 25 pages.
        assertEquals(12_500, fixture.totalDrawableMeasurements());
    }

    @Test
    void realtimeParameterValueChangeInvalidatesCacheWithoutHistoryRevisionBump() {
        final InstrumentedModelFixture fixture = new InstrumentedModelFixture(6, 2, 1, 1);
        final McpSpatialSummaryDomain domain =
                new McpSpatialSummaryDomain(new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context);
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> first = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("includeArtMeshes", true, "page", 1, "pageSize", 4)));
        assertEquals(Boolean.TRUE, first.get("ok"));
        assertEquals(6, fixture.totalDrawableMeasurements());
        final Map<String, Object> anchor = object(first.get("snapshotState"));
        final double initialMaxX = ((Number) object(first.get("modelBounds")).get("maxX")).doubleValue();

        // Same revision + same parameter value -> cache hit.
        final Map<String, Object> second = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of("includeArtMeshes", true, "page", 2, "pageSize", 4, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, second.get("ok"));
        assertEquals(6, fixture.totalDrawableMeasurements());

        // Mutate live parameter value WITHOUT changing documentId, modelId, historyGeneration, or historyRevision.
        fixture.paramShift.set(125.0F);
        final Map<String, Object> afterParamChange = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of("includeArtMeshes", true, "page", 1, "pageSize", 4, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, afterParamChange.get("ok"));
        assertEquals(12, fixture.totalDrawableMeasurements(), "Parameter change must trigger recomputation");
        final double shiftedMaxX =
                ((Number) object(afterParamChange.get("modelBounds")).get("maxX")).doubleValue();
        assertNotEquals(initialMaxX, shiftedMaxX);
        assertEquals(initialMaxX + 125.0, shiftedMaxX, 1e-4);

        // Returning parameter to original value hits the previously cached snapshot in LRU.
        fixture.paramShift.set(0.0F);
        final Map<String, Object> reverted = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of("includeArtMeshes", true, "page", 1, "pageSize", 4, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, reverted.get("ok"));
        assertEquals(12, fixture.totalDrawableMeasurements(), "Reverting parameter should hit LRU cache");
        assertEquals(initialMaxX, ((Number) object(reverted.get("modelBounds")).get("maxX")).doubleValue(), 1e-4);
    }

    @Test
    void sameRevisionReusesSnapshotAcrossFiltersAndSeparatesIncludeBindings() {
        final InstrumentedModelFixture fixture = new InstrumentedModelFixture(8, 4, 2, 2);
        final McpSpatialSummaryDomain domain =
                new McpSpatialSummaryDomain(new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context);
        final McpToolCatalog tools = domain.tools();

        // Initial call with default includeArtMeshes=false still populates the full model-level snapshot.
        final Map<String, Object> partsOnly =
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 1, "pageSize", 4)));
        assertEquals(Boolean.TRUE, partsOnly.get("ok"));
        assertEquals(8, fixture.totalDrawableMeasurements());
        final Map<String, Object> anchor = object(partsOnly.get("snapshotState"));

        // Switching includeArtMeshes, includeDeformers, partIds, contains, nameContains, pageSize reuses snapshot.
        final Map<String, Object> withMeshes = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of("includeArtMeshes", true, "includeDeformers", false, "pageSize", 16, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, withMeshes.get("ok"));
        assertEquals(8, list(withMeshes.get("artMeshes")).size());
        assertEquals(0, list(withMeshes.get("deformers")).size());
        assertEquals(8, fixture.totalDrawableMeasurements());

        final Map<String, Object> filteredByPart = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of(
                        "includeArtMeshes",
                        true,
                        "partIds",
                        List.of("Part_0"),
                        "nameContains",
                        "Mesh_0",
                        "expectedState",
                        anchor)));
        assertEquals(Boolean.TRUE, filteredByPart.get("ok"));
        assertEquals(8, fixture.totalDrawableMeasurements());
        assertEquals(1, domain.cacheSizeForTests());

        // Switching includeBindings=true keys a separate cache entry with parameterIds populated.
        final Map<String, Object> withBindings = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of("includeArtMeshes", true, "includeBindings", true, "page", 1, "pageSize", 4)));
        assertEquals(Boolean.TRUE, withBindings.get("ok"));
        assertEquals(16, fixture.totalDrawableMeasurements());
        assertEquals(2, domain.cacheSizeForTests());
        final Map<String, Object> firstMesh =
                object(list(withBindings.get("artMeshes")).get(0));
        assertEquals(List.of("ParamShift"), firstMesh.get("parameterIds"));

        // Second page with includeBindings=true hits that cached entry.
        final Map<String, Object> withBindingsPage2 = structured(tools.call(
                McpSpatialSummaryDomain.READ,
                Map.of(
                        "includeArtMeshes",
                        true,
                        "includeBindings",
                        true,
                        "page",
                        2,
                        "pageSize",
                        4,
                        "expectedState",
                        anchor)));
        assertEquals(Boolean.TRUE, withBindingsPage2.get("ok"));
        assertEquals(16, fixture.totalDrawableMeasurements());
    }

    @Test
    void staleStateHistoryUnavailableAndParameterReadFailureFallbackWorkAsExpected() {
        final InstrumentedModelFixture fixture = new InstrumentedModelFixture(4, 2, 1, 1);
        final McpSpatialSummaryDomain domain =
                new McpSpatialSummaryDomain(new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context);
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> page1 =
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 1, "pageSize", 2)));
        final Map<String, Object> anchor = object(page1.get("snapshotState"));
        assertEquals(1, domain.cacheSizeForTests());

        // Revision change -> STALE_STATE
        fixture.revision.set(11L);
        final Map<String, Object> staleRev = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, staleRev.get("ok"));
        assertEquals("STALE_STATE", staleRev.get("error"));

        // History unavailable -> HISTORY_UNAVAILABLE when expectedState is present
        fixture.revision.set(10L);
        fixture.historyUnavailable.set(true);
        final Map<String, Object> historyUnavailable = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, historyUnavailable.get("ok"));
        assertEquals("HISTORY_UNAVAILABLE", historyUnavailable.get("error"));
        fixture.historyUnavailable.set(false);

        // Parameter read failure -> bypasses cache read & write, computes live without failing.
        domain.clearCache();
        fixture.resetCounters();
        fixture.parametersUnavailable.set(true);
        final Map<String, Object> fallback1 =
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 1, "pageSize", 2)));
        final Map<String, Object> fallback2 =
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2)));
        assertEquals(Boolean.TRUE, fallback1.get("ok"));
        assertEquals(Boolean.TRUE, fallback2.get("ok"));
        assertEquals(0, domain.cacheSizeForTests(), "Cache must not be written when parameter fingerprint fails");
        assertEquals(8, fixture.totalDrawableMeasurements(), "Both calls must fall back to live computation");
    }

    @Test
    void boundedLruEvictionAndDocumentLifecycleClearWorkSynchronously() {
        final InstrumentedModelFixture fixture = new InstrumentedModelFixture(4, 2, 1, 1);
        final McpSpatialSummaryDomain domain = new McpSpatialSummaryDomain(
                new McpExecutionBridge(FakeDirectUiScheduler.direct()), fixture::context, 2);
        final McpToolCatalog tools = domain.tools();

        // Populate key A (rev 1) and key B (rev 2).
        fixture.revision.set(1L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        fixture.revision.set(2L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        assertEquals(2, domain.cacheSizeForTests());
        assertEquals(8, fixture.totalDrawableMeasurements());

        // Access key A (rev 1) so key B (rev 2) becomes least recently used.
        fixture.revision.set(1L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        assertEquals(8, fixture.totalDrawableMeasurements(), "Key A should hit cache");

        // Insert key C (rev 3) -> evicts key B (rev 2), retains key A (rev 1).
        fixture.revision.set(3L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        assertEquals(2, domain.cacheSizeForTests());
        assertEquals(12, fixture.totalDrawableMeasurements());

        // Key A is still cached; key B was evicted.
        fixture.revision.set(1L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        assertEquals(12, fixture.totalDrawableMeasurements(), "Key A should still be cached");
        fixture.revision.set(2L);
        assertEquals(
                Boolean.TRUE,
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of())).get("ok"));
        assertEquals(16, fixture.totalDrawableMeasurements(), "Key B should have been evicted");

        // SAVE and failed lifecycle events do NOT clear cache.
        domain.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SAVE,
                true,
                Optional.of("Doc1"),
                Optional.of(DocumentKind.MODEL)));
        domain.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                false,
                Optional.of("Doc1"),
                Optional.of(DocumentKind.MODEL)));
        assertEquals(2, domain.cacheSizeForTests());

        // Succeeded CLOSE / SWITCH_ACTIVE clears cache immediately.
        domain.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("Doc1"),
                Optional.of(DocumentKind.MODEL)));
        assertEquals(0, domain.cacheSizeForTests());
    }

    @Test
    void computeAncestorsByPartHandlesCyclesDanglingParentsAndDeepTreesSafely() {
        final Map<String, String> parentMap = new LinkedHashMap<>();
        // Self-cycle: Self -> Self
        parentMap.put("Self", "Self");
        // 2-cycle: CycleA -> CycleB -> CycleA, plus prefix Prefix -> CycleA
        parentMap.put("CycleA", "CycleB");
        parentMap.put("CycleB", "CycleA");
        parentMap.put("Prefix", "CycleA");
        // Dangling parent reference
        parentMap.put("Orphan", "MissingPart");
        // Deep chain of 500 parts: Deep_0 (root) <- Deep_1 <- ... <- Deep_499
        parentMap.put("Deep_0", null);
        for (int i = 1; i < 500; i++) {
            parentMap.put("Deep_" + i, "Deep_" + (i - 1));
        }

        final Map<String, List<String>> ancestors = McpSpatialSummaryDomain.computeAncestorsByPart(parentMap);

        assertEquals(List.of("Self"), ancestors.get("Self"));
        assertEquals(List.of("CycleA", "CycleB"), ancestors.get("CycleA"));
        assertEquals(List.of("CycleB", "CycleA"), ancestors.get("CycleB"));
        assertEquals(List.of("Prefix", "CycleA", "CycleB"), ancestors.get("Prefix"));
        assertEquals(List.of("Orphan"), ancestors.get("Orphan"));
        assertFalse(ancestors.containsKey("MissingPart"));

        final List<String> deepest = ancestors.get("Deep_499");
        assertEquals(500, deepest.size());
        assertEquals("Deep_499", deepest.get(0));
        assertEquals("Deep_0", deepest.get(499));
    }

    @Test
    void cyclicPartHierarchyTerminatesAndAggregatesPartStatsCorrectly() {
        final Part partA = fakePart("PartA", "PartB");
        final Part partB = fakePart("PartB", "PartA");
        final Part partC = fakePart("PartC", "PartA");
        final Drawable mesh = fakeDrawable(
                "MeshC", "PartC", null, 500, () -> new float[] {10.0F, 20.0F, 30.0F, 40.0F}, new AtomicInteger());
        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "canvas" -> throw new UnsupportedOperationException();
            case "parts" -> proxy(Parts.class, (m, a) -> List.of(partA, partB, partC));
            case "drawables" -> proxy(Drawables.class, (m, a) -> List.of(mesh));
            case "warpDeformers" -> proxy(WarpDeformers.class, (m, a) -> List.of());
            case "rotationDeformers" -> proxy(RotationDeformers.class, (m, a) -> List.of());
            case "parameters" -> proxy(Parameters.class, (m, a) -> List.of());
            default -> throw new UnsupportedOperationException(name);
        });
        final McpSpatialSummaryDomain domain = new McpSpatialSummaryDomain(
                new McpExecutionBridge(FakeDirectUiScheduler.direct()),
                () -> new McpStoredAuthoringDomain.Context(
                        model,
                        Map.of(
                                "documentId",
                                "DocCycle",
                                "modelId",
                                "ModelCycle",
                                "historyGeneration",
                                1L,
                                "historyRevision",
                                1L,
                                "historyDocumentBinding",
                                "hd",
                                "historyManagerBinding",
                                "hm")));

        final Map<String, Object> result =
                structured(domain.tools().call(McpSpatialSummaryDomain.READ, Map.of("includeDeformers", false)));
        assertEquals(Boolean.TRUE, result.get("ok"));
        final List<?> parts = list(result.get("parts"));
        assertEquals(3, parts.size());

        final Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Object item : parts) {
            final Map<String, Object> row = object(item);
            byId.put((String) row.get("id"), row);
        }
        assertEquals(1, ((Number) byId.get("PartC").get("directArtMeshCount")).intValue());
        assertEquals(1, ((Number) byId.get("PartC").get("totalArtMeshCount")).intValue());
        assertEquals(0, ((Number) byId.get("PartA").get("directArtMeshCount")).intValue());
        assertEquals(1, ((Number) byId.get("PartA").get("totalArtMeshCount")).intValue());
        assertEquals(0, ((Number) byId.get("PartB").get("directArtMeshCount")).intValue());
        assertEquals(1, ((Number) byId.get("PartB").get("totalArtMeshCount")).intValue());
        assertTrue(byId.get("PartB").get("bounds") instanceof Map<?, ?>);
    }

    private static final class InstrumentedModelFixture {
        final AtomicReference<String> docId = new AtomicReference<>("DocBench");
        final AtomicReference<String> modelId = new AtomicReference<>("ModelBench");
        final AtomicLong generation = new AtomicLong(1L);
        final AtomicLong revision = new AtomicLong(10L);
        final AtomicReference<Float> paramShift = new AtomicReference<>(0.0F);
        final AtomicBoolean historyUnavailable = new AtomicBoolean(false);
        final AtomicBoolean parametersUnavailable = new AtomicBoolean(false);

        final AtomicInteger evaluationSnapshotCalls = new AtomicInteger();
        final AtomicInteger vertexPositionCalls = new AtomicInteger();
        final AtomicInteger warpGridCalls = new AtomicInteger();
        final AtomicInteger rotationFormCalls = new AtomicInteger();

        private final CubismModel model;

        InstrumentedModelFixture(
                final int drawableCount, final int partCount, final int warpCount, final int rotationCount) {
            final List<Part> parts = new ArrayList<>(partCount);
            for (int i = 0; i < partCount; i++) {
                final String parentId = i == 0 ? null : "Part_" + ((i - 1) / 3);
                parts.add(fakePart("Part_" + i, parentId));
            }

            final List<WarpDeformer> warps = new ArrayList<>(warpCount);
            for (int i = 0; i < warpCount; i++) {
                final int idx = i;
                final String id = "Warp_" + idx;
                final String parentDeformer = idx > 0 && idx % 5 == 0 ? "Warp_" + (idx - 1) : null;
                final String parentPart = parentDeformer == null ? "Part_" + (idx % partCount) : null;
                warps.add(proxy(WarpDeformer.class, (m, a) -> switch (m) {
                    case "id" -> new DeformerId(id);
                    case "name" -> "Warp Name " + idx;
                    case "parentDeformerId" ->
                        Optional.ofNullable(parentDeformer).map(DeformerId::new);
                    case "parentPartId" -> Optional.ofNullable(parentPart).map(PartId::new);
                    case "parameterIds" -> List.of(new ParameterId("ParamShift"));
                    case "grid" -> {
                        warpGridCalls.incrementAndGet();
                        final float base = idx * 10.0F;
                        yield new WarpGrid(
                                1,
                                1,
                                false,
                                List.of(
                                        new Point2(base, base),
                                        new Point2(base + 5.0F, base),
                                        new Point2(base, base + 5.0F),
                                        new Point2(base + 5.0F, base + 5.0F)));
                    }
                    default -> throw new UnsupportedOperationException(m);
                }));
            }

            final List<RotationDeformer> rotations = new ArrayList<>(rotationCount);
            for (int i = 0; i < rotationCount; i++) {
                final int idx = i;
                final String id = "Rot_" + idx;
                final String parentPart = "Part_" + (idx % partCount);
                rotations.add(proxy(RotationDeformer.class, (m, a) -> switch (m) {
                    case "id" -> new DeformerId(id);
                    case "name" -> "Rotation Name " + idx;
                    case "parentDeformerId" -> Optional.empty();
                    case "parentPartId" -> Optional.of(new PartId(parentPart));
                    case "parameterIds" -> List.of(new ParameterId("ParamShift"));
                    case "form" -> {
                        rotationFormCalls.incrementAndGet();
                        yield new RotationDeformerForm(idx * 1.5F, idx * 2.0F, idx * 3.0F, 1.0F, false, false);
                    }
                    default -> throw new UnsupportedOperationException(m);
                }));
            }

            final List<Drawable> drawables = new ArrayList<>(drawableCount);
            for (int i = 0; i < drawableCount; i++) {
                final int idx = i;
                final String id = "Mesh_" + idx;
                final String partId = "Part_" + (idx % partCount);
                final boolean nested = (idx % 2 == 0) && warpCount > 0;
                final String parentDeformerId = nested ? "Warp_" + (idx % warpCount) : null;
                drawables.add(proxy(Drawable.class, (m, a) -> switch (m) {
                    case "id" -> new ArtMeshId(id);
                    case "name" -> "Mesh Name " + idx;
                    case "parentPartId" -> Optional.of(new PartId(partId));
                    case "parentDeformerId" ->
                        Optional.ofNullable(parentDeformerId).map(DeformerId::new);
                    case "visible" -> true;
                    case "drawOrder" -> 100 + idx;
                    case "getOpacity" -> 1.0F;
                    case "parameterIds" -> List.of(new ParameterId("ParamShift"));
                    case "evaluationSnapshot" -> {
                        evaluationSnapshotCalls.incrementAndGet();
                        final float shift = paramShift.get();
                        final float base = idx * 2.0F + shift;
                        final var form = new ArtMeshEvaluationSnapshot.Form(
                                List.of(new Point2(base, base), new Point2(base + 10.0F, base + 20.0F)),
                                100 + idx,
                                "CANVAS",
                                true);
                        final var emptyParams = new ArtMeshEvaluationSnapshot.ParameterState(1, List.of());
                        yield new ArtMeshEvaluationSnapshot(
                                new ArtMeshId(id), "guid-" + id, Optional.of(form), emptyParams, emptyParams, 1L);
                    }
                    case "vertexPositions" -> {
                        vertexPositionCalls.incrementAndGet();
                        final float shift = paramShift.get();
                        final float base = idx * 2.0F + shift;
                        yield floatSequence(base, base, base + 10.0F, base + 20.0F);
                    }
                    default -> throw new UnsupportedOperationException(m);
                }));
            }

            final Parameter shiftParam = proxy(Parameter.class, (m, a) -> switch (m) {
                case "id" -> new ParameterId("ParamShift");
                case "getValue" -> paramShift.get();
                default -> throw new UnsupportedOperationException(m);
            });
            final Canvas canvas = proxy(Canvas.class, (m, a) -> switch (m) {
                case "widthPixels" -> 2048.0F;
                case "heightPixels" -> 2048.0F;
                case "pixelsPerUnit" -> 1000.0F;
                case "originXPixels" -> 1024.0F;
                case "originYPixels" -> 1024.0F;
                default -> throw new UnsupportedOperationException(m);
            });

            this.model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "canvas" -> canvas;
                case "parts" -> proxy(Parts.class, (m, a) -> parts);
                case "drawables" -> proxy(Drawables.class, (m, a) -> drawables);
                case "warpDeformers" -> proxy(WarpDeformers.class, (m, a) -> warps);
                case "rotationDeformers" -> proxy(RotationDeformers.class, (m, a) -> rotations);
                case "parameters" -> {
                    if (parametersUnavailable.get()) {
                        throw new UnsupportedOperationException("parameters unavailable");
                    }
                    yield proxy(Parameters.class, (m, a) -> List.of(shiftParam));
                }
                default -> throw new UnsupportedOperationException(name);
            });
        }

        McpStoredAuthoringDomain.Context context() {
            if (historyUnavailable.get()) {
                throw new UnsupportedOperationException("No history identity");
            }
            return new McpStoredAuthoringDomain.Context(
                    model,
                    Map.of(
                            "documentId",
                            docId.get(),
                            "modelId",
                            modelId.get(),
                            "historyGeneration",
                            generation.get(),
                            "historyRevision",
                            revision.get(),
                            "historyDocumentBinding",
                            "hd",
                            "historyManagerBinding",
                            "hm"));
        }

        int totalDrawableMeasurements() {
            return evaluationSnapshotCalls.get() + vertexPositionCalls.get();
        }

        void resetCounters() {
            evaluationSnapshotCalls.set(0);
            vertexPositionCalls.set(0);
            warpGridCalls.set(0);
            rotationFormCalls.set(0);
        }
    }

    private static Part fakePart(final String id, final String parentId) {
        return proxy(Part.class, (m, a) -> switch (m) {
            case "id" -> new PartId(id);
            case "name" -> id;
            case "parentId" -> Optional.ofNullable(parentId).map(PartId::new);
            case "visible" -> true;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Drawable fakeDrawable(
            final String id,
            final String partId,
            final String parentDeformerId,
            final int drawOrder,
            final java.util.function.Supplier<float[]> vertices,
            final AtomicInteger calls) {
        return proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "parentPartId" -> Optional.ofNullable(partId).map(PartId::new);
            case "parentDeformerId" -> Optional.ofNullable(parentDeformerId).map(DeformerId::new);
            case "visible" -> true;
            case "drawOrder" -> drawOrder;
            case "getOpacity" -> 1.0F;
            case "vertexPositions" -> {
                calls.incrementAndGet();
                yield floatSequence(vertices.get());
            }
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static FloatSequence floatSequence(final float... values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(final int index) {
                return values[index];
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, method, args) -> {
            final String name = method.getName();
            if ("equals".equals(name)) return p == args[0];
            if ("hashCode".equals(name)) return System.identityHashCode(p);
            if ("toString".equals(name)) return type.getSimpleName() + "@proxy";
            return handler.apply(name, args);
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    private static List<?> list(final Object value) {
        return (List<?>) value;
    }
}
