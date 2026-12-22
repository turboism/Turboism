package dev.turboism.sdk.cubism.export;

import static org.junit.jupiter.api.Assertions.*;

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
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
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
                List.of(new RuntimeAnimationExportSettings.UserDataEntry("ArtMesh", "ArtMesh0", "blink")));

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
        final List<?> curves = (List<?>) motion3.get("Curves");
        final Map<?, ?> curve = (Map<?, ?>) curves.get(0);
        assertEquals("Parameter", curve.get("Target"));
        assertEquals("ParamAngleX", curve.get("Id"));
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

        final Map<String, ?> userData3 = Json.parseObject(assets.get(4).jsonContent());
        assertEquals(3L, userData3.get("Version"));
        assertEquals(1, ((List<?>) userData3.get("UserData")).size());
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

        final Map<String, ?> userData3 = Json.parseObject(assets.get(1).jsonContent());
        final List<?> entries = (List<?>) userData3.get("UserData");
        assertEquals(1, entries.size());
        assertEquals("Beat", ((Map<?, ?>) entries.get(0)).get("Value"));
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
    void defaultAnimationWriteMethodsValidateAndFailClosed() {
        final AnimationScene scene = sampleScene();
        final AnimationTrack track = scene.tracks().get(0);
        final AnimationAttribute attr = track.attributes().get(0);
        final AnimationDocument doc = new AnimationDocument() {
            @Override
            public String animationName() {
                return "Anim";
            }

            @Override
            public int sceneCount() {
                return 1;
            }

            @Override
            public Optional<String> currentSceneName() {
                return Optional.of(scene.name());
            }

            @Override
            public List<String> sceneNames() {
                return List.of(scene.name());
            }

            @Override
            public List<AnimationScene> scenes() {
                return List.of(scene);
            }
        };

        assertThrows(IllegalArgumentException.class, () -> doc.createScene("  "));
        assertThrows(UnsupportedOperationException.class, () -> doc.createScene("Scene2"));
        assertThrows(IllegalArgumentException.class, () -> doc.deleteScene(""));
        assertThrows(UnsupportedOperationException.class, () -> doc.deleteScene("scene-1"));

        assertThrows(IllegalArgumentException.class, () -> scene.setDurationFrames(0));
        assertThrows(UnsupportedOperationException.class, () -> scene.setDurationFrames(120));
        assertThrows(IllegalArgumentException.class, () -> scene.setFramesPerSecond(0.0));
        assertThrows(UnsupportedOperationException.class, () -> scene.setFramesPerSecond(60.0));
        assertThrows(IllegalArgumentException.class, () -> scene.setCanvasSize(0, 100));
        assertThrows(UnsupportedOperationException.class, () -> scene.setCanvasSize(1920, 1080));
        assertThrows(IllegalArgumentException.class, () -> scene.setWorkspaceRange(20, 10));
        assertThrows(UnsupportedOperationException.class, () -> scene.setWorkspaceRange(0, 60));
        assertThrows(UnsupportedOperationException.class, () -> scene.setTag("idle"));
        assertThrows(UnsupportedOperationException.class, () -> scene.setMarker(10, "Hit"));
        assertThrows(UnsupportedOperationException.class, () -> scene.removeMarker(10));
        assertThrows(UnsupportedOperationException.class, scene::clearMarkers);
        assertThrows(UnsupportedOperationException.class, () -> scene.setLoopMotion(false));
        assertThrows(
                UnsupportedOperationException.class, () -> scene.createTrack("New", AnimationTrackKind.LIVE2D_MODEL));
        assertThrows(UnsupportedOperationException.class, () -> scene.removeTrack("track-1"));

        assertThrows(IllegalArgumentException.class, () -> track.rename(" "));
        assertThrows(UnsupportedOperationException.class, () -> track.rename("Renamed"));
        assertThrows(IllegalArgumentException.class, () -> track.setDurationFrames(0));
        assertThrows(UnsupportedOperationException.class, () -> track.setDurationFrames(60));
        assertThrows(UnsupportedOperationException.class, () -> track.setStartFrame(5));
        assertThrows(UnsupportedOperationException.class, () -> track.setVisible(false));
        assertThrows(UnsupportedOperationException.class, () -> track.setMuted(true));
        assertThrows(UnsupportedOperationException.class, () -> track.setRepeat(true));
        assertThrows(UnsupportedOperationException.class, () -> track.moveToGroup(null));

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
}
