package dev.turboism.plugin.mcp.domain.validation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.McpLandmarkThreeAxisPlanTest;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.keyform.McpMeshRigPlan;
import dev.turboism.plugin.mcp.domain.keyform.McpMeshRigPlanTest;
import dev.turboism.plugin.mcp.domain.keyform.McpWarpRigPlanTest;
import dev.turboism.plugin.mcp.geometry.McpGeometryQualityTest;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryQuality;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

class McpGeometryValidationDomainTest {
    @Test
    void threeAxisMeshPlanCanBeDiagnosedWithoutChangingStoredSnapshot() {
        var b = McpLandmarkThreeAxisPlanTest.mesh(McpLandmarkThreeAxisPlanTest.grid(3, 3));
        var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("mesh"),
                b.sourceGuid(),
                b.sourceGeometry(),
                b.axes(),
                b.cells(),
                b.forms(),
                b.morphKeys());
        var edits = McpMeshRigPlan.edits(
                snapshot, McpLandmarkThreeAxisPlanTest.axes(3), McpLandmarkThreeAxisPlanTest.allCorners());
        var f = new Fixture();
        f.replaceLive(snapshot);
        f.args.put("referenceFormGuid", "default");
        f.args.put(
                "formGuids", edits.stream().map(e -> (String) e.get("formGuid")).toList());
        f.args.put("proposedEdits", edits);
        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(26, result.get("proposedEditCount"));
        assertEquals(true, result.get("analysisComplete"));
        assertEquals(snapshot, f.live);
        assertEquals(2, f.reads);
    }

    @Test
    void successfulReadChecksFullNativeStateTwiceAndReportsLimitedScope() {
        var f = new Fixture();
        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(2, f.reads);
        assertEquals("NO_FINDINGS_FOR_IMPLEMENTED_CHECKS", result.get("verdict"));
        assertTrue(((List<?>) result.get("notImplementedChecks")).contains("VISUAL_ART_QUALITY"));
        assertEquals(true, result.get("comparisonComplete"));
        assertEquals(
                McpOperationEffect.READ,
                f.tools.registration(McpGeometryValidationDomain.VALIDATE).effect());
        assertTrue(f.tools.registration(McpGeometryValidationDomain.VALIDATE).transactionEligible());
    }

    @Test
    void nativeChangeAtSameHistoryRevisionIsStale() {
        var f = new Fixture();
        f.live = McpGeometryQualityTest.mesh(
                McpGeometryQualityTest.UNIT,
                McpGeometryQualityTest.TRI,
                McpGeometryQualityTest.UNIT,
                McpGeometryQualityTest.points(0, 0, 2, 0, 0, 1));
        error(f.call(), "STALE_STATE");
        assertEquals(1, f.reads);
    }

    @Test
    void postAnalysisReadRejectsUnrecordedNativeChange() {
        var f = new Fixture();
        f.changeOnSecondRead = true;
        error(f.call(), "STALE_STATE");
        assertEquals(2, f.reads);
    }

    @Test
    void documentHistoryParentAndSourceIdentityAreChecked() {
        var f = new Fixture();
        f.binding.put("documentId", "other");
        error(f.call(), "STALE_STATE");
        f = new Fixture();
        f.binding.put("historyRevision", 2L);
        error(f.call(), "STALE_STATE");
        f = new Fixture();
        f.parent = Optional.of(new PartId("new-parent"));
        error(f.call(), "STALE_STATE");
        f = new Fixture();
        var b = f.live;
        f.live = new ArtMeshAuthoringSnapshot(
                b.artMeshId(), "recreated-source", b.sourceGeometry(), b.axes(), b.cells(), b.forms(), b.morphKeys());
        error(f.call(), "STALE_STATE");
    }

    @Test
    void sessionsExpiryAndUnknownTokensDoNotProduceVerdicts() {
        var f = new Fixture();
        error(McpRequestRegistry.inSession("other", f::call), "NOT_FOUND");
        f.now = McpAuthoringSnapshotStore.TTL_NANOS;
        error(f.call(), "NOT_FOUND");
    }

    @Test
    void readFailuresFailClosedWithoutNativeExceptionDetails() {
        var f = new Fixture();
        f.failure = new SecurityException("secret native path");
        error(f.call(), "PERMISSION_DENIED");
        f = new Fixture();
        f.failure = new UnsupportedOperationException("secret native path");
        error(f.call(), "UNAVAILABLE");
        f = new Fixture();
        f.failure = new IllegalStateException("secret native path");
        error(f.call(), "READ_FAILED");
    }

    @Test
    void sourceOnlyClosedSchemaAndMissingFormsAreValidated() {
        var f = new Fixture();
        f.args.put("includeSource", true);
        f.args.put("formGuids", List.of());
        f.args.put("referenceFormGuid", null);
        assertEquals(true, f.call().get("ok"));
        f.args.put("unexpected", true);
        assertThrows(IllegalArgumentException.class, f::call);
        f = new Fixture();
        f.args.put("referenceFormGuid", "missing");
        error(f.call(), "NOT_FOUND");
        f = new Fixture();
        f.args.put("referenceFormGuid", null);
        error(f.call(), "INVALID_ARGUMENT");
    }

    @Test
    void hostConflictPolygonsReportsPerDrawableCountsAndSupportsZeroFiltering() {
        var f = new Fixture();
        f.conflictReport = new HostConflictPolygonReport(
                true,
                3,
                List.of(
                        new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh0"), 0),
                        new DrawableConflictPolygonCount(new ArtMeshId("ArtMesh1"), 3)));

        var all = f.callConflictPolygons(Map.of("includeZeroCounts", true));
        assertEquals(true, all.get("ok"), all.toString());
        assertEquals(true, all.get("hasConflictPolygons"));
        assertEquals(3, all.get("totalConflictPolygonCount"));
        assertEquals(2, ((List<?>) all.get("drawables")).size());
        assertEquals(
                McpOperationEffect.READ,
                f.tools
                        .registration(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS)
                        .effect());
        assertTrue(f.tools
                .registration(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS)
                .transactionEligible());

        var filtered = f.callConflictPolygons(Map.of("includeZeroCounts", false));
        assertEquals(true, filtered.get("ok"), filtered.toString());
        assertEquals(1, ((List<?>) filtered.get("drawables")).size());
        assertEquals("ArtMesh1", ((Map<?, ?>) ((List<?>) filtered.get("drawables")).get(0)).get("drawableId"));
        assertEquals(3, ((Map<?, ?>) ((List<?>) filtered.get("drawables")).get(0)).get("conflictPolygonCount"));
    }

    @Test
    void hostConflictPolygonsReturnsUnsupportedVersionOnPre53AndPermissionDeniedOnSecurityFailure() {
        var f = new Fixture();
        f.conflictFailure = new UnsupportedOperationException("requires Cubism 5.3.00");
        error(f.callConflictPolygons(Map.of()), "UNSUPPORTED_VERSION");

        f = new Fixture();
        f.conflictFailure = new SecurityException("secret native path");
        error(f.callConflictPolygons(Map.of()), "PERMISSION_DENIED");
    }

    @Test
    void hostConflictPolygonsSupportsBoundedVerticesAndHighlightReadWhileStayingReadOnly() {
        var f = new Fixture();
        var tri = List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f));
        f.conflictDiagnosticReport = HostConflictPolygonDiagnosticReport.fromDrawables(
                List.of(new DrawableConflictPolygonDiagnostic(new ArtMeshId("ArtMesh1"), 2, tri, 6, true)));
        f.highlightState = new HostConflictPolygonHighlightState(true, new Color(1f, 0f, 1f, 0.8f));

        var result = f.callConflictPolygons(Map.of(
                "includeVertices",
                true,
                "includeHighlightState",
                true,
                "drawableIds",
                List.of("ArtMesh1"),
                "maxVerticesPerDrawable",
                3,
                "maxTotalVertices",
                6));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(true, result.get("verticesTruncated"));
        assertEquals("xy_triangle_list", result.get("vertexCoordinateLayout"));
        var highlight = (Map<?, ?>) result.get("highlight");
        assertEquals(true, highlight.get("enabled"));
        var drawables = (List<?>) result.get("drawables");
        assertEquals(1, drawables.size());
        var row = (Map<?, ?>) drawables.get(0);
        assertEquals("ArtMesh1", row.get("drawableId"));
        assertEquals(6, row.get("totalVertexCount"));
        assertEquals(true, row.get("verticesTruncated"));
        assertEquals(3, ((List<?>) row.get("vertices")).size());

        var readAnnotations = (Map<?, ?>) f.tools
                .registration(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS)
                .publicDefinition()
                .get("annotations");
        assertEquals(true, readAnnotations.get("readOnlyHint"));
    }

    @Test
    void hostConflictPolygonsControlHandlesUpdateClearHighlightStaleAndUnsupportedVersion() {
        var f = new Fixture();
        var reg = f.tools.registration(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS_CONTROL);
        assertEquals(McpOperationEffect.EXTERNAL_SIDE_EFFECT, reg.effect());
        assertFalse(reg.transactionEligible());
        assertEquals(false, ((Map<?, ?>) reg.publicDefinition().get("annotations")).get("readOnlyHint"));

        var updated = f.callConflictPolygonsControl(Map.of("action", "update", "drawableIds", List.of("ArtMesh1")));
        assertEquals(true, updated.get("ok"), updated.toString());
        assertEquals(1, updated.get("affectedDrawableCount"));
        assertEquals("model_runtime_cache_non_undoable", updated.get("scope"));

        var cleared = f.callConflictPolygonsControl(Map.of("action", "clear"));
        assertEquals(true, cleared.get("ok"), cleared.toString());
        assertEquals(2, cleared.get("affectedDrawableCount"));

        var setHighlight = f.callConflictPolygonsControl(Map.of(
                "action",
                "set_highlight",
                "highlightEnabled",
                false,
                "highlightColor",
                Map.of("red", 0.25, "green", 0.5, "blue", 0.75, "alpha", 1.0)));
        assertEquals(true, setHighlight.get("ok"), setHighlight.toString());
        assertEquals("editor_global_non_undoable", setHighlight.get("scope"));
        assertEquals(false, ((Map<?, ?>) setHighlight.get("highlight")).get("enabled"));
        assertFalse(f.highlightState.enabled());

        // Partial highlight update preserves existing color
        var partial = f.callConflictPolygonsControl(Map.of("action", "set_highlight", "highlightEnabled", true));
        assertEquals(true, partial.get("ok"), partial.toString());
        assertTrue(f.highlightState.enabled());
        assertEquals(0.25f, f.highlightState.color().red());

        // Stale document binding rejected
        f.binding.put("documentId", "other-doc");
        error(f.callConflictPolygonsControl(Map.of("action", "update")), "STALE_STATE");

        // Pre-5.3 returns UNSUPPORTED_VERSION
        f = new Fixture();
        f.conflictFailure = new UnsupportedOperationException("requires Cubism 5.3.00");
        error(f.callConflictPolygonsControl(Map.of("action", "update")), "UNSUPPORTED_VERSION");
    }

    private static void error(Map<String, Object> result, String code) {
        assertEquals(false, result.get("ok"), result.toString());
        assertEquals(code, ((Map<?, ?>) result.get("error")).get("code"));
        assertFalse(result.containsKey("verdict"));
        assertFalse(result.toString().contains("secret native path"));
    }

    @Test
    void overlapPairAndCompletionStatisticsSurviveClosedOutputSchema() {
        var f = new Fixture();
        var points = McpGeometryQualityTest.points(0, 0, 4, 0, 0, 4, 1, 1, 2, 1, 1, 2);
        f.replaceLive(McpGeometryQualityTest.mesh(points, List.of(0, 1, 2, 3, 4, 5), points, points));
        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(true, result.get("analysisComplete"));
        assertEquals(true, result.get("intersectionCheckComplete"));
        var findings = (List<?>) result.get("findings");
        var pair = (Map<?, ?>) findings.stream()
                .filter(row -> "TRIANGLE_INTERIOR_OVERLAP".equals(((Map<?, ?>) row).get("code")))
                .findFirst()
                .orElseThrow();
        assertEquals(0, pair.get("triangleIndex"));
        assertEquals(1, pair.get("relatedTriangleIndex"));
        var stats = (Map<?, ?>) result.get("statistics");
        assertEquals(1L, stats.get("intersectionPairsTested"));
        assertTrue(((Number) stats.get("estimatedWork")).longValue() <= McpGeometryQuality.MAX_WORK);
        assertTrue(((List<?>) result.get("notImplementedChecks")).contains("TRIANGLE_BOUNDARY_CONTACTS"));
    }

    @Test
    void budgetLimitedOverlapIsIncompleteEvenThoughTheReadSucceeded() {
        var f = new Fixture();
        var indices = new ArrayList<Integer>();
        for (int i = 0; i < 800; i++) indices.addAll(McpGeometryQualityTest.TRI);
        f.replaceLive(McpGeometryQualityTest.mesh(
                McpGeometryQualityTest.UNIT, indices, McpGeometryQualityTest.UNIT, McpGeometryQualityTest.UNIT));
        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("INCOMPLETE", result.get("verdict"));
        assertEquals(false, result.get("analysisComplete"));
        assertEquals(false, result.get("comparisonComplete"));
        assertEquals(false, result.get("intersectionCheckComplete"));
        var stats = (Map<?, ?>) result.get("statistics");
        assertTrue(((Number) stats.get("intersectionPairsTested")).longValue() > 0);
        assertTrue(((Number) stats.get("estimatedWork")).longValue() <= McpGeometryQuality.MAX_WORK);
    }

    @Test
    void proposedPositionsAreCheckedWithoutMutatingLiveGeometry() {
        var f = new Fixture();
        var before = f.live;
        f.args.put("proposedEdits", List.of(proposed("target", 1, Collections.nCopies(3, new Point2(0, 0)))));
        var r = f.call();
        assertEquals(true, r.get("ok"), r.toString());
        assertEquals(1, r.get("proposedEditCount"));
        assertTrue(r.toString().contains("DEGENERATE_TRIANGLE"));
        assertEquals(before, f.live);
        assertEquals(2, f.reads);
    }

    @Test
    void proposalsRejectReferenceUnselectedWrongTupleAndNonPositionFields() {
        var f = new Fixture();
        f.args.put("proposedEdits", List.of(proposed("reference", 0, McpGeometryQualityTest.UNIT)));
        error(f.call(), "INVALID_ARGUMENT");
        f = new Fixture();
        f.args.put("formGuids", List.of("reference"));
        f.args.put("proposedEdits", List.of(proposed("target", 1, McpGeometryQualityTest.UNIT)));
        error(f.call(), "INVALID_ARGUMENT");
        f = new Fixture();
        f.args.put("proposedEdits", List.of(proposed("target", 0, McpGeometryQualityTest.UNIT)));
        error(f.call(), "INVALID_ARGUMENT");
        f = new Fixture();
        var extra = new LinkedHashMap<>(proposed("target", 1, McpGeometryQualityTest.UNIT));
        extra.put("drawOrder", 10);
        f.args.put("proposedEdits", List.of(extra));
        assertThrows(IllegalArgumentException.class, f::call);
    }

    @Test
    void actualMeshLandmarkPlanCanBeDiagnosedBeforeSeparateWrite() {
        var nativeMesh = McpMeshRigPlanTest.fromWarp(McpWarpRigPlanTest.snapshot(true));
        var mesh = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("mesh"),
                nativeMesh.sourceGuid(),
                nativeMesh.sourceGeometry(),
                nativeMesh.axes(),
                nativeMesh.cells(),
                nativeMesh.forms(),
                nativeMesh.morphKeys());
        var edits = McpMeshRigPlan.edits(mesh, McpWarpRigPlanTest.axes(true));
        var f = new Fixture();
        f.replaceLive(mesh);
        f.args.put("referenceFormGuid", "f1.0:0.0");
        f.args.put("formGuids", edits.stream().map(e -> e.get("formGuid")).toList());
        f.args.put("proposedEdits", edits);
        var r = f.call();
        assertEquals(true, r.get("ok"), r.toString());
        assertEquals(8, r.get("proposedEditCount"));
        assertEquals(mesh, f.live);
        assertEquals(2, f.reads);
    }

    @Test
    void includeTextureCoverageValidatesSourceUvAlphaAndReportsImplementedCheck() {
        var f = new Fixture();
        var quadPts = McpGeometryQualityTest.points(0, 0, 1, 0, 1, 1, 0, 1);
        var quadIdx = List.of(0, 1, 2, 0, 2, 3);
        f.replaceLive(McpGeometryQualityTest.mesh(quadPts, quadIdx, quadPts, quadPts));
        int[] solid = new int[16 * 16];
        Arrays.fill(solid, 0xFF4488CC);
        f.texturePixels = Optional.of(new TexturePixels(16, 16, solid));
        f.textureInput = Optional.of(new ArtMeshTextureInput(
                new ArtMeshId("mesh"),
                new ModelId("model"),
                1L,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId("img-1")),
                Optional.empty()));

        // Default (includeTextureCoverage omitted) preserves backward-compatible check lists
        var baseline = f.call();
        assertEquals(true, baseline.get("ok"), baseline.toString());
        assertFalse(((List<?>) baseline.get("implementedChecks")).contains("UV_ALPHA_COVERAGE"));
        assertTrue(((List<?>) baseline.get("notImplementedChecks")).contains("UV_AND_ATLAS_QUALITY"));
        assertFalse(((List<?>) baseline.get("notImplementedChecks")).contains("ATLAS_PACKING_QUALITY"));
        assertFalse(baseline.containsKey("textureCoverage"));

        f.args.put("includeTextureCoverage", true);

        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("NO_FINDINGS_FOR_IMPLEMENTED_CHECKS", result.get("verdict"));
        assertTrue(((List<?>) result.get("implementedChecks")).contains("UV_ALPHA_COVERAGE"));
        assertFalse(((List<?>) result.get("notImplementedChecks")).contains("UV_AND_ATLAS_QUALITY"));
        assertTrue(((List<?>) result.get("notImplementedChecks")).contains("ATLAS_PACKING_QUALITY"));
        var coverage = (Map<?, ?>) result.get("textureCoverage");
        assertNotNull(coverage);
        assertEquals("ANALYZED", coverage.get("status"));
        assertEquals("MODEL_IMAGE_FULL", coverage.get("coverageScope"));
        assertEquals(0, coverage.get("uncoveredOpaquePixels"));
        assertEquals(0, coverage.get("outOfBoundsTriangles"));
    }

    @Test
    void includeTextureCoverageDetectsUncoveredPixelsAndRejectsThresholdsWhenDisabled() {
        var f = new Fixture();
        int[] solid = new int[16 * 16];
        Arrays.fill(solid, 0xFFFF0000);
        f.texturePixels = Optional.of(new TexturePixels(16, 16, solid));
        f.args.put("includeTextureCoverage", true);
        f.args.put("textureCoverageThresholds", Map.of("alphaThreshold", 8, "maximumUncoveredOpaqueFraction", 0.01));

        var result = f.call();
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("FINDINGS", result.get("verdict"));
        var findings = (List<?>) result.get("findings");
        assertTrue(findings.stream().anyMatch(row -> "UNCOVERED_OPAQUE_PIXELS".equals(((Map<?, ?>) row).get("code"))));

        // Unavailable texture returns structured skipped status without breaking geometry checks
        f = new Fixture();
        f.texturePixels = Optional.empty();
        f.args.put("includeTextureCoverage", true);
        var unavailable = f.call();
        assertEquals(true, unavailable.get("ok"), unavailable.toString());
        assertEquals("NO_FINDINGS_FOR_IMPLEMENTED_CHECKS", unavailable.get("verdict"));
        assertEquals("TEXTURE_UNAVAILABLE", ((Map<?, ?>) unavailable.get("textureCoverage")).get("status"));

        // Passing textureCoverageThresholds without includeTextureCoverage=true is rejected
        f = new Fixture();
        f.args.put("textureCoverageThresholds", Map.of("alphaThreshold", 16));
        error(f.call(), "INVALID_ARGUMENT");
    }

    static Map<String, Object> proposed(String guid, int key, List<Point2> points) {
        return Map.of(
                "formGuid",
                guid,
                "coordinates",
                List.of(Map.of("parameterGuid", "axis", "value", key)),
                "positions",
                points.stream().map(p -> Map.of("x", p.x(), "y", p.y())).toList());
    }

    private static final class Fixture {
        long now;
        int reads;
        boolean changeOnSecondRead;
        RuntimeException failure;
        Optional<PartId> parent = Optional.empty();
        Optional<TexturePixels> texturePixels = Optional.empty();
        Optional<ArtMeshTextureInput> textureInput = Optional.empty();
        ArtMeshAuthoringSnapshot live = McpGeometryQualityTest.mesh(
                McpGeometryQualityTest.UNIT,
                McpGeometryQualityTest.TRI,
                McpGeometryQualityTest.UNIT,
                McpGeometryQualityTest.UNIT);
        public final Map<String, Object> binding = new LinkedHashMap<>(Map.of(
                "documentId",
                "doc",
                "modelId",
                "model",
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm",
                "historyGeneration",
                1L,
                "historyRevision",
                1L));
        final Drawable drawable = proxy(Drawable.class, (name, a) -> switch (name) {
            case "authoringSnapshot" -> {
                reads++;
                if (failure != null) throw failure;
                if (changeOnSecondRead && reads == 2)
                    yield McpGeometryQualityTest.mesh(
                            McpGeometryQualityTest.UNIT,
                            McpGeometryQualityTest.TRI,
                            McpGeometryQualityTest.UNIT,
                            McpGeometryQualityTest.points(0, 0, 3, 0, 0, 1));
                yield live;
            }
            case "id" -> new ArtMeshId("mesh");
            case "parentPartId" -> parent;
            case "parentDeformerId" -> Optional.empty();
            case "texturePixels" -> texturePixels;
            default -> throw new AssertionError("Read-only tool unexpectedly called " + name);
        });
        HostConflictPolygonReport conflictReport = new HostConflictPolygonReport(false, 0, List.of());
        HostConflictPolygonDiagnosticReport conflictDiagnosticReport =
                new HostConflictPolygonDiagnosticReport(false, 0, false, List.of());
        HostConflictPolygonHighlightState highlightState =
                new HostConflictPolygonHighlightState(true, new Color(1.0f, 0.0f, 1.0f, 0.8f));
        RuntimeException conflictFailure;
        final CubismModel model = proxy(CubismModel.class, (name, a) -> {
            if (name.equals("drawables"))
                return proxy(Drawables.class, (n, v) -> {
                    if (n.equals("find")) return drawable;
                    throw new AssertionError(n);
                });
            if (name.equals("textures"))
                return proxy(ModelTextures.class, (n, v) -> {
                    if (n.equals("textureInput")) return textureInput;
                    throw new AssertionError(n);
                });
            if (name.equals("hostConflictPolygons")) {
                if (conflictFailure != null) throw conflictFailure;
                if (a != null && a.length == 1 && a[0] instanceof HostConflictPolygonQuery) {
                    return conflictDiagnosticReport;
                }
                return conflictReport;
            }
            if (name.equals("hostConflictPolygonHighlight")) {
                if (conflictFailure != null) throw conflictFailure;
                return highlightState;
            }
            if (name.equals("updateHostConflictPolygons") || name.equals("clearHostConflictPolygons")) {
                if (conflictFailure != null) throw conflictFailure;
                List<?> ids = (List<?>) a[0];
                return ids.isEmpty() ? 2 : ids.size();
            }
            if (name.equals("setHostConflictPolygonHighlight")) {
                if (conflictFailure != null) throw conflictFailure;
                highlightState = new HostConflictPolygonHighlightState((Boolean) a[0], (Color) a[1]);
                return highlightState;
            }
            throw new AssertionError(name);
        });
        final McpAuthoringSnapshotStore store = new McpAuthoringSnapshotStore(() -> now);
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpToolCatalog tools = new McpGeometryValidationDomain(
                        store, execution, () -> new McpStoredAuthoringDomain.Context(model, Map.copyOf(binding)))
                .tools();
        public final Map<String, Object> args = new LinkedHashMap<>();

        void replaceLive(ArtMeshAuthoringSnapshot snapshot) {
            live = snapshot;
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "parent_space");
            row.put("parentPartId", null);
            row.put("parentDeformerId", null);
            var issued = store.put(
                    McpRequestRegistry.currentSessionId(),
                    binding,
                    "art_mesh",
                    "mesh",
                    "source",
                    live,
                    List.of(row),
                    1000);
            args.put("snapshotId", issued.snapshotId());
        }

        Fixture() {
            var row = new LinkedHashMap<String, Object>();
            row.put("kind", "parent_space");
            row.put("parentPartId", null);
            row.put("parentDeformerId", null);
            var entry = store.put(
                    McpRequestRegistry.currentSessionId(),
                    binding,
                    "art_mesh",
                    "mesh",
                    "source",
                    live,
                    List.of(row),
                    1000);
            args.putAll(Map.of(
                    "documentId",
                    "doc",
                    "modelId",
                    "model",
                    "objectId",
                    "mesh",
                    "snapshotId",
                    entry.snapshotId(),
                    "includeSource",
                    false,
                    "referenceFormGuid",
                    "reference",
                    "formGuids",
                    List.of("target"),
                    "thresholds",
                    Map.of(
                            "minimumAreaRatio",
                            1e-8,
                            "maximumEdgeStretch",
                            2,
                            "minimumEdgeCompression",
                            .5,
                            "maximumTriangleAspectRatio",
                            10),
                    "maxFindings",
                    200));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call() {
            return (Map<String, Object>)
                    tools.call(McpGeometryValidationDomain.VALIDATE, args).get("structuredContent");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> callConflictPolygons(Map<String, Object> extraArgs) {
            Map<String, Object> merged = new LinkedHashMap<>();
            merged.put("documentId", "doc");
            merged.put("modelId", "model");
            merged.putAll(extraArgs);
            return (Map<String, Object>) tools.call(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS, merged)
                    .get("structuredContent");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> callConflictPolygonsControl(Map<String, Object> extraArgs) {
            Map<String, Object> merged = new LinkedHashMap<>();
            merged.put("documentId", "doc");
            merged.put("modelId", "model");
            merged.putAll(extraArgs);
            return (Map<String, Object>) tools.call(McpGeometryValidationDomain.HOST_CONFLICT_POLYGONS_CONTROL, merged)
                    .get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> handler.apply(m.getName(), a));
    }
}
