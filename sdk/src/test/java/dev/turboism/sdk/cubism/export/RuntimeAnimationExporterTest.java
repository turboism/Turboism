package dev.turboism.sdk.cubism.export;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RuntimeAnimationExporterTest {

    @Test
    void exportsAndValidatesAllFiveCubismRuntimeFormats() {
        final AnimationScene scene = sampleScene();
        final var settings = new RuntimeAnimationExportSettings(
                "Idle",
                Set.of(RuntimeAnimationAssetKind.values()),
                0.25,
                0.5,
                List.of(new RuntimeAnimationExportSettings.ExpressionParameter("ParamAngleX", 10.0, "Add")),
                List.of(List.of(
                        new RuntimeAnimationExportSettings.PosePart("PartArmLA", List.of("PartArmLA2")),
                        new RuntimeAnimationExportSettings.PosePart("PartArmLB", List.of()))),
                List.of(new RuntimeAnimationExportSettings.UserDataEntry("ArtMesh", "ArtMesh0", "blink")),
                true,
                Map.of("ParamAngleX", 0.15),
                Map.of("ParamAngleX", 0.35),
                List.of(new RuntimeAnimationExportSettings.MotionUserDataEvent(1.0, "Footstep")));

        final List<RuntimeAnimationAsset> assets = RuntimeAnimationExporter.export(scene, settings);
        assertEquals(5, assets.size());
        assertEquals(
                List.of(
                        "Idle.motion3.json",
                        "Idle.exp3.json",
                        "Idle.pose3.json",
                        "Idle.fade.json",
                        "Idle.userdata3.json"),
                assets.stream().map(RuntimeAnimationAsset::fileName).toList());

        final Map<String, ?> motion3 = Json.parseObject(assets.get(0).jsonContent());
        assertEquals(3L, motion3.get("Version"));
        final Map<?, ?> meta = (Map<?, ?>) motion3.get("Meta");
        assertEquals(1L, meta.get("CurveCount"));
        assertEquals(3L, meta.get("TotalSegmentCount"));
        assertEquals(6L, meta.get("TotalPointCount"));
        assertEquals(1L, meta.get("UserDataCount"));
        assertEquals(0.25, ((Number) meta.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(0.5, ((Number) meta.get("FadeOutTime")).doubleValue(), 1e-6);
        assertEquals(Boolean.TRUE, meta.get("AreBeziersRestricted"));
        final List<?> curves = (List<?>) motion3.get("Curves");
        final Map<?, ?> curve = (Map<?, ?>) curves.get(0);
        assertEquals("Parameter", curve.get("Target"));
        assertEquals("ParamAngleX", curve.get("Id"));
        assertEquals(0.15, ((Number) curve.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(0.35, ((Number) curve.get("FadeOutTime")).doubleValue(), 1e-6);
        final List<?> segments = (List<?>) curve.get("Segments");
        // [0.0, 0.0, BEZIER(1), 0.2, 2.0, 0.8, 8.0, 1.0, 10.0, STEP(2), 2.0, 20.0, LINEAR(0), 3.0, 0.0]
        assertEquals(15, segments.size());
        assertEquals(1L, segments.get(2));
        assertEquals(2L, segments.get(9));
        assertEquals(0L, segments.get(12));

        final Map<String, ?> exp3 = Json.parseObject(assets.get(1).jsonContent());
        assertEquals("Live2D Expression", exp3.get("Type"));
        assertEquals(1, ((List<?>) exp3.get("Parameters")).size());

        final Map<String, ?> pose3 = Json.parseObject(assets.get(2).jsonContent());
        assertEquals("Live2D Pose", pose3.get("Type"));
        assertEquals(1, ((List<?>) pose3.get("Groups")).size());

        final Map<String, ?> fade = Json.parseObject(assets.get(3).jsonContent());
        assertEquals(0L, fade.get("Version"));
        assertEquals(List.of("ParamAngleX"), fade.get("ParameterIds"));
        assertEquals(0.15, ((Number) ((List<?>) fade.get("ParameterFadeInTimes")).get(0)).doubleValue(), 1e-6);
        assertEquals(0.35, ((Number) ((List<?>) fade.get("ParameterFadeOutTimes")).get(0)).doubleValue(), 1e-6);

        final Map<String, ?> userData3 = Json.parseObject(assets.get(4).jsonContent());
        assertEquals(3L, userData3.get("Version"));
        assertEquals(1, ((List<?>) userData3.get("UserData")).size());
    }

    @Test
    void motionOnlyAndFromSceneInheritFadeAndBezierRestrictionFromScene() {
        final AnimationScene scene = sceneWithMetadata(1250, 750, false);

        final var motionSettings = RuntimeAnimationExportSettings.motionOnly("Walk", scene);
        assertEquals("Walk", motionSettings.baseName());
        assertEquals(Set.of(RuntimeAnimationAssetKind.MOTION3), motionSettings.kinds());
        assertEquals(1.25, motionSettings.fadeInTime(), 1e-6);
        assertEquals(0.75, motionSettings.fadeOutTime(), 1e-6);
        assertFalse(motionSettings.areBeziersRestricted());

        final List<RuntimeAnimationAsset> assets = RuntimeAnimationExporter.export(scene, motionSettings);
        assertEquals(1, assets.size());
        final Map<String, ?> motion3 = Json.parseObject(assets.get(0).jsonContent());
        final Map<?, ?> meta = (Map<?, ?>) motion3.get("Meta");
        assertEquals(1.25, ((Number) meta.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(0.75, ((Number) meta.get("FadeOutTime")).doubleValue(), 1e-6);
        assertEquals(Boolean.FALSE, meta.get("AreBeziersRestricted"));

        final var multiSettings = RuntimeAnimationExportSettings.fromScene(
                "Walk",
                Set.of(RuntimeAnimationAssetKind.MOTION3, RuntimeAnimationAssetKind.FADE),
                sceneWithMetadata(0, 2000, true));
        assertEquals(0.0, multiSettings.fadeInTime(), 1e-6);
        assertEquals(2.0, multiSettings.fadeOutTime(), 1e-6);
        assertTrue(multiSettings.areBeziersRestricted());
        assertEquals(
                Set.of(RuntimeAnimationAssetKind.MOTION3, RuntimeAnimationAssetKind.FADE), multiSettings.kinds());

        // Existing 1-arg motionOnly(String) keeps 0.5 / 0.5 / true defaults
        final var legacyDefaults = RuntimeAnimationExportSettings.motionOnly("Legacy");
        assertEquals(0.5, legacyDefaults.fadeInTime(), 1e-6);
        assertEquals(0.5, legacyDefaults.fadeOutTime(), 1e-6);
        assertTrue(legacyDefaults.areBeziersRestricted());

        assertThrows(NullPointerException.class, () -> RuntimeAnimationExportSettings.motionOnly("Walk", null));
        assertThrows(
                NullPointerException.class,
                () -> RuntimeAnimationExportSettings.fromScene(
                        "Walk", Set.of(RuntimeAnimationAssetKind.MOTION3), null));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExportSettings.motionOnly("Walk", sceneWithMetadata(-1, 500, true)));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExportSettings.motionOnly("Walk", sceneWithMetadata(500, -1, true)));
    }

    private AnimationScene sceneWithMetadata(
            final int fadeInMillis, final int fadeOutMillis, final boolean bezierRestricted) {
        final AnimationScene delegate = sampleScene();
        return new AnimationScene() {
            @Override
            public String name() {
                return delegate.name();
            }

            @Override
            public String guid() {
                return delegate.guid();
            }

            @Override
            public Optional<String> tag() {
                return delegate.tag();
            }

            @Override
            public Map<Integer, String> markers() {
                return delegate.markers();
            }

            @Override
            public int startFrame() {
                return delegate.startFrame();
            }

            @Override
            public int durationFrames() {
                return delegate.durationFrames();
            }

            @Override
            public double framesPerSecond() {
                return delegate.framesPerSecond();
            }

            @Override
            public int width() {
                return delegate.width();
            }

            @Override
            public int height() {
                return delegate.height();
            }

            @Override
            public boolean loopMotion() {
                return delegate.loopMotion();
            }

            @Override
            public int workspaceStartFrame() {
                return delegate.workspaceStartFrame();
            }

            @Override
            public int workspaceEndFrame() {
                return delegate.workspaceEndFrame();
            }

            @Override
            public List<AnimationTrack> tracks() {
                return delegate.tracks();
            }

            @Override
            public AnimationCurveType defaultCurveType() {
                return delegate.defaultCurveType();
            }

            @Override
            public int fadeInMillis() {
                return fadeInMillis;
            }

            @Override
            public int fadeOutMillis() {
                return fadeOutMillis;
            }

            @Override
            public boolean bezierRestricted() {
                return bezierRestricted;
            }
        };
    }

    @Test
    void fadeJsonFallsBackToNativeAttributeFadesWhenOverridesAreAbsent() {
        final AnimationAttribute nativeFadeAttr = new AnimationAttribute() {
            @Override
            public String id() {
                return "ParamAngleX";
            }

            @Override
            public String name() {
                return "Angle X";
            }

            @Override
            public String guid() {
                return "attr-native-fade";
            }

            @Override
            public String effectId() {
                return "Param";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamAngleX"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 10.0));
            }

            @Override
            public java.util.OptionalInt fadeInMillis() {
                return java.util.OptionalInt.of(250);
            }

            @Override
            public java.util.OptionalInt fadeOutMillis() {
                return java.util.OptionalInt.of(750);
            }
        };
        final AnimationAttribute noFadeAttr = attribute(
                "ParamAngleY",
                "Angle Y",
                "attr-no-fade",
                Optional.of(new ParameterId("ParamAngleY")),
                Optional.empty(),
                List.of(AnimationKeyframe.scalar(0, 0.0)));
        final AnimationScene scene =
                sceneWith(List.of(trackWith("track-fade", List.of(nativeFadeAttr, noFadeAttr), Map.of())), 0, Map.of());

        // 1) No explicit overrides: native attribute fade (250ms -> 0.25s, 750ms -> 0.75s); ParamAngleY uses global
        // (0.5 / 0.8)
        final var noOverrides = new RuntimeAnimationExportSettings(
                "NativeFade",
                Set.of(RuntimeAnimationAssetKind.FADE),
                0.5,
                0.8,
                List.of(),
                List.of(),
                List.of(),
                true,
                Map.of(),
                Map.of(),
                List.of());
        final Map<String, ?> fadeDoc = Json.parseObject(RuntimeAnimationExporter.exportFadeJson(scene, noOverrides));
        assertEquals(List.of("ParamAngleX", "ParamAngleY"), fadeDoc.get("ParameterIds"));
        final List<?> fadeIns = (List<?>) fadeDoc.get("ParameterFadeInTimes");
        final List<?> fadeOuts = (List<?>) fadeDoc.get("ParameterFadeOutTimes");
        assertEquals(0.25, ((Number) fadeIns.get(0)).doubleValue(), 1e-6);
        assertEquals(0.75, ((Number) fadeOuts.get(0)).doubleValue(), 1e-6);
        assertEquals(0.5, ((Number) fadeIns.get(1)).doubleValue(), 1e-6);
        assertEquals(0.8, ((Number) fadeOuts.get(1)).doubleValue(), 1e-6);

        // 2) Explicit override on ParamAngleX takes precedence over native attribute fade
        final var withOverride = new RuntimeAnimationExportSettings(
                "OverrideFade",
                Set.of(RuntimeAnimationAssetKind.FADE),
                0.5,
                0.8,
                List.of(),
                List.of(),
                List.of(),
                true,
                Map.of("ParamAngleX", 0.1),
                Map.of("ParamAngleX", 0.2),
                List.of());
        final Map<String, ?> overriddenDoc =
                Json.parseObject(RuntimeAnimationExporter.exportFadeJson(scene, withOverride));
        assertEquals(0.1, ((Number) ((List<?>) overriddenDoc.get("ParameterFadeInTimes")).get(0)).doubleValue(), 1e-6);
        assertEquals(0.2, ((Number) ((List<?>) overriddenDoc.get("ParameterFadeOutTimes")).get(0)).doubleValue(), 1e-6);
    }

    @Test
    void motion3JsonMatchesFadeJsonForNativeAttributeFadesAndExplicitOverrides() {
        final AnimationAttribute nativeFadeAttr = new AnimationAttribute() {
            @Override
            public String id() {
                return "ParamAngleX";
            }

            @Override
            public String name() {
                return "Angle X";
            }

            @Override
            public String guid() {
                return "attr-motion3-native-fade";
            }

            @Override
            public String effectId() {
                return "Param";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamAngleX"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 10.0));
            }

            @Override
            public java.util.OptionalInt fadeInMillis() {
                return java.util.OptionalInt.of(250);
            }

            @Override
            public java.util.OptionalInt fadeOutMillis() {
                return java.util.OptionalInt.of(750);
            }
        };
        final AnimationAttribute noFadeAttr = attribute(
                "ParamAngleY",
                "Angle Y",
                "attr-motion3-no-fade",
                Optional.of(new ParameterId("ParamAngleY")),
                Optional.empty(),
                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 5.0)));
        final AnimationScene scene = sceneWith(
                List.of(trackWith("track-motion3-fade", List.of(nativeFadeAttr, noFadeAttr), Map.of())), 0, Map.of());

        // 1) Native fallback path: motion3 curve FadeInTime/FadeOutTime match fade.json for nativeFadeAttr,
        // and noFadeAttr omits per-curve fade (inheriting Meta.FadeInTime/FadeOutTime == fade.json fallback).
        final var nativeSettings = new RuntimeAnimationExportSettings(
                "NativeAlign",
                Set.of(RuntimeAnimationAssetKind.MOTION3, RuntimeAnimationAssetKind.FADE),
                0.5,
                0.8,
                List.of(),
                List.of(),
                List.of(),
                true,
                Map.of(),
                Map.of(),
                List.of());
        final Map<String, ?> motion3Native =
                Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, nativeSettings));
        final Map<String, ?> fadeNative =
                Json.parseObject(RuntimeAnimationExporter.exportFadeJson(scene, nativeSettings));
        final List<?> nativeCurves = (List<?>) motion3Native.get("Curves");
        final Map<?, ?> curveX = (Map<?, ?>) nativeCurves.get(0);
        final Map<?, ?> curveY = (Map<?, ?>) nativeCurves.get(1);
        final List<?> fadeNativeIns = (List<?>) fadeNative.get("ParameterFadeInTimes");
        final List<?> fadeNativeOuts = (List<?>) fadeNative.get("ParameterFadeOutTimes");
        assertEquals(0.25, ((Number) curveX.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(0.75, ((Number) curveX.get("FadeOutTime")).doubleValue(), 1e-6);
        assertEquals(
                ((Number) fadeNativeIns.get(0)).doubleValue(), ((Number) curveX.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(
                ((Number) fadeNativeOuts.get(0)).doubleValue(),
                ((Number) curveX.get("FadeOutTime")).doubleValue(),
                1e-6);
        assertFalse(curveY.containsKey("FadeInTime"));
        assertFalse(curveY.containsKey("FadeOutTime"));

        // 2) Explicit override path: settings override takes precedence over native millis identically in both.
        final var overrideSettings = new RuntimeAnimationExportSettings(
                "OverrideAlign",
                Set.of(RuntimeAnimationAssetKind.MOTION3, RuntimeAnimationAssetKind.FADE),
                0.5,
                0.8,
                List.of(),
                List.of(),
                List.of(),
                true,
                Map.of("ParamAngleX", 0.1, "ParamAngleY", 0.4),
                Map.of("ParamAngleX", 0.2, "ParamAngleY", 0.6),
                List.of());
        final Map<String, ?> motion3Override =
                Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, overrideSettings));
        final Map<String, ?> fadeOverride =
                Json.parseObject(RuntimeAnimationExporter.exportFadeJson(scene, overrideSettings));
        final List<?> overrideCurves = (List<?>) motion3Override.get("Curves");
        final Map<?, ?> overrideCurveX = (Map<?, ?>) overrideCurves.get(0);
        final Map<?, ?> overrideCurveY = (Map<?, ?>) overrideCurves.get(1);
        final List<?> fadeOverrideIns = (List<?>) fadeOverride.get("ParameterFadeInTimes");
        final List<?> fadeOverrideOuts = (List<?>) fadeOverride.get("ParameterFadeOutTimes");
        assertEquals(
                ((Number) fadeOverrideIns.get(0)).doubleValue(),
                ((Number) overrideCurveX.get("FadeInTime")).doubleValue(),
                1e-6);
        assertEquals(
                ((Number) fadeOverrideOuts.get(0)).doubleValue(),
                ((Number) overrideCurveX.get("FadeOutTime")).doubleValue(),
                1e-6);
        assertEquals(
                ((Number) fadeOverrideIns.get(1)).doubleValue(),
                ((Number) overrideCurveY.get("FadeInTime")).doubleValue(),
                1e-6);
        assertEquals(
                ((Number) fadeOverrideOuts.get(1)).doubleValue(),
                ((Number) overrideCurveY.get("FadeOutTime")).doubleValue(),
                1e-6);
    }

    @Test
    void motion3SeparatesMarkersFromUserDataClampsBeziersAndClassifiesByExplicitMetadata() {
        final AnimationAttribute partAttr = attribute(
                "opaque-attr-id",
                "Opacity",
                "attr-part",
                Optional.empty(),
                Optional.of(new PartId("PartArmL")),
                List.of(
                        keyframe(
                                0, 0.0, AnimationCurveType.BEZIER, null, new AnimationBezierHandle(-15.0f, 1.0, false)),
                        keyframe(
                                30,
                                1.0,
                                AnimationCurveType.LINEAR,
                                new AnimationBezierHandle(45.0f, 2.0, false),
                                null)));
        final AnimationAttribute misleadingModelAttr = attribute(
                "PartLookingNameWithoutPartId",
                "ModelOpacity",
                "attr-model",
                Optional.empty(),
                Optional.empty(),
                List.of(keyframe(0, 1.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationTrack track =
                trackWith("track-meta", List.of(partAttr, misleadingModelAttr), Map.of(15, "TrackEvent"));
        final AnimationScene scene = sceneWith(List.of(track), 0, Map.of(30, "TimelineMarkerNotUserData"));

        // Restricted Beziers: control-point times clamped to [0.0, 1.0]; markers excluded from UserData
        final var restricted = new RuntimeAnimationExportSettings(
                "Clamped",
                Set.of(RuntimeAnimationAssetKind.MOTION3),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of(),
                true,
                Map.of(),
                Map.of(),
                List.of());
        final Map<String, ?> clampedDoc =
                Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, restricted));
        final Map<?, ?> clampedMeta = (Map<?, ?>) clampedDoc.get("Meta");
        assertEquals(Boolean.TRUE, clampedMeta.get("AreBeziersRestricted"));
        assertEquals(1L, clampedMeta.get("UserDataCount"));
        final List<?> userDataList = (List<?>) clampedDoc.get("UserData");
        assertEquals(1, userDataList.size());
        assertEquals(0.5, ((Number) ((Map<?, ?>) userDataList.get(0)).get("Time")).doubleValue(), 1e-6);
        assertEquals("TrackEvent", ((Map<?, ?>) userDataList.get(0)).get("Value"));

        final List<?> curves = (List<?>) clampedDoc.get("Curves");
        final Map<?, ?> partCurve = (Map<?, ?>) curves.get(0);
        assertEquals("PartOpacity", partCurve.get("Target"));
        assertEquals("PartArmL", partCurve.get("Id"));
        final List<?> segs = (List<?>) partCurve.get("Segments");
        // p1x clamped from -0.5 to 0.0; p2x clamped from 1.5 to 1.0
        assertEquals(0.0, ((Number) segs.get(3)).doubleValue(), 1e-6);
        assertEquals(1.0, ((Number) segs.get(5)).doubleValue(), 1e-6);

        final Map<?, ?> modelCurve = (Map<?, ?>) curves.get(1);
        assertEquals("Model", modelCurve.get("Target"));
        assertEquals("PartLookingNameWithoutPartId", modelCurve.get("Id"));

        // Unrestricted Beziers: control-point times preserved
        final var unrestricted = new RuntimeAnimationExportSettings(
                "Unclamped",
                Set.of(RuntimeAnimationAssetKind.MOTION3),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of(),
                false,
                Map.of(),
                Map.of(),
                List.of());
        final Map<String, ?> unclampedDoc =
                Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, unrestricted));
        assertEquals(Boolean.FALSE, ((Map<?, ?>) unclampedDoc.get("Meta")).get("AreBeziersRestricted"));
        final List<?> unclampedSegs =
                (List<?>) ((Map<?, ?>) ((List<?>) unclampedDoc.get("Curves")).get(0)).get("Segments");
        assertEquals(-0.5, ((Number) unclampedSegs.get(3)).doubleValue(), 1e-6);
        assertEquals(1.5, ((Number) unclampedSegs.get(5)).doubleValue(), 1e-6);
    }

    @Test
    void exp3EvaluatesAllFiveCurveTypesAtPlayheadFrame() {
        final AnimationAttribute linear = attribute(
                "ParamLinear",
                "Linear",
                "a-lin",
                Optional.of(new ParameterId("ParamLinear")),
                Optional.empty(),
                List.of(
                        keyframe(0, 0.0, AnimationCurveType.LINEAR, null, null),
                        keyframe(10, 10.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute bezier = attribute(
                "ParamBezier",
                "Bezier",
                "a-bez",
                Optional.of(new ParameterId("ParamBezier")),
                Optional.empty(),
                List.of(
                        keyframe(0, 0.0, AnimationCurveType.BEZIER, null, new AnimationBezierHandle(2.0f, 10.0, false)),
                        keyframe(
                                10,
                                10.0,
                                AnimationCurveType.LINEAR,
                                new AnimationBezierHandle(8.0f, 10.0, false),
                                null)));
        final AnimationAttribute smooth = attribute(
                "ParamSmooth",
                "Smooth",
                "a-sm",
                Optional.of(new ParameterId("ParamSmooth")),
                Optional.empty(),
                List.of(
                        keyframe(0, 0.0, AnimationCurveType.SMOOTH, null, null),
                        keyframe(10, 10.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute step = attribute(
                "ParamStep",
                "Step",
                "a-st",
                Optional.of(new ParameterId("ParamStep")),
                Optional.empty(),
                List.of(
                        keyframe(0, 2.0, AnimationCurveType.STEP, null, null),
                        keyframe(10, 8.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute invStep = attribute(
                "ParamInvStep",
                "InvStep",
                "a-ist",
                Optional.of(new ParameterId("ParamInvStep")),
                Optional.empty(),
                List.of(
                        keyframe(0, 2.0, AnimationCurveType.INVERSE_STEP, null, null),
                        keyframe(10, 8.0, AnimationCurveType.LINEAR, null, null)));

        final AnimationScene scene = sceneWith(
                List.of(trackWith("t-exp", List.of(linear, bezier, smooth, step, invStep), Map.of())), 5, Map.of());
        final var settings = new RuntimeAnimationExportSettings(
                "Eval", Set.of(RuntimeAnimationAssetKind.EXP3), 0.5, 0.5, List.of(), List.of(), List.of());
        final Map<String, ?> exp3 = Json.parseObject(RuntimeAnimationExporter.exportExp3Json(scene, settings));
        final List<?> params = (List<?>) exp3.get("Parameters");
        assertEquals(5, params.size());
        final Map<String, Double> byId = new java.util.LinkedHashMap<>();
        for (Object item : params) {
            final Map<?, ?> row = (Map<?, ?>) item;
            byId.put((String) row.get("Id"), ((Number) row.get("Value")).doubleValue());
        }
        assertEquals(5.0, byId.get("ParamLinear"), 1e-6);
        assertTrue(
                byId.get("ParamBezier") > 7.0 && byId.get("ParamBezier") < 9.5,
                "Bezier midpoint: " + byId.get("ParamBezier"));
        assertEquals(5.0, byId.get("ParamSmooth"), 1e-6);
        assertEquals(2.0, byId.get("ParamStep"), 1e-6);
        assertEquals(8.0, byId.get("ParamInvStep"), 1e-6);
    }

    @Test
    void derivesPose3AndUserData3FromCubismModelMetadataWhenOverridesEmpty() {
        final Part root = part("PartRoot", Optional.empty());
        final Part armA = part("PartArmA", Optional.of(new PartId("PartRoot")));
        final Part armB = part("PartArmB", Optional.of(new PartId("PartRoot")));
        final Drawable meshWithData = drawable("ArtMeshEye", "blink=true");
        final Drawable meshEmpty = drawable("ArtMeshBlank", "");
        final CubismModel model = modelWith(List.of(root, armA, armB), List.of(meshWithData, meshEmpty));

        final var settings = new RuntimeAnimationExportSettings(
                "ModelDerived",
                Set.of(RuntimeAnimationAssetKind.POSE3, RuntimeAnimationAssetKind.USERDATA3),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of());
        final List<RuntimeAnimationAsset> assets = RuntimeAnimationExporter.export(sampleScene(), model, settings);
        assertEquals(2, assets.size());

        final Map<String, ?> pose3 = Json.parseObject(assets.get(0).jsonContent());
        final List<?> groups = (List<?>) pose3.get("Groups");
        assertEquals(1, groups.size());
        final List<?> group0 = (List<?>) groups.get(0);
        assertEquals(2, group0.size());
        assertEquals("PartArmA", ((Map<?, ?>) group0.get(0)).get("Id"));
        assertEquals("PartArmB", ((Map<?, ?>) group0.get(1)).get("Id"));

        final Map<String, ?> userData3 = Json.parseObject(assets.get(1).jsonContent());
        final List<?> entries = (List<?>) userData3.get("UserData");
        assertEquals(1, entries.size());
        final Map<?, ?> entry = (Map<?, ?>) entries.get(0);
        assertEquals("ArtMesh", entry.get("Target"));
        assertEquals("ArtMeshEye", entry.get("Id"));
        assertEquals("blink=true", entry.get("Value"));
    }

    @Test
    void defaultAnimationMutationMethodsValidateAndFailClosed() {
        final AnimationDocument doc = new AnimationDocument() {
            @Override
            public String animationName() {
                return "Anim";
            }

            @Override
            public int sceneCount() {
                return 0;
            }

            @Override
            public Optional<String> currentSceneName() {
                return Optional.empty();
            }

            @Override
            public List<String> sceneNames() {
                return List.of();
            }
        };
        assertThrows(IllegalArgumentException.class, () -> doc.createScene(" "));
        assertThrows(UnsupportedOperationException.class, () -> doc.createScene("S2"));
        assertThrows(UnsupportedOperationException.class, () -> doc.duplicateScene("g1", "S2"));
        assertThrows(IllegalArgumentException.class, () -> doc.reorderScene("g1", -1));
        assertThrows(UnsupportedOperationException.class, () -> doc.reorderScene("g1", 0));
        assertThrows(UnsupportedOperationException.class, () -> doc.deleteScene("g1"));

        final AnimationScene scene = sampleScene();
        assertThrows(UnsupportedOperationException.class, () -> scene.setStartFrame(0));
        assertThrows(IllegalArgumentException.class, () -> scene.setDurationFrames(0));
        assertThrows(UnsupportedOperationException.class, () -> scene.setDurationFrames(60));
        assertThrows(IllegalArgumentException.class, () -> scene.setFramesPerSecond(0f));
        assertThrows(UnsupportedOperationException.class, () -> scene.setFramesPerSecond(60f));
        assertThrows(UnsupportedOperationException.class, () -> scene.setWidth(1280));
        assertThrows(UnsupportedOperationException.class, () -> scene.setHeight(720));
        assertThrows(UnsupportedOperationException.class, () -> scene.setLoopMotion(false));
        assertThrows(IllegalArgumentException.class, () -> scene.setWorkspaceRange(20, 10));
        assertThrows(UnsupportedOperationException.class, () -> scene.setWorkspaceRange(10, 20));
        assertThrows(UnsupportedOperationException.class, () -> scene.setTag("idle"));
        assertThrows(UnsupportedOperationException.class, () -> scene.setMarker(10, "M"));
        assertThrows(UnsupportedOperationException.class, () -> scene.removeMarker(10));
        assertThrows(UnsupportedOperationException.class, () -> scene.addGroupTrack("Grp"));
        assertThrows(IllegalArgumentException.class, () -> scene.addTrack(AnimationTrackKind.OTHER, "Bad"));
        assertThrows(UnsupportedOperationException.class, () -> scene.addTrack(AnimationTrackKind.SOUND, "Audio"));
        assertThrows(UnsupportedOperationException.class, () -> scene.removeTrack("t1"));
        assertThrows(UnsupportedOperationException.class, () -> scene.reorderTrack("t1", 0));

        final AnimationTrack track = scene.tracks().get(0);
        assertEquals(Map.of(), track.userDataEvents());
        assertThrows(UnsupportedOperationException.class, () -> track.setUserDataEvent(10, "Evt"));
        assertThrows(UnsupportedOperationException.class, () -> track.removeUserDataEvent(10));
        assertThrows(UnsupportedOperationException.class, () -> track.setName("T"));
        assertThrows(UnsupportedOperationException.class, () -> track.setStartFrame(0));
        assertThrows(UnsupportedOperationException.class, () -> track.setDurationFrames(30));
        assertThrows(UnsupportedOperationException.class, () -> track.setVisible(false));
        assertThrows(UnsupportedOperationException.class, () -> track.setEditable(false));
        assertThrows(UnsupportedOperationException.class, () -> track.setMuted(true));
        assertThrows(UnsupportedOperationException.class, () -> track.setRepeat(true));
        assertThrows(UnsupportedOperationException.class, () -> track.addChildGroup("Child"));
        assertThrows(IllegalArgumentException.class, () -> track.addChildTrack(AnimationTrackKind.OTHER, "Bad"));
        assertThrows(UnsupportedOperationException.class, () -> track.addChildTrack(AnimationTrackKind.TEXT, "Label"));
        assertThrows(UnsupportedOperationException.class, () -> track.moveChild("c1", 0));
        assertThrows(UnsupportedOperationException.class, () -> track.removeChild("c1"));

        final AnimationAttribute attr = track.attributes().get(0);
        assertThrows(UnsupportedOperationException.class, () -> attr.setActive(false));
        assertThrows(UnsupportedOperationException.class, () -> attr.setEditable(false));
    }

    @Test
    void excludesHiddenMutedGroupDescendantsAndInactiveAttributesAcrossAllExports() {
        final AnimationAttribute visibleActiveAttr = attribute(
                "ParamVisible",
                "Visible",
                "a-vis",
                Optional.of(new ParameterId("ParamVisible")),
                Optional.empty(),
                true,
                List.of(
                        keyframe(0, 1.0, AnimationCurveType.LINEAR, null, null),
                        keyframe(30, 5.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute inactiveAttr = attribute(
                "ParamInactive",
                "Inactive",
                "a-inact",
                Optional.of(new ParameterId("ParamInactive")),
                Optional.empty(),
                false,
                List.of(keyframe(0, 9.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute hiddenTrackAttr = attribute(
                "ParamHiddenTrack",
                "HiddenTrack",
                "a-hid",
                Optional.of(new ParameterId("ParamHiddenTrack")),
                Optional.empty(),
                true,
                List.of(keyframe(0, 2.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute mutedTrackAttr = attribute(
                "ParamMutedTrack",
                "MutedTrack",
                "a-mut",
                Optional.of(new ParameterId("ParamMutedTrack")),
                Optional.empty(),
                true,
                List.of(keyframe(0, 3.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute hiddenGroupChildAttr = attribute(
                "ParamHiddenGroupChild",
                "HiddenGroupChild",
                "a-hgc",
                Optional.of(new ParameterId("ParamHiddenGroupChild")),
                Optional.empty(),
                true,
                List.of(keyframe(0, 4.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationAttribute mutedGroupChildAttr = attribute(
                "ParamMutedGroupChild",
                "MutedGroupChild",
                "a-mgc",
                Optional.of(new ParameterId("ParamMutedGroupChild")),
                Optional.empty(),
                true,
                List.of(keyframe(0, 6.0, AnimationCurveType.LINEAR, null, null)));

        final AnimationTrack visibleTrack = trackWith(
                "t-vis",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                true,
                false,
                List.of(visibleActiveAttr, inactiveAttr),
                List.of(),
                Map.of(15, "VisibleEvt"));
        final AnimationTrack hiddenTrack = trackWith(
                "t-hid",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                false,
                false,
                List.of(hiddenTrackAttr),
                List.of(),
                Map.of(10, "HiddenEvt"));
        final AnimationTrack mutedTrack = trackWith(
                "t-mut",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                true,
                true,
                List.of(mutedTrackAttr),
                List.of(),
                Map.of(20, "MutedEvt"));
        final AnimationTrack hiddenGroup = trackWith(
                "g-hid",
                AnimationTrackKind.GROUP,
                0,
                false,
                false,
                List.of(),
                List.of(trackWith(
                        "t-hgc",
                        AnimationTrackKind.LIVE2D_MODEL,
                        0,
                        true,
                        false,
                        List.of(hiddenGroupChildAttr),
                        List.of(),
                        Map.of(25, "HiddenGroupChildEvt"))),
                Map.of());
        final AnimationTrack mutedGroup = trackWith(
                "g-mut",
                AnimationTrackKind.GROUP,
                0,
                true,
                true,
                List.of(),
                List.of(trackWith(
                        "t-mgc",
                        AnimationTrackKind.LIVE2D_MODEL,
                        0,
                        true,
                        false,
                        List.of(mutedGroupChildAttr),
                        List.of(),
                        Map.of(28, "MutedGroupChildEvt"))),
                Map.of());

        final AnimationScene scene =
                sceneWith(List.of(visibleTrack, hiddenTrack, mutedTrack, hiddenGroup, mutedGroup), 15, Map.of());
        final var settings = new RuntimeAnimationExportSettings(
                "Filtered",
                Set.of(
                        RuntimeAnimationAssetKind.MOTION3,
                        RuntimeAnimationAssetKind.EXP3,
                        RuntimeAnimationAssetKind.FADE),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of());

        final Map<String, ?> motion3 = Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, settings));
        final List<?> curves = (List<?>) motion3.get("Curves");
        assertEquals(1, curves.size());
        assertEquals("ParamVisible", ((Map<?, ?>) curves.get(0)).get("Id"));
        final List<?> userData = (List<?>) motion3.get("UserData");
        assertEquals(1, userData.size());
        assertEquals("VisibleEvt", ((Map<?, ?>) userData.get(0)).get("Value"));

        final Map<String, ?> exp3 = Json.parseObject(RuntimeAnimationExporter.exportExp3Json(scene, settings));
        final List<?> params = (List<?>) exp3.get("Parameters");
        assertEquals(1, params.size());
        assertEquals("ParamVisible", ((Map<?, ?>) params.get(0)).get("Id"));
        assertEquals(3.0, ((Number) ((Map<?, ?>) params.get(0)).get("Value")).doubleValue(), 1e-6);

        final Map<String, ?> fade = Json.parseObject(RuntimeAnimationExporter.exportFadeJson(scene, settings));
        assertEquals(List.of("ParamVisible"), fade.get("ParameterIds"));
    }

    @Test
    void appliesTrackStartFrameOffsetToMotion3KeyframesBezierHandlesUserDataAndExp3Sampling() {
        // Scene starts at frame 0, fps 30; track starts at frame 30 (1.0s).
        // Local keyframes at 0 (val 0.0, BEZIER outHandle frame 6 -> global 36 -> 1.2s)
        // and 30 (val 10.0, inHandle frame 24 -> global 54 -> 1.8s).
        // User-data event at local frame 15 -> global 45 -> 1.5s.
        // Playhead at global frame 45 -> local frame 15 -> midpoint of [0, 30].
        final AnimationAttribute shiftedAttr = attribute(
                "ParamShifted",
                "Shifted",
                "a-shift",
                Optional.of(new ParameterId("ParamShifted")),
                Optional.empty(),
                true,
                List.of(
                        keyframe(0, 0.0, AnimationCurveType.BEZIER, null, new AnimationBezierHandle(6.0f, 2.0, false)),
                        keyframe(
                                30,
                                10.0,
                                AnimationCurveType.LINEAR,
                                new AnimationBezierHandle(24.0f, 8.0, false),
                                null)));
        final AnimationAttribute linearAttr = attribute(
                "ParamLinearShift",
                "LinearShift",
                "a-lshift",
                Optional.of(new ParameterId("ParamLinearShift")),
                Optional.empty(),
                true,
                List.of(
                        keyframe(0, 0.0, AnimationCurveType.LINEAR, null, null),
                        keyframe(30, 30.0, AnimationCurveType.LINEAR, null, null)));
        final AnimationTrack shiftedTrack = trackWith(
                "t-shift",
                AnimationTrackKind.LIVE2D_MODEL,
                30,
                true,
                false,
                List.of(shiftedAttr, linearAttr),
                List.of(),
                Map.of(15, "ShiftedEvt"));
        final AnimationScene scene = sceneWith(List.of(shiftedTrack), 45, Map.of());
        final var settings = new RuntimeAnimationExportSettings(
                "Shifted",
                Set.of(RuntimeAnimationAssetKind.MOTION3, RuntimeAnimationAssetKind.EXP3),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of());

        final Map<String, ?> motion3 = Json.parseObject(RuntimeAnimationExporter.exportMotion3Json(scene, settings));
        final List<?> curves = (List<?>) motion3.get("Curves");
        final List<?> segs = (List<?>) ((Map<?, ?>) curves.get(0)).get("Segments");
        // [1.0, 0.0, 1(BEZIER), 1.2, 2.0, 1.8, 8.0, 2.0, 10.0]
        assertEquals(1.0, ((Number) segs.get(0)).doubleValue(), 1e-6);
        assertEquals(0.0, ((Number) segs.get(1)).doubleValue(), 1e-6);
        assertEquals(1L, segs.get(2));
        assertEquals(1.2, ((Number) segs.get(3)).doubleValue(), 1e-6);
        assertEquals(2.0, ((Number) segs.get(4)).doubleValue(), 1e-6);
        assertEquals(1.8, ((Number) segs.get(5)).doubleValue(), 1e-6);
        assertEquals(8.0, ((Number) segs.get(6)).doubleValue(), 1e-6);
        assertEquals(2.0, ((Number) segs.get(7)).doubleValue(), 1e-6);
        assertEquals(10.0, ((Number) segs.get(8)).doubleValue(), 1e-6);

        final List<?> userData = (List<?>) motion3.get("UserData");
        assertEquals(1, userData.size());
        assertEquals(1.5, ((Number) ((Map<?, ?>) userData.get(0)).get("Time")).doubleValue(), 1e-6);
        assertEquals("ShiftedEvt", ((Map<?, ?>) userData.get(0)).get("Value"));

        final Map<String, ?> exp3 = Json.parseObject(RuntimeAnimationExporter.exportExp3Json(scene, settings));
        final List<?> params = (List<?>) exp3.get("Parameters");
        final Map<String, Double> byId = new java.util.LinkedHashMap<>();
        for (Object item : params) {
            final Map<?, ?> row = (Map<?, ?>) item;
            byId.put((String) row.get("Id"), ((Number) row.get("Value")).doubleValue());
        }
        // Linear attr: global playhead 45 - track startFrame 30 = local frame 15 -> value 15.0
        assertEquals(15.0, byId.get("ParamLinearShift"), 1e-6);
    }

    @Test
    void derivesExp3AndUserData3FromSceneWhenExplicitListsAreEmpty() {
        final AnimationScene scene = sampleScene();
        final var settings = new RuntimeAnimationExportSettings(
                "Derived",
                Set.of(RuntimeAnimationAssetKind.EXP3, RuntimeAnimationAssetKind.USERDATA3),
                0.5,
                0.5,
                List.of(),
                List.of(),
                List.of());
        final List<RuntimeAnimationAsset> assets = RuntimeAnimationExporter.export(scene, settings);
        final Map<String, ?> exp3 = Json.parseObject(assets.get(0).jsonContent());
        final List<?> params = (List<?>) exp3.get("Parameters");
        assertEquals(1, params.size());
        assertEquals("ParamAngleX", ((Map<?, ?>) params.get(0)).get("Id"));
        assertEquals(10.0, ((Number) ((Map<?, ?>) params.get(0)).get("Value")).doubleValue(), 1e-6);
        assertEquals("Overwrite", ((Map<?, ?>) params.get(0)).get("Blend"));

        final Map<String, ?> userData3 = Json.parseObject(assets.get(1).jsonContent());
        final List<?> entries = (List<?>) userData3.get("UserData");
        assertEquals(0, entries.size());
    }

    @Test
    void validatorRejectsMalformedRuntimeDocuments() {
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExporter.validate(RuntimeAnimationAssetKind.MOTION3, "{\"Version\":2}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExporter.validate(
                        RuntimeAnimationAssetKind.EXP3, "{\"Type\":\"Wrong\",\"Parameters\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExporter.validate(
                        RuntimeAnimationAssetKind.POSE3, "{\"Type\":\"Wrong\",\"Groups\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExporter.validate(
                        RuntimeAnimationAssetKind.FADE,
                        "{\"Version\":0,\"FadeInTime\":0.5,\"FadeOutTime\":0.5,\"ParameterIds\":[\"A\"],\"ParameterFadeInTimes\":[],\"ParameterFadeOutTimes\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeAnimationExporter.validate(
                        RuntimeAnimationAssetKind.USERDATA3,
                        "{\"Version\":3,\"Meta\":{\"UserDataCount\":2,\"TotalUserDataSize\":0},\"UserData\":[]}"));
    }

    @Test
    void defaultBezierHandleWriteMethodsValidateAndFailClosed() {
        final AnimationAttribute attr =
                sampleScene().tracks().get(0).attributes().get(0);
        assertThrows(IllegalArgumentException.class, () -> attr.setBezierHandles(0, null, null));
        assertThrows(
                UnsupportedOperationException.class,
                () -> attr.setInHandle(0, new AnimationBezierHandle(1.0f, 2.0, false)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> attr.setOutHandle(0, new AnimationBezierHandle(2.0f, 3.0, true)));
    }

    private static AnimationScene sampleScene() {
        final List<AnimationKeyframe> keys = List.of(
                keyframe(0, 0.0, AnimationCurveType.BEZIER, null, new AnimationBezierHandle(6.0f, 2.0, false)),
                keyframe(30, 10.0, AnimationCurveType.STEP, new AnimationBezierHandle(24.0f, 8.0, false), null),
                keyframe(60, 20.0, AnimationCurveType.LINEAR, null, null),
                keyframe(90, 0.0, AnimationCurveType.LINEAR, null, null));
        final AnimationAttribute attr = new AnimationAttribute() {
            @Override
            public String id() {
                return "ParamAngleX";
            }

            @Override
            public String name() {
                return "Angle X";
            }

            @Override
            public String guid() {
                return "attr-1";
            }

            @Override
            public String effectId() {
                return "Parameter";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamAngleX"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return keys;
            }
        };
        final AnimationTrack track = new AnimationTrack() {
            @Override
            public String guid() {
                return "track-1";
            }

            @Override
            public String name() {
                return "Model Track";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 90;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of(0, 30, 60, 90);
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of(attr);
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }
        };
        return new AnimationScene() {
            @Override
            public String name() {
                return "Scene1";
            }

            @Override
            public String guid() {
                return "scene-1";
            }

            @Override
            public Optional<String> tag() {
                return Optional.of("idle");
            }

            @Override
            public Map<Integer, String> markers() {
                return Map.of(30, "Beat");
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 90;
            }

            @Override
            public double framesPerSecond() {
                return 30.0;
            }

            @Override
            public int width() {
                return 1920;
            }

            @Override
            public int height() {
                return 1080;
            }

            @Override
            public boolean loopMotion() {
                return true;
            }

            @Override
            public int workspaceStartFrame() {
                return 0;
            }

            @Override
            public int workspaceEndFrame() {
                return 90;
            }

            @Override
            public List<AnimationTrack> tracks() {
                return List.of(track);
            }

            @Override
            public int playheadFrame() {
                return 30;
            }

            @Override
            public boolean current() {
                return true;
            }

            @Override
            public AnimationCurveType defaultCurveType() {
                return AnimationCurveType.LINEAR;
            }
        };
    }

    private static AnimationKeyframe keyframe(
            final int frame,
            final double value,
            final AnimationCurveType curveType,
            final AnimationBezierHandle inHandle,
            final AnimationBezierHandle outHandle) {
        return new AnimationKeyframe() {
            @Override
            public int frame() {
                return frame;
            }

            @Override
            public OptionalDouble value() {
                return OptionalDouble.of(value);
            }

            @Override
            public Optional<Point2> pointValue() {
                return Optional.empty();
            }

            @Override
            public Optional<AnimationCurveType> curveType() {
                return Optional.ofNullable(curveType);
            }

            @Override
            public Optional<AnimationBezierHandle> inHandle() {
                return Optional.ofNullable(inHandle);
            }

            @Override
            public Optional<AnimationBezierHandle> outHandle() {
                return Optional.ofNullable(outHandle);
            }
        };
    }

    private static AnimationAttribute attribute(
            final String id,
            final String name,
            final String guid,
            final Optional<ParameterId> parameterId,
            final Optional<PartId> partId,
            final List<AnimationKeyframe> keys) {
        return attribute(id, name, guid, parameterId, partId, true, keys);
    }

    private static AnimationAttribute attribute(
            final String id,
            final String name,
            final String guid,
            final Optional<ParameterId> parameterId,
            final Optional<PartId> partId,
            final boolean active,
            final List<AnimationKeyframe> keys) {
        return new AnimationAttribute() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public String guid() {
                return guid;
            }

            @Override
            public String effectId() {
                return "Effect";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return parameterId;
            }

            @Override
            public Optional<PartId> partId() {
                return partId;
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return active;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return keys;
            }
        };
    }

    private static AnimationTrack trackWith(
            final String guid, final List<AnimationAttribute> attrs, final Map<Integer, String> userData) {
        return trackWith(guid, AnimationTrackKind.LIVE2D_MODEL, 0, true, false, attrs, List.of(), userData);
    }

    private static AnimationTrack trackWith(
            final String guid,
            final AnimationTrackKind kind,
            final int startFrame,
            final boolean visible,
            final boolean muted,
            final List<AnimationAttribute> attrs,
            final List<AnimationTrack> children,
            final Map<Integer, String> userData) {
        return new AnimationTrack() {
            @Override
            public String guid() {
                return guid;
            }

            @Override
            public String name() {
                return "Track";
            }

            @Override
            public AnimationTrackKind kind() {
                return kind;
            }

            @Override
            public int startFrame() {
                return startFrame;
            }

            @Override
            public int durationFrames() {
                return 60;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of(0, 30);
            }

            @Override
            public boolean visible() {
                return visible;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return muted;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return children;
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return attrs;
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }

            @Override
            public Map<Integer, String> userDataEvents() {
                return userData;
            }
        };
    }

    private static AnimationScene sceneWith(
            final List<AnimationTrack> tracks, final int playhead, final Map<Integer, String> markers) {
        return new AnimationScene() {
            @Override
            public String name() {
                return "Scene";
            }

            @Override
            public String guid() {
                return "scene-x";
            }

            @Override
            public Optional<String> tag() {
                return Optional.empty();
            }

            @Override
            public Map<Integer, String> markers() {
                return markers;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 60;
            }

            @Override
            public double framesPerSecond() {
                return 30.0;
            }

            @Override
            public int width() {
                return 1920;
            }

            @Override
            public int height() {
                return 1080;
            }

            @Override
            public boolean loopMotion() {
                return true;
            }

            @Override
            public int workspaceStartFrame() {
                return 0;
            }

            @Override
            public int workspaceEndFrame() {
                return 60;
            }

            @Override
            public List<AnimationTrack> tracks() {
                return tracks;
            }

            @Override
            public int playheadFrame() {
                return playhead;
            }

            @Override
            public boolean current() {
                return true;
            }

            @Override
            public AnimationCurveType defaultCurveType() {
                return AnimationCurveType.LINEAR;
            }
        };
    }

    @Test
    void structuredValidationMatchesJsonValidateAcrossAllFiveFormatsAndEdgeCases() {
        final AnimationScene scene = sampleScene();
        final var settings = new RuntimeAnimationExportSettings(
                "Matrix",
                Set.of(RuntimeAnimationAssetKind.values()),
                0.25,
                0.5,
                List.of(new RuntimeAnimationExportSettings.ExpressionParameter("ParamAngleX", 10.0, "Add")),
                List.of(List.of(
                        new RuntimeAnimationExportSettings.PosePart("PartArmLA", List.of("PartArmLA2")),
                        new RuntimeAnimationExportSettings.PosePart("PartArmLB", List.of()))),
                List.of(new RuntimeAnimationExportSettings.UserDataEntry("ArtMesh", "ArtMesh0", "blink")),
                true,
                Map.of("ParamAngleX", 0.15),
                Map.of("ParamAngleX", 0.35),
                List.of(new RuntimeAnimationExportSettings.MotionUserDataEvent(1.0, "Footstep")));

        // 1. Valid documents for all 5 asset kinds pass both validateStructured and validate(kind, json)
        for (RuntimeAnimationAsset asset : RuntimeAnimationExporter.export(scene, settings)) {
            final Map<String, ?> parsed = Json.parseObject(asset.jsonContent());
            assertDoesNotThrow(() -> RuntimeAnimationExporter.validateStructured(asset.kind(), parsed));
            assertDoesNotThrow(() -> RuntimeAnimationExporter.validate(asset.kind(), asset.jsonContent()));
        }

        // 2. Invalid documents across all 5 asset kinds: both paths must reject
        final List<Map.Entry<RuntimeAnimationAssetKind, Map<String, Object>>> invalidCases =
                new java.util.ArrayList<>();

        // MOTION3: non-finite segment value
        final Map<String, Object> motionNonFinite = validMotion3Map();
        ((List<Map<String, Object>>) motionNonFinite.get("Curves")).get(0).put("Segments", List.of(0.0, Double.NaN));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.MOTION3, motionNonFinite));

        // MOTION3: negative fade-in time
        final Map<String, Object> motionNegFade = validMotion3Map();
        ((Map<String, Object>) motionNegFade.get("Meta")).put("FadeInTime", -0.1);
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.MOTION3, motionNegFade));

        // MOTION3: mismatched CurveCount
        final Map<String, Object> motionBadCount = validMotion3Map();
        ((Map<String, Object>) motionBadCount.get("Meta")).put("CurveCount", 2);
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.MOTION3, motionBadCount));

        // MOTION3: blank curve Id
        final Map<String, Object> motionBlankId = validMotion3Map();
        ((List<Map<String, Object>>) motionBlankId.get("Curves")).get(0).put("Id", "   ");
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.MOTION3, motionBlankId));

        // MOTION3: lone high surrogate in UserData Value
        final Map<String, Object> motionSurrogate = validMotion3Map();
        motionSurrogate.put("UserData", List.of(Map.of("Time", 0.5, "Value", "bad\uD800surrogate")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.MOTION3, motionSurrogate));

        // EXP3: invalid Blend mode
        final Map<String, Object> expBadBlend = validExp3Map();
        expBadBlend.put("Parameters", List.of(Map.of("Id", "ParamAngleX", "Value", 1.0, "Blend", "Screen")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.EXP3, expBadBlend));

        // EXP3: non-finite Value
        final Map<String, Object> expNonFinite = validExp3Map();
        expNonFinite.put(
                "Parameters", List.of(Map.of("Id", "ParamAngleX", "Value", Double.POSITIVE_INFINITY, "Blend", "Add")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.EXP3, expNonFinite));

        // EXP3: negative FadeOutTime
        final Map<String, Object> expNegFade = validExp3Map();
        expNegFade.put("FadeOutTime", -1.0);
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.EXP3, expNegFade));

        // EXP3: lone low surrogate in Id
        final Map<String, Object> expSurrogate = validExp3Map();
        expSurrogate.put("Parameters", List.of(Map.of("Id", "Param\uDC00", "Value", 1.0, "Blend", "Add")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.EXP3, expSurrogate));

        // POSE3: blank Link entry
        final Map<String, Object> poseBlankLink = validPose3Map();
        poseBlankLink.put("Groups", List.of(List.of(Map.of("Id", "PartA", "Link", List.of(" ")))));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.POSE3, poseBlankLink));

        // POSE3: negative FadeInTime
        final Map<String, Object> poseNegFade = validPose3Map();
        poseNegFade.put("FadeInTime", -0.25);
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.POSE3, poseNegFade));

        // POSE3: unpaired surrogate in Part Id
        final Map<String, Object> poseSurrogate = validPose3Map();
        poseSurrogate.put("Groups", List.of(List.of(Map.of("Id", "Part\uD800", "Link", List.of()))));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.POSE3, poseSurrogate));

        // FADE: mismatched array lengths
        final Map<String, Object> fadeMismatch = validFadeMap();
        fadeMismatch.put("ParameterFadeOutTimes", List.of());
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.FADE, fadeMismatch));

        // FADE: negative per-parameter fade time
        final Map<String, Object> fadeNegParam = validFadeMap();
        fadeNegParam.put("ParameterFadeInTimes", List.of(-0.5));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.FADE, fadeNegParam));

        // FADE: non-finite per-parameter fade time
        final Map<String, Object> fadeInfParam = validFadeMap();
        fadeInfParam.put("ParameterFadeOutTimes", List.of(Double.NEGATIVE_INFINITY));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.FADE, fadeInfParam));

        // FADE: blank parameter ID
        final Map<String, Object> fadeBlankId = validFadeMap();
        fadeBlankId.put("ParameterIds", List.of(""));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.FADE, fadeBlankId));

        // USERDATA3: mismatched UserDataCount
        final Map<String, Object> udBadCount = validUserData3Map();
        ((Map<String, Object>) udBadCount.get("Meta")).put("UserDataCount", 3);
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.USERDATA3, udBadCount));

        // USERDATA3: blank Target
        final Map<String, Object> udBlankTarget = validUserData3Map();
        udBlankTarget.put("UserData", List.of(Map.of("Target", " ", "Id", "ArtMesh0", "Value", "v")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.USERDATA3, udBlankTarget));

        // USERDATA3: unpaired surrogate in Value
        final Map<String, Object> udSurrogate = validUserData3Map();
        udSurrogate.put("UserData", List.of(Map.of("Target", "ArtMesh", "Id", "ArtMesh0", "Value", "x\uD83D")));
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.USERDATA3, udSurrogate));

        // Excessive nesting depth (> 64 levels)
        Map<String, Object> deep = new java.util.LinkedHashMap<>();
        deep.put("leaf", 1);
        for (int i = 0; i < 66; i++) {
            final Map<String, Object> wrapper = new java.util.LinkedHashMap<>();
            wrapper.put("nested", deep);
            deep = wrapper;
        }
        invalidCases.add(Map.entry(RuntimeAnimationAssetKind.EXP3, deep));

        for (Map.Entry<RuntimeAnimationAssetKind, Map<String, Object>> testCase : invalidCases) {
            final RuntimeAnimationAssetKind kind = testCase.getKey();
            final Map<String, Object> doc = testCase.getValue();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> RuntimeAnimationExporter.validateStructured(kind, doc),
                    "validateStructured must reject invalid " + kind + " document: " + doc);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> RuntimeAnimationExporter.validate(kind, Json.stringify(doc)),
                    "validate(kind, Json.stringify(doc)) must also reject invalid " + kind + " document: " + doc);
        }
    }

    @Test
    void exportMotion3JsonTraversesSceneTracksOnlyOnceWhenCollectingTrackUserData() {
        final java.util.concurrent.atomic.AtomicInteger tracksCalls = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger childrenCalls = new java.util.concurrent.atomic.AtomicInteger();
        final AnimationAttribute attr = attribute(
                "ParamAngleX",
                "Angle X",
                "attr-once",
                Optional.of(new ParameterId("ParamAngleX")),
                Optional.empty(),
                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 10.0)));
        final AnimationTrack childTrack = trackWith("child", List.of(attr), Map.of(15, "Step"));
        final AnimationTrack countingParent = new AnimationTrack() {
            @Override
            public String guid() {
                return "parent";
            }

            @Override
            public String name() {
                return "Parent";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.GROUP;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 60;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of();
            }

            @Override
            public List<AnimationTrack> children() {
                childrenCalls.incrementAndGet();
                return List.of(childTrack);
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }

            @Override
            public Map<Integer, String> userDataEvents() {
                return Map.of();
            }
        };
        final AnimationScene base = sceneWith(List.of(countingParent), 0, Map.of());
        final AnimationScene countingScene = (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(), new Class<?>[] {AnimationScene.class}, (proxy, method, args) -> {
                    if ("tracks".equals(method.getName())) {
                        tracksCalls.incrementAndGet();
                    }
                    return method.invoke(base, args);
                });

        final String json = RuntimeAnimationExporter.exportMotion3Json(
                countingScene, RuntimeAnimationExportSettings.motionOnly("SinglePass"));
        assertEquals(1, tracksCalls.get(), "exportMotion3Json must traverse scene.tracks() only once");
        assertEquals(1, childrenCalls.get(), "exportMotion3Json must traverse track.children() only once");
        final Map<String, ?> parsed = Json.parseObject(json);
        assertEquals(1, ((List<?>) parsed.get("Curves")).size());
        assertEquals(1, ((List<?>) parsed.get("UserData")).size());
    }

    private static Map<String, Object> validMotion3Map() {
        final Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("Duration", 1.0);
        meta.put("Fps", 30.0);
        meta.put("Loop", false);
        meta.put("AreBeziersRestricted", true);
        meta.put("FadeInTime", 0.5);
        meta.put("FadeOutTime", 0.5);
        meta.put("CurveCount", 1);
        meta.put("TotalSegmentCount", 1);
        meta.put("TotalPointCount", 2);
        final Map<String, Object> curve = new java.util.LinkedHashMap<>();
        curve.put("Target", "Parameter");
        curve.put("Id", "ParamAngleX");
        curve.put("Segments", new java.util.ArrayList<>(List.of(0.0, 0.0, 0, 1.0, 10.0)));
        final Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("Version", 3);
        root.put("Meta", meta);
        root.put("Curves", new java.util.ArrayList<>(List.of(curve)));
        return root;
    }

    private static Map<String, Object> validExp3Map() {
        final Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("Type", "Live2D Expression");
        root.put("FadeInTime", 0.5);
        root.put("FadeOutTime", 0.5);
        root.put("Parameters", List.of(Map.of("Id", "ParamAngleX", "Value", 1.0, "Blend", "Add")));
        return root;
    }

    private static Map<String, Object> validPose3Map() {
        final Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("Type", "Live2D Pose");
        root.put("FadeInTime", 0.5);
        root.put("Groups", List.of(List.of(Map.of("Id", "PartArmLA", "Link", List.of("PartArmLA2")))));
        return root;
    }

    private static Map<String, Object> validFadeMap() {
        final Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("Version", 0);
        root.put("FadeInTime", 0.5);
        root.put("FadeOutTime", 0.5);
        root.put("ParameterIds", List.of("ParamAngleX"));
        root.put("ParameterFadeInTimes", List.of(0.25));
        root.put("ParameterFadeOutTimes", List.of(0.25));
        return root;
    }

    private static Map<String, Object> validUserData3Map() {
        final Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("UserDataCount", 1);
        meta.put("TotalUserDataSize", 5);
        final Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("Version", 3);
        root.put("Meta", meta);
        root.put("UserData", List.of(Map.of("Target", "ArtMesh", "Id", "ArtMesh0", "Value", "blink")));
        return root;
    }

    private static Part part(final String id, final Optional<PartId> parentId) {
        return (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new PartId(id);
                    case "parentId" -> parentId;
                    case "childIds" -> List.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Drawable drawable(final String id, final String userData) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "userData" -> userData;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismModel modelWith(final List<Part> partList, final List<Drawable> drawableList) {
        final Parts parts = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (proxy, method, args) -> {
                    if ("all".equals(method.getName())) {
                        return partList;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> {
                    if ("all".equals(method.getName())) {
                        return drawableList;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "parts" -> parts;
                    case "drawables" -> drawables;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
