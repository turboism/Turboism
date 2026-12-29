package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.DualQuaternion2D;
import dev.turboism.plugin.virtualbonedeformer.baking.SdkWarpDeformerBakeExecutor;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpGridSkinningSolver;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.BoneWeight;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayBuilder;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayScene;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class LazyOverlayAndBakeOptimizationTest {

    @Test
    void onParameterValueSubscribesOnlyToParameterValueEventAfter() {
        final List<Method> paramHandlers = Arrays.stream(VirtualBoneDeformerPlugin.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(SubscribeEvent.class))
                .filter(m -> m.getParameterCount() == 1
                        && ParameterValueEvent.class.isAssignableFrom(m.getParameterTypes()[0]))
                .toList();
        assertEquals(1, paramHandlers.size(), "Expected exactly one ParameterValueEvent subscriber");
        assertEquals(
                ParameterValueEvent.After.class,
                paramHandlers.get(0).getParameterTypes()[0],
                "onParameterValue must subscribe strictly to ParameterValueEvent.After");
    }

    @Test
    void parameterBurstPerformsZeroEvaluationsUntilReadAndOnlyRebuildsAffectedDirtyRig() {
        final String modelGuid = "model-lazy";
        final VirtualBoneDeformerPlugin plugin = createEnabledPlugin(modelGuid);
        try {
            final VirtualBoneRig rigA = rigWithParam("rig-a", modelGuid, "ParamAngleZ", "turboism_bone_deformer_a");
            final VirtualBoneRig rigB = rigWithParam("rig-b", modelGuid, "ParamBodyX", "turboism_bone_deformer_b");
            plugin.upsertRig(rigA);
            plugin.upsertRig(rigB);

            // Initial upserts only mark rigs dirty without eager evaluation.
            assertEquals(0L, plugin.overlayEvaluationCount());

            // Prime the cache once: evaluates both rigs (2 evaluations).
            final BoneOverlayScene initial =
                    plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(2, initial.bones().size());
            assertEquals(2L, plugin.overlayEvaluationCount());
            assertTrue(plugin.dirtyRigIdsForModel(modelGuid).isEmpty());

            // 100 consecutive updates on ParamAngleZ without reading overlay -> 0 kinematic evaluations.
            final Parameter paramAngleZ = fakeParameter("ParamAngleZ");
            for (int i = 1; i <= 100; i++) {
                final float val = -30.0f + (60.0f * i / 100.0f);
                plugin.onParameterValue(new ParameterValueEvent.After(paramAngleZ, val));
            }
            assertEquals(2L, plugin.overlayEvaluationCount(), "Event callback must not evaluate kinematics");
            assertEquals(Set.of("rig-a"), plugin.dirtyRigIdsForModel(modelGuid));

            // Single read evaluates ONLY dirty rig-a (1 evaluation) and reuses cached slice for rig-b.
            final BoneOverlayScene updated =
                    plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(3L, plugin.overlayEvaluationCount(), "Only affected dirty rig should be re-evaluated once");
            assertTrue(plugin.dirtyRigIdsForModel(modelGuid).isEmpty());

            // Verify geometry matches eager full rebuild with final value (30.0).
            final RigPoseState expectedPoseA = RigEvaluator.evaluateKinematic(rigA, Map.of("ParamAngleZ", 30.0));
            final BoneOverlayScene expectedSliceA = BoneOverlayBuilder.build(rigA, expectedPoseA, Set.of());
            final BoneOverlayScene.BoneShape actualA = updated.bones().stream()
                    .filter(s -> s.rigId().equals("rig-a"))
                    .findFirst()
                    .orElseThrow();
            assertEquals(expectedSliceA.bones().get(0), actualA);

            // Subsequent read with no changes hits cache -> 0 evaluations.
            plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(3L, plugin.overlayEvaluationCount());
        } finally {
            plugin.disable();
        }
    }

    @Test
    void irrelevantParameterMarksZeroDirtyRigsAndTriggersZeroRebuilds() {
        final String modelGuid = "model-irrelevant";
        final VirtualBoneDeformerPlugin plugin = createEnabledPlugin(modelGuid);
        try {
            plugin.upsertRig(rigWithParam("rig-a", modelGuid, "ParamAngleZ", "turboism_bone_deformer_a"));
            plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(1L, plugin.overlayEvaluationCount());

            final Parameter unrelated = fakeParameter("ParamMouthOpenY");
            for (int i = 0; i < 50; i++) {
                plugin.onParameterValue(new ParameterValueEvent.After(unrelated, i * 0.02f));
            }
            assertTrue(plugin.dirtyRigIdsForModel(modelGuid).isEmpty());
            assertEquals(1L, plugin.overlayEvaluationCount());

            plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(1L, plugin.overlayEvaluationCount(), "Irrelevant parameter must trigger 0 rebuilds");
        } finally {
            plugin.disable();
        }
    }

    @Test
    void handleCanvasDragRefreshesDirtyOverlayBeforeHitTesting() {
        final String modelGuid = "model-drag-lazy";
        final VirtualBoneDeformerPlugin plugin = createEnabledPlugin(modelGuid);
        try {
            final BoneDefinition root = new BoneDefinition(
                    "root",
                    "Root",
                    Optional.empty(),
                    100.0,
                    BoneTransform.IDENTITY,
                    BoneTransform.IDENTITY,
                    BoneInheritMode.NORMAL,
                    true,
                    false,
                    List.of());
            final ParameterBoneMapping moveX = new ParameterBoneMapping(
                    "ParamMoveX", "root", ParameterBoneChannel.X, -1.0, 0.0, 1.0, -50.0, 0.0, 50.0);
            final VirtualBoneRig rig = new VirtualBoneRig(
                    "rig-drag",
                    modelGuid,
                    "DragRig",
                    Optional.empty(),
                    List.of(root),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(moveX),
                    true);
            plugin.upsertRig(rig);
            plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(1L, plugin.overlayEvaluationCount());

            // Shift root joint to x = 50 via parameter event without calling overlaySceneForModel first.
            plugin.onParameterValue(new ParameterValueEvent.After(fakeParameter("ParamMoveX"), 1.0f));
            assertEquals(1L, plugin.overlayEvaluationCount());

            // Hit-testing at the NEW joint position (50, 0) must lazily refresh and succeed.
            final boolean dragged = plugin.handleCanvasDrag(modelGuid, 50.0, 0.0, 10.0, 5.0);
            assertTrue(dragged, "handleCanvasDrag must lazily refresh dirty overlay before hit-testing");
            assertEquals(2L, plugin.overlayEvaluationCount());
        } finally {
            plugin.disable();
        }
    }

    @Test
    void selectionChangeOnlyDirtiesAffectedRigs() {
        final String modelGuid = "model-selection-lazy";
        final VirtualBoneDeformerPlugin plugin = createEnabledPlugin(modelGuid);
        try {
            plugin.upsertRig(rigWithParam("rig-a", modelGuid, "ParamAngleZ", "turboism_bone_deformer_a"));
            plugin.upsertRig(rigWithParam("rig-b", modelGuid, "ParamBodyX", "turboism_bone_deformer_b"));
            plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(2L, plugin.overlayEvaluationCount());

            final SelectionSummary selA = new SelectionSummary(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(),
                    List.of(),
                    List.of(new DeformerId("turboism_bone_deformer_a")),
                    List.of());
            plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), selA));
            assertEquals(Set.of("rig-a"), plugin.dirtyRigIdsForModel(modelGuid));
            assertEquals(2L, plugin.overlayEvaluationCount());

            final BoneOverlayScene scene =
                    plugin.overlaySceneForModel(modelGuid).orElseThrow();
            assertEquals(3L, plugin.overlayEvaluationCount());
            assertTrue(scene.bones().stream()
                    .filter(b -> b.rigId().equals("rig-a"))
                    .findFirst()
                    .orElseThrow()
                    .selected());
            assertFalse(scene.bones().stream()
                    .filter(b -> b.rigId().equals("rig-b"))
                    .findFirst()
                    .orElseThrow()
                    .selected());
        } finally {
            plugin.disable();
        }
    }

    @Test
    void concurrentParameterWritesAndOverlayReadsNeverLoseFinalValue() throws Exception {
        final String modelGuid = "model-concurrency";
        final VirtualBoneDeformerPlugin plugin = createEnabledPlugin(modelGuid);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final VirtualBoneRig rig = rigWithParam("rig-c", modelGuid, "ParamAngleZ", "turboism_bone_deformer_c");
            plugin.upsertRig(rig);
            plugin.overlaySceneForModel(modelGuid).orElseThrow();

            final Parameter param = fakeParameter("ParamAngleZ");
            final AtomicBoolean writerDone = new AtomicBoolean(false);
            final CountDownLatch startLatch = new CountDownLatch(1);
            final int iterations = 500;

            final Future<?> writer = pool.submit(() -> {
                awaitQuietly(startLatch);
                for (int i = 1; i <= iterations; i++) {
                    final float v = -30.0f + (60.0f * i / iterations);
                    plugin.onParameterValue(new ParameterValueEvent.After(param, v));
                }
                writerDone.set(true);
            });

            final Future<?> reader = pool.submit(() -> {
                awaitQuietly(startLatch);
                while (!writerDone.get()) {
                    final BoneOverlayScene s =
                            plugin.overlaySceneForModel(modelGuid).orElseThrow();
                    assertEquals(1, s.bones().size());
                }
            });

            startLatch.countDown();
            writer.get(10, TimeUnit.SECONDS);
            reader.get(10, TimeUnit.SECONDS);

            // Final read must deterministically reflect final value 30.0.
            final BoneOverlayScene finalScene =
                    plugin.overlaySceneForModel(modelGuid).orElseThrow();
            final RigPoseState expectedPose = RigEvaluator.evaluateKinematic(rig, Map.of("ParamAngleZ", 30.0));
            final BoneOverlayScene expected = BoneOverlayBuilder.build(rig, expectedPose, Set.of());
            assertEquals(expected.bones().get(0), finalScene.bones().get(0));
        } finally {
            pool.shutdownNow();
            plugin.disable();
        }
    }

    @Test
    void virtualBoneRigPreSortsConstraintsByOrder() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final IkConstraintDefinition ik2 = new IkConstraintDefinition(
                "ik-2",
                "IK2",
                2,
                "root",
                Optional.empty(),
                Optional.empty(),
                80.0,
                0.0,
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final IkConstraintDefinition ik0 = new IkConstraintDefinition(
                "ik-0",
                "IK0",
                0,
                "root",
                Optional.empty(),
                Optional.empty(),
                0.0,
                80.0,
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final TransformConstraintDefinition tc5 = new TransformConstraintDefinition(
                "tc-5", "TC5", 5, "root", List.of("root"), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, true);
        final TransformConstraintDefinition tc1 = new TransformConstraintDefinition(
                "tc-1", "TC1", 1, "root", List.of("root"), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, true);
        final SkeletalPhysicsConfig p3 = new SkeletalPhysicsConfig(
                "p-3", "P3", 3, "root", 0.0, 0.0, 1.0, 0.0, 0.0, 0.5, 100.0, 0.8, 1.0, 0.0, 0.0, 1.0, 0.0, 60.0, true);
        final SkeletalPhysicsConfig p1 = new SkeletalPhysicsConfig(
                "p-1", "P1", 1, "root", 0.0, 0.0, 1.0, 0.0, 0.0, 0.5, 100.0, 0.8, 1.0, 0.0, 0.0, 1.0, 0.0, 60.0, true);

        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-sort",
                "m",
                "SortRig",
                Optional.empty(),
                List.of(root),
                List.of(ik2, ik0),
                List.of(tc5, tc1),
                List.of(p3, p1),
                List.of(),
                List.of(),
                true);

        assertEquals(
                List.of("ik-0", "ik-2"),
                rig.ikConstraints().stream().map(IkConstraintDefinition::id).toList());
        assertEquals(
                List.of("tc-1", "tc-5"),
                rig.transformConstraints().stream()
                        .map(TransformConstraintDefinition::id)
                        .toList());
        assertEquals(
                List.of("p-1", "p-3"),
                rig.physicsConfigs().stream().map(SkeletalPhysicsConfig::id).toList());

        // Last IK in sorted order (ik2 targeting (80, 0)) wins over ik0 targeting (0, 80).
        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Point2 tip = pose.worldPose("root").tipPosition(80.0);
        assertEquals(80.0f, tip.x(), 1e-2f);
        assertEquals(0.0f, tip.y(), 1e-2f);
    }

    @Test
    void dqsWithNonUnitScaleMatchesReferenceOutputExactly() {
        final BoneDefinition b0 = new BoneDefinition(
                "b0",
                "B0",
                Optional.empty(),
                80.0,
                new BoneTransform(10.0, 15.0, 20.0, 1.0, 1.0, 0.0, 0.0),
                new BoneTransform(5.0, -3.0, 35.0, 1.5, 0.8, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition b1 = new BoneDefinition(
                "b1",
                "B1",
                Optional.of("b0"),
                70.0,
                new BoneTransform(80.0, 0.0, -10.0, 1.0, 1.0, 0.0, 0.0),
                new BoneTransform(0.0, 4.0, -40.0, 1.25, 1.15, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-dqs",
                "m",
                "DqsRig",
                Optional.empty(),
                List.of(b0, b1),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, Map.of());

        final List<Point2> restPoints = List.of(
                new Point2(15.0f, 25.0f),
                new Point2(60.0f, 40.0f),
                new Point2(110.0f, -15.0f),
                new Point2(145.0f, 30.0f));
        final Map<Integer, ControlPointWeights> weights = Map.of(
                0, new ControlPointWeights(0, List.of(new BoneWeight("b0", 0.7), new BoneWeight("b1", 0.3))),
                1, new ControlPointWeights(1, List.of(new BoneWeight("b0", 0.5), new BoneWeight("b1", 0.5))),
                2, new ControlPointWeights(2, List.of(new BoneWeight("b0", 0.2), new BoneWeight("b1", 0.8))),
                3, new ControlPointWeights(3, List.of(new BoneWeight("b1", 1.0))));

        final List<Point2> actual = WarpGridSkinningSolver.deform(restPoints, pose, weights, SkinningMethod.DQS);
        for (int i = 0; i < restPoints.size(); i++) {
            final Point2 expected =
                    referenceDqs(restPoints.get(i), weights.get(i).weights(), pose);
            assertEquals(expected.x(), actual.get(i).x(), 1e-5f);
            assertEquals(expected.y(), actual.get(i).y(), 1e-5f);
        }
    }

    @Test
    void bakeExistingAuthoringGridReusesWrittenEditsForMultiAxisSummary() {
        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "Root",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("D_WARP_2D"));
        final ParameterBoneMapping mapX = new ParameterBoneMapping(
                "ParamX", "b_root", ParameterBoneChannel.ROTATION, -1.0, 0.0, 1.0, -30.0, 0.0, 30.0);
        final ParameterBoneMapping mapY =
                new ParameterBoneMapping("ParamY", "b_root", ParameterBoneChannel.Y, -1.0, 0.0, 1.0, -20.0, 0.0, 20.0);
        final WarpBindingDefinition binding = WarpBindingDefinition.defaults("D_WARP_2D", "D_WARP_2D");
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-2d",
                "m-2d",
                "GridRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(binding),
                List.of(mapX, mapY),
                true);

        final List<Point2> restPoints =
                List.of(new Point2(0f, 0f), new Point2(80f, 0f), new Point2(0f, 40f), new Point2(80f, 40f));
        final List<Float> keys = List.of(-1.0f, 0.0f, 1.0f);
        final List<WarpAuthoringSnapshot.Axis> axes = List.of(
                new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("ParamX"), -1.0f, 0.0f, 1.0f, keys),
                new WarpAuthoringSnapshot.Axis("guid-y", new ParameterId("ParamY"), -1.0f, 0.0f, 1.0f, keys));
        final List<WarpAuthoringSnapshot.Cell> cells = new ArrayList<>();
        final List<WarpAuthoringSnapshot.Form> forms = new ArrayList<>();
        int idx = 0;
        for (final float kx : keys) {
            for (final float ky : keys) {
                final String formGuid = "form-" + idx++;
                cells.add(new WarpAuthoringSnapshot.Cell(
                        formGuid,
                        List.of(
                                new WarpAuthoringSnapshot.Coordinate("guid-x", kx),
                                new WarpAuthoringSnapshot.Coordinate("guid-y", ky))));
                forms.add(new WarpAuthoringSnapshot.Form(formGuid, restPoints));
            }
        }
        final WarpAuthoringSnapshot snapshot =
                new WarpAuthoringSnapshot(new DeformerId("D_WARP_2D"), "src-2d", 1, 1, false, axes, cells, forms);
        final WarpEvaluationSnapshot evalSnapshot = new WarpEvaluationSnapshot(
                new DeformerId("D_WARP_2D"),
                "src-2d",
                1,
                1,
                false,
                restPoints,
                restPoints,
                Optional.of("form-4"),
                true,
                true,
                false,
                false);

        final AtomicInteger writeCalls = new AtomicInteger();
        final AtomicReference<List<WarpKeyformPositions>> writtenEditsRef = new AtomicReference<>(List.of());
        final WarpDeformer warp = (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId("D_WARP_2D");
                    case "evaluationSnapshot" -> evalSnapshot;
                    case "authoringSnapshot" -> snapshot;
                    case "setOrdinaryKeyformCanvasPositions" -> {
                        writeCalls.incrementAndGet();
                        @SuppressWarnings("unchecked")
                        final List<WarpKeyformPositions> edits = (List<WarpKeyformPositions>) args[1];
                        writtenEditsRef.set(List.copyOf(edits));
                        yield null;
                    }
                    default -> null;
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> "id".equals(method.getName()) ? new ModelId("m-2d") : null);

        final List<WarpDeformerBaker.WarpBakePlan> plans =
                SdkWarpDeformerBakeExecutor.bakeBindingOnWarp(model, rig, binding, warp, Map.of());

        assertEquals(1, writeCalls.get());
        assertEquals(9, writtenEditsRef.get().size());
        assertEquals(2, plans.size());
        assertEquals("ParamX", plans.get(0).parameterId());
        assertEquals("ParamY", plans.get(1).parameterId());
        assertEquals(3, plans.get(0).samples().size());
        assertEquals(3, plans.get(1).samples().size());

        // Each axis summary sample must reuse the exact neutral-slice controlPoints written to
        // setOrdinaryKeyformCanvasPositions.
        final Map<String, List<Point2>> writtenByForm = new LinkedHashMap<>();
        for (final WarpKeyformPositions edit : writtenEditsRef.get()) {
            writtenByForm.put(edit.formGuid(), edit.controlPoints());
        }
        // ParamX at +1.0 with ParamY == 0.0 is cell index 7 (kx=1.0, ky=0.0 -> form-7).
        assertEquals(writtenByForm.get("form-7"), plans.get(0).samples().get(2).controlPoints());
        // ParamY at +1.0 with ParamX == 0.0 is cell index 5 (kx=0.0, ky=1.0 -> form-5).
        assertEquals(writtenByForm.get("form-5"), plans.get(1).samples().get(2).controlPoints());
    }

    private static Point2 referenceDqs(final Point2 restPt, final List<BoneWeight> weights, final RigPoseState pose) {
        DualQuaternion2D ref = null;
        double rw = 0.0;
        double rz = 0.0;
        double dx = 0.0;
        double dy = 0.0;
        double scaledX = 0.0;
        double scaledY = 0.0;
        double totalW = 0.0;
        for (final BoneWeight bw : weights) {
            final WorldTransform skin = pose.skinningMatrix(bw.boneId());
            final DualQuaternion2D dq = DualQuaternion2D.fromSkinningMatrix(skin);
            double w = bw.weight();
            totalW += w;
            final WorldTransform restWorld = pose.restWorld(bw.boneId());
            final WorldTransform poseWorld = pose.worldPose(bw.boneId());
            final double sx = poseWorld.worldScaleX() / restWorld.worldScaleX();
            final double sy = poseWorld.worldScaleY() / restWorld.worldScaleY();
            final WorldTransform invRest = restWorld.inverse();
            final double lx = invRest.applyX(restPt.x(), restPt.y()) * sx;
            final double ly = invRest.applyY(restPt.x(), restPt.y()) * sy;
            scaledX += w * restWorld.applyX(lx, ly);
            scaledY += w * restWorld.applyY(lx, ly);
            if (ref == null) {
                ref = dq;
            } else if (ref.realDot(dq) < 0.0) {
                w = -w;
            }
            rw += w * dq.rw();
            rz += w * dq.rz();
            dx += w * dq.dx();
            dy += w * dq.dy();
        }
        final DualQuaternion2D blended = new DualQuaternion2D(rw, rz, dx, dy).normalized();
        return blended.transformPoint(scaledX / totalW, scaledY / totalW);
    }

    private static VirtualBoneRig rigWithParam(
            final String rigId, final String modelGuid, final String paramId, final String backingDeformerId) {
        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "Root",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final ParameterBoneMapping mapping = new ParameterBoneMapping(
                paramId, "b_root", ParameterBoneChannel.ROTATION, -30.0, 0.0, 30.0, -45.0, 0.0, 45.0);
        return new VirtualBoneRig(
                rigId,
                modelGuid,
                rigId,
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(mapping),
                true);
    }

    private static Parameter fakeParameter(final String paramId) {
        return (Parameter) Proxy.newProxyInstance(
                Parameter.class.getClassLoader(),
                new Class<?>[] {Parameter.class},
                (proxy, method, args) -> "id".equals(method.getName()) ? new ParameterId(paramId) : null);
    }

    private static VirtualBoneDeformerPlugin createEnabledPlugin(final String activeModelGuid) {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final DisposableScope scope = new DisposableScope();
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? List.of() : null);
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ModelId(activeModelGuid);
                    case "deformers" -> deformers;
                    default -> null;
                });
        final CubismModelAccess modelAccess = () -> model;
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : Optional.empty());
        final ActionRegistry actions = (ActionRegistry) Proxy.newProxyInstance(
                ActionRegistry.class.getClassLoader(),
                new Class<?>[] {ActionRegistry.class},
                (proxy, method, args) -> "register".equals(method.getName()) ? (Registration) () -> {} : null);
        final var services = PluginServices.builder().build();
        final PluginLocalization i18n = (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (p, m, a) -> switch (m.getName()) {
                    case "locale" -> Locale.ROOT;
                    case "contains" -> true;
                    default -> a != null && a.length > 0 ? String.valueOf(a[0]) : "";
                });
        final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "logger" -> NoopPluginLogger.INSTANCE;
                    case "localization" -> i18n;
                    case "storage" -> storage;
                    case "cubism" -> cubism;
                    case "services" -> services;
                    case "actions" -> actions;
                    case "uiScheduler" -> FakeDirectUiScheduler.direct();
                    case "disposableScope" -> scope;
                    default -> null;
                });
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(context);
        plugin.enable();
        return plugin;
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (final InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
