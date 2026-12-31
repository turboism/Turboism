package dev.turboism.plugin.animationcurvetools.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.lang.reflect.Proxy;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class CurveBatchPlannerTest {

    @Test
    void coversAllEightFamiliesAndTwentyFivePresets() {
        final AnimationEasingPreset[] all = AnimationEasingPreset.values();
        assertEquals(25, all.length);
        final Set<String> families = java.util.Arrays.stream(all)
                .map(AnimationEasingPreset::family)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        assertEquals(Set.of("Basic", "Cubic", "Sine", "Quad", "Quart", "Quint", "Expo", "Circ"), families);
    }

    @Test
    void plansEasingPresetTidyHandlesAndFrameStepWithinBudget() {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                0,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(25.0f, 0.2, false))); // out-of-range (> 20)
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                20,
                1.0,
                AnimationCurveType.BEZIER,
                Optional.of(new AnimationBezierHandle(-5.0f, 0.8, false)), // out-of-range (< 0)
                Optional.of(new AnimationBezierHandle(28.0f, 1.0, false)));
        final AnimationKeyframe k2 = AnimationKeyframe.scalar(
                40,
                0.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(35.0f, 0.1, false)),
                Optional.empty());

        final AnimationAttribute editableAttr = fakeAttribute(
                "attr-1", "ParamAngleX", true, List.of(k0, k1, k2), Optional.of(new ParameterId("ParamAngleX")));
        final AnimationAttribute lockedAttr =
                fakeAttribute("attr-locked", "ParamAngleY", false, List.of(k0, k1), Optional.empty());
        final AnimationTrack track = fakeTrack("track-1", "HeroModel", true, List.of(editableAttr, lockedAttr));
        final AnimationScene scene = fakeScene(List.of(track));

        // 1. Easing Preset
        final CurveBatchPlanner.BatchPlan presetPlan = CurveBatchPlanner.planEasingPreset(
                scene, Set.of("attr-1", "attr-locked"), 0, 40, AnimationEasingPreset.CUBIC_IN_OUT);
        assertTrue(presetPlan.canCommit());
        assertEquals(1, presetPlan.affectedAttributeCount());
        assertEquals(2, presetPlan.intervalCount());
        assertEquals(2, presetPlan.operations().size());
        assertEquals(List.of("HeroModel / ParamAngleY"), presetPlan.lockedAttributeNames());
        assertTrue(presetPlan.operations().get(0) instanceof AnimationKeyframeBatchOperation.ApplyEasingPreset);

        // 2. Tidy Handles detects 2 out-of-range handles
        final CurveBatchPlanner.BatchPlan tidyPlan = CurveBatchPlanner.planTidyHandles(scene, Set.of("attr-1"), 0, 40);
        assertTrue(tidyPlan.canCommit());
        assertEquals(2, tidyPlan.outOfRangeHandleCount());
        assertEquals(2, tidyPlan.operations().size());
        assertTrue(tidyPlan.operations().get(0) instanceof AnimationKeyframeBatchOperation.TidyHandles);

        // 3. Apply Frame Step (on 2s and on 3s)
        final CurveBatchPlanner.BatchPlan step2 = CurveBatchPlanner.planFrameStep(scene, Set.of("attr-1"), 0, 40, 2);
        assertTrue(step2.canCommit());
        assertEquals(20, step2.estimatedMaterializedKeyframes());
        final CurveBatchPlanner.BatchPlan step3 = CurveBatchPlanner.planFrameStep(scene, Set.of("attr-1"), 0, 40, 3);
        assertTrue(step3.canCommit());
        assertEquals(14, step3.estimatedMaterializedKeyframes());
    }

    @Test
    void enforcesMaxKeyframeBatchOperationsCeilingOnFrameStep() {
        final AnimationAttribute attr = fakeAttribute("attr-1", "ParamAngleX", true, List.of(), Optional.empty());
        final AnimationTrack track = fakeTrack("track-1", "HeroModel", true, List.of(attr));
        final AnimationScene scene = fakeScene(List.of(track));

        // 10000 frames / step 2 = 5000 STEP keys > 4096 ceiling
        final CurveBatchPlanner.BatchPlan overBudget =
                CurveBatchPlanner.planFrameStep(scene, Set.of("attr-1"), 0, 10_000, 2);
        assertTrue(overBudget.budgetExceeded());
        assertFalse(overBudget.canCommit());
        assertTrue(overBudget.warnings().contains("BUDGET_EXCEEDED"));
    }

    @Test
    void capturesBezierHandlesIntoPasteRequest() {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                10,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(14.0f, 0.1, false)));
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                20,
                1.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(17.0f, 0.9, false)),
                Optional.empty());
        final AnimationAttribute attr = fakeAttribute(
                "attr-1", "ParamAngleX", true, List.of(k0, k1), Optional.of(new ParameterId("ParamAngleX")));
        final AnimationTrack track = fakeTrack("track-1", "HeroModel", true, List.of(attr));

        final CurvePasteSnapshotBuilder.CapturedCurveClip clip = CurvePasteSnapshotBuilder.capture(track, attr, 10, 20);
        assertEquals(2, clip.keyframes().size());
        assertTrue(clip.keyframes().get(0).incomingSegment().isEmpty());
        assertTrue(clip.keyframes().get(1).incomingSegment().isPresent());
        assertEquals(
                AnimationCurveType.BEZIER,
                clip.keyframes().get(1).incomingSegment().get().curveType());
        assertEquals(
                14.0f,
                clip.keyframes()
                        .get(1)
                        .incomingSegment()
                        .get()
                        .prevOutHandle()
                        .get()
                        .frame());
        assertEquals(
                17.0f,
                clip.keyframes().get(1).incomingSegment().get().inHandle().get().frame());

        final AnimationBezierKeyPasteRequest req = CurvePasteSnapshotBuilder.buildRequest(
                clip,
                "track-2",
                Optional.empty(),
                Optional.of(new ParameterId("ParamAngleZ")),
                15,
                true,
                AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE);
        assertEquals(2, req.entries().size());
        assertEquals(15, req.offsetFrame());
        assertTrue(req.replaceExistingInRange());
        assertEquals(AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE, req.missingParameterPolicy());
    }

    private static AnimationAttribute fakeAttribute(
            final String guid,
            final String name,
            final boolean editable,
            final List<AnimationKeyframe> keyframes,
            final Optional<ParameterId> paramId) {
        return (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id", "guid" -> guid;
                    case "name" -> name;
                    case "effectId" -> "live2dParam";
                    case "parameterId" -> paramId;
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "active" -> true;
                    case "editable" -> editable;
                    case "keyframes" -> keyframes;
                    case "toString" -> name;
                    case "hashCode" -> guid.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static AnimationTrack fakeTrack(
            final String guid, final String name, final boolean editable, final List<AnimationAttribute> attrs) {
        return (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                    case "startFrame" -> 0;
                    case "durationFrames" -> 120;
                    case "keyframeFrames" -> List.of();
                    case "visible", "editable" -> editable;
                    case "muted", "repeat" -> false;
                    case "children" -> List.of();
                    case "attributes" -> attrs;
                    case "linkedModelGuid", "linkedSceneGuid" -> Optional.empty();
                    case "userDataEvents" -> Map.of();
                    case "toString" -> name;
                    case "hashCode" -> guid.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static AnimationScene fakeScene(final List<AnimationTrack> tracks) {
        return (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> "scene-1";
                    case "name" -> "Scene1";
                    case "tag" -> Optional.empty();
                    case "markers" -> Map.of();
                    case "startFrame", "workspaceStartFrame" -> 0;
                    case "durationFrames", "workspaceEndFrame" -> 120;
                    case "framesPerSecond" -> 30.0;
                    case "width" -> 1920;
                    case "height" -> 1080;
                    case "loopMotion" -> true;
                    case "tracks" -> tracks;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
