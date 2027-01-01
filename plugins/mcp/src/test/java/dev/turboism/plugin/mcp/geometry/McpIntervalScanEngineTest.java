package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpIntervalScanEngineTest {

    @Test
    void localizesMidIntervalFlipAndStretchWithCleanEndpoints() {
        // Construct a single-axis mesh over X in [-1, 1] with keyforms at -1, 0, +1.
        // At X = -1 and X = +1, the quad is completely clean and unstretched.
        // At X = 0 (strictly inside the interval), vertices swap winding AND stretch 3.5x.
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-flip",
                List.of(-1f, 0f, 1f),
                List.of(
                        quad(0f, 0f, 100f, 100f), // X = -1: clean
                        // X = 0: swapped top-right & bottom-left + stretched -> flips triangles
                        List.of(new Point2(0f, 0f), new Point2(0f, 350f), new Point2(350f, 350f), new Point2(350f, 0f)),
                        quad(0f, 0f, 100f, 100f) // X = +1: clean
                        ));

        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);
        // Use even initialSamples = 4 so X = -1, -1/3, +1/3, +1 (0.0 is NOT an initial sample!)
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-flip"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                4,
                64,
                0.01,
                5_000L,
                5,
                8);

        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals("parameter_path", report.mode());
        assertTrue(report.maxFlippedTriangles() > 0, "Expected flipped triangles to be localized");
        assertTrue(report.maxEdgeStretch() > 2.5, "Expected high edge stretch near X=0");
        assertTrue(report.refinedSamples() > 0, "Expected adaptive refinement around mid-interval spike");
        assertFalse(report.worstPoses().isEmpty());
        final var worst = report.worstPoses().get(0);
        assertEquals(0.0, worst.coordinate(), 0.05, "Worst pose should localize near X=0.0");
        assertEquals(1, worst.rank());
        assertTrue(worst.flippedTriangles() > 0);
        assertFalse(worst.problemMeshes().isEmpty());
        assertEquals("mesh-flip", worst.problemMeshes().get(0).artMeshId());
    }

    @Test
    void smoothLinearMotionConvergesImmediatelyWithoutWastingBudget() {
        // Pure rigid translation from X=-1 to X=+1: zero stretch, zero flip, zero midpoint deviation.
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-smooth", List.of(-1f, 1f), List.of(quad(0f, 0f, 100f, 100f), quad(200f, 50f, 300f, 150f)));

        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-smooth"),
                Set.of(),
                Set.of(),
                List.of(new McpIntervalScanEngine.TrackedVertexSpec("mesh-smooth", List.of(0, 2))),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                5,
                128,
                0.01,
                5_000L,
                5,
                8);

        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals(McpIntervalScanEngine.StopReason.CONVERGED, report.stopReason());
        assertEquals(5, report.evaluatedSamples());
        assertEquals(0, report.refinedSamples());
        assertEquals(0, report.totalFlaggedIntervals());
        assertEquals(0, report.maxFlippedTriangles());
        assertEquals(0, report.maxDegenerateTriangles());
        assertEquals(1.0, report.maxEdgeStretch(), 1e-4);
        assertEquals(0.0, report.maxMidpointDeviation(), 1e-4);
    }

    @Test
    void trackedVertexNonlinearJumpTriggersPriorityBisectionEvenWhenMeshIsUndistorted() {
        // Rigidly translated quad (zero distortion!), but it jumps sharply in Y around X = 0.0.
        // At X = -1: (0, 0); at X = 0: (100, 200); at X = +1: (200, 0).
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-jump",
                List.of(-1f, 0f, 1f),
                List.of(quad(0f, 0f, 100f, 100f), quad(100f, 200f, 200f, 300f), quad(200f, 0f, 300f, 100f)));

        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-jump"),
                Set.of(),
                Set.of(),
                List.of(new McpIntervalScanEngine.TrackedVertexSpec("mesh-jump", List.of(0))),
                new McpIntervalScanEngine.ScanThresholds(McpEvaluatedMeshQuality.Thresholds.defaults(), 5.0),
                5,
                40,
                0.05,
                5_000L,
                5,
                8);

        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals(0, report.maxFlippedTriangles());
        assertEquals(1.0, report.maxEdgeStretch(), 1e-4);
        assertTrue(report.refinedSamples() > 0, "Nonlinear vertex jump must trigger bisection");
        assertTrue(report.maxMidpointDeviation() > 5.0, "Expected midpoint deviation > 5.0");
        final var worst = report.worstPoses().get(0);
        assertNotNull(worst.worstTrackedVertex());
        assertEquals("mesh-jump", worst.worstTrackedVertex().objectId());
        assertEquals(0, worst.worstTrackedVertex().vertexIndex());
        assertTrue(worst.midpointDeviation() > 5.0);
    }

    @Test
    void animationModeEvaluatesBezierCurveAndPinpointsFloatingPointFrame() {
        // Mesh flips when X > 0.8 (keyforms at 0 -> clean, 1 -> flipped).
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-anim",
                List.of(0f, 1f),
                List.of(
                        quad(0f, 0f, 100f, 100f),
                        List.of(
                                new Point2(0f, 0f),
                                new Point2(0f, 100f),
                                new Point2(100f, 100f),
                                new Point2(100f, 0f))));

        // Bezier curve peaking at frame 5 (value = 1.0) between frames 0 (0.0) and 10 (0.0)
        final var curve = new McpIntervalScanEngine.AnimationParameterCurve(
                "X",
                List.of(
                        new McpIntervalScanEngine.AnimationCurveKeyframe(
                                0, 0.0, AnimationCurveType.BEZIER, new AnimationBezierHandle(2.0f, 0.0, false), null),
                        new McpIntervalScanEngine.AnimationCurveKeyframe(
                                5,
                                1.0,
                                AnimationCurveType.BEZIER,
                                new AnimationBezierHandle(7.0f, 1.0, false),
                                new AnimationBezierHandle(3.0f, 1.0, false)),
                        new McpIntervalScanEngine.AnimationCurveKeyframe(
                                10,
                                0.0,
                                AnimationCurveType.LINEAR,
                                null,
                                new AnimationBezierHandle(8.0f, 0.0, false))));
        final var timeline = new McpIntervalScanEngine.AnimationTimelineSnapshot(
                "Walk.can3", "scene-1", "Scene 1", "track-1", "Model Track", 30.0, 0, 10, List.of(curve));
        final var source = new McpIntervalScanEngine.AnimationTimelineSource(timeline, 0.0, 10.0, Map.of());
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-anim"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                4, // frames 0, 3.33, 6.67, 10 -> frame 5 is localized via bisection
                64,
                0.25,
                5_000L,
                5,
                8);

        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals("animation", report.mode());
        assertTrue(report.maxFlippedTriangles() > 0);
        assertFalse(report.worstPoses().isEmpty());
        final var worst = report.worstPoses().get(0);
        assertNotNull(worst.frame());
        assertTrue(worst.frame() > 2.5 && worst.frame() < 7.5, "Expected peak frame near 5, got " + worst.frame());
        assertEquals("Walk.can3", report.scanSource().get("animationName"));
    }

    @Test
    void stopReasonsBudgetExhaustedMinStepTimeBudgetAndCancelledAreDeterministic() {
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-stop",
                List.of(-1f, 0f, 1f),
                List.of(
                        quad(0f, 0f, 100f, 100f),
                        List.of(new Point2(0f, 0f), new Point2(0f, 350f), new Point2(350f, 350f), new Point2(350f, 0f)),
                        quad(0f, 0f, 100f, 100f)));
        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);

        // 1. BUDGET_EXHAUSTED: tiny budget (5) with tiny minStep (1e-4)
        final var budgetCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-stop"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                5,
                1.0e-4,
                5_000L,
                5,
                8);
        final var budgetReport = McpIntervalScanEngine.scan(snapshot, budgetCfg, () -> false, System::nanoTime);
        assertEquals(McpIntervalScanEngine.StopReason.BUDGET_EXHAUSTED, budgetReport.stopReason());
        assertEquals(5, budgetReport.evaluatedSamples());

        // 2. MIN_STEP_REACHED: large minStep (0.5) with generous budget (64)
        final var minStepCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-stop"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                64,
                0.5,
                5_000L,
                5,
                8);
        final var minStepReport = McpIntervalScanEngine.scan(snapshot, minStepCfg, () -> false, System::nanoTime);
        assertEquals(McpIntervalScanEngine.StopReason.MIN_STEP_REACHED, minStepReport.stopReason());

        // 3. TIME_BUDGET_EXCEEDED: synthetic monotonic clock advancing 10ms per read with 5ms budget
        final AtomicLong fakeNanos = new AtomicLong(0L);
        final var timeCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-stop"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                5,
                64,
                1.0e-4,
                5L,
                5,
                8);
        final var timeReport =
                McpIntervalScanEngine.scan(snapshot, timeCfg, () -> false, () -> fakeNanos.addAndGet(10_000_000L));
        assertEquals(McpIntervalScanEngine.StopReason.TIME_BUDGET_EXCEEDED, timeReport.stopReason());

        // 4. CANCELLED: cancellation predicate triggers after 2 checks
        final AtomicInteger cancelChecks = new AtomicInteger(0);
        final var cancelReport = McpIntervalScanEngine.scan(
                snapshot, budgetCfg, () -> cancelChecks.incrementAndGet() > 2, System::nanoTime);
        assertEquals(McpIntervalScanEngine.StopReason.CANCELLED, cancelReport.stopReason());
    }

    @Test
    void unknownTargetIdsAndHiddenOnlyTargetsFailClosed() {
        final var visibleSnapshot = singleAxisMeshSnapshot(
                "mesh-vis", List.of(-1f, 1f), List.of(quad(0f, 0f, 100f, 100f), quad(10f, 0f, 110f, 100f)));
        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);

        // Unknown ArtMesh ID -> NoSuchElementException
        final var unknownMeshCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-does-not-exist"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                8,
                0.1,
                5_000L,
                5,
                8);
        assertThrows(
                java.util.NoSuchElementException.class,
                () -> McpIntervalScanEngine.scan(visibleSnapshot, unknownMeshCfg, () -> false, System::nanoTime));

        // Unknown Deformer ID -> NoSuchElementException
        final var unknownDefCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of(),
                Set.of("def-does-not-exist"),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                8,
                0.1,
                5_000L,
                5,
                8);
        assertThrows(
                java.util.NoSuchElementException.class,
                () -> McpIntervalScanEngine.scan(visibleSnapshot, unknownDefCfg, () -> false, System::nanoTime));

        // Unknown Part ID -> NoSuchElementException
        final var unknownPartCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of(),
                Set.of(),
                Set.of("part-does-not-exist"),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                8,
                0.1,
                5_000L,
                5,
                8);
        assertThrows(
                java.util.NoSuchElementException.class,
                () -> McpIntervalScanEngine.scan(visibleSnapshot, unknownPartCfg, () -> false, System::nanoTime));

        // Hidden-only ArtMesh -> IllegalArgumentException
        final var hiddenSnapshot = singleAxisMeshSnapshot(
                "mesh-vis", List.of(0f, 1f), List.of(quad(0f, 0f, 100f, 100f), quad(0f, 0f, 100f, 100f)), false);
        final var hiddenMeshCfg = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-vis"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                3,
                8,
                0.1,
                5_000L,
                5,
                8);
        assertThrows(
                IllegalArgumentException.class,
                () -> McpIntervalScanEngine.scan(hiddenSnapshot, hiddenMeshCfg, () -> false, System::nanoTime));
    }

    @Test
    void animationModeAppliesTrackStartFrameAndFadeWeights() {
        // Mesh flips at X = 1.0, clean at X = 0.0 (defaultValue = 0.0f).
        final var snapshot = singleAxisMeshSnapshot(
                "mesh-anim-offset",
                List.of(0f, 1f),
                List.of(
                        quad(0f, 0f, 100f, 100f),
                        List.of(
                                new Point2(0f, 0f),
                                new Point2(0f, 100f),
                                new Point2(100f, 100f),
                                new Point2(100f, 0f))));

        // Curve has peak X=1.0 at local frame 5 (0 -> 0.0, 5 -> 1.0, 10 -> 0.0),
        // placed on a track starting at scene frame 20 with duration 10 (active scene frames [20, 30]).
        final var curve = new McpIntervalScanEngine.AnimationParameterCurve(
                "X",
                List.of(
                        new McpIntervalScanEngine.AnimationCurveKeyframe(0, 0.0, AnimationCurveType.LINEAR, null, null),
                        new McpIntervalScanEngine.AnimationCurveKeyframe(5, 1.0, AnimationCurveType.LINEAR, null, null),
                        new McpIntervalScanEngine.AnimationCurveKeyframe(
                                10, 0.0, AnimationCurveType.LINEAR, null, null)),
                0,
                0,
                0.0f);
        final var timeline = new McpIntervalScanEngine.AnimationTimelineSnapshot(
                "Offset.can3",
                "scene-1",
                "Scene 1",
                "track-1",
                "Model Track",
                30.0,
                0,
                30,
                20,
                10,
                0,
                false,
                List.of(curve));

        // Scanning [0, 15] (before trackStartFrame=20) must find ZERO flips (naive raw curve would falsely flip at 5).
        final var beforeSource = new McpIntervalScanEngine.AnimationTimelineSource(timeline, 0.0, 15.0, Map.of());
        final var beforeCfg = new McpIntervalScanEngine.ScanConfig(
                beforeSource,
                Set.of("mesh-anim-offset"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                7,
                32,
                0.25,
                5_000L,
                5,
                8);
        final var beforeReport = McpIntervalScanEngine.scan(snapshot, beforeCfg, () -> false, System::nanoTime);
        assertEquals(0, beforeReport.maxFlippedTriangles(), "Frames before trackStartFrame must not trigger flips");

        // Scanning [20, 30] must localize the flip near scene frame 25 (20 + 5).
        final var activeSource = new McpIntervalScanEngine.AnimationTimelineSource(timeline, 20.0, 30.0, Map.of());
        final var activeCfg = new McpIntervalScanEngine.ScanConfig(
                activeSource,
                Set.of("mesh-anim-offset"),
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                4,
                48,
                0.25,
                5_000L,
                5,
                8);
        final var activeReport = McpIntervalScanEngine.scan(snapshot, activeCfg, () -> false, System::nanoTime);
        assertTrue(activeReport.maxFlippedTriangles() > 0, "Expected flip localized inside shifted track span");
        final double peakFrame = activeReport.worstPoses().get(0).frame();
        assertTrue(peakFrame > 22.5 && peakFrame < 27.5, "Expected peak near frame 25, got " + peakFrame);

        // Verify fade-in weighting: constant curve X=1.0 with 1000ms fade-in at 10fps (= 10 frames)
        // at relFrame=5 yields weight=0.5 -> blended value = 0.0 + 0.5*(1.0 - 0.0) = 0.5.
        final var fadedCurve = new McpIntervalScanEngine.AnimationParameterCurve(
                "X",
                List.of(
                        new McpIntervalScanEngine.AnimationCurveKeyframe(0, 1.0, AnimationCurveType.LINEAR, null, null),
                        new McpIntervalScanEngine.AnimationCurveKeyframe(
                                20, 1.0, AnimationCurveType.LINEAR, null, null)),
                1000,
                0,
                0.0f);
        final var fadedTimeline = new McpIntervalScanEngine.AnimationTimelineSnapshot(
                "Fade.can3",
                "scene-1",
                "Scene 1",
                "track-1",
                "Model Track",
                10.0,
                0,
                20,
                10,
                20,
                0,
                false,
                List.of(fadedCurve));
        final var fadedSource = new McpIntervalScanEngine.AnimationTimelineSource(fadedTimeline, 10.0, 30.0, Map.of());
        assertEquals(0.0f, fadedSource.poseAt(10.0).get("X"), 1e-5f);
        assertEquals(0.5f, fadedSource.poseAt(15.0).get("X"), 1e-5f);
        assertEquals(1.0f, fadedSource.poseAt(20.0).get("X"), 1e-5f);
    }

    private static McpSoftwarePoseEvaluator.ModelPoseSnapshot singleAxisMeshSnapshot(
            final String meshId, final List<Float> keyValues, final List<List<Point2>> keyQuads) {
        return singleAxisMeshSnapshot(meshId, keyValues, keyQuads, true);
    }

    private static McpSoftwarePoseEvaluator.ModelPoseSnapshot singleAxisMeshSnapshot(
            final String meshId,
            final List<Float> keyValues,
            final List<List<Point2>> keyQuads,
            final boolean visible) {
        final float min = keyValues.get(0);
        final float max = keyValues.get(keyValues.size() - 1);
        final var axis = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), min, 0f, max, keyValues);
        final List<ArtMeshAuthoringSnapshot.Form> forms = new java.util.ArrayList<>();
        final List<ArtMeshAuthoringSnapshot.Cell> cells = new java.util.ArrayList<>();
        for (int i = 0; i < keyValues.size(); i++) {
            final String formGuid = "f-" + i;
            forms.add(new ArtMeshAuthoringSnapshot.Form(formGuid, keyQuads.get(i), 500, Optional.of(1.0f)));
            cells.add(new ArtMeshAuthoringSnapshot.Cell(
                    formGuid, List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", keyValues.get(i)))));
        }
        final float[] restPos = {0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f};
        final float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] indices = {0, 1, 2, 0, 2, 3};
        final var sourceGeo = new dev.turboism.sdk.cubism.model.ArtMeshGeometry(
                quad(0f, 0f, 100f, 100f),
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        final var authSnapshot = new ArtMeshAuthoringSnapshot(
                new dev.turboism.sdk.cubism.id.ArtMeshId(meshId),
                "src-" + meshId,
                sourceGeo,
                List.of(axis),
                cells,
                forms,
                List.of());
        final var meshSnap = new McpSoftwarePoseEvaluator.DrawableNode(
                meshId,
                "guid-" + meshId,
                meshId,
                null,
                null,
                0,
                500,
                1.0f,
                visible,
                dev.turboism.sdk.cubism.model.BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                uvs,
                indices,
                restPos,
                authSnapshot,
                Map.of());
        final float[] keyFloats = new float[keyValues.size()];
        for (int i = 0; i < keyValues.size(); i++) {
            keyFloats[i] = keyValues.get(i);
        }
        final var paramSpec = new McpSoftwarePoseEvaluator.ParameterSpec(
                0, "X", "guid-x", min, max, min, min, false, List.of(), false, keyFloats);
        return new McpSoftwarePoseEvaluator.ModelPoseSnapshot(
                Map.of("documentId", "doc", "modelId", "model"),
                List.of(),
                null,
                1000.0,
                1000.0,
                new McpSoftwarePoseEvaluator.ViewportBounds(0.0, 0.0, 1000.0, 1000.0),
                Map.of("X", paramSpec),
                Map.of("guid-x", "X"),
                Map.of(),
                Map.of(),
                List.of(meshSnap),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                List.of());
    }

    private static List<Point2> quad(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1));
    }
}
