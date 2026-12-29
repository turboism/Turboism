package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpPreCommitGeometryGateTest {

    @Test
    void detectsNewFlipAndEnforcesRejectionWhileValidatingSchema() {
        final var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-l", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-m", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-r", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));

        final var cleanForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f-l", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f-m", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f-r", quad(10f, 0f, 110f, 100f), 500, Optional.of(1f)));
        // Flip right keyform by swapping left/right X coordinates -> negative signed area.
        final var flippedForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f-l", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f-m", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f-r", quad(100f, 0f, 0f, 100f), 500, Optional.of(1f)));

        final var baseline = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, cleanForms))));
        final var candidate = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, flippedForms))));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        final var report = gate.evaluate(baseline, candidate, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(report.safe());
        assertEquals(2, report.newFlipCount());
        assertEquals(0, report.preexistingFlipCount());
        assertEquals(1, report.violations().size());
        assertEquals(
                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_FLIP,
                report.violations().get(0).reason());
        assertEquals("mesh-1", report.violations().get(0).targetId());
        assertEquals(List.of(0, 1), report.violations().get(0).triangleIndices());

        assertThrows(
                McpPreCommitGeometryGate.GeometrySafetyRejectedException.class,
                () -> McpPreCommitGeometryGate.enforceIfNeeded(report, McpPreCommitGeometryGate.Policy.ENFORCE));

        final Map<String, Object> fullMap = report.toMap();
        assertTrue(McpJsonSchema.validates(fullMap, McpPreCommitGeometryGate.safetyReportSchema()));
        assertTrue(dev.turboism.sdk.json.Json.stringify(fullMap).getBytes(StandardCharsets.UTF_8).length
                <= McpPreCommitGeometryGate.MAX_REPORT_BYTES);
    }

    @Test
    void detectsNewDegenerateAndNewCollapseSeparately() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));

        final var cleanForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)));
        // Zero-area degenerate (all vertices collinear on y=0).
        final var degenForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form(
                        "f1",
                        List.of(new Point2(0f, 0f), new Point2(100f, 0f), new Point2(100f, 0f), new Point2(0f, 0f)),
                        500,
                        Optional.of(1f)));
        // Area collapse (tiny non-zero quad 0.1x0.1 -> area ratio 1e-6 < default 0.05).
        final var collapseForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(0f, 0f, 0.1f, 0.1f), 500, Optional.of(1f)));

        final var baseline = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, cleanForms))));
        final var candDegen = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, degenForms))));
        final var candCollapse = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, collapseForms))));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        final var degenReport = gate.evaluate(baseline, candDegen, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(degenReport.safe());
        assertEquals(2, degenReport.newDegenerateCount());
        assertEquals(0, degenReport.newCollapseCount());
        assertEquals(
                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_DEGENERATE,
                degenReport.violations().get(0).reason());

        final var collapseReport =
                gate.evaluate(baseline, candCollapse, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(collapseReport.safe());
        assertEquals(0, collapseReport.newDegenerateCount());
        assertEquals(2, collapseReport.newCollapseCount());
        assertEquals(
                McpPreCommitGeometryGate.Reason.GEOMETRY_NEW_COLLAPSE,
                collapseReport.violations().get(0).reason());
    }

    @Test
    void detectsNewNonFiniteAndInvalidTopology() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var cleanForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)));

        final var baseline = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, cleanForms))));
        final var baseNode = baseline.drawables().get(0);

        final var nanNode = new McpSoftwarePoseEvaluator.DrawableNode(
                baseNode.id(),
                baseNode.guid(),
                baseNode.name(),
                baseNode.parentDeformerId(),
                baseNode.parentPartId(),
                baseNode.stableOrder(),
                baseNode.drawOrder(),
                baseNode.opacity(),
                baseNode.visibleInHierarchy(),
                baseNode.blendMode(),
                baseNode.multiplyColor(),
                baseNode.screenColor(),
                baseNode.maskIds(),
                baseNode.invertedMask(),
                baseNode.pixels(),
                baseNode.uvs(),
                baseNode.indices(),
                new float[] {Float.NaN, 0f, 100f, 0f, 100f, 100f, 0f, 100f},
                null,
                baseNode.axisInterpolations());
        final var candNan = new McpSoftwarePoseEvaluator.ModelPoseSnapshot(
                baseline.state(),
                baseline.initialParameters(),
                baseline.history(),
                baseline.canvasWidth(),
                baseline.canvasHeight(),
                baseline.viewport(),
                baseline.parametersById(),
                baseline.parameterGuidToId(),
                baseline.partsById(),
                baseline.deformersById(),
                List.of(nanNode),
                baseline.artPaths(),
                baseline.glues(),
                baseline.aliases(),
                baseline.referencedMaskIds(),
                baseline.diagnostics());

        final var badTopoNode = new McpSoftwarePoseEvaluator.DrawableNode(
                baseNode.id(),
                baseNode.guid(),
                baseNode.name(),
                baseNode.parentDeformerId(),
                baseNode.parentPartId(),
                baseNode.stableOrder(),
                baseNode.drawOrder(),
                baseNode.opacity(),
                baseNode.visibleInHierarchy(),
                baseNode.blendMode(),
                baseNode.multiplyColor(),
                baseNode.screenColor(),
                baseNode.maskIds(),
                baseNode.invertedMask(),
                baseNode.pixels(),
                baseNode.uvs(),
                new int[] {0, 1, 99, 0, 2, 3},
                baseNode.baselinePositions(),
                baseNode.authoringSnapshot(),
                baseNode.axisInterpolations());
        final var candBadTopo = new McpSoftwarePoseEvaluator.ModelPoseSnapshot(
                baseline.state(),
                baseline.initialParameters(),
                baseline.history(),
                baseline.canvasWidth(),
                baseline.canvasHeight(),
                baseline.viewport(),
                baseline.parametersById(),
                baseline.parameterGuidToId(),
                baseline.partsById(),
                baseline.deformersById(),
                List.of(badTopoNode),
                baseline.artPaths(),
                baseline.glues(),
                baseline.aliases(),
                baseline.referencedMaskIds(),
                baseline.diagnostics());

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        final var nanReport = gate.evaluate(baseline, candNan, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(nanReport.safe());
        assertTrue(nanReport.newNonFiniteCount() >= 1);
        assertEquals(
                McpPreCommitGeometryGate.Reason.GEOMETRY_NON_FINITE,
                nanReport.violations().get(0).reason());

        final var topoReport = gate.evaluate(baseline, candBadTopo, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(topoReport.safe());
        assertTrue(topoReport.newInvalidTopologyCount() > 0);
        assertEquals(
                McpPreCommitGeometryGate.Reason.GEOMETRY_INVALID_TOPOLOGY,
                topoReport.violations().get(0).reason());
    }

    @Test
    void preexistingDefectsDoNotBlockValidRepairsAndPopulatePreexistingCounts() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));

        // Baseline already has both triangles flipped at X=1.
        final var alreadyFlipped = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(100f, 0f, 0f, 100f), 500, Optional.of(1f)));
        // Candidate shifts slightly but still has the same 2 preexisting flips (no new defects).
        final var stillFlipped = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(105f, 0f, 5f, 100f), 500, Optional.of(1f)));

        final var baseline = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, alreadyFlipped))));
        final var candidate = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, stillFlipped))));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        final var report = gate.evaluate(baseline, candidate, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertTrue(report.safe(), "Preexisting defects must not block valid edits");
        assertEquals(0, report.newFlipCount());
        assertEquals(2, report.preexistingFlipCount());
        assertTrue(report.warnings().stream()
                .anyMatch(w -> McpPreCommitGeometryGate.WARNING_PREEXISTING_DEFECTS.equals(w.code())));
        assertDoesNotThrow(
                () -> McpPreCommitGeometryGate.enforceIfNeeded(report, McpPreCommitGeometryGate.Policy.ENFORCE));
    }

    @Test
    void warpDeformerEditExpandsToDescendantArtMeshesAndDetectsChildFlip() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var warpAxis =
                new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var warpCells = List.of(
                new WarpAuthoringSnapshot.Cell("w0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new WarpAuthoringSnapshot.Cell("w1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 1f))));

        final var cleanWarpForms = List.of(
                new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f)),
                new WarpAuthoringSnapshot.Form("w1", grid2x2(10f, 0f, 110f, 100f), Optional.of(1f)));
        // Inverted warp grid at X=1 folds child ArtMesh inside-out.
        final var flippedWarpForms = List.of(
                new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f)),
                new WarpAuthoringSnapshot.Form("w1", grid2x2(100f, 0f, 0f, 100f), Optional.of(1f)));

        final var childMesh = mockMesh(
                "child-mesh",
                "warp-1",
                List.of(),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form("m0", quad(20f, 20f, 80f, 80f), 500, Optional.of(1f))));
        final var baseline = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX),
                List.of(mockWarp("warp-1", null, List.of(warpAxis), warpCells, cleanWarpForms)),
                List.of(childMesh)));
        final var candidate = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX),
                List.of(mockWarp("warp-1", null, List.of(warpAxis), warpCells, flippedWarpForms)),
                List.of(childMesh)));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = McpGeometryScopeResolver.fromManageOperations(List.of(Map.of(
                "action",
                "adjust_warp",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp-1",
                "coordinates",
                Map.of("X", 1.0))));

        final var report = gate.evaluate(baseline, candidate, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertFalse(report.safe());
        assertTrue(report.affectedTargets().contains("child-mesh"));
        assertEquals(2, report.newFlipCount());
        assertEquals("child-mesh", report.violations().get(0).targetId());
    }

    @Test
    void boundedDistributedSamplingEmitsSamplingLimitWarningAndCoverageMetadata() {
        final var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f);
        final var paramY = mockParameter("Y", "guid-y", -1f, 1f, 0f);
        final var axisX = new ArtMeshAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, -0.5f, 0f, 0.5f, 1f));
        final var axisY = new ArtMeshAuthoringSnapshot.Axis(
                "guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, -0.5f, 0f, 0.5f, 1f));
        // 5x5 = 25 Cartesian coordinates; use a gate with maxCoordinateSamples=6.
        final List<ArtMeshAuthoringSnapshot.Cell> cells = new ArrayList<>();
        final List<ArtMeshAuthoringSnapshot.Form> forms = new ArrayList<>();
        int idx = 0;
        for (float xv : axisX.keys()) {
            for (float yv : axisY.keys()) {
                final String fg = "f-" + (idx++);
                cells.add(new ArtMeshAuthoringSnapshot.Cell(
                        fg,
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", xv),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", yv))));
                forms.add(new ArtMeshAuthoringSnapshot.Form(fg, quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)));
            }
        }
        final var snap = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX, paramY),
                List.of(),
                List.of(mockMesh("mesh-grid", null, List.of(axisX, axisY), cells, forms))));

        final var gate = new McpPreCommitGeometryGate(McpEvaluatedMeshQuality.Thresholds.defaults(), 16, 6, 32, 16);
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-grid"), Set.of(), Set.of(), List.of(), Set.of("X", "Y"), false);

        final var report = gate.evaluate(snap, snap, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertTrue(report.safe());
        assertTrue(report.coverage().sampled());
        assertEquals(6, report.coverage().checkedCoordinates());
        assertEquals(25, report.coverage().totalCoordinates());
        assertTrue(report.warnings().stream()
                .anyMatch(w -> McpPreCommitGeometryGate.WARNING_SAMPLING_LIMIT.equals(w.code())));
        assertTrue(McpJsonSchema.validates(report.toMap(), McpPreCommitGeometryGate.safetyReportSchema()));
    }

    @Test
    void warnOnlyPolicyRetainsFullReportWithoutThrowing() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var clean = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)));
        final var flipped = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(100f, 0f, 0f, 100f), 500, Optional.of(1f)));

        final var baseline = McpPreCommitGeometryGate.captureBaseline(
                mockModel(List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, clean))));
        final var candidate = McpPreCommitGeometryGate.captureBaseline(mockModel(
                List.of(paramX), List.of(), List.of(mockMesh("mesh-1", null, List.of(axisX), cells, flipped))));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        final var report = gate.evaluate(baseline, candidate, scope, McpPreCommitGeometryGate.Policy.WARN_ONLY);
        assertFalse(report.safe());
        assertEquals(McpPreCommitGeometryGate.Policy.WARN_ONLY, report.policy());
        assertEquals(2, report.newFlipCount());
        assertTrue(report.warnings().stream()
                .anyMatch(w -> McpPreCommitGeometryGate.WARNING_WARN_ONLY_BYPASS.equals(w.code())));
        assertDoesNotThrow(
                () -> McpPreCommitGeometryGate.enforceIfNeeded(report, McpPreCommitGeometryGate.Policy.WARN_ONLY));
        assertTrue(McpJsonSchema.validates(report.toMap(), McpPreCommitGeometryGate.safetyReportSchema()));
    }

    // ---- Test fixture helpers -----------------------------------------------

    private static List<Point2> quad(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1));
    }

    private static List<Point2> grid2x2(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x0, y1), new Point2(x1, y1));
    }

    private static Parameter mockParameter(
            final String id, final String guid, final float min, final float max, final float def) {
        return proxy(Parameter.class, (method, args) -> switch (method) {
            case "id" -> new ParameterId(id);
            case "name" -> id;
            case "getMinimumValue" -> min;
            case "getMaximumValue" -> max;
            case "getDefaultValue" -> def;
            case "getValue" -> def;
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static Drawable mockMesh(
            final String id,
            final String parentDeformerId,
            final List<ArtMeshAuthoringSnapshot.Axis> axes,
            final List<ArtMeshAuthoringSnapshot.Cell> cells,
            final List<ArtMeshAuthoringSnapshot.Form> forms) {
        return mockMeshWithIndices(id, parentDeformerId, axes, cells, forms, new int[] {0, 1, 2, 0, 2, 3});
    }

    private static Drawable mockMeshWithIndices(
            final String id,
            final String parentDeformerId,
            final List<ArtMeshAuthoringSnapshot.Axis> axes,
            final List<ArtMeshAuthoringSnapshot.Cell> cells,
            final List<ArtMeshAuthoringSnapshot.Form> forms,
            final int[] indices) {
        final List<Point2> defaultPts = forms.get(0).positions();
        final List<Integer> idxList = new ArrayList<>(indices.length);
        for (int idx : indices) {
            idxList.add(idx);
        }
        final var sourceGeometry = new ArtMeshGeometry(defaultPts, defaultPts, idxList);
        final var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId(id), id + "-guid", sourceGeometry, axes, cells, forms, List.of());
        final float[] flatPos = new float[defaultPts.size() * 2];
        for (int i = 0; i < defaultPts.size(); i++) {
            flatPos[i * 2] = defaultPts.get(i).x();
            flatPos[i * 2 + 1] = defaultPts.get(i).y();
        }
        return proxy(Drawable.class, (method, args) -> switch (method) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> Optional.empty();
            case "isVisible" -> true;
            case "getOpacity" -> 1.0f;
            case "getDrawOrder" -> 500;
            case "getVertexPositions" -> floats(flatPos);
            case "getTriangleIndices" -> ints(indices);
            case "authoringSnapshot" -> snapshot;
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static WarpDeformer mockWarp(
            final String id,
            final String parentDeformerId,
            final List<WarpAuthoringSnapshot.Axis> axes,
            final List<WarpAuthoringSnapshot.Cell> cells,
            final List<WarpAuthoringSnapshot.Form> forms) {
        final var snapshot =
                new WarpAuthoringSnapshot(new DeformerId(id), id + "-guid", 1, 1, false, axes, cells, forms);
        return proxy(WarpDeformer.class, (method, args) -> switch (method) {
            case "id" -> new DeformerId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> Optional.empty();
            case "isVisible" -> true;
            case "getOpacity" -> 1.0f;
            case "authoringSnapshot" -> snapshot;
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static CubismModel mockModel(
            final List<Parameter> parameters, final List<Deformer> deformers, final List<Drawable> meshes) {
        final var paramsProxy = proxy(Parameters.class, (m, a) -> switch (m) {
            case "all" -> parameters;
            default -> throw new UnsupportedOperationException(m);
        });
        final var drawablesProxy = proxy(Drawables.class, (m, a) -> switch (m) {
            case "all" -> List.copyOf(meshes);
            default -> throw new UnsupportedOperationException(m);
        });
        final var deformersProxy = proxy(Deformers.class, (m, a) -> switch (m) {
            case "all" -> deformers;
            default -> throw new UnsupportedOperationException(m);
        });
        final var partsProxy = proxy(Parts.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException(m);
        });
        final var gluesProxy = proxy(Glues.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException(m);
        });
        return proxy(CubismModel.class, (m, a) -> switch (m) {
            case "parameters" -> paramsProxy;
            case "drawables" -> drawablesProxy;
            case "deformers" -> deformersProxy;
            case "parts" -> partsProxy;
            case "glues" -> gluesProxy;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static FloatSequence floats(final float... values) {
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

    private static IntSequence ints(final int... values) {
        return new IntSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public int get(final int index) {
                return values[index];
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> type.getSimpleName();
                    default -> throw new UnsupportedOperationException(m.getName());
                };
            }
            return handler.apply(m.getName(), a);
        });
    }
}
