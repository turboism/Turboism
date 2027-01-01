package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.pose.McpAnimationFrameEvaluator;
import dev.turboism.plugin.mcp.geometry.pose.McpAnimationSceneSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class McpAnimationFrameEvaluatorTest {

    @Test
    void evaluatesAllFiveCurveTypesWithExactAnimationCurveToolsParity() {
        final AnimationBezierHandle outHandle = new AnimationBezierHandle(3.0F, 0.9, false);
        final AnimationBezierHandle inHandle = new AnimationBezierHandle(7.0F, 0.1, false);
        for (AnimationCurveType type : AnimationCurveType.values()) {
            final var attr = new McpAnimationSceneSnapshot.AttributeSnapshot(
                    "attr-" + type.name(),
                    "live2dParam_ParamAngleX",
                    "ParamAngleX",
                    "Live2DParameter",
                    Optional.of("ParamAngleX"),
                    Optional.empty(),
                    AnimationAttributeKind.FLOAT,
                    true,
                    OptionalInt.empty(),
                    OptionalInt.empty(),
                    List.of(
                            new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                    0,
                                    OptionalDouble.of(0.0),
                                    Optional.of(type),
                                    Optional.empty(),
                                    type == AnimationCurveType.BEZIER ? Optional.of(outHandle) : Optional.empty()),
                            new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                    10,
                                    OptionalDouble.of(10.0),
                                    Optional.of(AnimationCurveType.LINEAR),
                                    type == AnimationCurveType.BEZIER ? Optional.of(inHandle) : Optional.empty(),
                                    Optional.empty())));
            for (double f : List.of(-5.0, 0.0, 2.5, 5.0, 7.5, 10.0, 15.0)) {
                final double actual = McpAnimationFrameEvaluator.evaluateScalarAttribute(attr, f)
                        .orElseThrow();
                final double expected;
                if (f <= 0.0) {
                    expected = 0.0;
                } else if (f >= 10.0) {
                    expected = 10.0;
                } else {
                    expected = AnimationCurveTools.evaluateScalarSegment(
                            0,
                            0.0,
                            10,
                            10.0,
                            type,
                            type == AnimationCurveType.BEZIER ? outHandle : null,
                            type == AnimationCurveType.BEZIER ? inHandle : null,
                            f);
                }
                assertEquals(expected, actual, 1.0e-6, "Mismatch for " + type + " at frame " + f);
            }
        }
    }

    @Test
    void tracksOverridesSkipReasonsAndNonMutatingTrackFilters() {
        final var attr1 = scalarParamAttr("attr-1", "ParamAngleX", 0, 10.0, 60, 10.0, OptionalInt.empty());
        final var attr2 = scalarParamAttr("attr-2", "ParamAngleX", 0, 25.0, 60, 25.0, OptionalInt.empty());
        final var mutedAttr = scalarParamAttr("attr-muted", "ParamAngleX", 0, -30.0, 60, -30.0, OptionalInt.empty());
        final var hiddenAttr = scalarParamAttr("attr-hidden", "ParamAngleX", 0, -20.0, 60, -20.0, OptionalInt.empty());
        final var fadeZeroAttr = scalarParamAttr("attr-fade", "ParamAngleX", 0, 30.0, 60, 30.0, OptionalInt.of(1000));
        final var partAttr = new McpAnimationSceneSnapshot.AttributeSnapshot(
                "attr-part",
                "live2DPartsOpacity_PartEye",
                "PartEye",
                "Live2DPartOpacity",
                Optional.empty(),
                Optional.of("PartEye"),
                AnimationAttributeKind.FLOAT,
                true,
                OptionalInt.empty(),
                OptionalInt.empty(),
                List.of(new McpAnimationSceneSnapshot.KeyframeSnapshot(
                        0,
                        OptionalDouble.of(0.4),
                        Optional.of(AnimationCurveType.LINEAR),
                        Optional.empty(),
                        Optional.empty())));

        final var t1 = modelTrack("track-1", "Base", 0, 60, 0, false, true, false, false, List.of(attr1, partAttr));
        final var t2 = modelTrack("track-2", "Override", 0, 60, 0, false, true, false, false, List.of(attr2));
        final var tMuted = modelTrack("track-muted", "Muted", 0, 60, 0, false, true, true, false, List.of(mutedAttr));
        final var tHidden =
                modelTrack("track-hidden", "Hidden", 0, 60, 0, false, false, false, false, List.of(hiddenAttr));
        final var tFadeZero =
                modelTrack("track-fade", "FadeZero", 0, 60, 0, false, true, false, false, List.of(fadeZeroAttr));

        final var scene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-main",
                "MainScene",
                0,
                60,
                30.0,
                512,
                512,
                false,
                0,
                60,
                12,
                List.of(t1, t2, tMuted, tHidden, tFadeZero));
        final var doc =
                new McpAnimationSceneSnapshot.DocumentSnapshot("TestAnim", "scene-main", Map.of("scene-main", scene));

        // Frame 0: track-1 is overridden by track-2; muted/hidden/zero_weight are tagged accurately.
        final var evalAll = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                0.0,
                Map.of("ParamAngleX", 0.0F),
                Map.of("PartEye", 1.0F),
                McpAnimationFrameEvaluator.TrackSelectionFilter.NONE);
        assertEquals(25.0F, evalAll.parameters().get("ParamAngleX"), 1.0e-5F);
        assertEquals(0.4F, evalAll.partOpacities().get("PartEye"), 1.0e-5F);

        final Map<String, String> reasonByAttr = new java.util.LinkedHashMap<>();
        for (var c : evalAll.contributions()) {
            reasonByAttr.put(c.attributeGuid(), c.reason());
        }
        assertEquals(McpAnimationFrameEvaluator.REASON_OVERRIDDEN, reasonByAttr.get("attr-1"));
        assertEquals(McpAnimationFrameEvaluator.REASON_APPLIED, reasonByAttr.get("attr-part"));
        assertEquals(McpAnimationFrameEvaluator.REASON_APPLIED, reasonByAttr.get("attr-2"));
        assertEquals(McpAnimationFrameEvaluator.REASON_MUTED, reasonByAttr.get("attr-muted"));
        assertEquals(McpAnimationFrameEvaluator.REASON_HIDDEN, reasonByAttr.get("attr-hidden"));
        assertEquals(McpAnimationFrameEvaluator.REASON_ZERO_WEIGHT, reasonByAttr.get("attr-fade"));

        // Non-mutating onlyTrackGuids isolates track-1 so ParamAngleX stays 10.0 and track-2 is filtered_out.
        final var evalOnly1 = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                0.0,
                Map.of("ParamAngleX", 0.0F),
                Map.of("PartEye", 1.0F),
                new McpAnimationFrameEvaluator.TrackSelectionFilter(Set.of("track-1"), Set.of()));
        assertEquals(10.0F, evalOnly1.parameters().get("ParamAngleX"), 1.0e-5F);
        assertTrue(evalOnly1.contributions().stream()
                .anyMatch(c -> "attr-2".equals(c.attributeGuid())
                        && McpAnimationFrameEvaluator.REASON_FILTERED_OUT.equals(c.reason())));

        // Non-mutating excludeTrackGuids excludes track-2 so track-1 wins.
        final var evalExclude2 = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                0.0,
                Map.of("ParamAngleX", 0.0F),
                Map.of("PartEye", 1.0F),
                new McpAnimationFrameEvaluator.TrackSelectionFilter(Set.of(), Set.of("track-2")));
        assertEquals(10.0F, evalExclude2.parameters().get("ParamAngleX"), 1.0e-5F);
    }

    @Test
    void evaluatesNestedSceneTimeRemapWorkAreaRepeatAndCycleGuard() {
        // Nested scene has ParamAngleX linearly from 0 at frame 0 to 100 at frame 100.
        final var nestedAttr = scalarParamAttr("attr-nested", "ParamAngleX", 0, 0.0, 100, 100.0, OptionalInt.empty());
        final var nestedModelTrack =
                modelTrack("nested-model", "NestedModel", 0, 100, 0, false, true, false, false, List.of(nestedAttr));

        // Self-referencing cycle track inside nested scene must be safely skipped without stack overflow.
        final var cycleTrack = new McpAnimationSceneSnapshot.TrackSnapshot(
                "cycle-track",
                "Cycle",
                AnimationTrackKind.SCENE,
                0,
                100,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.of("scene-root"),
                Optional.empty(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());

        final var nestedScene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-nested",
                "NestedScene",
                0,
                100,
                30.0,
                512,
                512,
                false,
                10,
                50,
                0,
                List.of(nestedModelTrack, cycleTrack));

        // Time-remap curve on root scene track maps parent frame 0 -> nested frame 40, parent frame 20 -> nested frame
        // 20.
        final var remapAttr = new McpAnimationSceneSnapshot.AttributeSnapshot(
                "attr-remap",
                "timeRemap",
                "TimeRemap",
                "SceneTimeRemap",
                Optional.empty(),
                Optional.empty(),
                AnimationAttributeKind.FLOAT,
                true,
                OptionalInt.empty(),
                OptionalInt.empty(),
                List.of(
                        new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                0,
                                OptionalDouble.of(40.0),
                                Optional.of(AnimationCurveType.LINEAR),
                                Optional.empty(),
                                Optional.empty()),
                        new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                20,
                                OptionalDouble.of(20.0),
                                Optional.of(AnimationCurveType.LINEAR),
                                Optional.empty(),
                                Optional.empty())));

        final var settings = new AnimationSceneTrackSettings(
                true,
                true,
                0,
                100,
                100,
                0.0,
                100.0,
                new AnimationSceneTrackSettings.SceneSize(512, 512),
                Optional.of("timeRemap"));

        final var sceneTrack = new McpAnimationSceneSnapshot.TrackSnapshot(
                "track-scene-ref",
                "NestedRef",
                AnimationTrackKind.SCENE,
                0,
                60,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.of("scene-nested"),
                Optional.of(settings),
                List.of(remapAttr),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());

        final var rootScene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-root", "RootScene", 0, 60, 30.0, 512, 512, false, 0, 60, 0, List.of(sceneTrack));

        final var doc = new McpAnimationSceneSnapshot.DocumentSnapshot(
                "NestedAnim", "scene-root", Map.of("scene-root", rootScene, "scene-nested", nestedScene));

        // At parent frame 10, timeRemap evaluates to 30.0 -> nested ParamAngleX = 30.0.
        final var eval = McpAnimationFrameEvaluator.evaluateFrame(
                doc, 10.0, Map.of("ParamAngleX", 0.0F), Map.of(), McpAnimationFrameEvaluator.TrackSelectionFilter.NONE);
        assertEquals(30.0F, eval.parameters().get("ParamAngleX"), 1.0e-5F);
        assertTrue(eval.diagnostics().stream().anyMatch(d -> d.contains("cyclic")));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "track-scene-ref/nested-model".equals(c.trackPath())
                        && "RootScene/NestedScene".equals(c.scenePath())
                        && McpAnimationFrameEvaluator.REASON_APPLIED.equals(c.reason())));

        // Nested track path filtering via excludeTrackGuids works on "track-scene-ref/nested-model".
        final var evalExcluded = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                10.0,
                Map.of("ParamAngleX", 0.0F),
                Map.of(),
                new McpAnimationFrameEvaluator.TrackSelectionFilter(Set.of(), Set.of("track-scene-ref/nested-model")));
        assertEquals(0.0F, evalExcluded.parameters().get("ParamAngleX"), 1.0e-5F);
    }

    @Test
    void reportsUnsupportedDynamicEffectsAndEvaluatesFormAnimationInterpolation() {
        final var formTrack = new McpAnimationSceneSnapshot.FormObjectTrackSnapshot(
                "drawable-guid-1",
                "FaceMesh",
                AnimationFormScope.GLOBAL,
                List.of(
                        new McpAnimationSceneSnapshot.FormKeyframeSnapshot(
                                0,
                                List.of(new AnimationFormPoint(0.0, 0.0), new AnimationFormPoint(10.0, 0.0)),
                                Optional.of(new AnimationFormState(
                                        List.of(new AnimationFormPoint(0.0, 0.0), new AnimationFormPoint(10.0, 0.0)),
                                        Optional.of(100),
                                        Optional.of(1.0F),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty()))),
                        new McpAnimationSceneSnapshot.FormKeyframeSnapshot(
                                10,
                                List.of(new AnimationFormPoint(0.0, 20.0), new AnimationFormPoint(10.0, 20.0)),
                                Optional.of(new AnimationFormState(
                                        List.of(new AnimationFormPoint(0.0, 20.0), new AnimationFormPoint(10.0, 20.0)),
                                        Optional.of(200),
                                        Optional.of(0.5F),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty())))),
                Optional.empty());

        final var track = new McpAnimationSceneSnapshot.TrackSnapshot(
                "track-effects",
                "Character",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                60,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.of("model-1"),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                Optional.of(new McpAnimationSceneSnapshot.FormAnimationSnapshot(List.of(formTrack))),
                Optional.of(new AnimationEyeBlinkEffect(
                        true, "EyeBlink", List.of(new ParameterId("ParamEyeLOpen")), false, false)),
                Optional.of(new AnimationLipSyncEffect(
                        true, "LipSync", List.of(new ParameterId("ParamMouthOpenY")), Optional.empty(), false, false)),
                Optional.empty(),
                Optional.of(new McpAnimationSceneSnapshot.MotionSyncSnapshot(
                        Optional.of("ms-1"), false, false, List.of("ms-1"), List.of())),
                List.of());

        final var scene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-1", "Scene1", 0, 60, 30.0, 512, 512, false, 0, 60, 5, List.of(track));
        final var doc = new McpAnimationSceneSnapshot.DocumentSnapshot("Anim", "scene-1", Map.of("scene-1", scene));

        final var eval = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                5.0,
                Map.of("ParamMouthOpenY", 0.0F, "ParamEyeLOpen", 1.0F),
                Map.of(),
                McpAnimationFrameEvaluator.TrackSelectionFilter.NONE);

        // Form animation interpolated halfway at frame 5: y = 10.0, opacity = 0.75, drawOrder = 150.
        final var formOverride = eval.formOverrides().get("drawable-guid-1");
        assertNotNull(formOverride);
        assertEquals(AnimationFormScope.GLOBAL, formOverride.scope());
        assertArrayEquals(new float[] {0.0F, 10.0F, 10.0F, 10.0F}, formOverride.points(), 1.0e-5F);
        assertEquals(Optional.of(150), formOverride.drawOrder());
        assertEquals(0.75F, formOverride.opacity().orElseThrow(), 1.0e-5F);
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> McpAnimationFrameEvaluator.CHANNEL_FORM.equals(c.channelKind())
                        && "drawable-guid-1".equals(c.channelId())
                        && McpAnimationFrameEvaluator.REASON_APPROXIMATED.equals(c.reason())
                        && c.note() != null
                        && c.note().contains("linearly interpolated")
                        && c.note().contains("Bezier")));

        // Exact keyframe at frame 0 is tagged as applied (not approximated).
        final var evalExact = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                0.0,
                Map.of("ParamMouthOpenY", 0.0F, "ParamEyeLOpen", 1.0F),
                Map.of(),
                McpAnimationFrameEvaluator.TrackSelectionFilter.NONE);
        assertTrue(evalExact.contributions().stream()
                .anyMatch(c -> McpAnimationFrameEvaluator.CHANNEL_FORM.equals(c.channelKind())
                        && "drawable-guid-1".equals(c.channelId())
                        && McpAnimationFrameEvaluator.REASON_APPLIED.equals(c.reason())));

        // Dynamic effects explicitly reported as unsupported_dynamic_effect with bake guidance.
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "CMvEffect_LipSync".equals(c.effectId())
                        && McpAnimationFrameEvaluator.REASON_UNSUPPORTED_DYNAMIC_EFFECT.equals(c.reason())));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "CMvEffect_EyeBlink".equals(c.effectId())
                        && McpAnimationFrameEvaluator.REASON_UNSUPPORTED_DYNAMIC_EFFECT.equals(c.reason())));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "MotionSync".equals(c.effectId())
                        && McpAnimationFrameEvaluator.REASON_UNSUPPORTED_DYNAMIC_EFFECT.equals(c.reason())));
        assertTrue(eval.diagnostics().stream().anyMatch(d -> d.contains("turboism.animation.bake")));
        assertTrue(eval.diagnostics().stream().anyMatch(d -> d.contains("turboism.motion_sync.apply")));
    }

    @Test
    void evaluatesOutOfRangeNestedScenesRecursivelyIncludingDeepChildrenFormAndDynamicEffects() {
        final var leafSceneAttr =
                scalarParamAttr("attr-leaf-scene", "ParamAngleY", 0, 5.0, 30, 5.0, OptionalInt.empty());
        final var leafSceneModel = modelTrack(
                "leaf-scene-model", "LeafModel", 0, 30, 0, false, true, false, false, List.of(leafSceneAttr));
        final var leafScene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-leaf", "LeafScene", 0, 30, 30.0, 512, 512, false, 0, 30, 0, List.of(leafSceneModel));

        final var deepParamAttr = scalarParamAttr("attr-deep", "ParamAngleX", 0, 15.0, 30, 15.0, OptionalInt.empty());
        final var deepFormTrack = new McpAnimationSceneSnapshot.FormObjectTrackSnapshot(
                "drawable-deep",
                "DeepMesh",
                AnimationFormScope.LOCAL,
                List.of(new McpAnimationSceneSnapshot.FormKeyframeSnapshot(
                        0, List.of(new AnimationFormPoint(1.0, 2.0)), Optional.empty())),
                Optional.empty());
        final var deepLeafTrack = new McpAnimationSceneSnapshot.TrackSnapshot(
                "deep-model",
                "DeepModel",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                30,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.of("model-1"),
                Optional.empty(),
                Optional.empty(),
                List.of(deepParamAttr),
                Optional.of(new McpAnimationSceneSnapshot.FormAnimationSnapshot(List.of(deepFormTrack))),
                Optional.empty(),
                Optional.of(new AnimationLipSyncEffect(
                        true,
                        "DeepLipSync",
                        List.of(new ParameterId("ParamMouthOpenY")),
                        Optional.empty(),
                        false,
                        false)),
                Optional.empty(),
                Optional.empty(),
                List.of());
        final var innerGroup = new McpAnimationSceneSnapshot.TrackSnapshot(
                "grp-inner",
                "InnerGroup",
                AnimationTrackKind.GROUP,
                0,
                30,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(deepLeafTrack));
        final var outerGroup = new McpAnimationSceneSnapshot.TrackSnapshot(
                "grp-outer",
                "OuterGroup",
                AnimationTrackKind.GROUP,
                0,
                30,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(innerGroup));
        final var nestedLeafRef = new McpAnimationSceneSnapshot.TrackSnapshot(
                "mid-to-leaf",
                "LeafRef",
                AnimationTrackKind.SCENE,
                0,
                30,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.of("scene-leaf"),
                Optional.empty(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
        final var midScene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-mid", "MidScene", 0, 30, 30.0, 512, 512, false, 0, 30, 0, List.of(outerGroup, nestedLeafRef));

        // Root scene track starts at frame 10; evaluating at frame 0 puts the entire nested subtree out of range.
        final var rootSceneRef = new McpAnimationSceneSnapshot.TrackSnapshot(
                "root-to-mid",
                "MidRef",
                AnimationTrackKind.SCENE,
                10,
                20,
                0,
                false,
                true,
                false,
                false,
                true,
                Optional.empty(),
                Optional.of("scene-mid"),
                Optional.empty(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
        final var rootScene = new McpAnimationSceneSnapshot.SceneSnapshot(
                "scene-root", "RootScene", 0, 60, 30.0, 512, 512, false, 0, 60, 0, List.of(rootSceneRef));

        final var doc = new McpAnimationSceneSnapshot.DocumentSnapshot(
                "DeepOutOfRangeAnim",
                "scene-root",
                Map.of("scene-root", rootScene, "scene-mid", midScene, "scene-leaf", leafScene));

        final var eval = McpAnimationFrameEvaluator.evaluateFrame(
                doc,
                0.0,
                Map.of("ParamAngleX", 0.0F, "ParamAngleY", 0.0F, "ParamMouthOpenY", 0.0F),
                Map.of(),
                McpAnimationFrameEvaluator.TrackSelectionFilter.NONE);

        assertEquals(0.0F, eval.parameters().get("ParamAngleX"), 1.0e-5F);
        assertEquals(0.0F, eval.parameters().get("ParamAngleY"), 1.0e-5F);
        assertTrue(eval.formOverrides().isEmpty());

        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "root-to-mid/grp-outer/grp-inner/deep-model".equals(c.trackPath())
                        && "ParamAngleX".equals(c.channelId())
                        && McpAnimationFrameEvaluator.REASON_OUT_OF_RANGE.equals(c.reason())));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "root-to-mid/grp-outer/grp-inner/deep-model".equals(c.trackPath())
                        && McpAnimationFrameEvaluator.CHANNEL_FORM.equals(c.channelKind())
                        && "drawable-deep".equals(c.channelId())
                        && McpAnimationFrameEvaluator.REASON_OUT_OF_RANGE.equals(c.reason())));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "root-to-mid/grp-outer/grp-inner/deep-model".equals(c.trackPath())
                        && "CMvEffect_LipSync".equals(c.effectId())
                        && McpAnimationFrameEvaluator.REASON_OUT_OF_RANGE.equals(c.reason())));
        assertTrue(eval.contributions().stream()
                .anyMatch(c -> "root-to-mid/mid-to-leaf/leaf-scene-model".equals(c.trackPath())
                        && "RootScene/MidScene/LeafScene".equals(c.scenePath())
                        && "ParamAngleY".equals(c.channelId())
                        && McpAnimationFrameEvaluator.REASON_OUT_OF_RANGE.equals(c.reason())));
    }

    private static McpAnimationSceneSnapshot.AttributeSnapshot scalarParamAttr(
            final String guid,
            final String paramId,
            final int f0,
            final double v0,
            final int f1,
            final double v1,
            final OptionalInt fadeInMillis) {
        return new McpAnimationSceneSnapshot.AttributeSnapshot(
                guid,
                "live2dParam_" + paramId,
                paramId,
                "Live2DParameter",
                Optional.of(paramId),
                Optional.empty(),
                AnimationAttributeKind.FLOAT,
                true,
                fadeInMillis,
                OptionalInt.empty(),
                List.of(
                        new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                f0,
                                OptionalDouble.of(v0),
                                Optional.of(AnimationCurveType.LINEAR),
                                Optional.empty(),
                                Optional.empty()),
                        new McpAnimationSceneSnapshot.KeyframeSnapshot(
                                f1,
                                OptionalDouble.of(v1),
                                Optional.of(AnimationCurveType.LINEAR),
                                Optional.empty(),
                                Optional.empty())));
    }

    private static McpAnimationSceneSnapshot.TrackSnapshot modelTrack(
            final String guid,
            final String name,
            final int start,
            final int duration,
            final int offset,
            final boolean repeat,
            final boolean visible,
            final boolean muted,
            final boolean solo,
            final List<McpAnimationSceneSnapshot.AttributeSnapshot> attrs) {
        return new McpAnimationSceneSnapshot.TrackSnapshot(
                guid,
                name,
                AnimationTrackKind.LIVE2D_MODEL,
                start,
                duration,
                offset,
                repeat,
                visible,
                muted,
                solo,
                solo || visible,
                Optional.of("model-1"),
                Optional.empty(),
                Optional.empty(),
                attrs,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }
}
