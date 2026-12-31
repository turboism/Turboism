package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.descriptor;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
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
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.DeformerRename;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.Stubs;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Verifies semantic operation lifecycle coverage, error isolation, ordinal stability,
 * and wrapper instrumentation invariants across all {@code PermissionChecked*} wrappers.
 */
class PermissionCheckedSemanticCoverageTest {

    private static final Set<String> READ_ONLY_WRITE_PROBE_ALLOWLIST = Set.of(
            "PermissionCheckedDrawable.ordinaryKeyformWriteSupport",
            "PermissionCheckedDeformer.ordinaryKeyformWriteSupport");

    private static final Set<String> DELEGATE_WRITE_GUARD_ALLOWLIST = Set.of(
            // Private permission helper methods (not SDK write entry points themselves).
            "CubismFacadeExpressionAndMotionDelegate.requireExpressionPoseWrite",
            "CubismFacadeExpressionAndMotionDelegate.requireMotionSyncWrite",
            "CubismFacadePhysicsAndSkinningDelegate.requirePhysicsWrite",
            // Factory method whose anonymous class declares the private requirePhysicsWrite( helper signature.
            "CubismFacadePhysicsAndSkinningDelegate.physicsSimulator",
            // ModelTemplateService owns ModelTemplateLifecycleEvent.BeforeVeto + semantic lifecycle internally.
            "CubismFacadePhysicsAndSkinningDelegate.create",
            "CubismFacadePhysicsAndSkinningDelegate.importTemplate",
            "CubismFacadePhysicsAndSkinningDelegate.delete",
            "CubismFacadePhysicsAndSkinningDelegate.apply");

    private static final List<String> SEMANTIC_DISPATCH_MARKERS = List.of(
            "facade.runSemantic(",
            "facade.runSemanticComparingTo(",
            "facade.runSemanticConfirmed(",
            "facade.runSemanticWithOutcome(",
            "facade.runSemanticAsyncWithOutcome(",
            "facade.runVetoGuardedSemantic(",
            "facade.runVetoGuardedSemanticConfirmed(",
            "facade.runVetoGuardedSemanticAsync(",
            "write(CubismOperation.");

    private static final List<String> VETO_GUARDED_SEMANTIC_DISPATCH_MARKERS = List.of(
            "facade.runVetoGuardedSemantic(",
            "facade.runVetoGuardedSemanticConfirmed(",
            "facade.runVetoGuardedSemanticAsync(");

    private static final Set<String> VETO_GUARDED_EXEMPTION_ALLOWLIST = Set.of(
            // ProjectedScene.setFreezeMode does not call vetoOrThrow; it only shares the method name
            // setFreezeMode with ProjectedParameterGroup.setFreezeMode.
            "PermissionCheckedAnimationScene.setFreezeMode");

    private static final List<String> DELEGATE_WRITE_MARKERS =
            List.of("requireModelWrite(", "requirePhysicsWrite(", "MODEL_WRITE_PERMISSION");

    private static final List<String> DELEGATE_SEMANTIC_DISPATCH_MARKERS = List.of(
            "CubismFacadeAdapters.runSemantic",
            "CubismFacadeAdapters.runVetoGuardedSemantic",
            "CubismFacadeAdapters.runOwWrite");

    @Test
    void preservesAllOriginalCubismOperationOrdinalsAndUniqueIds() {
        final List<CubismOperation> originalPrefix = List.of(
                CubismOperation.SET_MODEL_DEFAULT_KEYFORM_LOCKED,
                CubismOperation.UPDATE_MODEL,
                CubismOperation.SET_PARAMETER_GROUP_LABEL_COLOR,
                CubismOperation.COMBINE_PARAMETER,
                CubismOperation.UNCOMBINE_PARAMETER,
                CubismOperation.RESET_PARAMETER_TO_DEFAULT,
                CubismOperation.SET_PARAMETER_VALUE,
                CubismOperation.UPDATE_PARAMETER_DEFINITION,
                CubismOperation.BIND_PARAMETER,
                CubismOperation.CREATE_PARAMETER_BINDING_POINT,
                CubismOperation.MOVE_PARAMETER_BINDING_POINT,
                CubismOperation.DELETE_PARAMETER_BINDING_POINT,
                CubismOperation.UNBIND_PARAMETER,
                CubismOperation.INVERT_PARAMETER_BINDINGS,
                CubismOperation.TRANSFER_PARAMETER_BINDINGS,
                CubismOperation.SET_PART_NAME,
                CubismOperation.SET_PART_OPACITY,
                CubismOperation.SET_DRAWABLE_OPACITY,
                CubismOperation.SET_DRAWABLE_VISIBLE,
                CubismOperation.SET_DRAWABLE_LOCKED,
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS,
                CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS_BATCH,
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER,
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH,
                CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
                CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_POSITIONS,
                CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER,
                CubismOperation.SET_DEFORMER_OPACITY,
                CubismOperation.SET_DEFORMER_VISIBLE,
                CubismOperation.SET_DEFORMER_LOCKED,
                CubismOperation.REPLACE_WARP_DEFORMER_GRID,
                CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE,
                CubismOperation.REPLACE_ROTATION_DEFORMER_FORM,
                CubismOperation.OPEN_PROJECT,
                CubismOperation.CLOSE_PROJECT,
                CubismOperation.IMPORT_PROJECT,
                CubismOperation.EXPORT_PROJECT,
                CubismOperation.OPEN_DOCUMENT,
                CubismOperation.SAVE_DOCUMENT,
                CubismOperation.SAVE_DOCUMENT_AS,
                CubismOperation.CLOSE_DOCUMENT,
                CubismOperation.SWITCH_DOCUMENT,
                CubismOperation.RELOAD_DOCUMENT,
                CubismOperation.CHANGE_SELECTION,
                CubismOperation.UNDO,
                CubismOperation.REDO,
                CubismOperation.IMPORT_PARAMETER_VALUES,
                CubismOperation.EXPORT_PARAMETER_VALUES,
                CubismOperation.REINITIALIZE_MODEL,
                CubismOperation.REINITIALIZE_TEXTURE_ATLAS,
                CubismOperation.REGISTER_MODEL_IMAGE,
                CubismOperation.BIND_MODEL_IMAGE,
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                CubismOperation.OPEN_CONTEXT_MENU,
                CubismOperation.SET_HIERARCHY_PARENT,
                CubismOperation.DETACH_HIERARCHY_PARENT,
                CubismOperation.MOVE_DRAWABLE,
                CubismOperation.MOVE_DEFORMER,
                CubismOperation.SET_DRAWABLE_COLOR,
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
                CubismOperation.UPDATE_PHYSICS_SETTINGS,
                CubismOperation.CREATE_ART_PATH,
                CubismOperation.DELETE_ART_PATH,
                CubismOperation.SET_ART_PATH_NAME,
                CubismOperation.SET_ART_PATH_ID,
                CubismOperation.SET_ART_PATH_VISIBLE,
                CubismOperation.SET_ART_PATH_LOCKED,
                CubismOperation.SET_ART_PATH_OPACITY,
                CubismOperation.SET_ART_PATH_DRAW_ORDER,
                CubismOperation.SET_ART_PATH_BRUSH_GUID,
                CubismOperation.SET_ART_PATH_CURVE_TYPE,
                CubismOperation.SET_ART_PATH_CLOSED,
                CubismOperation.SET_ART_PATH_CLIPPING_MASKS,
                CubismOperation.SET_ART_PATH_INVERT_CLIPPING_MASK,
                CubismOperation.SET_ART_PATH_CONTROL_POINTS);

        // Closed backward-compatibility contract: the first 82 CubismOperation ordinals are frozen
        // to preserve binary/serialization compatibility; new operations must only be appended.
        assertEquals(82, originalPrefix.size());
        for (int i = 0; i < originalPrefix.size(); i++) {
            assertEquals(i, originalPrefix.get(i).ordinal(), "Ordinal changed for " + originalPrefix.get(i));
        }
        assertTrue(
                CubismOperation.values().length >= originalPrefix.size(),
                "CubismOperation must retain at least the frozen historical prefix");

        final Set<String> ids = new HashSet<>();
        for (final CubismOperation op : CubismOperation.values()) {
            assertFalse(op.id().isBlank(), "Blank id for " + op);
            assertTrue(ids.add(op.id()), "Duplicate id: " + op.id());
        }
    }

    @Test
    void emitsSemanticLifecycleEventsAcrossAllElevenPermissionCheckedWrappers() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        try {
            final AtomicBoolean meshGenResult = new AtomicBoolean(true);
            final AtomicInteger offsetKeyCount = new AtomicInteger(2);
            final FixtureGraph graph = new FixtureGraph(meshGenResult, offsetKeyCount);
            final CubismFacadeImpl facade = newFacade(graph.model, lifecycle);
            final CubismModel model = facade.model().active();

            // 1. PermissionCheckedPart
            final Part part = model.parts().find(new PartId("PartA"));
            final Part parentPart = model.parts().find(new PartId("PartParent"));
            part.setShortName(Optional.of("HeadShort"));
            part.setAlphaComposition(AlphaComposition.OVER);
            part.setParent(parentPart, 0);
            assertTrio(events, lifecycle, CubismOperation.UPDATE_PART_PROPERTIES, "PartA");
            assertTrio(events, lifecycle, CubismOperation.UPDATE_PART_COMPOSITING, "PartA");
            assertTrio(events, lifecycle, CubismOperation.SET_HIERARCHY_PARENT, "PartA");
            events.clear();

            // 2. PermissionCheckedDrawable (reused ops + properties + conditional autoGenerateMesh)
            final Drawable drawable = model.drawables().find(new ArtMeshId("MeshA"));
            final WarpDeformer warp = (WarpDeformer) model.deformers().find(new DeformerId("WarpA"));
            runAndAwait(lifecycle, () -> drawable.setMultiplyColor(new Color(1f, 1f, 1f, 1f)));
            runAndAwait(lifecycle, () -> drawable.setScreenColor(new Color(0f, 0f, 0f, 1f)));
            runAndAwait(lifecycle, () -> drawable.setParent(parentPart, 0));
            runAndAwait(lifecycle, () -> drawable.setParent(warp, 0));
            runAndAwait(lifecycle, () -> drawable.setTargetDeformer(Optional.of(new DeformerId("WarpA"))));
            runAndAwait(lifecycle, () -> drawable.setClippingMaskIds(List.of(new ArtMeshId("MeshMask"))));
            runAndAwait(lifecycle, () -> drawable.setName("MeshRenamed"));
            assertTrue(drawable.autoGenerateMesh("standard"));
            lifecycle.semantic().awaitIdle();
            meshGenResult.set(false);
            assertFalse(drawable.autoGenerateMesh("standard"));
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:SET_DRAWABLE_COLOR:MeshA",
                            "on:SET_DRAWABLE_COLOR:MeshA",
                            "after:SET_DRAWABLE_COLOR:MeshA",
                            "before:SET_DRAWABLE_COLOR:MeshA",
                            "on:SET_DRAWABLE_COLOR:MeshA",
                            "after:SET_DRAWABLE_COLOR:MeshA",
                            "before:SET_HIERARCHY_PARENT:MeshA",
                            "on:SET_HIERARCHY_PARENT:MeshA",
                            "after:SET_HIERARCHY_PARENT:MeshA",
                            "before:SET_HIERARCHY_PARENT:MeshA",
                            "on:SET_HIERARCHY_PARENT:MeshA",
                            "after:SET_HIERARCHY_PARENT:MeshA",
                            "before:SET_HIERARCHY_PARENT:MeshA",
                            "on:SET_HIERARCHY_PARENT:MeshA",
                            "after:SET_HIERARCHY_PARENT:MeshA",
                            "before:REPLACE_CLIP_MASKS:MeshA",
                            "on:REPLACE_CLIP_MASKS:MeshA",
                            "after:REPLACE_CLIP_MASKS:MeshA",
                            "before:UPDATE_DRAWABLE_PROPERTIES:MeshA",
                            "on:UPDATE_DRAWABLE_PROPERTIES:MeshA",
                            "after:UPDATE_DRAWABLE_PROPERTIES:MeshA",
                            "before:AUTO_GENERATE_DRAWABLE_MESH:MeshA",
                            "on:AUTO_GENERATE_DRAWABLE_MESH:MeshA",
                            "after:AUTO_GENERATE_DRAWABLE_MESH:MeshA",
                            "before:AUTO_GENERATE_DRAWABLE_MESH:MeshA",
                            "after:AUTO_GENERATE_DRAWABLE_MESH:MeshA"),
                    render(events));
            assertAllTurboismApiOrigin(events);
            events.clear();

            // 3. PermissionCheckedGlue
            final Glue glue = model.glues().find(new GlueId("GlueA"));
            runAndAwait(lifecycle, () -> glue.setName("GlueRenamed"));
            runAndAwait(lifecycle, () -> glue.setIntensity(0.5f));
            assertTrio(events, lifecycle, CubismOperation.UPDATE_GLUE_PROPERTIES, "GlueA");
            events.clear();

            // 4. PermissionCheckedArtPath
            final ArtPath artPath = model.artPaths().find(new ArtPathId("ArtPathA"));
            final TriangleSurfacePoint surfacePoint = new TriangleSurfacePoint(0, 0.5f, 1, 0.25f, 2, 0.25f);
            final ArtMeshId targetMeshId = new ArtMeshId("MeshA");
            runAndAwait(lifecycle, () -> artPath.setName("PathRenamed"));
            runAndAwait(lifecycle, () -> artPath.setParent(parentPart, 0));
            runAndAwait(lifecycle, () -> artPath.setParent(warp, 0));
            assertEquals(List.of(), artPath.pointBindings());
            assertEquals(Optional.empty(), artPath.pointBinding(0));
            runAndAwait(lifecycle, () -> artPath.bindPointToArtMesh(0, targetMeshId, surfacePoint));
            assertEquals(1, artPath.pointBindings().size());
            assertEquals(
                    Optional.of(new ArtPathPointBinding(0, Optional.empty(), targetMeshId, surfacePoint)),
                    artPath.pointBinding(0));
            // Idempotent bind emits before/after without on.
            runAndAwait(lifecycle, () -> artPath.bindPointToArtMesh(0, targetMeshId, surfacePoint));
            runAndAwait(lifecycle, () -> artPath.unbindPoint(0));
            assertEquals(Optional.empty(), artPath.pointBinding(0));
            // Idempotent unbind emits before/after without on.
            runAndAwait(lifecycle, () -> artPath.unbindPoint(0));
            runAndAwait(lifecycle, () -> artPath.bindPointToArtMesh(1, targetMeshId, surfacePoint));
            runAndAwait(lifecycle, artPath::unbindAllPoints);
            assertEquals(List.of(), artPath.pointBindings());
            // Idempotent unbindAllPoints emits before/after without on.
            runAndAwait(lifecycle, artPath::unbindAllPoints);
            assertEquals(
                    List.of(
                            "before:SET_ART_PATH_NAME:ArtPathA",
                            "on:SET_ART_PATH_NAME:ArtPathA",
                            "after:SET_ART_PATH_NAME:ArtPathA",
                            "before:SET_HIERARCHY_PARENT:ArtPathA",
                            "on:SET_HIERARCHY_PARENT:ArtPathA",
                            "after:SET_HIERARCHY_PARENT:ArtPathA",
                            "before:SET_HIERARCHY_PARENT:ArtPathA",
                            "on:SET_HIERARCHY_PARENT:ArtPathA",
                            "after:SET_HIERARCHY_PARENT:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "on:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "on:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "on:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "on:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "before:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA",
                            "after:UPDATE_ART_PATH_POINT_BINDINGS:ArtPathA"),
                    render(events));
            assertAllTurboismApiOrigin(events);
            events.clear();

            // 5. PermissionCheckedDeformer & PermissionCheckedWarpDeformer
            runAndAwait(lifecycle, () -> warp.setName("WarpRenamed"));
            runAndAwait(lifecycle, () -> warp.setParent(parentPart, 0));
            runAndAwait(lifecycle, () -> warp.setParent(warp, 0));
            runAndAwait(lifecycle, () -> warp.setTargetDeformer(Optional.of(new DeformerId("WarpParent"))));
            runAndAwait(lifecycle, () -> warp.setGlobalBezierEditType(WarpDeformer.BezierEditType.SMOOTH_1));
            runAndAwait(
                    lifecycle,
                    () -> warp.replaceBezierGrid(new WarpDeformer.BezierGrid(WarpDeformer.BezierGrid.PRIMARY, 2, 2)));
            assertEquals(
                    List.of(
                            "before:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "on:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "after:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "before:SET_HIERARCHY_PARENT:WarpA",
                            "on:SET_HIERARCHY_PARENT:WarpA",
                            "after:SET_HIERARCHY_PARENT:WarpA",
                            "before:SET_HIERARCHY_PARENT:WarpA",
                            "on:SET_HIERARCHY_PARENT:WarpA",
                            "after:SET_HIERARCHY_PARENT:WarpA",
                            "before:SET_HIERARCHY_PARENT:WarpA",
                            "on:SET_HIERARCHY_PARENT:WarpA",
                            "after:SET_HIERARCHY_PARENT:WarpA",
                            "before:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "on:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "after:UPDATE_DEFORMER_PROPERTIES:WarpA",
                            "before:REPLACE_WARP_DEFORMER_GRID:WarpA",
                            "on:REPLACE_WARP_DEFORMER_GRID:WarpA",
                            "after:REPLACE_WARP_DEFORMER_GRID:WarpA"),
                    render(events));
            assertAllTurboismApiOrigin(events);
            events.clear();

            // 6. PermissionCheckedParameterGroup
            final ParameterGroup paramGroup = model.parameterGroups().find(new ParameterGroupId("GroupA"));
            runAndAwait(lifecycle, () -> paramGroup.rename("GroupRenamed"));
            assertTrio(events, lifecycle, CubismOperation.RENAME_PARAMETER_GROUP, "GroupA");
            events.clear();

            // 7. PermissionCheckedModel (direct + nested collections)
            model.setName("ModelRenamed");
            model.replacePhysicsSettings(graph.physicsSpec);
            model.replaceEffectParameterGroups(graph.effectSpec);
            model.replaceMotionSyncSettings(graph.motionSyncSpec);
            model.bakeMotionSync(graph.bakeRequest);
            model.bakeMotionSyncAsync(graph.bakeRequest).toCompletableFuture().join();
            model.bakePhysics(graph.physicsBakeRequest);
            model.bakePhysicsAsync(graph.physicsBakeRequest)
                    .toCompletableFuture()
                    .join();
            final var controllers = model.parameterControllers();
            controllers.upsertController(new dev.turboism.sdk.cubism.model.ParameterControllers.ControllerSpec(
                    "ctrl-1",
                    "HeadAim",
                    dev.turboism.sdk.cubism.model.ParameterControllerKind.SINGLE_POINT,
                    false,
                    List.of(new ParameterId("ParamA")),
                    null));
            controllers.removeController("ctrl-1");
            controllers.importJson("{}");
            controllers.convertToLineController("ctrl-a", "ctrl-b");
            controllers.splitLineController("ctrl-line");
            controllers.reverseLineControllerDirection("ctrl-line");
            controllers.setCalculationOrder(List.of(
                    new dev.turboism.sdk.cubism.model.ParameterControllers.CalculationOrderUpdate("ctrl-head", true)));
            controllers.previewBake();
            controllers.points();
            controllers.upsertPoint(new dev.turboism.sdk.cubism.model.ParameterControllers.PointSpec(
                    "pt-1",
                    dev.turboism.sdk.cubism.model.ParameterControllerPointKind.INSTANT_DRAG,
                    null,
                    null,
                    new dev.turboism.sdk.cubism.model.Point2(1.0f, 2.0f)));
            controllers.movePoint(
                    "pt-1",
                    new dev.turboism.sdk.cubism.model.ParameterControllers.PointPosition(
                            null, null, new dev.turboism.sdk.cubism.model.Point2(3.0f, 4.0f)));
            controllers.removePoint("pt-1");
            model.replaceArtMeshClipMasks(List.of(new ClipMaskReplacement(
                    new ArtMeshId("MeshA"), List.of(), false, List.of(new ArtMeshId("MaskA")), false)));
            model.renameDeformers(List.of(new DeformerRename(new DeformerId("WarpA"), "WarpA", "WarpRenamed2")));
            model.autoYure().removeBinding(new DeformerId("WarpA"), new ParameterId("ParamA"));
            model.textures().addModelImageGroup("Group1");
            model.parameters().remove(new ParameterId("ParamDel"));
            model.parameterGroups().addGroup("NewGroup");
            model.parameterBindings(new ParameterId("ParamA"))
                    .setInterpolation(
                            ParameterBindingTarget.artMesh(new ArtMeshId("MeshA")),
                            new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 6, 1));
            final BlendShapeOperations blend = model.parameterBindings(new ParameterId("ParamBlend"))
                    .blendShapes(ParameterBindingTarget.artMesh(new ArtMeshId("MeshA")));
            blend.bind(List.of(0f, 1f));
            blend.writeOpacity(1f, 0.5f);
            model.parts().create("PartNew");
            model.drawables().select(List.of(new ArtMeshId("MeshA")));
            model.drawables().remove(drawable);
            model.deformers().remove(warp);
            model.glues().create("GlueNew", new ArtMeshId("MeshA"), new ArtMeshId("MeshB"));
            model.artPaths().remove(new ArtPathId("PathDel"));
            lifecycle.semantic().awaitIdle();
            assertContainsTrio(events, CubismOperation.UPDATE_MODEL_SETTINGS, "ModelA");
            assertContainsTrio(events, CubismOperation.UPDATE_PHYSICS_SETTINGS, "ModelA");
            assertContainsTrio(events, CubismOperation.REPLACE_EFFECT_PARAMETER_GROUPS, "ModelA");
            assertContainsTrio(events, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS, "ModelA");
            assertContainsTrio(events, CubismOperation.BAKE_MOTION_SYNC, "ModelA");
            assertContainsTrio(events, CubismOperation.BAKE_PHYSICS, "ModelA");
            assertEquals(
                    2,
                    render(events).stream()
                            .filter(entry -> entry.equals("after:BAKE_PHYSICS:ModelA"))
                            .count());
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETER_CONTROLLERS, "ctrl-1");
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETER_CONTROLLERS, "ctrl-a->ctrl-b");
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETER_CONTROLLERS, "ctrl-line");
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETER_CONTROLLERS, "ModelA");
            assertContainsTrio(events, CubismOperation.BAKE_PARAMETER_CONTROLLERS, "ModelA");
            assertContainsTrio(events, CubismOperation.REPLACE_CLIP_MASKS, "ModelA");
            assertContainsTrio(events, CubismOperation.MANAGE_DEFORMERS, "ModelA");
            assertContainsTrio(events, CubismOperation.UPDATE_AUTO_YURE_BINDING, "WarpA:ParamA");
            assertContainsTrio(events, CubismOperation.UPDATE_MODEL_TEXTURES, "ModelA");
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETERS, "ParamDel");
            assertContainsTrio(events, CubismOperation.MANAGE_PARAMETER_GROUPS, "ModelA");
            assertContainsTrio(events, CubismOperation.SET_PARAMETER_INTERPOLATION, "ParamA");
            assertContainsTrio(events, CubismOperation.UPDATE_BLEND_SHAPE_BINDING, "ParamBlend:MeshA");
            assertContainsTrio(events, CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM, "ParamBlend:MeshA");
            assertContainsTrio(events, CubismOperation.MANAGE_PARTS, "ModelA");
            assertContainsTrio(events, CubismOperation.CHANGE_SELECTION, "ModelA");
            assertContainsTrio(events, CubismOperation.MANAGE_DRAWABLES, "MeshA");
            assertContainsTrio(events, CubismOperation.MANAGE_DEFORMERS, "WarpA");
            assertContainsTrio(events, CubismOperation.MANAGE_GLUES, "ModelA");
            assertContainsTrio(events, CubismOperation.DELETE_ART_PATH, "PathDel");
            assertAllTurboismApiOrigin(events);
            events.clear();

            // 8-11. PermissionCheckedAnimationDocument / Scene / Track / Attribute
            final AnimationDocument doc = model.animationDocuments().get(0);
            final AnimationScene scene = doc.createScene("SceneNew");
            lifecycle.semantic().awaitIdle();
            runAndAwait(lifecycle, () -> scene.rename("SceneRenamed"));
            runAndAwait(lifecycle, scene::activate);
            final AnimationTrack track = scene.tracks().get(0);
            runAndAwait(lifecycle, () -> track.setVisible(false));
            final AnimationAttribute attr = track.attributes().get(0);
            runAndAwait(lifecycle, () -> attr.setActive(true));
            assertEquals(2, attr.offsetKeyframes(5));
            lifecycle.semantic().awaitIdle();
            offsetKeyCount.set(0);
            assertEquals(0, attr.offsetKeyframes(5));
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:MANAGE_ANIMATION_SCENES:AnimDocA",
                            "on:MANAGE_ANIMATION_SCENES:AnimDocA",
                            "after:MANAGE_ANIMATION_SCENES:AnimDocA",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "on:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "on:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "on:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "after:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "before:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "on:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "after:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "before:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "on:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "after:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "before:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "after:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
            events.clear();

            // Verify new AnimationAttribute read/write methods enforce permissions and emit UPDATE_ANIMATION_ATTRIBUTE
            attr.freezeMode();
            attr.shyMode();
            attr.adaptType();
            attr.repeat();
            attr.repeatMin();
            attr.repeatMax();
            attr.readOnly();
            runAndAwait(lifecycle, () -> attr.setFreezeMode(true));
            runAndAwait(lifecycle, () -> attr.setShyMode(true));
            runAndAwait(
                    lifecycle,
                    () -> attr.setAdaptType(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.RELATIVE));
            runAndAwait(lifecycle, () -> attr.setRepeat(true));
            runAndAwait(lifecycle, () -> attr.setRepeatRange(-10.0f, 10.0f));
            runAndAwait(lifecycle, () -> attr.setReadOnly(true));
            assertEquals(18, events.size());
            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "on:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1",
                            "after:UPDATE_ANIMATION_ATTRIBUTE:attr-guid-1"),
                    render(events).subList(0, 3));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void valueReturningOperationsIsolateThrowingSubscribersAndPreserveReturnValues() {
        final AtomicInteger beforeThrows = new AtomicInteger();
        final AtomicInteger onThrows = new AtomicInteger();
        final AtomicInteger afterThrows = new AtomicInteger();
        final SemanticOperationHooks throwingHooks = new SemanticOperationHooks() {
            @Override
            public void beforeCubismOperation(final CubismOperationEvent event) {
                beforeThrows.incrementAndGet();
                throw new IllegalStateException("before boom");
            }

            @Override
            public void onCubismOperationConfirmed(final CubismOperationEvent event) {
                onThrows.incrementAndGet();
                throw new IllegalStateException("on boom");
            }

            @Override
            public void afterCubismOperation(final CubismOperationEvent event) {
                afterThrows.incrementAndGet();
                throw new IllegalStateException("after boom");
            }
        };

        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.throwing"), List.of(throwingHooks), noopLogger()));
        try {
            final FixtureGraph graph = new FixtureGraph(new AtomicBoolean(true), new AtomicInteger(1));
            final CubismModel model = newFacade(graph.model, lifecycle).model().active();

            final EffectParameterGroups effectResult = model.replaceEffectParameterGroups(graph.effectSpec);
            final MotionSyncSettings motionSyncResult = model.replaceMotionSyncSettings(graph.motionSyncSpec);
            final MotionSyncSettings.BakeResult bakeResult = model.bakeMotionSync(graph.bakeRequest);
            final Glue createdGlue = model.glues().create("GlueIso", new ArtMeshId("MeshA"), new ArtMeshId("MeshB"));

            lifecycle.semantic().awaitIdle();
            assertSame(graph.effectResult, effectResult);
            assertSame(graph.motionSyncResult, motionSyncResult);
            assertSame(graph.bakeResult, bakeResult);
            assertEquals(new GlueId("GlueA"), createdGlue.id());
            assertEquals(4, beforeThrows.get());
            assertEquals(4, onThrows.get());
            assertEquals(4, afterThrows.get());
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void everyPermissionCheckedWriteMethodDispatchesThroughSemanticLifecycle() throws IOException {
        final Path cubismDir = Path.of("src/main/java/dev/turboism/adapter/cubism/permission");
        assertTrue(
                Files.isDirectory(cubismDir),
                "Expected adapter/cubism/permission source directory at " + cubismDir.toAbsolutePath());

        final List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(cubismDir)) {
            final List<Path> wrappers = files.filter(
                            p -> p.getFileName().toString().startsWith("PermissionChecked")
                                    && p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
            assertFalse(wrappers.isEmpty(), "Expected PermissionChecked*.java wrapper sources");
            for (final Path wrapper : wrappers) {
                final String fileName = wrapper.getFileName().toString();
                final String className = fileName.substring(0, fileName.length() - ".java".length());
                violations.addAll(findUninstrumentedWriteMethods(className, Files.readString(wrapper)));
            }
        }
        assertEquals(
                List.of(), violations, "Found PermissionChecked* write methods bypassing semantic lifecycle dispatch");
    }

    @Test
    void everyVetoGuardedDelegateWriteDispatchesThroughVetoGuardedSemantic() throws IOException {
        final Path editorDir = Path.of("src/main/java/dev/turboism/adapter/cubism/editor");
        assertTrue(
                Files.isDirectory(editorDir),
                "Expected adapter/cubism/editor source directory at " + editorDir.toAbsolutePath());
        final Path permissionDir = Path.of("src/main/java/dev/turboism/adapter/cubism/permission");
        assertTrue(
                Files.isDirectory(permissionDir),
                "Expected adapter/cubism/permission source directory at " + permissionDir.toAbsolutePath());

        final Set<String> vetoGuardedMethodNames = collectVetoGuardedDelegateMethodNames(editorDir);
        assertFalse(vetoGuardedMethodNames.isEmpty(), "Expected vetoOrThrow-protected delegate methods in editor/");

        final List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(permissionDir)) {
            final List<Path> wrappers = files.filter(
                            p -> p.getFileName().toString().startsWith("PermissionChecked")
                                    && p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
            assertFalse(wrappers.isEmpty(), "Expected PermissionChecked*.java wrapper sources");
            for (final Path wrapper : wrappers) {
                final String fileName = wrapper.getFileName().toString();
                final String className = fileName.substring(0, fileName.length() - ".java".length());
                violations.addAll(findEagerVetoGuardedWriteMethods(
                        className,
                        Files.readString(wrapper),
                        vetoGuardedMethodNames,
                        VETO_GUARDED_EXEMPTION_ALLOWLIST));
            }
        }
        assertEquals(
                List.of(),
                violations,
                "Found PermissionChecked* write methods wrapping vetoOrThrow-protected delegates with eager"
                        + " runSemantic* instead of runVetoGuardedSemantic*");
    }

    @Test
    void vetoGuardedCoverageGuardDetectsEagerSemanticDispatch() {
        final String delegateSource = """
                final class ProjectedFake {
                    void setMode(final boolean mode) {
                        FakeEvents.vetoOrThrow(mode);
                    }

                    boolean deleteAttr() {
                        FakeEvents.vetoOrThrow();
                        return true;
                    }
                }
                """;
        final String wrapperSource = """
                final class PermissionCheckedFake {
                    void setMode(final boolean mode) {
                        facade.requireModelWrite("fake.setMode");
                        facade.runSemanticConfirmed(
                                CubismOperation.UPDATE_ANIMATION_TRACK, "id", () -> delegate.setMode(mode));
                    }

                    boolean deleteAttr() {
                        facade.requireModelWrite("fake.deleteAttr");
                        return facade.runVetoGuardedSemantic(
                                delegate,
                                CubismOperation.UPDATE_ANIMATION_TRACK,
                                "id",
                                delegate::deleteAttr,
                                Boolean::booleanValue);
                    }
                }
                """;
        final Set<String> vetoMethods =
                collectVetoGuardedMethodNamesFromSources(Map.of("ProjectedFake", delegateSource));
        assertEquals(Set.of("setMode", "deleteAttr"), vetoMethods);
        final List<String> violations =
                findEagerVetoGuardedWriteMethods("PermissionCheckedFake", wrapperSource, vetoMethods, Set.of());
        assertEquals(List.of("PermissionCheckedFake.setMode"), violations);
    }

    @Test
    void animationTrackSceneSettingsEnforceReadAndWriteGrantsAndEmitUpdateEvents() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        try {
            final FixtureGraph graph = new FixtureGraph(new AtomicBoolean(true), new AtomicInteger(1));
            final boolean[] read = {true};
            final boolean[] write = {false};
            final CubismFacadeImpl facade = newFacade(graph.model, lifecycle, read, write);
            final AnimationTrack track = facade.model()
                    .active()
                    .animationDocuments()
                    .get(0)
                    .scenes()
                    .get(0)
                    .tracks()
                    .get(0);

            read[0] = false;
            assertThrows(CubismPermissionException.class, track::sceneTrackSettings);
            read[0] = true;
            assertTrue(track.sceneTrackSettings().isEmpty());

            assertThrows(CubismPermissionException.class, () -> track.setWorkAreaReferenced(true));
            assertThrows(CubismPermissionException.class, () -> track.setTimeRemapped(true));
            assertEquals(List.of(), render(events));

            write[0] = true;
            runAndAwait(lifecycle, () -> track.setWorkAreaReferenced(true));
            runAndAwait(lifecycle, () -> track.setTimeRemapped(true));
            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "on:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "after:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "before:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "on:UPDATE_ANIMATION_TRACK:track-guid-1",
                            "after:UPDATE_ANIMATION_TRACK:track-guid-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void animationSceneRetimeAndPasteEnforcePermissionsValidateNullsAndEmitSemanticEvents() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        try {
            final AnimationSelectionRetimeRequest retimeRequest = new AnimationSelectionRetimeRequest(
                    Map.of("attr-guid-1", List.of(0, 10)), List.of(), Map.of(), AnimationRetimeAnchor.EARLIEST, 1.5);
            final AnimationSelectionRetimePlan expectedRetimePlan = new AnimationSelectionRetimePlan(
                    0, 1.5, AnimationRetimeAnchor.EARLIEST, List.of(), List.of(), List.of(), List.of());
            final AnimationSelectionRetimeResult nonZeroRetimeResult =
                    new AnimationSelectionRetimeResult(0, 1.5, AnimationRetimeAnchor.EARLIEST, 1, 2, 0, 0);
            final AnimationSelectionRetimeResult zeroRetimeResult =
                    new AnimationSelectionRetimeResult(0, 1.5, AnimationRetimeAnchor.EARLIEST, 0, 0, 0, 0);

            final AnimationBezierKeyPasteRequest pasteRequest = new AnimationBezierKeyPasteRequest(List.of(), 5);
            final AnimationBezierKeyPastePlan expectedPastePlan =
                    new AnimationBezierKeyPastePlan(5, List.of(), List.of(), List.of());
            final AnimationBezierKeyPasteResult nonZeroPasteResult =
                    new AnimationBezierKeyPasteResult(5, 1, 2, 0, 0, List.of());
            final AnimationBezierKeyPasteResult zeroPasteResult =
                    new AnimationBezierKeyPasteResult(5, 0, 0, 0, 0, List.of());

            final AnimationTimelineEditException editFailure =
                    new AnimationTimelineEditException(List.of(new AnimationTimelineEditIssue(
                            AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                            Optional.of("track-guid-1"),
                            Optional.of("attr-guid-1"),
                            OptionalInt.of(0),
                            OptionalInt.of(999),
                            "target frame exceeds scene duration")));

            final AtomicInteger delegateCalls = new AtomicInteger();
            final AtomicReference<AnimationSelectionRetimeRequest> seenRetimePlanReq = new AtomicReference<>();
            final AtomicReference<AnimationSelectionRetimeRequest> seenRetimeExecReq = new AtomicReference<>();
            final AtomicReference<AnimationBezierKeyPasteRequest> seenPastePlanReq = new AtomicReference<>();
            final AtomicReference<AnimationBezierKeyPasteRequest> seenPasteExecReq = new AtomicReference<>();
            final AtomicReference<AnimationSelectionRetimeResult> nextRetimeResult =
                    new AtomicReference<>(nonZeroRetimeResult);
            final AtomicReference<AnimationBezierKeyPasteResult> nextPasteResult =
                    new AtomicReference<>(nonZeroPasteResult);
            final AtomicBoolean throwOnMutate = new AtomicBoolean(false);

            final AnimationScene delegateScene =
                    FixtureGraph.proxy(AnimationScene.class, (m, args) -> switch (m.getName()) {
                        case "guid" -> "scene-guid-1";
                        case "planSelectionRetime" -> {
                            delegateCalls.incrementAndGet();
                            seenRetimePlanReq.set((AnimationSelectionRetimeRequest) args[0]);
                            yield expectedRetimePlan;
                        }
                        case "retimeSelection" -> {
                            delegateCalls.incrementAndGet();
                            seenRetimeExecReq.set((AnimationSelectionRetimeRequest) args[0]);
                            if (throwOnMutate.get()) {
                                throw editFailure;
                            }
                            yield nextRetimeResult.get();
                        }
                        case "planBezierKeyPaste" -> {
                            delegateCalls.incrementAndGet();
                            seenPastePlanReq.set((AnimationBezierKeyPasteRequest) args[0]);
                            yield expectedPastePlan;
                        }
                        case "pasteKeysWithCurves" -> {
                            delegateCalls.incrementAndGet();
                            seenPasteExecReq.set((AnimationBezierKeyPasteRequest) args[0]);
                            if (throwOnMutate.get()) {
                                throw editFailure;
                            }
                            yield nextPasteResult.get();
                        }
                        default -> FixtureGraph.defaultReturn(m.getReturnType());
                    });
            final AnimationDocument animDoc =
                    FixtureGraph.proxy(AnimationDocument.class, (m, args) -> switch (m.getName()) {
                        case "animationName" -> "AnimDocA";
                        case "scenes" -> List.of(delegateScene);
                        default -> FixtureGraph.defaultReturn(m.getReturnType());
                    });
            final CubismModel delegateModel = FixtureGraph.proxy(CubismModel.class, (m, args) -> switch (m.getName()) {
                case "id" -> new ModelId("ModelA");
                case "name" -> "ModelA";
                case "animationDocuments" -> List.of(animDoc);
                default -> FixtureGraph.defaultReturn(m.getReturnType());
            });

            final boolean[] read = {true};
            final boolean[] write = {false};
            final CubismFacadeImpl facade = newFacade(delegateModel, lifecycle, read, write);
            final AnimationScene scene =
                    facade.model().active().animationDocuments().get(0).scenes().get(0);

            // Permission denial: missing read blocks planning without delegating or emitting events.
            read[0] = false;
            assertThrows(CubismPermissionException.class, () -> scene.planSelectionRetime(retimeRequest));
            assertThrows(CubismPermissionException.class, () -> scene.planBezierKeyPaste(pasteRequest));
            read[0] = true;

            // Permission denial: missing write blocks mutations without delegating or emitting events.
            assertThrows(CubismPermissionException.class, () -> scene.retimeSelection(retimeRequest));
            assertThrows(CubismPermissionException.class, () -> scene.pasteKeysWithCurves(pasteRequest));
            assertEquals(0, delegateCalls.get());
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Null argument checks fail before delegating or entering semantic scope.
            write[0] = true;
            assertThrows(NullPointerException.class, () -> scene.planSelectionRetime(null));
            assertThrows(NullPointerException.class, () -> scene.planBezierKeyPaste(null));
            assertThrows(NullPointerException.class, () -> scene.retimeSelection(null));
            assertThrows(NullPointerException.class, () -> scene.pasteKeysWithCurves(null));
            assertEquals(0, delegateCalls.get());
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Authorized planning delegates transparently and emits no write events.
            assertSame(expectedRetimePlan, scene.planSelectionRetime(retimeRequest));
            assertSame(retimeRequest, seenRetimePlanReq.get());
            assertSame(expectedPastePlan, scene.planBezierKeyPaste(pasteRequest));
            assertSame(pasteRequest, seenPastePlanReq.get());
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // Authorized mutations with non-zero counts emit before/on/after.
            assertSame(nonZeroRetimeResult, scene.retimeSelection(retimeRequest));
            assertSame(retimeRequest, seenRetimeExecReq.get());
            lifecycle.semantic().awaitIdle();
            assertSame(nonZeroPasteResult, scene.pasteKeysWithCurves(pasteRequest));
            assertSame(pasteRequest, seenPasteExecReq.get());
            lifecycle.semantic().awaitIdle();

            // Zero-change mutations emit only before/after (no confirmed 'on').
            nextRetimeResult.set(zeroRetimeResult);
            assertSame(zeroRetimeResult, scene.retimeSelection(retimeRequest));
            lifecycle.semantic().awaitIdle();
            nextPasteResult.set(zeroPasteResult);
            assertSame(zeroPasteResult, scene.pasteKeysWithCurves(pasteRequest));
            lifecycle.semantic().awaitIdle();

            // Preflight AnimationTimelineEditException propagates unchanged and emits before/after without 'on'.
            throwOnMutate.set(true);
            assertSame(
                    editFailure,
                    assertThrows(AnimationTimelineEditException.class, () -> scene.retimeSelection(retimeRequest)));
            lifecycle.semantic().awaitIdle();
            assertSame(
                    editFailure,
                    assertThrows(AnimationTimelineEditException.class, () -> scene.pasteKeysWithCurves(pasteRequest)));
            lifecycle.semantic().awaitIdle();

            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "on:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "on:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "before:UPDATE_ANIMATION_SCENE:scene-guid-1",
                            "after:UPDATE_ANIMATION_SCENE:scene-guid-1"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void permissionCheckedAnimationSceneExplicitlyOverridesAllAnimationSceneMethods() throws ClassNotFoundException {
        assertWrapperExplicitlyOverridesAllInterfaceMethods(
                AnimationScene.class, "dev.turboism.adapter.cubism.permission.PermissionCheckedAnimationScene");
    }

    @Test
    void permissionCheckedArtPathExplicitlyOverridesAllArtPathMethods() throws ClassNotFoundException {
        assertWrapperExplicitlyOverridesAllInterfaceMethods(
                ArtPath.class, "dev.turboism.adapter.cubism.permission.PermissionCheckedArtPath");
    }

    @Test
    void sessionArtPathExplicitlyOverridesAllArtPathMethods() throws ClassNotFoundException {
        assertWrapperExplicitlyOverridesAllInterfaceMethods(ArtPath.class, "dev.turboism.adapter.host.SessionArtPath");
    }

    @Test
    void permissionCheckedArtPathPointBindingsEnforcePermissionsNullChecksAndUnsupportedPropagation() {
        final boolean[] allowRead = {true};
        final boolean[] allowWrite = {false};
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        final ArtPath unsupportedDelegate = new ArtPath() {
            @Override
            public ArtPathId id() {
                return new ArtPathId("ArtPathUnsupported");
            }

            @Override
            public String name() {
                return "Unsupported";
            }

            @Override
            public int index() {
                return 0;
            }

            @Override
            public Optional<PartId> parentPartId() {
                return Optional.empty();
            }

            @Override
            public Optional<DeformerId> parentDeformerId() {
                return Optional.empty();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean locked() {
                return false;
            }

            @Override
            public float getOpacity() {
                return 1f;
            }

            @Override
            public int drawOrder() {
                return 500;
            }

            @Override
            public Optional<String> brushGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> curveType() {
                return Optional.empty();
            }

            @Override
            public int controlPointCount() {
                return 0;
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPathPoint> controlPoints() {
                return List.of();
            }

            @Override
            public boolean closed() {
                return false;
            }

            @Override
            public List<ArtMeshId> clippingMaskIds() {
                return List.of();
            }

            @Override
            public boolean invertClippingMask() {
                return false;
            }

            @Override
            public dev.turboism.sdk.cubism.model.BlendMode blendMode() {
                return dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
            }

            @Override
            public Color multiplyColor() {
                return new Color(1f, 1f, 1f, 1f);
            }

            @Override
            public Color screenColor() {
                return new Color(0f, 0f, 0f, 1f);
            }

            @Override
            public String userData() {
                return "";
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterBinding> getParameterBindings() {
                return List.of();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterBinding> getMorphParameterBindings() {
                return List.of();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterBinding> getNormalParameterBindings() {
                return List.of();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterBinding> getCombinedParameterBindings() {
                return List.of();
            }

            @Override
            public void setName(final String name) {}

            @Override
            public void setId(final ArtPathId id) {}

            @Override
            public void setVisible(final boolean visible) {}

            @Override
            public void setLocked(final boolean locked) {}

            @Override
            public void setOpacity(final float opacity) {}

            @Override
            public void setDrawOrder(final int drawOrder) {}

            @Override
            public void setControlPoints(final List<dev.turboism.sdk.cubism.model.ArtPathPoint> controlPoints) {}

            @Override
            public void setBrushGuid(final Optional<String> brushGuid) {}

            @Override
            public void setCurveType(final String curveType) {}

            @Override
            public void setClosed(final boolean closed) {}

            @Override
            public void setClippingMaskIds(final List<ArtMeshId> maskIds) {}

            @Override
            public void setInvertClippingMask(final boolean inverted) {}

            @Override
            public void setMultiplyColor(final Color color) {}

            @Override
            public void setScreenColor(final Color color) {}

            @Override
            public void setUserData(final String userData) {}

            @Override
            public void setParent(final Part parent, final int index) {}

            @Override
            public void setParent(final dev.turboism.sdk.cubism.model.Deformer parent, final int index) {}
        };
        final ArtPaths artPaths = (ArtPaths) Proxy.newProxyInstance(
                ArtPaths.class.getClassLoader(), new Class<?>[] {ArtPaths.class}, (p, m, args) -> switch (m.getName()) {
                    case "find" -> unsupportedDelegate;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        final CubismModel modelDelegate = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, args) -> switch (m.getName()) {
                    case "artPaths" -> artPaths;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        try {
            final CubismFacadeImpl facade = newFacade(modelDelegate, lifecycle, allowRead, allowWrite);
            final ArtPath artPath = facade.model().active().artPaths().find(new ArtPathId("ArtPathUnsupported"));
            final TriangleSurfacePoint surfacePoint = new TriangleSurfacePoint(0, 1f, 1, 0f, 2, 0f);
            final ArtMeshId meshId = new ArtMeshId("MeshA");

            // Write permission is checked before null validation.
            assertThrows(CubismPermissionException.class, () -> artPath.bindPointToArtMesh(0, null, null));
            assertThrows(CubismPermissionException.class, () -> artPath.unbindPoint(0));
            assertThrows(CubismPermissionException.class, artPath::unbindAllPoints);
            assertTrue(events.isEmpty());

            // Read permission is checked before delegating.
            allowRead[0] = false;
            assertThrows(CubismPermissionException.class, artPath::pointBindings);
            assertThrows(CubismPermissionException.class, () -> artPath.pointBinding(0));

            // Null validation fails fast before entering semantic lifecycle.
            allowRead[0] = true;
            allowWrite[0] = true;
            assertThrows(NullPointerException.class, () -> artPath.bindPointToArtMesh(0, null, surfacePoint));
            assertThrows(NullPointerException.class, () -> artPath.bindPointToArtMesh(0, meshId, null));
            assertTrue(events.isEmpty());

            // UnsupportedOperationException from low-version/unsupported delegate propagates directly.
            assertThrows(UnsupportedOperationException.class, artPath::pointBindings);
            assertThrows(UnsupportedOperationException.class, () -> artPath.pointBinding(0));
            assertThrows(
                    UnsupportedOperationException.class, () -> artPath.bindPointToArtMesh(0, meshId, surfacePoint));
            assertThrows(UnsupportedOperationException.class, () -> artPath.unbindPoint(0));
            assertThrows(UnsupportedOperationException.class, artPath::unbindAllPoints);
        } finally {
            lifecycle.close();
        }
    }

    private static void assertWrapperExplicitlyOverridesAllInterfaceMethods(
            final Class<?> iface, final String wrapperClassName) throws ClassNotFoundException {
        final Class<?> wrapperClass = Class.forName(wrapperClassName);
        final List<String> missingOverrides = new ArrayList<>();
        for (final Method method : iface.getMethods()) {
            if (method.getDeclaringClass() == Object.class
                    || Modifier.isStatic(method.getModifiers())
                    || method.isSynthetic()
                    || method.isBridge()) {
                continue;
            }
            try {
                wrapperClass.getDeclaredMethod(method.getName(), method.getParameterTypes());
            } catch (final NoSuchMethodException ignored) {
                final String params = Arrays.stream(method.getParameterTypes())
                        .map(Class::getSimpleName)
                        .collect(Collectors.joining(", "));
                missingOverrides.add(method.getName() + "(" + params + ")");
            }
        }
        missingOverrides.sort(String::compareTo);
        assertEquals(
                List.of(),
                missingOverrides,
                wrapperClass.getSimpleName()
                        + " must explicitly override every "
                        + iface.getSimpleName()
                        + " interface method");
    }

    @Test
    void coverageGuardDetectsUninstrumentedWriteMethod() {
        final String uninstrumentedSource = """
                final class PermissionCheckedFake {
                    void mutate() {
                        facade.requireModelWrite("fake.mutate");
                        delegate.mutate();
                    }

                    void instrumented() {
                        facade.requireModelWrite("fake.instrumented");
                        facade.runSemanticConfirmed(CubismOperation.UPDATE_MODEL_SETTINGS, "id", delegate::instrumented);
                    }
                }
                """;
        final List<String> violations = findUninstrumentedWriteMethods("PermissionCheckedFake", uninstrumentedSource);
        assertEquals(List.of("PermissionCheckedFake.mutate"), violations);
    }

    @Test
    void everyCubismFacadeDelegateWriteMethodDispatchesThroughSemanticLifecycle() throws IOException {
        final Path cubismDir = Path.of("src/main/java/dev/turboism/adapter/cubism");
        assertTrue(
                Files.isDirectory(cubismDir),
                "Expected adapter/cubism source directory at " + cubismDir.toAbsolutePath());

        final List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(cubismDir)) {
            final List<Path> delegates = files.filter(p -> {
                        final String name = p.getFileName().toString();
                        return name.startsWith("CubismFacade") && name.endsWith("Delegate.java");
                    })
                    .sorted()
                    .toList();
            assertFalse(delegates.isEmpty(), "Expected CubismFacade*Delegate.java sources");
            for (final Path delegate : delegates) {
                final String fileName = delegate.getFileName().toString();
                final String className = fileName.substring(0, fileName.length() - ".java".length());
                violations.addAll(findUninstrumentedDelegateWriteMethods(className, Files.readString(delegate)));
            }
        }
        assertEquals(
                List.of(),
                violations,
                "Found CubismFacade*Delegate write methods bypassing semantic lifecycle dispatch");
    }

    @Test
    void delegateCoverageGuardDetectsUninstrumentedWriteMethod() {
        final String uninstrumentedSource = """
                final class CubismFacadeFakeDelegate {
                    boolean uninstrumentedWrite() {
                        facade.permissionGate.require(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "fake");
                        return facade.source.controlModelTab("a", "b", null);
                    }

                    void instrumentedWrite() {
                        requirePhysicsWrite("fake.physics");
                        CubismFacadeAdapters.runVetoGuardedSemantic(
                                facade, live, CubismOperation.UPDATE_PHYSICS_SETTINGS, "fake.physics", live::run, r -> true);
                    }
                }
                """;
        final List<String> violations =
                findUninstrumentedDelegateWriteMethods("CubismFacadeFakeDelegate", uninstrumentedSource);
        assertEquals(List.of("CubismFacadeFakeDelegate.uninstrumentedWrite"), violations);
    }

    @Test
    void controlModelTabEmitsDocumentSemanticEventsAndHonorsOutcome() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        try {
            final AtomicBoolean nextOutcome = new AtomicBoolean(true);
            final HostSnapshotSource base = emptySource();
            final HostSnapshotSource source = (HostSnapshotSource) Proxy.newProxyInstance(
                    HostSnapshotSource.class.getClassLoader(),
                    new Class<?>[] {HostSnapshotSource.class},
                    (proxy, method, args) -> {
                        if ("controlModelTab".equals(method.getName())) {
                            return nextOutcome.get();
                        }
                        if ("isHostPresent".equals(method.getName()) || "isForeground".equals(method.getName())) {
                            return true;
                        }
                        return method.invoke(base, args);
                    });
            final CubismPermissionGate gate = new CubismPermissionGate(
                    "plugin.control.tab",
                    List.of(
                            Stubs.permission(CubismFacadeImpl.PROJECT_READ_PERMISSION),
                            Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                            Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION)),
                    ignored -> {},
                    FIXED_CLOCK);
            final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate)
                    .editorObjectLifecycle(lifecycle)
                    .build();

            runAndAwait(
                    lifecycle,
                    () -> assertTrue(facade.controlModelTab(
                            "expected-1", "target-1", dev.turboism.sdk.cubism.CubismFacade.ModelTabAction.ACTIVATE)));
            runAndAwait(
                    lifecycle,
                    () -> assertTrue(facade.controlModelTab(
                            "expected-2", " ", dev.turboism.sdk.cubism.CubismFacade.ModelTabAction.CLOSE_CLEAN)));
            nextOutcome.set(false);
            runAndAwait(
                    lifecycle,
                    () -> assertFalse(facade.controlModelTab(
                            null, null, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction.ACTIVATE)));

            assertEquals(
                    List.of(
                            "before:SWITCH_DOCUMENT:target-1",
                            "on:SWITCH_DOCUMENT:target-1",
                            "after:SWITCH_DOCUMENT:target-1",
                            "before:CLOSE_DOCUMENT:expected-2",
                            "on:CLOSE_DOCUMENT:expected-2",
                            "after:CLOSE_DOCUMENT:expected-2",
                            "before:SWITCH_DOCUMENT:controlModelTab",
                            "after:SWITCH_DOCUMENT:controlModelTab"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    @Test
    void rotationChainPoseCommitDispatchesSemanticLifecycleAndDryRunStaysReadOnly() {
        final List<RecordedEvent> events = new CopyOnWriteArrayList<>();
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        descriptor("semantic.observer"), List.of(recordingHooks(events)), noopLogger()));
        try {
            final FixtureGraph graph = new FixtureGraph(new AtomicBoolean(true), new AtomicInteger(1));
            final boolean[] read = {true};
            final boolean[] write = {false};
            final CubismFacadeImpl facade = CubismFacadeImpl.builder(
                            CubismFacadeTestFixtures.sampleSource(),
                            new CubismPermissionGate(
                                    "plugin.semantic",
                                    List.of(readPermission(read), writePermission(write)),
                                    ignored -> {},
                                    FIXED_CLOCK))
                    .modelAccess(new CubismModelAccess() {
                        @Override
                        public boolean isAvailable() {
                            return true;
                        }

                        @Override
                        public CubismModel active() {
                            return graph.model;
                        }
                    })
                    .editorObjectLifecycle(lifecycle)
                    .activeScope(() -> true)
                    .build();
            final var poseService = facade.rotationChainPose();
            final DeformerId rootId = new DeformerId("RotRoot");

            final var fkDryRun = new dev.turboism.sdk.cubism.model.RotationChainPoseService.FkPoseRequest(
                    List.of(rootId),
                    List.of(),
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode.DRY_RUN,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind.CURRENT_POSE,
                    List.of(),
                    "fk-dry-run");
            final var fkCommit = new dev.turboism.sdk.cubism.model.RotationChainPoseService.FkPoseRequest(
                    List.of(rootId),
                    List.of(),
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode.COMMIT,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind.CURRENT_POSE,
                    List.of(),
                    "fk-commit");
            final var ikDryRun = new dev.turboism.sdk.cubism.model.RotationChainPoseService.IkPoseRequest(
                    List.of(rootId),
                    new dev.turboism.sdk.cubism.model.Point2(10f, 0f),
                    Optional.empty(),
                    Optional.of(new dev.turboism.sdk.cubism.model.Point2(10f, 0f)),
                    Optional.empty(),
                    0f,
                    false,
                    false,
                    1f,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode.DRY_RUN,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind.ORDINARY_KEYFORM,
                    List.of(),
                    "ik-dry-run");
            final var ikCommit = new dev.turboism.sdk.cubism.model.RotationChainPoseService.IkPoseRequest(
                    List.of(rootId),
                    new dev.turboism.sdk.cubism.model.Point2(10f, 0f),
                    Optional.empty(),
                    Optional.of(new dev.turboism.sdk.cubism.model.Point2(10f, 0f)),
                    Optional.empty(),
                    0f,
                    false,
                    false,
                    1f,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode.COMMIT,
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind.ORDINARY_KEYFORM,
                    List.of(),
                    "ik-commit");

            // DRY_RUN works with read-only grant and emits no semantic write events.
            assertEquals(
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.Status.VALIDATION_FAILED,
                    poseService.solveFk(fkDryRun).status());
            assertEquals(
                    dev.turboism.sdk.cubism.model.RotationChainPoseService.Status.VALIDATION_FAILED,
                    poseService.solveIk(ikDryRun).status());
            assertThrows(CubismPermissionException.class, () -> poseService.solveFk(fkCommit));
            assertThrows(CubismPermissionException.class, () -> poseService.solveIk(ikCommit));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), render(events));

            // COMMIT dispatches through semantic lifecycle; unconfirmed validation failure emits before/after only.
            write[0] = true;
            runAndAwait(
                    lifecycle,
                    () -> assertEquals(
                            dev.turboism.sdk.cubism.model.RotationChainPoseService.Status.VALIDATION_FAILED,
                            poseService.solveFk(fkCommit).status()));
            runAndAwait(
                    lifecycle,
                    () -> assertEquals(
                            dev.turboism.sdk.cubism.model.RotationChainPoseService.Status.VALIDATION_FAILED,
                            poseService.solveIk(ikCommit).status()));
            assertEquals(
                    List.of(
                            "before:REPLACE_ROTATION_DEFORMER_FORM:RotRoot",
                            "after:REPLACE_ROTATION_DEFORMER_FORM:RotRoot",
                            "before:SET_ROTATION_KEYFORM_FORMS_BATCH:RotRoot",
                            "after:SET_ROTATION_KEYFORM_FORMS_BATCH:RotRoot"),
                    render(events));
            assertAllTurboismApiOrigin(events);
        } finally {
            lifecycle.close();
        }
    }

    private static List<String> findUninstrumentedDelegateWriteMethods(
            final String fileClassName, final String source) {
        final String stripped = stripCommentsAndStrings(source);
        final List<MethodSlice> methods = extractMethodOwnBodies(stripped);
        final List<String> violations = new ArrayList<>();
        for (final MethodSlice method : methods) {
            final boolean isWrite = DELEGATE_WRITE_MARKERS.stream().anyMatch(method.ownBody()::contains);
            if (!isWrite) {
                continue;
            }
            final String qualified = fileClassName + "." + method.name();
            if (DELEGATE_WRITE_GUARD_ALLOWLIST.contains(qualified)) {
                continue;
            }
            final boolean dispatches =
                    DELEGATE_SEMANTIC_DISPATCH_MARKERS.stream().anyMatch(method.ownBody()::contains);
            if (!dispatches) {
                violations.add(qualified);
            }
        }
        return violations;
    }

    private static List<String> findUninstrumentedWriteMethods(final String fileClassName, final String source) {
        final String stripped = stripCommentsAndStrings(source);
        final List<MethodSlice> methods = extractMethodOwnBodies(stripped);
        final List<String> violations = new ArrayList<>();
        for (final MethodSlice method : methods) {
            if (!method.ownBody().contains("requireModelWrite(")) {
                continue;
            }
            final String qualified = fileClassName + "." + method.name();
            if (READ_ONLY_WRITE_PROBE_ALLOWLIST.contains(qualified)) {
                continue;
            }
            final boolean dispatches = SEMANTIC_DISPATCH_MARKERS.stream().anyMatch(method.ownBody()::contains);
            if (!dispatches) {
                violations.add(qualified);
            }
        }
        return violations;
    }

    private static Set<String> collectVetoGuardedDelegateMethodNames(final Path editorDir) throws IOException {
        final Map<String, String> sources = new java.util.TreeMap<>();
        try (Stream<Path> walk = Files.walk(editorDir)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            for (final Path javaFile : javaFiles) {
                final String fileName = javaFile.getFileName().toString();
                final String className = fileName.substring(0, fileName.length() - ".java".length());
                sources.put(className, Files.readString(javaFile));
            }
        }
        return collectVetoGuardedMethodNamesFromSources(sources);
    }

    private static Set<String> collectVetoGuardedMethodNamesFromSources(final Map<String, String> sources) {
        final Map<String, List<MethodSlice>> fileMethods = new java.util.LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            fileMethods.put(entry.getKey(), extractMethodOwnBodies(stripCommentsAndStrings(entry.getValue())));
        }
        final Set<String> guardedKeys = new HashSet<>();
        for (final Map.Entry<String, List<MethodSlice>> entry : fileMethods.entrySet()) {
            final String cls = entry.getKey();
            for (final MethodSlice method : entry.getValue()) {
                if (!"vetoOrThrow".equals(method.name()) && method.ownBody().contains("vetoOrThrow(")) {
                    guardedKeys.add(cls + "." + method.name());
                }
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (final Map.Entry<String, List<MethodSlice>> entry : fileMethods.entrySet()) {
                final String cls = entry.getKey();
                for (final MethodSlice method : entry.getValue()) {
                    final String key = cls + "." + method.name();
                    if ("vetoOrThrow".equals(method.name()) || guardedKeys.contains(key)) {
                        continue;
                    }
                    final String body = method.ownBody();
                    for (final String guardedKey : new ArrayList<>(guardedKeys)) {
                        final int dot = guardedKey.indexOf('.');
                        final String guardedCls = guardedKey.substring(0, dot);
                        final String guardedMethod = guardedKey.substring(dot + 1);
                        final boolean callsGuarded = guardedCls.equals(cls)
                                ? Pattern.compile("(?:^|[^\\w$.])" + Pattern.quote(guardedMethod) + "\\s*\\(")
                                        .matcher(body)
                                        .find()
                                : body.contains(guardedCls + "." + guardedMethod + "(");
                        if (callsGuarded) {
                            guardedKeys.add(key);
                            changed = true;
                            break;
                        }
                    }
                }
            }
        }
        final Set<String> methodNames = new HashSet<>();
        for (final String key : guardedKeys) {
            final String methodName = key.substring(key.indexOf('.') + 1);
            if (!"runVetoedLifecycle".equals(methodName) && !"runVetoedVoidLifecycle".equals(methodName)) {
                methodNames.add(methodName);
            }
        }
        return methodNames;
    }

    private static List<String> findEagerVetoGuardedWriteMethods(
            final String fileClassName,
            final String source,
            final Set<String> vetoGuardedMethodNames,
            final Set<String> exemptions) {
        final String stripped = stripCommentsAndStrings(source);
        final List<MethodSlice> methods = extractMethodOwnBodies(stripped);
        final List<String> violations = new ArrayList<>();
        for (final MethodSlice method : methods) {
            if (!method.ownBody().contains("requireModelWrite(")) {
                continue;
            }
            if (!vetoGuardedMethodNames.contains(method.name())) {
                continue;
            }
            final String qualified = fileClassName + "." + method.name();
            if (exemptions.contains(qualified)) {
                continue;
            }
            final boolean vetoGuarded =
                    VETO_GUARDED_SEMANTIC_DISPATCH_MARKERS.stream().anyMatch(method.ownBody()::contains);
            if (!vetoGuarded) {
                violations.add(qualified);
            }
        }
        return violations;
    }

    private record MethodSlice(String name, String ownBody) {}

    private static List<MethodSlice> extractMethodOwnBodies(final String source) {
        final Pattern methodHeader = Pattern.compile(
                "(?:^|[;{}])\\s*(?:@[A-Za-z0-9_$.]+(?:\\([^)]*\\))?\\s*)*(?:(?:public|protected|private|static|final|synchronized|default)\\s+)*(?:<[^>]+>\\s+)?[A-Za-z0-9_$.<>\\[\\], ?]+\\s+([a-zA-Z_$][a-zA-Z0-9_$]*)\\s*\\([^;{}]*\\)\\s*(?:throws\\s+[^{]+)?\\{");
        final Set<String> controlKeywords = Set.of("if", "for", "while", "switch", "catch", "synchronized", "try");
        final List<int[]> ranges = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final Matcher matcher = methodHeader.matcher(source);
        while (matcher.find()) {
            final String name = matcher.group(1);
            if (controlKeywords.contains(name)) {
                continue;
            }
            final int openBrace = matcher.end() - 1;
            final int closeBrace = findMatchingBrace(source, openBrace);
            if (closeBrace > openBrace) {
                ranges.add(new int[] {openBrace, closeBrace});
                names.add(name);
            }
        }
        final List<MethodSlice> result = new ArrayList<>(ranges.size());
        for (int i = 0; i < ranges.size(); i++) {
            final int start = ranges.get(i)[0];
            final int end = ranges.get(i)[1];
            final StringBuilder own = new StringBuilder(source.substring(start, end + 1));
            for (int j = 0; j < ranges.size(); j++) {
                if (i == j) {
                    continue;
                }
                final int nestedStart = ranges.get(j)[0];
                final int nestedEnd = ranges.get(j)[1];
                if (nestedStart > start && nestedEnd < end) {
                    for (int k = nestedStart - start; k <= nestedEnd - start; k++) {
                        own.setCharAt(k, ' ');
                    }
                }
            }
            result.add(new MethodSlice(names.get(i), own.toString()));
        }
        return result;
    }

    private static int findMatchingBrace(final String source, final int openBraceIndex) {
        int depth = 0;
        for (int i = openBraceIndex; i < source.length(); i++) {
            final char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String stripCommentsAndStrings(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        final int n = source.length();
        while (i < n) {
            final char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    out.append(' ');
                    i++;
                }
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                out.append("  ");
                i += 2;
                while (i < n && !(source.charAt(i) == '*' && i + 1 < n && source.charAt(i + 1) == '/')) {
                    out.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i + 1 < n) {
                    out.append("  ");
                    i += 2;
                }
            } else if (c == '"' && i + 2 < n && source.charAt(i + 1) == '"' && source.charAt(i + 2) == '"') {
                out.append("   ");
                i += 3;
                while (i < n
                        && !(source.charAt(i) == '"'
                                && i + 2 < n
                                && source.charAt(i + 1) == '"'
                                && source.charAt(i + 2) == '"')) {
                    out.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i + 2 < n) {
                    out.append("   ");
                    i += 3;
                }
            } else if (c == '"' || c == '\'') {
                final char quote = c;
                out.append(' ');
                i++;
                while (i < n && source.charAt(i) != quote) {
                    if (source.charAt(i) == '\\' && i + 1 < n) {
                        out.append("  ");
                        i += 2;
                    } else {
                        out.append(' ');
                        i++;
                    }
                }
                if (i < n) {
                    out.append(' ');
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static CubismFacadeImpl newFacade(
            final CubismModel delegate, final EditorObjectLifecycleCoordinator lifecycle) {
        return newFacade(delegate, lifecycle, new boolean[] {true}, new boolean[] {true});
    }

    private static CubismFacadeImpl newFacade(
            final CubismModel delegate,
            final EditorObjectLifecycleCoordinator lifecycle,
            final boolean[] read,
            final boolean[] write) {
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.semantic",
                                List.of(readPermission(read), writePermission(write)),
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

    private static PluginLogger noopLogger() {
        return Stubs.noopLogger();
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

    private static void assertTrio(
            final List<RecordedEvent> events,
            final EditorObjectLifecycleCoordinator lifecycle,
            final CubismOperation operation,
            final String subjectId) {
        lifecycle.semantic().awaitIdle();
        assertContainsTrio(events, operation, subjectId);
        assertAllTurboismApiOrigin(events);
    }

    private static void assertContainsTrio(
            final List<RecordedEvent> events, final CubismOperation operation, final String subjectId) {
        final List<String> rendered = render(events);
        assertTrue(rendered.contains("before:" + operation + ":" + subjectId), "Missing before in " + rendered);
        assertTrue(rendered.contains("on:" + operation + ":" + subjectId), "Missing on in " + rendered);
        assertTrue(rendered.contains("after:" + operation + ":" + subjectId), "Missing after in " + rendered);
    }

    /** Dynamic proxy graph backing all 11 PermissionChecked* wrappers for behavioral verification. */
    private static final class FixtureGraph {
        final PhysicsSettings.DocumentSpec physicsSpec =
                new PhysicsSettings.DocumentSpec(0f, -1f, 0f, 0f, 60, List.of());
        final EffectParameterGroups.DocumentSpec effectSpec =
                new EffectParameterGroups.DocumentSpec(List.of(), List.of());
        final MotionSyncSettings.DocumentSpec motionSyncSpec = new MotionSyncSettings.DocumentSpec(List.of());
        final MotionSyncSettings.BakeRequest bakeRequest = new MotionSyncSettings.BakeRequest(
                "setting-1",
                Path.of("voice.wav"),
                30.0,
                0,
                new MotionSyncSettings.BakeOptions(true, false, 0.0f, 1.0f),
                Optional.empty());
        final EffectParameterGroups effectResult =
                proxy(EffectParameterGroups.class, (m, args) -> defaultReturn(m.getReturnType()));
        final MotionSyncSettings motionSyncResult =
                proxy(MotionSyncSettings.class, (m, args) -> defaultReturn(m.getReturnType()));
        final MotionSyncSettings.BakeResult bakeResult =
                new MotionSyncSettings.BakeResult("setting-1", 30.0, 0, 10, 1, Map.of());
        final PhysicsSettings.PhysicsBakeRequest physicsBakeRequest = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
                Optional.empty(),
                Optional.empty(),
                Set.of(),
                Set.of(),
                Optional.empty(),
                false,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);
        final CubismModel model;

        FixtureGraph(final AtomicBoolean meshGenResult, final AtomicInteger offsetKeyCount) {
            final Part partA = proxy(Part.class, (m, args) -> switch (m.getName()) {
                case "id" -> new PartId("PartA");
                default -> defaultReturn(m.getReturnType());
            });
            final Part partParent = proxy(Part.class, (m, args) -> switch (m.getName()) {
                case "id" -> new PartId("PartParent");
                default -> defaultReturn(m.getReturnType());
            });
            final Drawable meshA = proxy(Drawable.class, (m, args) -> switch (m.getName()) {
                case "id" -> new ArtMeshId("MeshA");
                case "autoGenerateMesh" -> meshGenResult.get();
                default -> defaultReturn(m.getReturnType());
            });
            final Glue glueA = proxy(Glue.class, (m, args) -> switch (m.getName()) {
                case "id" -> new GlueId("GlueA");
                default -> defaultReturn(m.getReturnType());
            });
            final java.util.concurrent.atomic.AtomicReference<String> artPathName =
                    new java.util.concurrent.atomic.AtomicReference<>("ArtPathA");
            final java.util.NavigableMap<Integer, ArtPathPointBinding> artPathPointBindings = new java.util.TreeMap<>();
            final ArtPath artPathA = proxy(ArtPath.class, (m, args) -> switch (m.getName()) {
                case "id" -> new ArtPathId("ArtPathA");
                case "name" -> artPathName.get();
                case "setName" -> {
                    artPathName.set((String) args[0]);
                    yield null;
                }
                case "pointBindings" -> List.copyOf(artPathPointBindings.values());
                case "pointBinding" -> Optional.ofNullable(artPathPointBindings.get((Integer) args[0]));
                case "bindPointToArtMesh" -> {
                    final int pointIndex = (Integer) args[0];
                    artPathPointBindings.put(
                            pointIndex,
                            new ArtPathPointBinding(
                                    pointIndex, Optional.empty(), (ArtMeshId) args[1], (TriangleSurfacePoint) args[2]));
                    yield null;
                }
                case "unbindPoint" -> {
                    artPathPointBindings.remove((Integer) args[0]);
                    yield null;
                }
                case "unbindAllPoints" -> {
                    artPathPointBindings.clear();
                    yield null;
                }
                default -> defaultReturn(m.getReturnType());
            });
            final WarpDeformer warpA = proxy(WarpDeformer.class, (m, args) -> switch (m.getName()) {
                case "id" -> new DeformerId("WarpA");
                case "type" -> DeformerType.WARP;
                default -> defaultReturn(m.getReturnType());
            });
            final ParameterGroup groupA = proxy(ParameterGroup.class, (m, args) -> switch (m.getName()) {
                case "id" -> new ParameterGroupId("GroupA");
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationAttribute attr = proxy(AnimationAttribute.class, (m, args) -> switch (m.getName()) {
                case "guid" -> "attr-guid-1";
                case "offsetKeyframes" -> offsetKeyCount.get();
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationTrack track = proxy(AnimationTrack.class, (m, args) -> switch (m.getName()) {
                case "guid" -> "track-guid-1";
                case "attributes" -> List.of(attr);
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationScene scene = proxy(AnimationScene.class, (m, args) -> switch (m.getName()) {
                case "guid" -> "scene-guid-1";
                case "tracks" -> List.of(track);
                default -> defaultReturn(m.getReturnType());
            });
            final AnimationDocument animDoc = proxy(AnimationDocument.class, (m, args) -> switch (m.getName()) {
                case "animationName" -> "AnimDocA";
                case "scenes" -> List.of(scene);
                case "createScene", "duplicateScene" -> scene;
                default -> defaultReturn(m.getReturnType());
            });

            final Parts parts = proxy(Parts.class, (m, args) -> switch (m.getName()) {
                case "find" -> new PartId("PartParent").equals(args[0]) ? partParent : partA;
                case "create" -> partA;
                default -> defaultReturn(m.getReturnType());
            });
            final Drawables drawables = proxy(Drawables.class, (m, args) -> switch (m.getName()) {
                case "find", "create" -> meshA;
                default -> defaultReturn(m.getReturnType());
            });
            final Glues glues = proxy(Glues.class, (m, args) -> switch (m.getName()) {
                case "find", "create" -> glueA;
                default -> defaultReturn(m.getReturnType());
            });
            final ArtPaths artPaths = proxy(ArtPaths.class, (m, args) -> switch (m.getName()) {
                case "find" -> artPathA;
                default -> defaultReturn(m.getReturnType());
            });
            final Deformers deformers = proxy(Deformers.class, (m, args) -> switch (m.getName()) {
                case "find", "createWarp" -> warpA;
                default -> defaultReturn(m.getReturnType());
            });
            final Parameters parameters = proxy(Parameters.class, (m, args) -> switch (m.getName()) {
                case "create" -> proxy(Parameter.class, (pm, pa) -> defaultReturn(pm.getReturnType()));
                default -> defaultReturn(m.getReturnType());
            });
            final ParameterGroups parameterGroups = proxy(ParameterGroups.class, (m, args) -> switch (m.getName()) {
                case "find", "addGroup" -> groupA;
                default -> defaultReturn(m.getReturnType());
            });
            final BlendShapeOperations blendShapes =
                    proxy(BlendShapeOperations.class, (m, args) -> defaultReturn(m.getReturnType()));
            final ParameterBindingOperations bindingOps =
                    proxy(ParameterBindingOperations.class, (m, args) -> switch (m.getName()) {
                        case "blendShapes" -> blendShapes;
                        default -> defaultReturn(m.getReturnType());
                    });
            final AutoYure autoYure = proxy(AutoYure.class, (m, args) -> defaultReturn(m.getReturnType()));
            final dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers =
                    proxy(dev.turboism.sdk.cubism.model.ParameterControllers.class, (m, args) -> switch (m.getName()) {
                        case "convertToLineController", "reverseLineControllerDirection" -> "line-1";
                        case "upsertPoint" -> "pt-1";
                        case "splitLineController" -> List.of("pt-1", "pt-2");
                        case "previewBake" ->
                            new dev.turboism.sdk.cubism.model.ParameterControllers.PreviewBakeResult(
                                    1, List.of("ctrl-head"), true);
                        default -> defaultReturn(m.getReturnType());
                    });
            final ModelTextures textures = proxy(ModelTextures.class, (m, args) -> defaultReturn(m.getReturnType()));
            final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult physicsBakeResult =
                    new dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult(
                            "Anim1",
                            "scene-1",
                            "track-1",
                            0,
                            10,
                            30.0,
                            dev.turboism.sdk.cubism.model.PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                            Optional.empty(),
                            5,
                            Map.of(new ParameterId("ParamHair"), 5));

            this.model = proxy(CubismModel.class, (m, args) -> switch (m.getName()) {
                case "id" -> new ModelId("ModelA");
                case "name" -> "ModelA";
                case "parts" -> parts;
                case "drawables" -> drawables;
                case "glues" -> glues;
                case "artPaths" -> artPaths;
                case "deformers" -> deformers;
                case "parameters" -> parameters;
                case "parameterGroups" -> parameterGroups;
                case "parameterBindings" -> bindingOps;
                case "parameterControllers" -> parameterControllers;
                case "autoYure" -> autoYure;
                case "textures" -> textures;
                case "animationDocuments" -> List.of(animDoc);
                case "replaceEffectParameterGroups" -> effectResult;
                case "replaceMotionSyncSettings" -> motionSyncResult;
                case "bakeMotionSync" -> bakeResult;
                case "bakeMotionSyncAsync" -> java.util.concurrent.CompletableFuture.completedFuture(bakeResult);
                case "bakePhysics" -> physicsBakeResult;
                case "bakePhysicsAsync" -> java.util.concurrent.CompletableFuture.completedFuture(physicsBakeResult);
                default -> defaultReturn(m.getReturnType());
            });
        }

        @FunctionalInterface
        private interface Handler {
            Object invoke(java.lang.reflect.Method method, Object[] args);
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(final Class<T> iface, final Handler handler) {
            return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "toString" -> iface.getSimpleName() + "Proxy";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == args[0];
                        default -> null;
                    };
                }
                return handler.invoke(method, args);
            });
        }

        private static Object defaultReturn(final Class<?> returnType) {
            if (returnType == void.class) {
                return null;
            }
            if (returnType == boolean.class) {
                return false;
            }
            if (returnType == int.class) {
                return 0;
            }
            if (returnType == long.class) {
                return 0L;
            }
            if (returnType == float.class) {
                return 0f;
            }
            if (returnType == double.class) {
                return 0d;
            }
            if (returnType == List.class) {
                return List.of();
            }
            if (returnType == Optional.class) {
                return Optional.empty();
            }
            if (returnType == Map.class) {
                return Map.of();
            }
            return null;
        }
    }
}
