package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.SdkWarpDeformerBakeExecutor;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpGridSkinningSolver;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class SdkWarpDeformerBakeExecutorTest {

    private static final double MAX_RESIDUAL = 0.01;
    private static final List<Point2> REST_CANVAS_POINTS =
            List.of(new Point2(100f, 100f), new Point2(200f, 100f), new Point2(100f, 200f), new Point2(200f, 200f));

    @Test
    void bakesNestedParentDeformerViaCanvasBatchWithForwardResidualWithinTolerance() {
        final VirtualBoneRig rig = singleParamRig("ParamAngleX", -30.0, 0.0, 30.0, 45.0);
        final WarpBindingDefinition binding = binding("W_HAIR", 45.0);
        final SimulatedParentTransform parentTransform = new SimulatedParentTransform(25.0, 1.5, 80.0, -40.0);
        final Harness harness = new Harness("W_HAIR", REST_CANVAS_POINTS, parentTransform, false);
        harness.bindAxis("ParamAngleX", -30f, 0f, 30f, List.of(-30f, 0f, 30f));

        final SdkWarpDeformerBakeExecutor.BakeExecutionResult result =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarpDetailed(
                        harness.model, rig, binding, harness.warp, Map.of());

        assertEquals(3, result.writtenKeyformCount());
        assertEquals(0, result.skippedDefaultKeyformCount());
        assertFalse(result.defaultKeyformLocked());
        assertEquals(1, harness.batchCanvasWriteCalls.get());
        assertEquals(0, harness.rawLocalWriteCalls.get());

        // Verify stored local coordinates are in parent local space and forward-transform back to canvas skinning
        // targets within 0.01.
        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(REST_CANVAS_POINTS, restPose, binding);
        for (final WarpAuthoringSnapshot.Cell cell : harness.authoringSnapshot().cells()) {
            final float paramVal = cell.coordinates().get(0).value();
            final RigPoseState expectedPose =
                    RigEvaluator.evaluateKinematic(rig, Map.of("ParamAngleX", (double) paramVal));
            final List<Point2> expectedCanvas =
                    WarpGridSkinningSolver.deform(REST_CANVAS_POINTS, expectedPose, weights, binding.skinningMethod());
            final List<Point2> storedLocal = harness.storedFormsByGuid.get(cell.formGuid());
            assertNotEquals(expectedCanvas, storedLocal, "Stored keyform must be in direct-parent local space");
            final List<Point2> forwardCanvas = parentTransform.localToCanvas(storedLocal);
            assertPointsWithinTolerance(expectedCanvas, forwardCanvas);
        }
    }

    @Test
    void skipsDefaultKeyformWithoutErrorWhenDefaultKeyformIsLockedOnExistingAndFirstBindGrids() {
        // 1. Existing grid with default keyform locked.
        final VirtualBoneRig rig = singleParamRig("ParamAngleX", -30.0, 0.0, 30.0, 30.0);
        final WarpBindingDefinition binding = binding("W_LOCKED", 45.0);
        final Harness existing = new Harness("W_LOCKED", REST_CANVAS_POINTS, SimulatedParentTransform.IDENTITY, true);
        existing.bindAxis("ParamAngleX", -30f, 0f, 30f, List.of(-30f, 0f, 30f));
        final List<Point2> sentinelDefault =
                List.of(new Point2(999f, 999f), new Point2(998f, 999f), new Point2(999f, 998f), new Point2(998f, 998f));
        final String defaultGuid = existing.defaultFormGuid().orElseThrow();
        existing.storedFormsByGuid.put(defaultGuid, sentinelDefault);

        final SdkWarpDeformerBakeExecutor.BakeExecutionResult existingResult =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarpDetailed(
                        existing.model, rig, binding, existing.warp, Map.of());

        assertEquals(2, existingResult.writtenKeyformCount());
        assertEquals(1, existingResult.skippedDefaultKeyformCount());
        assertTrue(existingResult.defaultKeyformLocked());
        assertFalse(existingResult.allKeyformsSkippedDueToDefaultLock());
        assertEquals(sentinelDefault, existing.storedFormsByGuid.get(defaultGuid));

        // 2. First-time multi-axis bind with default keyform locked.
        final VirtualBoneRig twoParamRig = twoParamRig();
        final Harness firstBind =
                new Harness("W_FIRST_LOCKED", REST_CANVAS_POINTS, SimulatedParentTransform.IDENTITY, true);
        final SdkWarpDeformerBakeExecutor.BakeExecutionResult firstBindResult =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarpDetailed(
                        firstBind.model, twoParamRig, binding("W_FIRST_LOCKED", 45.0), firstBind.warp, Map.of());

        assertTrue(firstBindResult.defaultKeyformLocked());
        assertEquals(1, firstBindResult.skippedDefaultKeyformCount());
        assertEquals(8, firstBindResult.writtenKeyformCount());
        assertEquals(1, firstBind.batchCanvasWriteCalls.get());
        final String firstBindDefaultGuid = firstBind.defaultFormGuid().orElseThrow();
        assertEquals(REST_CANVAS_POINTS, firstBind.storedFormsByGuid.get(firstBindDefaultGuid));

        // 3. Grid where only the default keyform exists -> all skipped cleanly without error.
        final Harness onlyDefault =
                new Harness("W_ONLY_DEF", REST_CANVAS_POINTS, SimulatedParentTransform.IDENTITY, true);
        onlyDefault.bindAxis("ParamAngleX", 0f, 0f, 0f, List.of(0f));
        final SdkWarpDeformerBakeExecutor.BakeExecutionResult allSkipped =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarpDetailed(
                        onlyDefault.model, rig, binding("W_ONLY_DEF", 45.0), onlyDefault.warp, Map.of());
        assertTrue(allSkipped.allKeyformsSkippedDueToDefaultLock());
        assertEquals(0, allSkipped.writtenKeyformCount());
        assertEquals(1, allSkipped.skippedDefaultKeyformCount());
        assertEquals(0, onlyDefault.batchCanvasWriteCalls.get());
    }

    @Test
    void twoPhaseFirstBindEvaluatesFullMultiAxisCartesianProductWithoutSingleAxisOverwrite() {
        final VirtualBoneRig rig = twoParamRig();
        final WarpBindingDefinition binding = binding("W_MULTI", 45.0);
        final Harness harness = new Harness("W_MULTI", REST_CANVAS_POINTS, SimulatedParentTransform.IDENTITY, false);

        final SdkWarpDeformerBakeExecutor.BakeExecutionResult result =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarpDetailed(
                        harness.model, rig, binding, harness.warp, Map.of());

        final WarpAuthoringSnapshot snapshot = harness.authoringSnapshot();
        assertEquals(2, snapshot.axes().size());
        assertEquals(9, snapshot.cells().size());
        assertEquals(9, result.writtenKeyformCount());
        assertEquals(1, harness.batchCanvasWriteCalls.get());

        // Verify EVERY (ParamX, ParamY) Cartesian cell matches the exact combined 2-parameter rig pose.
        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(REST_CANVAS_POINTS, restPose, binding);
        final Map<String, String> guidToParamId = new LinkedHashMap<>();
        for (final WarpAuthoringSnapshot.Axis axis : snapshot.axes()) {
            guidToParamId.put(axis.parameterGuid(), axis.parameterId().value());
        }
        for (final WarpAuthoringSnapshot.Cell cell : snapshot.cells()) {
            final Map<String, Double> cellParams = new LinkedHashMap<>();
            for (final WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                cellParams.put(guidToParamId.get(coord.parameterGuid()), (double) coord.value());
            }
            final RigPoseState combinedPose = RigEvaluator.evaluateKinematic(rig, cellParams);
            final List<Point2> expected =
                    WarpGridSkinningSolver.deform(REST_CANVAS_POINTS, combinedPose, weights, binding.skinningMethod());
            final List<Point2> actual = harness.storedFormsByGuid.get(cell.formGuid());
            assertPointsWithinTolerance(expected, actual);
        }

        // Specifically verify the (ParamX=30, ParamY=30) corner differs from single-axis (ParamX=30, ParamY=0) and
        // (ParamX=0, ParamY=30).
        final List<Point2> cornerPose = harness.storedPointsAt(Map.of("ParamX", 30f, "ParamY", 30f));
        final List<Point2> xOnlyPose = harness.storedPointsAt(Map.of("ParamX", 30f, "ParamY", 0f));
        final List<Point2> yOnlyPose = harness.storedPointsAt(Map.of("ParamX", 0f, "ParamY", 30f));
        assertNotEquals(xOnlyPose, cornerPose);
        assertNotEquals(yOnlyPose, cornerPose);
    }

    @Test
    void singlePoseFallbackAndApplyPoseRejectLockedDefaultKeyformWithClearMessage() {
        final VirtualBoneRig unmappedRig = new VirtualBoneRig(
                "rig-unmapped",
                "model-1",
                "Unmapped Rig",
                Optional.empty(),
                List.of(bone("b_root", null, "Root", 100, 150, 80)),
                List.of(),
                List.of(),
                List.of(),
                List.of(binding("W_SINGLE", 45.0)),
                List.of(),
                true);
        final Harness harness = new Harness("W_SINGLE", REST_CANVAS_POINTS, SimulatedParentTransform.IDENTITY, true);

        final IllegalStateException singlePoseErr = assertThrows(
                IllegalStateException.class,
                () -> SdkWarpDeformerBakeExecutor.bakeBindingOnWarp(
                        harness.model, unmappedRig, binding("W_SINGLE", 45.0), harness.warp, Map.of()));
        assertTrue(singlePoseErr.getMessage().contains("default keyform is locked"));

        final IllegalStateException directPoseErr = assertThrows(
                IllegalStateException.class,
                () -> WarpDeformerBaker.applyPoseToWarpDeformer(
                        unmappedRig, binding("W_SINGLE", 45.0), harness.warp, REST_CANVAS_POINTS, Map.of(), null, 0.0));
        assertTrue(directPoseErr.getMessage().contains("default keyform is locked"));
    }

    private static BoneDefinition bone(
            final String id,
            final String parentId,
            final String name,
            final double x,
            final double y,
            final double length) {
        return new BoneDefinition(
                id,
                name,
                Optional.ofNullable(parentId),
                length,
                new BoneTransform(x, y, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
    }

    private static VirtualBoneRig singleParamRig(
            final String paramId, final double min, final double def, final double max, final double maxRotDeg) {
        return new VirtualBoneRig(
                "rig-1",
                "model-1",
                "Single Axis Rig",
                Optional.empty(),
                List.of(bone("b_root", null, "Root", 100, 150, 60), bone("b_tip", "b_root", "Tip", 60, 0, 50)),
                List.of(),
                List.of(),
                List.of(),
                List.of(binding("W_HAIR", 45.0)),
                List.of(new ParameterBoneMapping(
                        paramId, "b_tip", ParameterBoneChannel.ROTATION, min, def, max, -maxRotDeg, 0.0, maxRotDeg)),
                true);
    }

    private static VirtualBoneRig twoParamRig() {
        return new VirtualBoneRig(
                "rig-2",
                "model-1",
                "Two Axis Rig",
                Optional.empty(),
                List.of(bone("b_root", null, "Root", 100, 150, 60), bone("b_tip", "b_root", "Tip", 60, 0, 50)),
                List.of(),
                List.of(),
                List.of(),
                List.of(binding("W_MULTI", 45.0)),
                List.of(
                        new ParameterBoneMapping(
                                "ParamX", "b_root", ParameterBoneChannel.ROTATION, -30, 0, 30, -25, 0, 25),
                        new ParameterBoneMapping(
                                "ParamY", "b_tip", ParameterBoneChannel.ROTATION, -30, 0, 30, -25, 0, 25)),
                true);
    }

    private static WarpBindingDefinition binding(final String warpId, final double maxRotStepDeg) {
        return new WarpBindingDefinition(
                warpId, "guid-" + warpId, SkinningMethod.LBS, 100.0, List.of(), maxRotStepDeg, 2.0);
    }

    private static void assertPointsWithinTolerance(final List<Point2> expected, final List<Point2> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            final double residual = Math.hypot(
                    expected.get(i).x() - actual.get(i).x(),
                    expected.get(i).y() - actual.get(i).y());
            assertTrue(residual <= MAX_RESIDUAL, "Point " + i + " residual " + residual + " exceeded " + MAX_RESIDUAL);
        }
    }

    private record SimulatedParentTransform(double angleDeg, double scale, double tx, double ty) {
        static final SimulatedParentTransform IDENTITY = new SimulatedParentTransform(0.0, 1.0, 0.0, 0.0);

        List<Point2> canvasToLocal(final List<Point2> canvasPoints) {
            final double rad = Math.toRadians(angleDeg);
            final double cos = Math.cos(rad);
            final double sin = Math.sin(rad);
            final List<Point2> out = new ArrayList<>(canvasPoints.size());
            for (final Point2 p : canvasPoints) {
                final double dx = (p.x() - tx) / scale;
                final double dy = (p.y() - ty) / scale;
                out.add(new Point2((float) (cos * dx + sin * dy), (float) (-sin * dx + cos * dy)));
            }
            return List.copyOf(out);
        }

        List<Point2> localToCanvas(final List<Point2> localPoints) {
            final double rad = Math.toRadians(angleDeg);
            final double cos = Math.cos(rad);
            final double sin = Math.sin(rad);
            final List<Point2> out = new ArrayList<>(localPoints.size());
            for (final Point2 p : localPoints) {
                out.add(new Point2((float) (tx + scale * (cos * p.x() - sin * p.y())), (float)
                        (ty + scale * (sin * p.x() + cos * p.y()))));
            }
            return List.copyOf(out);
        }
    }

    private static final class Harness {
        final String warpId;
        final List<Point2> restCanvasPoints;
        final SimulatedParentTransform parentTransform;
        final boolean defaultKeyformLocked;
        final List<WarpAuthoringSnapshot.Axis> axes = new ArrayList<>();
        final Map<String, List<Point2>> storedFormsByGuid = new LinkedHashMap<>();
        final AtomicInteger batchCanvasWriteCalls = new AtomicInteger();
        final AtomicInteger rawLocalWriteCalls = new AtomicInteger();
        final WarpDeformer warp;
        final CubismModel model;

        Harness(
                final String warpId,
                final List<Point2> restCanvasPoints,
                final SimulatedParentTransform parentTransform,
                final boolean defaultKeyformLocked) {
            this.warpId = warpId;
            this.restCanvasPoints = List.copyOf(restCanvasPoints);
            this.parentTransform = parentTransform;
            this.defaultKeyformLocked = defaultKeyformLocked;
            this.storedFormsByGuid.put("form-base", parentTransform.canvasToLocal(restCanvasPoints));

            this.warp = (WarpDeformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(),
                    new Class<?>[] {WarpDeformer.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new DeformerId(warpId);
                        case "name" -> warpId;
                        case "evaluationSnapshot" ->
                            new WarpEvaluationSnapshot(
                                    new DeformerId(warpId),
                                    "src-" + warpId,
                                    1,
                                    1,
                                    false,
                                    restCanvasPoints,
                                    parentTransform.canvasToLocal(restCanvasPoints),
                                    defaultFormGuid(),
                                    true,
                                    true,
                                    defaultKeyformLocked,
                                    false);
                        case "authoringSnapshot" -> authoringSnapshot();
                        case "setOrdinaryKeyformPositions" -> {
                            rawLocalWriteCalls.incrementAndGet();
                            @SuppressWarnings("unchecked")
                            final List<WarpKeyformPositions> edits = (List<WarpKeyformPositions>) args[1];
                            applyEdits(edits, false);
                            yield null;
                        }
                        case "setOrdinaryKeyformCanvasPositions" -> {
                            batchCanvasWriteCalls.incrementAndGet();
                            @SuppressWarnings("unchecked")
                            final List<WarpKeyformPositions> edits = (List<WarpKeyformPositions>) args[1];
                            applyEdits(edits, true);
                            yield null;
                        }
                        case "setCurrentKeyformCanvasPositions" -> {
                            if (defaultKeyformLocked) {
                                throw new IllegalStateException("Default keyform is locked");
                            }
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "HarnessWarp[" + warpId + "]";
                        default -> null;
                    });

            this.model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "parameterBindings" -> {
                            final ParameterId paramId = (ParameterId) args[0];
                            yield (ParameterBindingOperations) Proxy.newProxyInstance(
                                    ParameterBindingOperations.class.getClassLoader(),
                                    new Class<?>[] {ParameterBindingOperations.class},
                                    (p2, m2, a2) -> {
                                        if ("bindValues".equals(m2.getName())) {
                                            final ParameterBindingTarget target = (ParameterBindingTarget) a2[0];
                                            @SuppressWarnings("unchecked")
                                            final List<Float> values = (List<Float>) a2[1];
                                            if (target.id().equals(warpId)) {
                                                final float min = values.stream()
                                                        .min(Float::compare)
                                                        .orElse(0f);
                                                final float max = values.stream()
                                                        .max(Float::compare)
                                                        .orElse(0f);
                                                final float def = values.contains(0f) ? 0f : min;
                                                bindAxis(paramId.value(), min, def, max, values);
                                            }
                                        }
                                        return null;
                                    });
                        }
                        default -> null;
                    });
        }

        void bindAxis(final String paramId, final float min, final float def, final float max, final List<Float> keys) {
            axes.removeIf(a -> a.parameterId().value().equals(paramId));
            axes.add(new WarpAuthoringSnapshot.Axis("guid-" + paramId, new ParameterId(paramId), min, def, max, keys));
            rebuildForms();
        }

        private void rebuildForms() {
            final List<Point2> defaultLocal = parentTransform.canvasToLocal(restCanvasPoints);
            final Map<String, List<Point2>> next = new LinkedHashMap<>();
            for (final WarpAuthoringSnapshot.Cell cell : buildCells()) {
                next.put(cell.formGuid(), storedFormsByGuid.getOrDefault(cell.formGuid(), defaultLocal));
            }
            storedFormsByGuid.clear();
            storedFormsByGuid.putAll(next);
        }

        private List<WarpAuthoringSnapshot.Cell> buildCells() {
            if (axes.isEmpty()) {
                return List.of(new WarpAuthoringSnapshot.Cell("form-base", List.of()));
            }
            List<List<WarpAuthoringSnapshot.Coordinate>> product = new ArrayList<>();
            product.add(List.of());
            for (final WarpAuthoringSnapshot.Axis axis : axes) {
                final List<List<WarpAuthoringSnapshot.Coordinate>> next = new ArrayList<>();
                for (final List<WarpAuthoringSnapshot.Coordinate> prefix : product) {
                    for (final float key : axis.keys()) {
                        final List<WarpAuthoringSnapshot.Coordinate> combo = new ArrayList<>(prefix);
                        combo.add(new WarpAuthoringSnapshot.Coordinate(axis.parameterGuid(), key));
                        next.add(List.copyOf(combo));
                    }
                }
                product = next;
            }
            final List<WarpAuthoringSnapshot.Cell> cells = new ArrayList<>(product.size());
            for (int i = 0; i < product.size(); i++) {
                cells.add(new WarpAuthoringSnapshot.Cell("form-" + i, product.get(i)));
            }
            return List.copyOf(cells);
        }

        WarpAuthoringSnapshot authoringSnapshot() {
            final List<WarpAuthoringSnapshot.Cell> cells = buildCells();
            final List<WarpAuthoringSnapshot.Form> forms = cells.stream()
                    .map(c -> new WarpAuthoringSnapshot.Form(c.formGuid(), storedFormsByGuid.get(c.formGuid())))
                    .toList();
            return new WarpAuthoringSnapshot(
                    new DeformerId(warpId), "src-" + warpId, 1, 1, false, List.copyOf(axes), cells, forms);
        }

        Optional<String> defaultFormGuid() {
            final WarpAuthoringSnapshot snap = authoringSnapshot();
            if (snap.axes().isEmpty()) {
                return Optional.of("form-base");
            }
            for (final WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                boolean allDef = true;
                for (int i = 0; i < snap.axes().size(); i++) {
                    if (Math.abs(cell.coordinates().get(i).value()
                                    - snap.axes().get(i).defaultValue())
                            > 1e-4f) {
                        allDef = false;
                        break;
                    }
                }
                if (allDef) {
                    return Optional.of(cell.formGuid());
                }
            }
            return Optional.empty();
        }

        List<Point2> storedPointsAt(final Map<String, Float> targetParams) {
            final WarpAuthoringSnapshot snap = authoringSnapshot();
            for (final WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                boolean match = true;
                for (final WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                    final String paramId = coord.parameterGuid().replace("guid-", "");
                    if (Math.abs(coord.value() - targetParams.get(paramId)) > 1e-4f) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return storedFormsByGuid.get(cell.formGuid());
                }
            }
            throw new AssertionError("No cell matching " + targetParams);
        }

        private void applyEdits(final List<WarpKeyformPositions> edits, final boolean inverseTransform) {
            final Optional<String> defGuid = defaultFormGuid();
            for (final WarpKeyformPositions edit : edits) {
                if (defaultKeyformLocked && defGuid.isPresent() && defGuid.get().equals(edit.formGuid())) {
                    throw new IllegalStateException("Default keyform is locked");
                }
            }
            for (final WarpKeyformPositions edit : edits) {
                final List<Point2> stored = inverseTransform
                        ? parentTransform.canvasToLocal(edit.controlPoints())
                        : List.copyOf(edit.controlPoints());
                storedFormsByGuid.put(edit.formGuid(), stored);
            }
        }
    }
}
