package dev.turboism.plugin.mcp.geometry.pose;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.common.McpTransactionGeometryGateSupport;
import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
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

    @Test
    void scopedCaptureMatchesFullModelAndSkipsUnrelatedArtMeshesAndDeformers() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell("f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var cleanForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(10f, 0f, 110f, 100f), 500, Optional.of(1f)));
        final var flippedForms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(0f, 0f, 100f, 100f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(100f, 0f, 0f, 100f), 500, Optional.of(1f)));

        final var unrelatedMeshHeavyReads = new AtomicInteger();
        final var unrelatedDeformerHeavyReads = new AtomicInteger();

        final var unrelatedMeshBase =
                countingMesh("mesh-unrelated", null, List.of(axisX), cells, cleanForms, unrelatedMeshHeavyReads);
        final var unrelatedMeshCand =
                countingMesh("mesh-unrelated", null, List.of(axisX), cells, cleanForms, unrelatedMeshHeavyReads);
        final var unrelatedWarpBase = countingWarp(
                "warp-unrelated",
                null,
                List.of(),
                List.of(),
                List.of(new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f))),
                unrelatedDeformerHeavyReads);
        final var unrelatedWarpCand = countingWarp(
                "warp-unrelated",
                null,
                List.of(),
                List.of(),
                List.of(new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f))),
                unrelatedDeformerHeavyReads);

        final var baseModel = mockModel(
                List.of(paramX),
                List.of(unrelatedWarpBase),
                List.of(mockMesh("mesh-1", null, List.of(axisX), cells, cleanForms), unrelatedMeshBase));
        final var candModel = mockModel(
                List.of(paramX),
                List.of(unrelatedWarpCand),
                List.of(mockMesh("mesh-1", null, List.of(axisX), cells, flippedForms), unrelatedMeshCand));

        final var gate = new McpPreCommitGeometryGate();
        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-1"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);

        // Scoped baseline + scoped candidate via evaluate(baseline, candidateModel, scope, policy).
        final var scopedBaseline = McpPreCommitGeometryGate.captureBaseline(baseModel, scope);
        assertEquals(1, scopedBaseline.drawables().size());
        assertEquals(2, McpGeometrySnapshotCapture.totalModelDrawables(scopedBaseline));
        assertEquals(0, unrelatedMeshHeavyReads.get(), "Unrelated ArtMesh must not be deep-read in scoped baseline");
        assertEquals(
                0, unrelatedDeformerHeavyReads.get(), "Unrelated Deformer must not be deep-read in scoped baseline");

        final var scopedEnforce =
                gate.evaluate(scopedBaseline, candModel, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        final var scopedWarnOnly =
                gate.evaluate(scopedBaseline, candModel, scope, McpPreCommitGeometryGate.Policy.WARN_ONLY);
        assertEquals(0, unrelatedMeshHeavyReads.get(), "Unrelated ArtMesh must not be deep-read in scoped candidate");
        assertEquals(
                0, unrelatedDeformerHeavyReads.get(), "Unrelated Deformer must not be deep-read in scoped candidate");

        // Compare against full-model baseline + candidate.
        final var fullBaseline = McpPreCommitGeometryGate.captureBaseline(baseModel);
        final var fullCandidate = McpPreCommitGeometryGate.captureBaseline(candModel);
        final var fullEnforce =
                gate.evaluate(fullBaseline, fullCandidate, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        final var fullWarnOnly =
                gate.evaluate(fullBaseline, fullCandidate, scope, McpPreCommitGeometryGate.Policy.WARN_ONLY);

        assertEquals(fullEnforce.toMap(), scopedEnforce.toMap());
        assertEquals(fullWarnOnly.toMap(), scopedWarnOnly.toMap());
        assertEquals("scoped", scopedEnforce.coverage().mode());
        assertEquals(1, scopedEnforce.coverage().checkedTargets());
        assertEquals(1, scopedEnforce.coverage().totalTargets());
        assertThrows(
                McpPreCommitGeometryGate.GeometrySafetyRejectedException.class,
                () -> McpPreCommitGeometryGate.enforceIfNeeded(scopedEnforce, McpPreCommitGeometryGate.Policy.ENFORCE));
        assertDoesNotThrow(() ->
                McpPreCommitGeometryGate.enforceIfNeeded(scopedWarnOnly, McpPreCommitGeometryGate.Policy.WARN_ONLY));
    }

    @Test
    void scopedCaptureIncludesAncestorDeformersAndDescendantMeshesWhileSkippingUnrelatedSubtree() {
        final var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f);
        final var warpAxis =
                new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        final var warpCells = List.of(
                new WarpAuthoringSnapshot.Cell("w0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new WarpAuthoringSnapshot.Cell("w1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var cleanWarpForms = List.of(
                new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f)),
                new WarpAuthoringSnapshot.Form("w1", grid2x2(10f, 0f, 110f, 100f), Optional.of(1f)));
        final var flippedWarpForms = List.of(
                new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f)),
                new WarpAuthoringSnapshot.Form("w1", grid2x2(100f, 0f, 0f, 100f), Optional.of(1f)));

        final var unrelatedReads = new AtomicInteger();
        final var ancestorRotReads = new AtomicInteger();
        final var rotRoot = countingRotation("rot-root", null, 15.0f, ancestorRotReads);
        final var rotUnrelated = countingRotation("rot-unrelated", null, 0.0f, unrelatedReads);
        final var warpUnrelated = countingWarp(
                "warp-unrelated",
                "rot-unrelated",
                List.of(),
                List.of(),
                List.of(new WarpAuthoringSnapshot.Form("u0", grid2x2(0f, 0f, 50f, 50f), Optional.of(1f))),
                unrelatedReads);
        final var childMesh = mockMesh(
                "child-mesh",
                "warp-parent",
                List.of(),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form("m0", quad(20f, 20f, 80f, 80f), 500, Optional.of(1f))));
        final var unrelatedMesh = countingMesh(
                "unrelated-mesh",
                "warp-unrelated",
                List.of(),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form("um0", quad(0f, 0f, 50f, 50f), 500, Optional.of(1f))),
                unrelatedReads);

        final var baseModel = mockModel(
                List.of(paramX),
                List.of(
                        rotRoot,
                        mockWarp("warp-parent", "rot-root", List.of(warpAxis), warpCells, cleanWarpForms),
                        rotUnrelated,
                        warpUnrelated),
                List.of(childMesh, unrelatedMesh));
        final var candModel = mockModel(
                List.of(paramX),
                List.of(
                        rotRoot,
                        mockWarp("warp-parent", "rot-root", List.of(warpAxis), warpCells, flippedWarpForms),
                        rotUnrelated,
                        warpUnrelated),
                List.of(childMesh, unrelatedMesh));

        final var scope = McpGeometryScopeResolver.fromManageOperations(List.of(Map.of(
                "action",
                "adjust_warp",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp-parent",
                "coordinates",
                Map.of("X", 1.0))));
        final var gate = new McpPreCommitGeometryGate();

        final var scopedBaseline = McpPreCommitGeometryGate.captureBaseline(baseModel, scope);
        assertTrue(
                scopedBaseline.deformersById().containsKey("rot-root"), "Ancestor RotationDeformer must be captured");
        assertTrue(scopedBaseline.deformersById().containsKey("warp-parent"), "Target WarpDeformer must be captured");
        assertFalse(scopedBaseline.deformersById().containsKey("rot-unrelated"));
        assertFalse(scopedBaseline.deformersById().containsKey("warp-unrelated"));
        assertTrue(ancestorRotReads.get() > 0);
        assertEquals(0, unrelatedReads.get(), "Unrelated deformers and meshes must not be deep-read");

        final var scopedReport =
                gate.evaluate(scopedBaseline, candModel, scope, McpPreCommitGeometryGate.Policy.ENFORCE);
        assertEquals(0, unrelatedReads.get(), "Unrelated subtree must remain untouched during candidate capture");

        final var fullReport = gate.evaluate(
                McpPreCommitGeometryGate.captureBaseline(baseModel),
                McpPreCommitGeometryGate.captureBaseline(candModel),
                scope,
                McpPreCommitGeometryGate.Policy.ENFORCE);
        assertEquals(fullReport.toMap(), scopedReport.toMap());
        assertFalse(scopedReport.safe());
        assertEquals(2, scopedReport.newFlipCount());
    }

    @Test
    void scopedCaptureFollowsTransitiveGlueClosureIncludingLegacyIndexEndpoints() {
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

        final var unrelatedReads = new AtomicInteger();
        final var meshA = mockMesh("mesh-a", null, List.of(axisX), cells, cleanForms);
        final var meshB = mockMesh("mesh-b", null, List.of(), List.of(), List.of(cleanForms.get(0)));
        final var meshC = mockMesh("mesh-c", "warp-c", List.of(), List.of(), List.of(cleanForms.get(0)));
        final var meshUnrelated =
                countingMesh("mesh-unrelated", null, List.of(), List.of(), List.of(cleanForms.get(0)), unrelatedReads);
        final var warpC = mockWarp(
                "warp-c",
                null,
                List.of(),
                List.of(),
                List.of(new WarpAuthoringSnapshot.Form("wc0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f))));

        final var bindings = List.of(new GlueVertexBinding(0, 0, 0.5f, 0.5f));
        final var glueAB = mockGlue("glue-ab", "mesh-a", "mesh-b", -1, -1, bindings, new AtomicInteger());
        // Legacy index-only Glue connecting index 1 (mesh-b) and index 2 (mesh-c) with null drawableAId/BId.
        final var glueBC = mockGlue("glue-bc", null, null, 1, 2, bindings, new AtomicInteger());
        final var glueUnrelated =
                mockGlue("glue-unrelated", "mesh-unrelated", "mesh-unrelated", -1, -1, bindings, unrelatedReads);

        final var model = mockModel(
                List.of(paramX),
                List.of(warpC),
                List.of(meshA, meshB, meshC, meshUnrelated),
                List.of(glueAB, glueBC, glueUnrelated));

        final var scope = new McpPreCommitGeometryGate.Scope(
                Set.of("mesh-a"), Set.of(), Set.of(), List.of(Map.of("X", 1f)), Set.of("X"), false);
        final var scoped = McpPreCommitGeometryGate.captureBaseline(model, scope);

        assertEquals(4, McpGeometrySnapshotCapture.totalModelDrawables(scoped));
        assertEquals(
                Set.of("mesh-a", "mesh-b", "mesh-c"),
                Set.copyOf(scoped.drawables().stream()
                        .map(McpSoftwarePoseEvaluator.DrawableNode::id)
                        .toList()));
        assertTrue(scoped.deformersById().containsKey("warp-c"), "Ancestor deformer of glued mesh-c must be captured");
        assertEquals(
                Set.of("glue-ab", "glue-bc"),
                Set.copyOf(scoped.glues().stream()
                        .map(McpSoftwarePoseEvaluator.GlueNode::id)
                        .toList()));
        assertEquals(0, unrelatedReads.get(), "Unrelated mesh and glue must not be deep-read");
    }

    @Test
    void fromStepPlansReturnsClosedScopeForStaticWritesAndFallsBackOnDynamicOrStructuralSteps() {
        final var writeDescriptor =
                new McpTransactionDomain.ToolDescriptor(McpOperationEffect.UNDOABLE_WRITE, true, Map.of(), Map.of());
        final var readDescriptor =
                new McpTransactionDomain.ToolDescriptor(McpOperationEffect.READ, true, Map.of(), Map.of());

        final var readStep =
                new McpTransactionDomain.StepPlan("s0", "turboism.drawables.read", Map.of(), readDescriptor);
        final var staticMeshStep = new McpTransactionDomain.StepPlan(
                "s1",
                "turboism.authoring.keyforms.manage",
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "adjust_mesh",
                                "objectKind",
                                "art_mesh",
                                "objectId",
                                "mesh-1",
                                "coordinates",
                                Map.of("X", 1.0)))),
                writeDescriptor);
        final var createPointsStep = new McpTransactionDomain.StepPlan(
                "s2",
                "turboism.authoring.keyforms.manage",
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "create_points",
                                "objectKind",
                                "art_mesh",
                                "objectId",
                                "mesh-2",
                                "parameterId",
                                "X",
                                "values",
                                List.of(0.0, 1.0)))),
                writeDescriptor);

        final var closed =
                McpTransactionGeometryGateSupport.fromStepPlans(List.of(readStep, staticMeshStep, createPointsStep));
        assertTrue(closed.hasExplicitTargets());
        assertFalse(closed.fullScan());
        assertEquals(Set.of("mesh-1", "mesh-2"), closed.artMeshIds());
        assertTrue(closed.touchedParameterIds().contains("X"));

        // $ref dynamic argument must fall back to empty scope (full-model snapshot).
        final var refStep = new McpTransactionDomain.StepPlan(
                "s3",
                "turboism.authoring.keyforms.manage",
                Map.of(
                        "operations",
                        List.of(Map.of(
                                "action",
                                "adjust_mesh",
                                "objectKind",
                                "art_mesh",
                                "objectId",
                                Map.of("$ref", "s0#/artMeshId")))),
                writeDescriptor);
        assertFalse(McpTransactionGeometryGateSupport.fromStepPlans(List.of(readStep, refStep))
                .hasExplicitTargets());

        // Structural parent reassignment must fall back to empty scope.
        final var reparentStep = new McpTransactionDomain.StepPlan(
                "s4",
                "turboism.drawables.write",
                Map.of("drawableId", "mesh-1", "parentDeformerId", "warp-2"),
                writeDescriptor);
        assertFalse(McpTransactionGeometryGateSupport.fromStepPlans(List.of(reparentStep))
                .hasExplicitTargets());

        // Structural create/delete tool must fall back to empty scope.
        final var createToolStep = new McpTransactionDomain.StepPlan(
                "s5", "turboism.deformer.auto_create", Map.of("artMeshId", "mesh-1"), writeDescriptor);
        assertFalse(McpTransactionGeometryGateSupport.fromStepPlans(List.of(createToolStep))
                .hasExplicitTargets());

        // Write step without explicit geometry target must fall back to empty scope even alongside static step.
        final var untargetedWriteStep = new McpTransactionDomain.StepPlan(
                "s6", "turboism.parameters.write", Map.of("parameterId", "X", "value", 0.5), writeDescriptor);
        assertFalse(McpTransactionGeometryGateSupport.fromStepPlans(List.of(staticMeshStep, untargetedWriteStep))
                .hasExplicitTargets());
    }

    @Test
    void deformerCaptureSharesLogicWhileRespectingAppearanceAndSyntheticAxisRegistration() {
        final var warpAxis = new WarpAuthoringSnapshot.Axis(
                "guid-warp", new ParameterId("WarpParam"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        final var warpCells = List.of(
                new WarpAuthoringSnapshot.Cell("w0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-warp", 0f))));
        final var warpForms =
                List.of(new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 100f, 100f), Optional.of(1f)));
        final var warpSnapshot = new WarpAuthoringSnapshot(
                new DeformerId("warp-1"), "warp-1-guid", 1, 1, false, List.of(warpAxis), warpCells, warpForms);

        final var rotAxis = new RotationAuthoringSnapshot.Axis(
                "guid-rot", new ParameterId("RotParam"), -30f, 0f, 30f, List.of(-30f, 0f, 30f));
        final var rotCells = List.of(new RotationAuthoringSnapshot.Cell(
                "r0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-rot", 0f))));
        final var rotForm = new RotationDeformerForm(15f, 10f, 20f, 1f, false, false);
        final var rotForms = List.of(new RotationAuthoringSnapshot.Form("r0", rotForm, Optional.of(1f)));
        final var rotSnapshot = new RotationAuthoringSnapshot(
                new DeformerId("rot-1"), "rot-1-guid", 5.0f, List.of(rotAxis), rotCells, rotForms);

        final var multiply = new Color(0.5f, 0.6f, 0.7f, 1.0f);
        final var screen = new Color(0.1f, 0.2f, 0.3f, 1.0f);
        final var appearanceCalls = new AtomicInteger();

        final WarpDeformer warp = proxy(WarpDeformer.class, (method, args) -> switch (method) {
            case "id" -> new DeformerId("warp-1");
            case "name" -> "Warp One";
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "visibleInHierarchy", "visible" -> {
                appearanceCalls.incrementAndGet();
                yield false;
            }
            case "getOpacity" -> {
                appearanceCalls.incrementAndGet();
                yield 0.4f;
            }
            case "multiplyColor" -> {
                appearanceCalls.incrementAndGet();
                yield multiply;
            }
            case "screenColor" -> {
                appearanceCalls.incrementAndGet();
                yield screen;
            }
            case "authoringSnapshot" -> warpSnapshot;
            case "morphSnapshot" -> null;
            default -> throw new UnsupportedOperationException(method);
        });

        final RotationDeformer rot = proxy(RotationDeformer.class, (method, args) -> switch (method) {
            case "id" -> new DeformerId("rot-1");
            case "name" -> "Rot One";
            case "parentDeformerId" -> Optional.of(new DeformerId("warp-1"));
            case "parentPartId" -> Optional.empty();
            case "visibleInHierarchy", "visible" -> {
                appearanceCalls.incrementAndGet();
                yield false;
            }
            case "getOpacity" -> {
                appearanceCalls.incrementAndGet();
                yield 0.4f;
            }
            case "multiplyColor" -> {
                appearanceCalls.incrementAndGet();
                yield multiply;
            }
            case "screenColor" -> {
                appearanceCalls.incrementAndGet();
                yield screen;
            }
            case "authoringSnapshot" -> rotSnapshot;
            case "morphSnapshot" -> null;
            case "baseAngle" -> 5.0f;
            case "form" -> rotForm;
            default -> throw new UnsupportedOperationException(method);
        });

        final CubismModel model = mockModel(List.of(), List.of(warp, rot), List.of(), List.of());

        final var geometrySnap = McpGeometrySnapshotCapture.captureGeometrySnapshot(model);
        assertEquals(0, appearanceCalls.get(), "Geometry snapshot mode must not query deformer appearance methods");
        assertEquals(
                List.of("WarpParam", "RotParam"),
                new ArrayList<>(geometrySnap.parametersById().keySet()));
        assertEquals("WarpParam", geometrySnap.parameterGuidToId().get("guid-warp"));
        assertEquals("RotParam", geometrySnap.parameterGuidToId().get("guid-rot"));

        final var geomWarp = geometrySnap.deformersById().get("warp-1");
        final var geomRot = geometrySnap.deformersById().get("rot-1");
        assertNotNull(geomWarp);
        assertNotNull(geomRot);
        assertTrue(geomWarp.visibleInHierarchy());
        assertEquals(1.0f, geomWarp.opacity());
        assertNull(geomWarp.multiplyColor());
        assertNull(geomWarp.screenColor());
        assertEquals(warpSnapshot, geomWarp.warpSnapshot());
        assertEquals("warp-1", geomRot.parentDeformerId());
        assertEquals(5.0f, geomRot.staticBaseAngle());
        assertEquals(rotForm, geomRot.staticRotationForm());
        assertEquals(rotSnapshot, geomRot.rotationSnapshot());

        final var poseDeformers = McpPoseSnapshotCapture.captureDeformers(model, true, null, null);
        assertTrue(appearanceCalls.get() > 0, "Pose snapshot mode must read deformer appearance methods");
        final var poseWarp = poseDeformers.get("warp-1");
        final var poseRot = poseDeformers.get("rot-1");
        assertFalse(poseWarp.visibleInHierarchy());
        assertEquals(0.4f, poseWarp.opacity(), 1e-6f);
        assertEquals(multiply, poseWarp.multiplyColor());
        assertEquals(screen, poseWarp.screenColor());
        assertEquals(geomWarp.warpSnapshot(), poseWarp.warpSnapshot());
        assertFalse(poseRot.visibleInHierarchy());
        assertEquals(0.4f, poseRot.opacity(), 1e-6f);
        assertEquals(multiply, poseRot.multiplyColor());
        assertEquals(screen, poseRot.screenColor());
        assertEquals(geomRot.rotationSnapshot(), poseRot.rotationSnapshot());
    }

    @Test
    void glueCaptureResolvesIndexFallbacksClampsIntensityAndSkipsUnresolvedEndpoints() {
        final var meshA = mockMesh(
                "mesh-a",
                null,
                List.of(),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form("a0", quad(0f, 0f, 50f, 50f), 500, Optional.of(1f))));
        final var meshB = mockMesh(
                "mesh-b",
                null,
                List.of(),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form("b0", quad(50f, 0f, 100f, 50f), 500, Optional.of(1f))));

        final Glue directGlue = proxy(Glue.class, (method, args) -> switch (method) {
            case "id" -> new GlueId("glue-direct");
            case "drawableAId" -> new ArtMeshId("mesh-a");
            case "drawableBId" -> new ArtMeshId("mesh-b");
            case "intensity" -> 1.5f;
            case "vertexBindings" -> List.of();
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(method);
        });
        final Glue fallbackGlue = proxy(Glue.class, (method, args) -> switch (method) {
            case "id" -> new GlueId("glue-fallback");
            case "drawableAId" -> throw new UnsupportedOperationException("id unavailable");
            case "drawableA" -> 1;
            case "drawableBId" -> null;
            case "drawableB" -> 0;
            case "intensity" -> -0.25f;
            case "vertexBindings" -> List.of();
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(method);
        });
        final Glue unresolvedGlue = proxy(Glue.class, (method, args) -> switch (method) {
            case "id" -> new GlueId("glue-unresolved");
            case "drawableAId" -> null;
            case "drawableA" -> 99;
            case "drawableBId" -> new ArtMeshId("mesh-b");
            default -> throw new UnsupportedOperationException(method);
        });

        final CubismModel model = mockModel(
                List.of(), List.of(), List.of(meshA, meshB), List.of(directGlue, fallbackGlue, unresolvedGlue));

        final var geometrySnap = McpGeometrySnapshotCapture.captureGeometrySnapshot(model);
        final var sharedGlues = McpPoseSnapshotCapture.captureGlues(model, geometrySnap.drawables());

        assertEquals(2, geometrySnap.glues().size());
        assertEquals(geometrySnap.glues(), sharedGlues);

        final var first = geometrySnap.glues().get(0);
        assertEquals("glue-direct", first.id());
        assertEquals("mesh-a", first.drawableAId());
        assertEquals("mesh-b", first.drawableBId());
        assertEquals(1.0f, first.baselineIntensity(), 1e-6f);

        final var second = geometrySnap.glues().get(1);
        assertEquals("glue-fallback", second.id());
        assertEquals("mesh-b", second.drawableAId());
        assertEquals("mesh-a", second.drawableBId());
        assertEquals(0.0f, second.baselineIntensity(), 1e-6f);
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

    private static Drawable countingMesh(
            final String id,
            final String parentDeformerId,
            final List<ArtMeshAuthoringSnapshot.Axis> axes,
            final List<ArtMeshAuthoringSnapshot.Cell> cells,
            final List<ArtMeshAuthoringSnapshot.Form> forms,
            final AtomicInteger heavyReadCounter) {
        final List<Point2> defaultPts = forms.get(0).positions();
        final int[] indices = new int[] {0, 1, 2, 0, 2, 3};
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
            case "vertexPositions" -> {
                heavyReadCounter.incrementAndGet();
                yield floats(flatPos);
            }
            case "indices" -> {
                heavyReadCounter.incrementAndGet();
                yield ints(indices);
            }
            case "authoringSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield snapshot;
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static WarpDeformer countingWarp(
            final String id,
            final String parentDeformerId,
            final List<WarpAuthoringSnapshot.Axis> axes,
            final List<WarpAuthoringSnapshot.Cell> cells,
            final List<WarpAuthoringSnapshot.Form> forms,
            final AtomicInteger heavyReadCounter) {
        final var snapshot =
                new WarpAuthoringSnapshot(new DeformerId(id), id + "-guid", 1, 1, false, axes, cells, forms);
        return proxy(WarpDeformer.class, (method, args) -> switch (method) {
            case "id" -> new DeformerId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> Optional.empty();
            case "authoringSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield snapshot;
            }
            case "morphSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static RotationDeformer countingRotation(
            final String id,
            final String parentDeformerId,
            final float baseAngle,
            final AtomicInteger heavyReadCounter) {
        final var form = new RotationDeformerForm(baseAngle, 50.0f, 50.0f, 1.0f, false, false);
        return proxy(RotationDeformer.class, (method, args) -> switch (method) {
            case "id" -> new DeformerId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> Optional.empty();
            case "authoringSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield null;
            }
            case "morphSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield null;
            }
            case "baseAngle" -> {
                heavyReadCounter.incrementAndGet();
                yield baseAngle;
            }
            case "form" -> {
                heavyReadCounter.incrementAndGet();
                yield form;
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static Glue mockGlue(
            final String id,
            final String drawableAId,
            final String drawableBId,
            final int drawableAIndex,
            final int drawableBIndex,
            final List<GlueVertexBinding> bindings,
            final AtomicInteger heavyReadCounter) {
        return proxy(Glue.class, (method, args) -> switch (method) {
            case "id" -> new GlueId(id);
            case "drawableAId" -> drawableAId == null ? null : new ArtMeshId(drawableAId);
            case "drawableBId" -> drawableBId == null ? null : new ArtMeshId(drawableBId);
            case "drawableA" -> drawableAIndex;
            case "drawableB" -> drawableBIndex;
            case "intensity" -> 1.0f;
            case "vertexBindings" -> {
                heavyReadCounter.incrementAndGet();
                yield bindings;
            }
            case "authoringSnapshot" -> {
                heavyReadCounter.incrementAndGet();
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static CubismModel mockModel(
            final List<Parameter> parameters, final List<Deformer> deformers, final List<Drawable> meshes) {
        return mockModel(parameters, deformers, meshes, List.of());
    }

    private static CubismModel mockModel(
            final List<Parameter> parameters,
            final List<Deformer> deformers,
            final List<Drawable> meshes,
            final List<Glue> glues) {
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
            case "all" -> List.copyOf(glues);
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
