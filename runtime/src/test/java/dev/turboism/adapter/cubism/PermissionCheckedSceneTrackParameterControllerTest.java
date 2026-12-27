package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.Stubs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/**
 * Verifies permission gating, semantic lifecycle event wrapping, and stale-scope fencing
 * for scene- and track-scoped Parameter Controller and {@link AnimationParamCtrlGroupsEffect} APIs.
 */
final class PermissionCheckedSceneTrackParameterControllerTest {

    @Test
    void sceneAndTrackParameterControllerApisEnforcePermissionsSemanticEventsAndScope() {
        final List<String> calls = new ArrayList<>();
        final List<String> semanticEvents = new CopyOnWriteArrayList<>();
        final boolean[] read = {true};
        final boolean[] write = {true};
        final boolean[] active = {true};

        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"),
                        List.of(new SemanticOperationHooks() {
                            @Override
                            public void beforeCubismOperation(final CubismOperationEvent event) {
                                semanticEvents.add("BEFORE:" + event.operation());
                            }

                            @Override
                            public void afterCubismOperation(final CubismOperationEvent event) {
                                semanticEvents.add("AFTER:" + event.operation());
                            }
                        }),
                        Stubs.noopLogger()));

        final RecordingModelGraph graph = new RecordingModelGraph(calls);
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.demo",
                                List.of(readPermission(read), writePermission(write)),
                                ignored -> {},
                                FIXED_CLOCK))
                .modelAccess((CubismModelAccess) graph::model)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> active[0])
                .build();

        final CubismModel model = facade.model().active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);

        // 1. Scene-level reads
        final List<AnimationTrack> pcTracks = scene.parameterControllerTracks();
        assertEquals(1, pcTracks.size());
        assertNotSame(graph.modelTrack, pcTracks.get(0));
        final List<ParameterControllers.CalculationOrderEntry> order = scene.parameterControllerCalculationOrder();
        assertEquals(1, order.size());
        assertEquals("head-1", order.get(0).headControllerGuid());

        // 2. Scene-level writes emit semantic events
        semanticEvents.clear();
        scene.setParameterControllerCalculationOrder(
                List.of(new ParameterControllers.CalculationOrderUpdate("head-1", false)));
        lifecycle.semantic().awaitIdle();
        assertTrue(semanticEvents.contains("BEFORE:" + CubismOperation.MANAGE_PARAMETER_CONTROLLERS));
        assertTrue(semanticEvents.contains("AFTER:" + CubismOperation.MANAGE_PARAMETER_CONTROLLERS));

        semanticEvents.clear();
        final ParameterControllers.PreviewBakeResult bakeResult = scene.previewBakeParameterControllers();
        lifecycle.semantic().awaitIdle();
        assertTrue(bakeResult.succeeded());
        assertTrue(semanticEvents.contains("BEFORE:" + CubismOperation.BAKE_PARAMETER_CONTROLLERS));
        assertTrue(semanticEvents.contains("AFTER:" + CubismOperation.BAKE_PARAMETER_CONTROLLERS));

        // 3. Track-level parameterControllers() returns permission-checked wrapper
        final AnimationTrack track = pcTracks.get(0);
        final ParameterControllers controllers = track.parameterControllers().orElseThrow();
        assertEquals(1, controllers.controllers().size());
        semanticEvents.clear();
        controllers.removeController("head-1");
        lifecycle.semantic().awaitIdle();
        assertTrue(semanticEvents.contains("BEFORE:" + CubismOperation.MANAGE_PARAMETER_CONTROLLERS));
        assertTrue(semanticEvents.contains("AFTER:" + CubismOperation.MANAGE_PARAMETER_CONTROLLERS));

        // 4. Track-level paramCtrlGroupsEffect() wraps both markerAttributes and group.blendAttribute
        final AnimationParamCtrlGroupsEffect effect =
                track.paramCtrlGroupsEffect().orElseThrow();
        assertTrue(effect.active());
        assertEquals("ParamCtrlGroups", effect.name());
        assertEquals(1, effect.markerAttributes().size());
        assertEquals(1, effect.groups().size());
        final AnimationAttribute blendAttr =
                effect.groups().get(0).blendAttribute().orElseThrow();
        assertNotSame(graph.blendAttr, blendAttr);
        blendAttr.setKeyframe(10, 0.5, AnimationCurveType.LINEAR);
        assertTrue(calls.contains("attr.setKeyframeCurve"));

        // 5. Revoke write permission: writes fail closed without reaching delegates
        final int callCountBeforeDeniedWrites = calls.size();
        write[0] = false;
        assertThrows(CubismPermissionException.class, () -> scene.setParameterControllerCalculationOrder(List.of()));
        assertThrows(CubismPermissionException.class, scene::previewBakeParameterControllers);
        assertThrows(CubismPermissionException.class, () -> controllers.removeController("head-1"));
        assertThrows(CubismPermissionException.class, () -> blendAttr.setKeyframe(20, 1.0, AnimationCurveType.LINEAR));
        assertThrows(
                CubismPermissionException.class,
                () -> effect.markerAttributes().get(0).setKeyframe(5, 0.2, AnimationCurveType.LINEAR));
        assertEquals(callCountBeforeDeniedWrites, calls.size());

        // 6. Revoke read permission: reads fail closed without reaching delegates
        read[0] = false;
        assertThrows(CubismPermissionException.class, scene::parameterControllerTracks);
        assertThrows(CubismPermissionException.class, scene::parameterControllerCalculationOrder);
        assertThrows(CubismPermissionException.class, track::parameterControllers);
        assertThrows(CubismPermissionException.class, track::paramCtrlGroupsEffect);
        assertThrows(CubismPermissionException.class, controllers::controllers);
        assertThrows(CubismPermissionException.class, blendAttr::keyframes);
        assertEquals(callCountBeforeDeniedWrites, calls.size());

        // 7. Deactivate scope: stale handles fail closed with IllegalStateException
        read[0] = true;
        write[0] = true;
        active[0] = false;
        assertThrows(IllegalStateException.class, scene::parameterControllerTracks);
        assertThrows(IllegalStateException.class, scene::parameterControllerCalculationOrder);
        assertThrows(IllegalStateException.class, scene::previewBakeParameterControllers);
        assertThrows(IllegalStateException.class, track::parameterControllers);
        assertThrows(IllegalStateException.class, track::paramCtrlGroupsEffect);
        assertThrows(IllegalStateException.class, controllers::controllers);
        assertThrows(IllegalStateException.class, blendAttr::keyframes);
        assertEquals(callCountBeforeDeniedWrites, calls.size());
    }

    private static final class RecordingModelGraph {
        final List<String> calls;
        final AnimationAttribute markerAttr;
        final AnimationAttribute blendAttr;
        final ParameterControllers controllers;
        final AnimationTrack modelTrack;
        final AnimationScene scene;
        final AnimationDocument animationDoc;

        RecordingModelGraph(final List<String> calls) {
            this.calls = calls;
            this.markerAttr = CubismAnimationTestFixtures.animationAttribute("ParamCtrlMarker_head-1", calls, true);
            this.blendAttr = CubismAnimationTestFixtures.animationAttribute("ParamCtrlGroup_Blend_head-1", calls, true);
            this.controllers = new RecordingParameterControllers(calls);
            this.modelTrack = new RecordingTrack(calls, controllers, markerAttr, blendAttr);
            this.scene = new RecordingScene(calls, modelTrack);
            this.animationDoc = new RecordingAnimationDocument(scene);
        }

        CubismModel model() {
            return new CubismModel() {
                @Override
                public ModelId id() {
                    return new ModelId("recording-model");
                }

                @Override
                public String name() {
                    return "RecordingModel";
                }

                @Override
                public Parameters parameters() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Parts parts() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Drawables drawables() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Deformers deformers() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Glues glues() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void update() {}

                @Override
                public List<AnimationDocument> animationDocuments() {
                    return List.of(animationDoc);
                }
            };
        }
    }

    private static final class RecordingParameterControllers implements ParameterControllers {
        private final List<String> calls;

        RecordingParameterControllers(final List<String> calls) {
            this.calls = calls;
        }

        @Override
        public List<ParameterControllerMarker> controllers() {
            calls.add("pc.controllers");
            return List.of(new ParameterControllerMarker() {
                @Override
                public String guid() {
                    return "head-1";
                }

                @Override
                public String name() {
                    return "HeadAim";
                }

                @Override
                public ParameterControllerKind kind() {
                    return ParameterControllerKind.SINGLE_POINT;
                }

                @Override
                public boolean standAlone() {
                    return true;
                }

                @Override
                public List<ParameterId> controlParameterIds() {
                    return List.of(new ParameterId("ParamAngleX"));
                }

                @Override
                public List<String> pointGuids() {
                    return List.of();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking> targetTracking() {
                    return Optional.empty();
                }
            });
        }

        @Override
        public void removeController(final String controllerGuid) {
            calls.add("pc.removeController:" + controllerGuid);
        }

        @Override
        public List<CalculationOrderEntry> calculationOrder() {
            calls.add("pc.calculationOrder");
            return List.of(new CalculationOrderEntry("track-1", "head-1", List.of("head-1"), true));
        }

        @Override
        public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
            calls.add("pc.setCalculationOrder");
        }

        @Override
        public PreviewBakeResult previewBake() {
            calls.add("pc.previewBake");
            return new PreviewBakeResult(1, List.of("head-1"), true);
        }
    }

    private static final class RecordingTrack implements AnimationTrack {
        private final List<String> calls;
        private final ParameterControllers controllers;
        private final AnimationAttribute markerAttr;
        private final AnimationAttribute blendAttr;

        RecordingTrack(
                final List<String> calls,
                final ParameterControllers controllers,
                final AnimationAttribute markerAttr,
                final AnimationAttribute blendAttr) {
            this.calls = calls;
            this.controllers = controllers;
            this.markerAttr = markerAttr;
            this.blendAttr = blendAttr;
        }

        @Override
        public String guid() {
            return "track-1";
        }

        @Override
        public String name() {
            return "ModelTrack1";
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
        public List<AnimationTrack> children() {
            return List.of();
        }

        @Override
        public List<AnimationAttribute> attributes() {
            return List.of(markerAttr, blendAttr);
        }

        @Override
        public Optional<String> linkedModelGuid() {
            return Optional.of("model-guid-1");
        }

        @Override
        public Optional<String> linkedSceneGuid() {
            return Optional.empty();
        }

        @Override
        public Optional<ParameterControllers> parameterControllers() {
            calls.add("track.parameterControllers");
            return Optional.of(controllers);
        }

        @Override
        public Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
            calls.add("track.paramCtrlGroupsEffect");
            return Optional.of(new AnimationParamCtrlGroupsEffect(
                    true,
                    "ParamCtrlGroups",
                    List.of(new AnimationParamCtrlGroupsEffect.Group(
                            "head-1", List.of("head-1"), true, Optional.of(blendAttr))),
                    List.of(markerAttr)));
        }
    }

    private static final class RecordingScene implements AnimationScene {
        private final List<String> calls;
        private final AnimationTrack track;

        RecordingScene(final List<String> calls, final AnimationTrack track) {
            this.calls = calls;
            this.track = track;
        }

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
            return false;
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
        public List<AnimationTrack> parameterControllerTracks() {
            calls.add("scene.parameterControllerTracks");
            return List.of(track);
        }

        @Override
        public List<ParameterControllers.CalculationOrderEntry> parameterControllerCalculationOrder() {
            calls.add("scene.parameterControllerCalculationOrder");
            return List.of(
                    new ParameterControllers.CalculationOrderEntry("track-1", "head-1", List.of("head-1"), true));
        }

        @Override
        public void setParameterControllerCalculationOrder(
                final List<ParameterControllers.CalculationOrderUpdate> order) {
            calls.add("scene.setParameterControllerCalculationOrder");
        }

        @Override
        public ParameterControllers.PreviewBakeResult previewBakeParameterControllers() {
            calls.add("scene.previewBakeParameterControllers");
            return new ParameterControllers.PreviewBakeResult(1, List.of("head-1"), true);
        }
    }

    private static final class RecordingAnimationDocument implements AnimationDocument {
        private final AnimationScene scene;

        RecordingAnimationDocument(final AnimationScene scene) {
            this.scene = scene;
        }

        @Override
        public String animationName() {
            return "Anim1";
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
    }
}
