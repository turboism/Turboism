package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class McpAnimationDomainTest {

    @Test
    void readsTimelineWritesKeyframesBezierHandlesPlaybackAndBakesWithIdempotency() {
        final var fixture = new Fixture();
        final var read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, read.get("ok"));
        assertEquals("MainAnim", read.get("animationName"));
        assertEquals(1, read.get("sceneCount"));

        final var setKey = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-key-1",
                        "action",
                        "setScalar",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "value",
                        0.75,
                        "curveType",
                        "BEZIER"));
        assertEquals(true, setKey.get("ok"));
        assertEquals(1, setKey.get("affectedCount"));

        final var setHandles = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-handle-1",
                        "action",
                        "setBezierHandles",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "inHandle",
                        Map.of("frame", 12.0, "value", 0.5, "corner", false),
                        "outHandle",
                        Map.of("frame", 18.0, "value", 0.9, "corner", true)));
        assertEquals(true, setHandles.get("ok"));
        assertEquals(new AnimationBezierHandle(12.0f, 0.5, false), fixture.lastInHandle);
        assertEquals(new AnimationBezierHandle(18.0f, 0.9, true), fixture.lastOutHandle);

        // Idempotent replay does not re-invoke host
        final int callsBeforeReplay = fixture.calls.size();
        final var replay = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-handle-1",
                        "action",
                        "setBezierHandles",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "inHandle",
                        Map.of("frame", 12.0, "value", 0.5, "corner", false),
                        "outHandle",
                        Map.of("frame", 18.0, "value", 0.9, "corner", true)));
        assertEquals(setHandles, replay);
        assertEquals(callsBeforeReplay, fixture.calls.size());

        final var conflict = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of("operationId", "op-handle-1", "action", "remove", "attributeGuid", "attr-1", "frame", 15));
        assertEquals("OPERATION_ID_CONFLICT", conflict.get("error"));

        final var seek = fixture.call(
                McpAnimationDomain.PLAYBACK, Map.of("action", "seek", "sceneGuid", "scene-1", "frame", 24));
        assertEquals(true, seek.get("ok"));
        assertEquals(24, seek.get("playheadFrame"));

        final var bake = fixture.call(
                McpAnimationDomain.BAKE,
                Map.of(
                        "operationId",
                        "op-bake-1",
                        "attributeGuid",
                        "attr-1",
                        "fromFrame",
                        0,
                        "toFrame",
                        10,
                        "stepFrames",
                        5,
                        "curveType",
                        "STEP"));
        assertEquals(true, bake.get("ok"));
        assertEquals(3, bake.get("affectedCount"));

        // Unverified scene/track writes fail closed with UNAVAILABLE
        final var unavailable = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-scene-create", "action", "create", "name", "Scene2"));
        assertEquals("UNAVAILABLE", unavailable.get("error"));

        final var unavailableTrack = fixture.call(
                McpAnimationDomain.TRACK_WRITE,
                Map.of("operationId", "op-track-rename", "action", "rename", "trackGuid", "track-1", "name", "X"));
        assertEquals("UNAVAILABLE", unavailableTrack.get("error"));

        // dropSession clears idempotency state
        fixture.domain.dropSession("session-1");
        final var afterDrop = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of("operationId", "op-handle-1", "action", "remove", "attributeGuid", "attr-1", "frame", 15));
        assertEquals(true, afterDrop.get("ok"));
    }

    private static final class Fixture {
        final List<String> calls = new ArrayList<>();
        int playhead = 0;
        AnimationBezierHandle lastInHandle;
        AnimationBezierHandle lastOutHandle;
        final McpAnimationDomain domain;
        final McpToolCatalog catalog;

        Fixture() {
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
                    return List.of(new AnimationKeyframe() {
                        @Override
                        public int frame() {
                            return 0;
                        }

                        @Override
                        public OptionalDouble value() {
                            return OptionalDouble.of(0.0);
                        }

                        @Override
                        public Optional<Point2> pointValue() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<AnimationCurveType> curveType() {
                            return Optional.of(AnimationCurveType.LINEAR);
                        }

                        @Override
                        public Optional<AnimationBezierHandle> inHandle() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<AnimationBezierHandle> outHandle() {
                            return Optional.empty();
                        }
                    });
                }

                @Override
                public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
                    calls.add("setKeyframe:" + frame + ":" + value + ":" + curveType);
                }

                @Override
                public void removeKeyframe(final int frame) {
                    calls.add("removeKeyframe:" + frame);
                }

                @Override
                public void setBezierHandles(
                        final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
                    calls.add("setBezierHandles:" + frame);
                    lastInHandle = inHandle;
                    lastOutHandle = outHandle;
                }

                @Override
                public int bakeEvaluated(
                        final int fromFrame,
                        final int toFrame,
                        final int stepFrames,
                        final AnimationCurveType curveType) {
                    calls.add("bakeEvaluated:" + fromFrame + ":" + toFrame + ":" + stepFrames);
                    return ((toFrame - fromFrame) / stepFrames) + 1;
                }
            };
            final AnimationTrack track = new AnimationTrack() {
                @Override
                public String guid() {
                    return "track-1";
                }

                @Override
                public String name() {
                    return "Model";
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
                    return 60;
                }

                @Override
                public List<Integer> keyframeFrames() {
                    return List.of(0);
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
            final AnimationScene scene = new AnimationScene() {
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
                    return Optional.empty();
                }

                @Override
                public Map<Integer, String> markers() {
                    return Map.of();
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
                    return List.of(track);
                }

                @Override
                public int playheadFrame() {
                    return playhead;
                }

                @Override
                public void seekTo(final int frame) {
                    playhead = frame;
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
            final AnimationDocument doc = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "MainAnim";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene1");
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene1");
                }

                @Override
                public List<AnimationScene> scenes() {
                    return List.of(scene);
                }
            };
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if ("animationDocuments".equals(method.getName())) {
                            return List.of(doc);
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> {
                        if ("active".equals(method.getName())) {
                            return model;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("model".equals(method.getName())) {
                            return modelAccess;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            this.domain = new McpAnimationDomain(cubism, new McpExecutionBridge(directUiScheduler()));
            this.catalog = domain.tools();
        }

        private static dev.turboism.sdk.ui.UiScheduler directUiScheduler() {
            return new dev.turboism.sdk.ui.UiScheduler() {
                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                    work.run();
                    return () -> {};
                }

                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                        final Runnable work, final java.time.Duration delay) {
                    work.run();
                    return () -> {};
                }
            };
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String toolName, final Map<String, Object> args) {
            return McpRequestRegistry.inSession("session-1", () -> {
                final var result = catalog.call(toolName, new LinkedHashMap<>(args));
                return (Map<String, Object>) result.get("structuredContent");
            });
        }
    }
}
