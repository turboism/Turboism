package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.test.Stubs;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies deferred semantic lifecycle behavior across all five {@code PermissionChecked*}
 * veto-guarded write domains (textures/PSD, parameter structure, model objects/meshes,
 * sync/async physics bake, and animation resources) plus non-{@code VetoGuarded} eager fallback.
 */
final class PermissionCheckedDeferredSemanticLifecycleTest {

    private static final PhysicsSettings.PhysicsBakeRequest BAKE_REQUEST = new PhysicsSettings.PhysicsBakeRequest(
            new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
            Optional.empty(),
            Optional.empty(),
            Set.of(),
            Set.of(),
            Optional.empty(),
            false,
            PhysicsSettings.CurveMode.EVERY_FRAME,
            false);

    @Test
    void domain1TexturesAndCrossThreadPsdReplaceRespectBeforeVetoAndAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, worker);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();

            // Vetoed texture atlas write -> zero semantic lifecycle phases.
            assertThrows(VetoedException.class, () -> model.textures().addTextureAtlas("AtlasVetoed", 2048, 2048));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Admitted texture atlas write -> full Before/On/After.
            veto.set(false);
            model.textures().addTextureAtlas("AtlasAdmitted", 2048, 2048);
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:UPDATE_MODEL_TEXTURES:ModelV",
                            "on:UPDATE_MODEL_TEXTURES:ModelV",
                            "after:UPDATE_MODEL_TEXTURES:ModelV"),
                    render(events));
            assertAllTurboismApiOrigin(events);
            events.clear();

            // Cross-thread snapshot handoff (simulating async worker lane): vetoed -> zero events.
            veto.set(true);
            assertThrows(
                    VetoedException.class,
                    () -> model.textures()
                            .removeTextureAtlas(new dev.turboism.sdk.cubism.id.TextureAtlasId("atlas-1")));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Cross-thread snapshot handoff: admitted on worker thread -> full Before/On/After.
            veto.set(false);
            model.textures().removeTextureAtlas(new dev.turboism.sdk.cubism.id.TextureAtlasId("atlas-1"));
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:UPDATE_MODEL_TEXTURES:ModelV",
                            "on:UPDATE_MODEL_TEXTURES:ModelV",
                            "after:UPDATE_MODEL_TEXTURES:ModelV"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            worker.shutdownNow();
            lifecycle.close();
        }
    }

    @Test
    void domain2ParameterStructureRespectsBeforeVetoAndAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, null);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();
            final ParameterGroup group = model.parameterGroups().find(new ParameterGroupId("GroupV"));

            // Vetoed parameter & group structure writes -> zero semantic events.
            assertThrows(VetoedException.class, () -> model.parameters().remove(new ParameterId("ParamV")));
            assertThrows(VetoedException.class, () -> model.parameterGroups().addGroup("NewGroup"));
            assertThrows(VetoedException.class, () -> group.rename("RenamedGroup"));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Admitted -> full Before/On/After for each.
            veto.set(false);
            runAndAwait(lifecycle, () -> model.parameters().remove(new ParameterId("ParamV")));
            runAndAwait(lifecycle, () -> model.parameterGroups().addGroup("NewGroup"));
            runAndAwait(lifecycle, () -> group.rename("RenamedGroup"));
            assertEquals(
                    List.of(
                            "before:MANAGE_PARAMETERS:ParamV",
                            "on:MANAGE_PARAMETERS:ParamV",
                            "after:MANAGE_PARAMETERS:ParamV",
                            "before:MANAGE_PARAMETER_GROUPS:ModelV",
                            "on:MANAGE_PARAMETER_GROUPS:ModelV",
                            "after:MANAGE_PARAMETER_GROUPS:ModelV",
                            "before:RENAME_PARAMETER_GROUP:GroupV",
                            "on:RENAME_PARAMETER_GROUP:GroupV",
                            "after:RENAME_PARAMETER_GROUP:GroupV"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void domain3ModelObjectsAndMeshEditsRespectBeforeVetoAndAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, null);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();

            final Drawable drawable = model.drawables().find(new ArtMeshId("MeshV"));
            final WarpDeformer warp = (WarpDeformer) model.deformers().find(new DeformerId("WarpV"));
            final Part part = model.parts().find(new PartId("PartV"));
            final Part parentPart = model.parts().find(new PartId("PartParentV"));
            final Glue glue = model.glues().find(new GlueId("GlueV"));
            final Alias alias = model.aliases().find(new AliasId("AliasV"));
            final ArtPath artPath = model.artPaths().find(new ArtPathId("ArtPathV"));

            // Vetoed writes across all object wrappers -> zero semantic events.
            assertThrows(VetoedException.class, () -> model.drawables().remove(drawable));
            assertThrows(VetoedException.class, () -> drawable.setName("MeshNew"));
            assertThrows(VetoedException.class, () -> drawable.autoGenerateMesh("standard"));
            assertThrows(VetoedException.class, warp::deleteAndReflectToChildren);
            assertThrows(VetoedException.class, () -> part.setName("PartNew"));
            assertThrows(VetoedException.class, () -> part.setParent(parentPart, 0));
            assertThrows(VetoedException.class, () -> glue.setName("GlueNew"));
            assertThrows(VetoedException.class, () -> alias.setName("AliasNew"));
            assertThrows(VetoedException.class, () -> artPath.setName("PathNew"));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Admitted writes -> full Before/On/After (and unconfirmed autoGenerateMesh=false skips On).
            veto.set(false);
            runAndAwait(lifecycle, () -> model.drawables().remove(drawable));
            runAndAwait(lifecycle, () -> drawable.setName("MeshNew"));
            fixture.meshGenResult.set(true);
            assertTrue(drawable.autoGenerateMesh("standard"));
            lifecycle.semantic().awaitIdle();
            fixture.meshGenResult.set(false);
            assertFalse(drawable.autoGenerateMesh("standard"));
            lifecycle.semantic().awaitIdle();
            runAndAwait(lifecycle, warp::deleteAndReflectToChildren);
            runAndAwait(lifecycle, () -> part.setName("PartNew"));
            runAndAwait(lifecycle, () -> part.setParent(parentPart, 0));
            runAndAwait(lifecycle, () -> glue.setName("GlueNew"));
            runAndAwait(lifecycle, () -> alias.setName("AliasNew"));
            runAndAwait(lifecycle, () -> artPath.setName("PathNew"));

            assertEquals(
                    List.of(
                            "before:MANAGE_DRAWABLES:MeshV",
                            "on:MANAGE_DRAWABLES:MeshV",
                            "after:MANAGE_DRAWABLES:MeshV",
                            "before:UPDATE_DRAWABLE_PROPERTIES:MeshV",
                            "on:UPDATE_DRAWABLE_PROPERTIES:MeshV",
                            "after:UPDATE_DRAWABLE_PROPERTIES:MeshV",
                            "before:AUTO_GENERATE_DRAWABLE_MESH:MeshV",
                            "on:AUTO_GENERATE_DRAWABLE_MESH:MeshV",
                            "after:AUTO_GENERATE_DRAWABLE_MESH:MeshV",
                            "before:AUTO_GENERATE_DRAWABLE_MESH:MeshV",
                            "after:AUTO_GENERATE_DRAWABLE_MESH:MeshV",
                            "before:MANAGE_DEFORMERS:WarpV",
                            "on:MANAGE_DEFORMERS:WarpV",
                            "after:MANAGE_DEFORMERS:WarpV",
                            "before:SET_PART_NAME:PartV",
                            "on:SET_PART_NAME:PartV",
                            "after:SET_PART_NAME:PartV",
                            "before:SET_HIERARCHY_PARENT:PartV",
                            "on:SET_HIERARCHY_PARENT:PartV",
                            "after:SET_HIERARCHY_PARENT:PartV",
                            "before:UPDATE_GLUE_PROPERTIES:GlueV",
                            "on:UPDATE_GLUE_PROPERTIES:GlueV",
                            "after:UPDATE_GLUE_PROPERTIES:GlueV",
                            "before:UPDATE_ALIAS_PROPERTIES:AliasV",
                            "on:UPDATE_ALIAS_PROPERTIES:AliasV",
                            "after:UPDATE_ALIAS_PROPERTIES:AliasV",
                            "before:SET_ART_PATH_NAME:ArtPathV",
                            "on:SET_ART_PATH_NAME:ArtPathV",
                            "after:SET_ART_PATH_NAME:ArtPathV"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void domain4PhysicsBakeSyncAndAsyncHandleVetoAdmissionCancellationAndStage1Throw() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, null);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();

            // 1. Sync bake vetoed -> zero events.
            assertThrows(VetoedException.class, () -> model.bakePhysics(BAKE_REQUEST));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // 2. Async bake vetoed -> zero events.
            assertThrows(VetoedException.class, () -> model.bakePhysicsAsync(BAKE_REQUEST));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // 3. Sync bake admitted -> Before/On/After.
            veto.set(false);
            model.bakePhysics(BAKE_REQUEST);
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of("before:BAKE_PHYSICS:ModelV", "on:BAKE_PHYSICS:ModelV", "after:BAKE_PHYSICS:ModelV"),
                    render(events));
            events.clear();

            // 4. Async bake admitted and completes -> Before emitted on admission, On/After upon completion.
            final CompletableFuture<PhysicsSettings.PhysicsBakeResult> upstreamComplete = new CompletableFuture<>();
            fixture.asyncBakeUpstream.set(upstreamComplete);
            final CompletionStage<PhysicsSettings.PhysicsBakeResult> stage = model.bakePhysicsAsync(BAKE_REQUEST);
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of("before:BAKE_PHYSICS:ModelV"), render(events));

            upstreamComplete.complete(null);
            stage.toCompletableFuture().join();
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of("before:BAKE_PHYSICS:ModelV", "on:BAKE_PHYSICS:ModelV", "after:BAKE_PHYSICS:ModelV"),
                    render(events));
            events.clear();

            // 5. Async bake admitted and cancelled by caller -> propagates cancellation to upstream, emits Before/After
            // (no On).
            final CompletableFuture<PhysicsSettings.PhysicsBakeResult> upstreamCancel = new CompletableFuture<>();
            fixture.asyncBakeUpstream.set(upstreamCancel);
            final CompletionStage<PhysicsSettings.PhysicsBakeResult> cancellable = model.bakePhysicsAsync(BAKE_REQUEST);
            assertTrue(cancellable.toCompletableFuture().cancel(true));
            assertTrue(upstreamCancel.isCancelled(), "Caller cancellation must propagate to upstream future");
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of("before:BAKE_PHYSICS:ModelV", "after:BAKE_PHYSICS:ModelV"), render(events));
            events.clear();

            // 6. Async bake admitted, Stage 1 throws synchronously -> emits Before + After(false) without On, rethrows.
            fixture.asyncBakeStage1Throws.set(true);
            assertThrows(IllegalStateException.class, () -> model.bakePhysicsAsync(BAKE_REQUEST));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of("before:BAKE_PHYSICS:ModelV", "after:BAKE_PHYSICS:ModelV"), render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void domain5AnimationResourcesRespectBeforeVetoAndAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, null);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();
            final AnimationDocument doc = model.animationDocuments().get(0);

            // Vetoed resource writes -> zero semantic events.
            assertThrows(VetoedException.class, () -> doc.renameResource("res-1", "ResNew"));
            assertThrows(VetoedException.class, () -> doc.createResourceGroup("root", "GroupNew", 0));
            assertThrows(VetoedException.class, () -> doc.renameResourceGroup("grp-1", "GrpNew"));
            assertThrows(VetoedException.class, () -> doc.moveResourceEntry("res-1", "grp-1", 0));
            assertThrows(VetoedException.class, () -> doc.removeResourceGroup("grp-1"));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Admitted resource writes -> full Before/On/After.
            veto.set(false);
            runAndAwait(lifecycle, () -> doc.renameResource("res-1", "ResNew"));
            runAndAwait(lifecycle, () -> doc.createResourceGroup("root", "GroupNew", 0));
            runAndAwait(lifecycle, () -> doc.renameResourceGroup("grp-1", "GrpNew"));
            runAndAwait(lifecycle, () -> doc.moveResourceEntry("res-1", "grp-1", 0));
            runAndAwait(lifecycle, () -> doc.removeResourceGroup("grp-1"));
            assertEquals(
                    List.of(
                            "before:MANAGE_ANIMATION_RESOURCES:res-1",
                            "on:MANAGE_ANIMATION_RESOURCES:res-1",
                            "after:MANAGE_ANIMATION_RESOURCES:res-1",
                            "before:MANAGE_ANIMATION_RESOURCES:root",
                            "on:MANAGE_ANIMATION_RESOURCES:root",
                            "after:MANAGE_ANIMATION_RESOURCES:root",
                            "before:MANAGE_ANIMATION_RESOURCES:grp-1",
                            "on:MANAGE_ANIMATION_RESOURCES:grp-1",
                            "after:MANAGE_ANIMATION_RESOURCES:grp-1",
                            "before:MANAGE_ANIMATION_RESOURCES:res-1",
                            "on:MANAGE_ANIMATION_RESOURCES:res-1",
                            "after:MANAGE_ANIMATION_RESOURCES:res-1",
                            "before:MANAGE_ANIMATION_RESOURCES:grp-1",
                            "on:MANAGE_ANIMATION_RESOURCES:grp-1",
                            "after:MANAGE_ANIMATION_RESOURCES:grp-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void domain6AnimationParameterGroupsAndVisualFrameStepRespectBeforeVetoShortCircuitsAndAdmission() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean veto = new AtomicBoolean(true);
            final VetoGuardedFixture fixture = new VetoGuardedFixture(veto, null);
            final CubismModel model =
                    newFacade(fixture.model, lifecycle).model().active();
            final AnimationTrack track =
                    model.animationDocuments().get(0).scenes().get(0).tracks().get(0);
            final AnimationParameterGroup group = track.parameterGroups().get(0);
            final AnimationAttribute attr = track.visualFrameStepAttribute().orElseThrow();

            // 1. Vetoed across all 7 write entry points -> zero semantic lifecycle phases.
            assertThrows(VetoedException.class, () -> group.setShyMode(true));
            assertThrows(VetoedException.class, () -> group.setFreezeMode(true));
            assertThrows(VetoedException.class, () -> group.setExpanded(Boolean.TRUE));
            assertThrows(VetoedException.class, group::getOrCreateFrameStepAttribute);
            assertThrows(VetoedException.class, () -> group.setFrameStepAttribute(attr));
            assertThrows(VetoedException.class, group::deleteFrameStepAttribute);
            assertThrows(VetoedException.class, () -> track.setVisualFrameStepAttribute(attr));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // 2. Three no-op short-circuits on a VetoGuarded delegate -> zero semantic lifecycle phases.
            veto.set(false);
            fixture.paramGroupNoOp.set(true);
            group.getOrCreateFrameStepAttribute();
            group.setFrameStepAttribute(attr);
            assertFalse(group.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // 3. Admitted across all 7 write entry points -> full Before/On/After with TURBOISM_API origin.
            fixture.paramGroupNoOp.set(false);
            runAndAwait(lifecycle, () -> group.setShyMode(true));
            runAndAwait(lifecycle, () -> group.setFreezeMode(true));
            runAndAwait(lifecycle, () -> group.setExpanded(Boolean.TRUE));
            runAndAwait(lifecycle, group::getOrCreateFrameStepAttribute);
            runAndAwait(lifecycle, () -> group.setFrameStepAttribute(attr));
            assertTrue(group.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            runAndAwait(lifecycle, () -> track.setVisualFrameStepAttribute(attr));
            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "on:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "after:UPDATE_ANIMATION_TRACK:AnimParamGroupV",
                            "before:UPDATE_ANIMATION_TRACK:track-v-1",
                            "on:UPDATE_ANIMATION_TRACK:track-v-1",
                            "after:UPDATE_ANIMATION_TRACK:track-v-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void nonVetoGuardedAnimationParameterGroupAndTrackFallBackToEagerSemanticsAndHonorDeletePredicate() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            final AtomicBoolean deleteResult = new AtomicBoolean(true);
            final AnimationAttribute plainAttr =
                    proxy(AnimationAttribute.class, false, (m, args) -> switch (m.getName()) {
                        case "guid" -> "attr-plain-1";
                        default -> defaultReturn(m.getReturnType());
                    });
            final AnimationParameterGroup plainGroup =
                    proxy(AnimationParameterGroup.class, false, (m, args) -> switch (m.getName()) {
                        case "id" -> "PlainGroup";
                        case "getOrCreateFrameStepAttribute" -> plainAttr;
                        case "deleteFrameStepAttribute" -> deleteResult.get();
                        default -> defaultReturn(m.getReturnType());
                    });
            final AnimationTrack plainTrack = proxy(AnimationTrack.class, false, (m, args) -> switch (m.getName()) {
                case "guid" -> "track-plain-1";
                case "parameterGroups" -> List.of(plainGroup);
                case "visualFrameStepAttribute" -> Optional.of(plainAttr);
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationScene plainScene = proxy(AnimationScene.class, false, (m, args) -> switch (m.getName()) {
                case "guid" -> "scene-plain-1";
                case "tracks" -> List.of(plainTrack);
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationDocument plainDoc = proxy(AnimationDocument.class, false, (m, args) -> switch (m.getName()) {
                case "animationName" -> "AnimPlain";
                case "scenes" -> List.of(plainScene);
                default -> defaultReturn(m.getReturnType());
            });
            final CubismModel plainModel = proxy(CubismModel.class, false, (m, args) -> switch (m.getName()) {
                case "id" -> new ModelId("ModelPlainAnim");
                case "animationDocuments" -> List.of(plainDoc);
                default -> defaultReturn(m.getReturnType());
            });

            final CubismModel checked = newFacade(plainModel, lifecycle).model().active();
            final AnimationTrack checkedTrack =
                    checked.animationDocuments().get(0).scenes().get(0).tracks().get(0);
            final AnimationParameterGroup checkedGroup =
                    checkedTrack.parameterGroups().get(0);
            final AnimationAttribute checkedAttr =
                    checkedTrack.visualFrameStepAttribute().orElseThrow();

            runAndAwait(lifecycle, () -> checkedGroup.setShyMode(true));
            assertTrue(checkedGroup.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            deleteResult.set(false);
            assertFalse(checkedGroup.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            runAndAwait(lifecycle, () -> checkedTrack.setVisualFrameStepAttribute(checkedAttr));

            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "on:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "after:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "before:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "on:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "after:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "before:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "after:UPDATE_ANIMATION_TRACK:PlainGroup",
                            "before:UPDATE_ANIMATION_TRACK:track-plain-1",
                            "on:UPDATE_ANIMATION_TRACK:track-plain-1",
                            "after:UPDATE_ANIMATION_TRACK:track-plain-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void nonVetoGuardedAndConditionalFalseWrappersFallBackToEagerSemanticLifecycle() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = newLifecycle(events);
        try {
            // Plain non-VetoGuarded CubismModel (does not claim DeferredSemanticLifecycleScope).
            final CubismModel plainModel = newPlainModel();
            final CubismModel checkedPlain =
                    newFacade(plainModel, lifecycle).model().active();
            runAndAwait(lifecycle, () -> checkedPlain.parameters().remove(new ParameterId("ParamPlain")));
            runAndAwait(lifecycle, () -> checkedPlain.bakePhysics(BAKE_REQUEST));
            checkedPlain.bakePhysicsAsync(BAKE_REQUEST).toCompletableFuture().join();
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:MANAGE_PARAMETERS:ParamPlain",
                            "on:MANAGE_PARAMETERS:ParamPlain",
                            "after:MANAGE_PARAMETERS:ParamPlain",
                            "before:BAKE_PHYSICS:ModelPlain",
                            "on:BAKE_PHYSICS:ModelPlain",
                            "after:BAKE_PHYSICS:ModelPlain",
                            "before:BAKE_PHYSICS:ModelPlain",
                            "on:BAKE_PHYSICS:ModelPlain",
                            "after:BAKE_PHYSICS:ModelPlain"),
                    render(events));
            events.clear();

            // ConditionalVetoGuarded wrapper delegating to plainModel (mirrors SessionModel -> CoreBackedModel).
            final CubismModel conditionalFalseModel = (CubismModel) Proxy.newProxyInstance(
                    PermissionCheckedDeferredSemanticLifecycleTest.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class, DeferredSemanticLifecycleScope.ConditionalVetoGuarded.class},
                    (proxy, method, args) -> {
                        if ("isVetoGuarded".equals(method.getName())) {
                            return DeferredSemanticLifecycleScope.isVetoGuarded(plainModel);
                        }
                        return method.invoke(plainModel, args);
                    });
            assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(conditionalFalseModel));

            final CubismModel checkedWrapped =
                    newFacade(conditionalFalseModel, lifecycle).model().active();
            runAndAwait(lifecycle, () -> checkedWrapped.parameters().remove(new ParameterId("ParamWrapped")));
            checkedWrapped.bakePhysicsAsync(BAKE_REQUEST).toCompletableFuture().join();
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:MANAGE_PARAMETERS:ParamWrapped",
                            "on:MANAGE_PARAMETERS:ParamWrapped",
                            "after:MANAGE_PARAMETERS:ParamWrapped",
                            "before:BAKE_PHYSICS:ModelPlain",
                            "on:BAKE_PHYSICS:ModelPlain",
                            "after:BAKE_PHYSICS:ModelPlain"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    private static CubismModel newPlainModel() {
        final Parameters params = proxy(Parameters.class, false, (m, args) -> defaultReturn(m.getReturnType()));
        return proxy(CubismModel.class, false, (m, args) -> switch (m.getName()) {
            case "id" -> new ModelId("ModelPlain");
            case "parameters" -> params;
            case "bakePhysicsAsync" -> CompletableFuture.completedFuture(null);
            default -> defaultReturn(m.getReturnType());
        });
    }

    private static final class VetoedException extends RuntimeException {
        VetoedException(final String message) {
            super(message);
        }
    }

    private static final class VetoGuardedFixture {
        final AtomicBoolean meshGenResult = new AtomicBoolean(true);
        final AtomicBoolean paramGroupNoOp = new AtomicBoolean(false);
        final AtomicReference<CompletableFuture<PhysicsSettings.PhysicsBakeResult>> asyncBakeUpstream =
                new AtomicReference<>();
        final AtomicBoolean asyncBakeStage1Throws = new AtomicBoolean(false);
        final CubismModel model;

        VetoGuardedFixture(final AtomicBoolean veto, final ExecutorService worker) {
            final Part partV = proxy(Part.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new PartId("PartV");
                case "setName", "setParent" -> {
                    requireAdmitted(veto, m.getName());
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final Part partParentV = proxy(Part.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new PartId("PartParentV");
                default -> defaultReturn(m.getReturnType());
            });
            final Drawable meshV = proxy(Drawable.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new ArtMeshId("MeshV");
                case "setName" -> {
                    requireAdmitted(veto, "drawable.setName");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                case "autoGenerateMesh" -> {
                    requireAdmitted(veto, "drawable.autoGenerateMesh");
                    yield DeferredSemanticLifecycleScope.enterIfPresent(meshGenResult::get, Boolean::booleanValue);
                }
                default -> defaultReturn(m.getReturnType());
            });
            final WarpDeformer warpV = proxy(WarpDeformer.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new DeformerId("WarpV");
                case "type" -> DeformerType.WARP;
                case "deleteAndReflectToChildren" -> {
                    requireAdmitted(veto, "deformer.deleteAndReflectToChildren");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final Glue glueV = proxy(Glue.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new GlueId("GlueV");
                case "setName" -> {
                    requireAdmitted(veto, "glue.setName");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final Alias aliasV = proxy(Alias.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new AliasId("AliasV");
                case "setName" -> {
                    requireAdmitted(veto, "alias.setName");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final ArtPath artPathV = proxy(ArtPath.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new ArtPathId("ArtPathV");
                case "setName" -> {
                    requireAdmitted(veto, "artPath.setName");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final ParameterGroup groupV = proxy(ParameterGroup.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new ParameterGroupId("GroupV");
                case "rename" -> {
                    requireAdmitted(veto, "parameterGroup.rename");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationAttribute frameStepAttrV =
                    proxy(AnimationAttribute.class, false, (m, args) -> switch (m.getName()) {
                        case "guid" -> "attr-v-1";
                        default -> defaultReturn(m.getReturnType());
                    });
            final AnimationParameterGroup animParamGroupV =
                    proxy(AnimationParameterGroup.class, true, (m, args) -> switch (m.getName()) {
                        case "id" -> "AnimParamGroupV";
                        case "setShyMode", "setFreezeMode", "setExpanded" -> {
                            requireAdmitted(veto, "animParamGroup." + m.getName());
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            yield null;
                        }
                        case "getOrCreateFrameStepAttribute" -> {
                            if (paramGroupNoOp.get()) {
                                yield frameStepAttrV;
                            }
                            requireAdmitted(veto, "animParamGroup.getOrCreateFrameStepAttribute");
                            yield DeferredSemanticLifecycleScope.enterIfPresent(() -> frameStepAttrV, ignored -> true);
                        }
                        case "setFrameStepAttribute" -> {
                            if (paramGroupNoOp.get()) {
                                yield null;
                            }
                            requireAdmitted(veto, "animParamGroup.setFrameStepAttribute");
                            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                            yield null;
                        }
                        case "deleteFrameStepAttribute" -> {
                            if (paramGroupNoOp.get()) {
                                yield Boolean.FALSE;
                            }
                            requireAdmitted(veto, "animParamGroup.deleteFrameStepAttribute");
                            yield DeferredSemanticLifecycleScope.enterIfPresent(
                                    () -> Boolean.TRUE, Boolean::booleanValue);
                        }
                        default -> defaultReturn(m.getReturnType());
                    });
            final AnimationTrack animTrackV = proxy(AnimationTrack.class, true, (m, args) -> switch (m.getName()) {
                case "guid" -> "track-v-1";
                case "parameterGroups" -> List.of(animParamGroupV);
                case "visualFrameStepAttribute" -> Optional.of(frameStepAttrV);
                case "setVisualFrameStepAttribute" -> {
                    requireAdmitted(veto, "animTrack.setVisualFrameStepAttribute");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationScene animSceneV = proxy(AnimationScene.class, true, (m, args) -> switch (m.getName()) {
                case "guid" -> "scene-v-1";
                case "tracks" -> List.of(animTrackV);
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationDocument animDoc = proxy(AnimationDocument.class, true, (m, args) -> switch (m.getName()) {
                case "animationName" -> "AnimDocV";
                case "scenes" -> List.of(animSceneV);
                case "renameResource", "createResourceGroup", "renameResourceGroup" -> {
                    requireAdmitted(veto, m.getName());
                    yield DeferredSemanticLifecycleScope.enterIfPresent(() -> null, ignored -> true);
                }
                case "moveResourceEntry", "removeResourceGroup" -> {
                    requireAdmitted(veto, m.getName());
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final ModelTextures textures = proxy(ModelTextures.class, true, (m, args) -> switch (m.getName()) {
                case "addTextureAtlas" -> {
                    requireAdmitted(veto, "textures.addTextureAtlas");
                    yield DeferredSemanticLifecycleScope.enterIfPresent(
                            () -> new dev.turboism.sdk.cubism.id.TextureAtlasId("atlas-new"), ignored -> true);
                }
                case "removeTextureAtlas" -> {
                    final DeferredSemanticLifecycleScope.Snapshot snapshot = DeferredSemanticLifecycleScope.capture();
                    try {
                        yield worker.submit(() -> DeferredSemanticLifecycleScope.callWithSnapshot(snapshot, () -> {
                                    requireAdmitted(veto, "textures.removeTextureAtlas");
                                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                    return null;
                                }))
                                .get(5, TimeUnit.SECONDS);
                    } catch (java.util.concurrent.ExecutionException ee) {
                        if (ee.getCause() instanceof RuntimeException re) {
                            throw re;
                        }
                        throw new RuntimeException(ee.getCause());
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
                default -> defaultReturn(m.getReturnType());
            });
            final Parameters parameters = proxy(Parameters.class, false, (m, args) -> switch (m.getName()) {
                case "remove" -> {
                    requireAdmitted(veto, "parameters.remove");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final ParameterGroups parameterGroups =
                    proxy(ParameterGroups.class, false, (m, args) -> switch (m.getName()) {
                        case "find" -> groupV;
                        case "addGroup" -> {
                            requireAdmitted(veto, "parameterGroups.addGroup");
                            yield DeferredSemanticLifecycleScope.enterIfPresent(() -> groupV, ignored -> true);
                        }
                        default -> defaultReturn(m.getReturnType());
                    });
            final Drawables drawables = proxy(Drawables.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> meshV;
                case "remove" -> {
                    requireAdmitted(veto, "drawables.remove");
                    DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final Deformers deformers = proxy(Deformers.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> warpV;
                default -> defaultReturn(m.getReturnType());
            });
            final Parts parts = proxy(Parts.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> args != null && new PartId("PartParentV").equals(args[0]) ? partParentV : partV;
                default -> defaultReturn(m.getReturnType());
            });
            final Glues glues = proxy(Glues.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> glueV;
                default -> defaultReturn(m.getReturnType());
            });
            final Aliases aliases = proxy(Aliases.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> aliasV;
                default -> defaultReturn(m.getReturnType());
            });
            final ArtPaths artPaths = proxy(ArtPaths.class, false, (m, args) -> switch (m.getName()) {
                case "find" -> artPathV;
                default -> defaultReturn(m.getReturnType());
            });

            this.model = proxy(CubismModel.class, true, (m, args) -> switch (m.getName()) {
                case "id" -> new ModelId("ModelV");
                case "textures" -> textures;
                case "parameters" -> parameters;
                case "parameterGroups" -> parameterGroups;
                case "drawables" -> drawables;
                case "deformers" -> deformers;
                case "parts" -> parts;
                case "glues" -> glues;
                case "aliases" -> aliases;
                case "artPaths" -> artPaths;
                case "animationDocuments" -> List.of(animDoc);
                case "bakePhysics" -> {
                    requireAdmitted(veto, "model.bakePhysics");
                    yield DeferredSemanticLifecycleScope.enterIfPresent(() -> null, ignored -> true);
                }
                case "bakePhysicsAsync" -> {
                    requireAdmitted(veto, "model.bakePhysicsAsync");
                    yield DeferredSemanticLifecycleScope.enterAsyncConfirmedIfPresent(() -> {
                        if (asyncBakeStage1Throws.get()) {
                            throw new IllegalStateException("stage-1 sync failure");
                        }
                        final CompletableFuture<PhysicsSettings.PhysicsBakeResult> upstream = asyncBakeUpstream.get();
                        return upstream != null ? upstream : CompletableFuture.completedFuture(null);
                    });
                }
                default -> defaultReturn(m.getReturnType());
            });
        }

        private static void requireAdmitted(final AtomicBoolean veto, final String operation) {
            if (veto.get()) {
                throw new VetoedException("BeforeVeto cancelled " + operation);
            }
        }
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object invoke(java.lang.reflect.Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> iface, final boolean vetoGuarded, final MethodHandler handler) {
        final Class<?>[] interfaces = vetoGuarded
                ? new Class<?>[] {iface, DeferredSemanticLifecycleScope.VetoGuarded.class}
                : new Class<?>[] {iface};
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), interfaces, (p, m, args) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "equals" -> p == args[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> iface.getSimpleName() + "Proxy";
                    default -> null;
                };
            }
            return handler.invoke(m, args);
        });
    }

    private static Object defaultReturn(final Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == List.class) {
            return List.of();
        }
        if (type == Optional.class) {
            return Optional.empty();
        }
        return null;
    }

    private static EditorObjectLifecycleCoordinator newLifecycle(final List<RecordedEvent> events) {
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.deferred"), List.of(recordingHooks(events)), Stubs.noopLogger()));
        return lifecycle;
    }

    private static CubismFacadeImpl newFacade(
            final CubismModel delegate, final EditorObjectLifecycleCoordinator lifecycle) {
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.deferred",
                                List.of(readPermission(new boolean[] {true}), writePermission(new boolean[] {true})),
                                ignored -> {},
                                FIXED_CLOCK))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build();
    }

    private record RecordedEvent(
            String phase, CubismOperation operation, CubismOperationOrigin origin, String subjectId) {
        String key() {
            return phase + ":" + operation + ":" + subjectId;
        }
    }

    private static SemanticOperationHooks recordingHooks(final List<RecordedEvent> events) {
        return new SemanticOperationHooks() {
            @Override
            public void beforeCubismOperation(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "before",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }

            @Override
            public void onCubismOperationConfirmed(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "on",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }

            @Override
            public void afterCubismOperation(final CubismOperationEvent event) {
                events.add(new RecordedEvent(
                        "after",
                        event.operation(),
                        event.origin(),
                        event.subjectId().orElse("")));
            }
        };
    }

    private static void runAndAwait(final EditorObjectLifecycleCoordinator lifecycle, final Runnable action) {
        action.run();
        lifecycle.semantic().awaitIdle();
    }

    private static List<String> render(final List<RecordedEvent> events) {
        return events.stream().map(RecordedEvent::key).toList();
    }

    private static void assertAllTurboismApiOrigin(final List<RecordedEvent> events) {
        for (final RecordedEvent event : events) {
            assertEquals(CubismOperationOrigin.TURBOISM_API, event.origin(), "Unexpected origin for " + event.key());
        }
    }
}
