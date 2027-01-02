package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.fade.VerifiedFadeCommandAliases;
import dev.turboism.adapter.cubism.command.keyform.AutoBlend4CornerPropertySupport;
import dev.turboism.adapter.cubism.command.keyform.ReverseAllKeysSupport;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedAnimationLipSyncAliases;
import dev.turboism.adapter.cubism.command.modeling.ModelingRotationParameterSelectorContract;
import dev.turboism.adapter.cubism.command.modeling.ModelingScaleSelectorContract;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandAliases;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class VerifiedWave1Wave2ExecutorsTest {

    private static final int PUB = StaticSelector.ACCESS_PUBLIC;
    private static final int PUB_STATIC = StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC;

    @Test
    void modelingMeshCommandsPublishMeshEditLifecycleEventsAndHonorBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.modeling-mesh.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<MeshEditLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(3);

            bus.subscribe(MeshEditLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (shouldVeto.get()) {
                    e.cancel("mesh-command-blocked");
                }
            });
            bus.subscribe(MeshEditLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(MeshEditLifecycleEvent.On.class, recorded::add);
            bus.subscribe(MeshEditLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final MeshEditLifecycleEvents meshEvents = new MeshEditLifecycleEvents();
            meshEvents.attachEventBroker(broker);

            final FakeModelingHost host = new FakeModelingHost();
            final VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
            adapter53.bindMeshEditCommandLifecycle((operation, commandId, action) -> meshEvents.runLifecycle(
                    operation,
                    1,
                    () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId),
                    action,
                    result -> result != null && result.executed()));

            // 1. Vetoed RESIZE_ARTMESH_WITH_SCALE: REJECTED, zero Undo/host mutation, zero Before/On/After.
            final float[] initialPositions = host.form.positions.clone();
            final int undoPosBeforeVeto = host.undoManager.pos;
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    adapter53
                            .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0))
                            .status());
            assertArrayEquals(initialPositions, host.form.positions, 1e-4f);
            assertEquals(undoPosBeforeVeto, host.undoManager.pos);
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof MeshEditLifecycleEvent.BeforeVeto);
            assertEquals(
                    MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                    recorded.get(0).operation());

            // 2. Vetoed GENERATE_MESH_IN_MODELING_MODE: REJECTED, zero extensions attached, zero Undo.
            recorded.clear();
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    adapter53
                            .execute(new EditorGenerateMeshInModelingModeRequest(20, 15, 5))
                            .status());
            assertTrue(host.selectable.getExtensions().isEmpty());
            assertEquals(undoPosBeforeVeto, host.undoManager.pos);
            assertEquals(1, recorded.size());
            assertEquals(
                    MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                    recorded.get(0).operation());

            // 3. Allowed path for all three commands emits all 4 phases.
            recorded.clear();
            shouldVeto.set(false);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    adapter53
                            .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 0.5))
                            .status());
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    adapter53
                            .execute(new EditorGenerateMeshInModelingModeRequest(20, 15, 5))
                            .status());
            host.document.activeEditMode = host.meshEditorEditMode;
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    adapter53
                            .execute(new EditorGenerateMeshInMeshEditorModeRequest(25, 10, 3))
                            .status());

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(MeshEditLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(MeshEditLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(MeshEditLifecycleEvent.On.class::isInstance)
                            .count());
            final List<MeshEditLifecycleEvent.After> afters = recorded.stream()
                    .filter(MeshEditLifecycleEvent.After.class::isInstance)
                    .map(MeshEditLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(3, afters.size());
            assertTrue(afters.stream().allMatch(MeshEditLifecycleEvent.After::succeeded));
            assertEquals(
                    List.of(
                            MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                            MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                            MeshEditLifecycleEvent.Operation.GENERATE_MESH),
                    afters.stream().map(MeshEditLifecycleEvent.After::operation).toList());
            assertFalse(meshEvents.isActiveOnCurrentThread());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void resizeArtMeshWithScaleSupportsAllObjectTypesKeyformScopeAndGuards() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Configure 2 keyforms for all 4 supported object types.
        FakeForm meshKf1 = new FakeForm();
        meshKf1.positions = new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f};
        FakeForm meshKf2 = new FakeForm();
        meshKf2.positions = new float[] {10f, 10f, 20f, 10f, 20f, 30f, 10f, 30f};
        host.selectable.customForms = List.of(meshKf1, meshKf2);
        host.selectable.currentKeyform = meshKf1;

        FakeForm apKf1 = host.artPathForm;
        FakeForm apKf2 = host.artPath.createDefaultArtPathKeyform();
        host.artPath.customForms = List.of(apKf1, apKf2);
        host.artPath.currentKeyform = apKf1;

        FakeWarpDeformer warpDeformer = new FakeWarpDeformer(host.document);
        FakeWarpDeformerForm warpKf1 = new FakeWarpDeformerForm();
        FakeWarpDeformerForm warpKf2 = new FakeWarpDeformerForm();
        warpDeformer.customForms = List.of(warpKf1, warpKf2);
        warpDeformer.currentKeyform = warpKf1;
        host.model.registerObject(warpDeformer);

        FakeRotationDeformerForm rotKf1 = new FakeRotationDeformerForm(1.0f);
        FakeRotationDeformerForm rotKf2 = new FakeRotationDeformerForm(2.0f);
        host.rotationDeformerSource.customForms = List.of(rotKf1, rotKf2);
        host.rotationDeformerSource.currentKeyform = rotKf1;

        // 1. All-keyforms mode (currentKeyformOnly = false, uniform 2.0x) across all 4 types.
        host.selector.setItems(List.of(host.selectable, host.artPath, warpDeformer, host.rotationDeformerSource));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0))
                        .status());

        // ArtMesh both keyforms scaled around their own centers: (5,10) and (15,20).
        assertArrayEquals(new float[] {-5f, -10f, 15f, -10f, 15f, 30f, -5f, 30f}, meshKf1.positions, 1e-4f);
        assertArrayEquals(new float[] {5f, 0f, 25f, 0f, 25f, 40f, 5f, 40f}, meshKf2.positions, 1e-4f);
        // ArtPath both keyforms scaled around center (5,0): (0,0)->(-5,0), (10,0)->(15,0).
        assertEquals(-5f, apKf1.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(15f, apKf1.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-5f, apKf2.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(15f, apKf2.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        // WarpDeformer both keyforms scaled around unit rect (0,0,1,1) center (0.5,0.5).
        assertArrayEquals(
                new float[] {-0.5f, -0.5f, 1.5f, -0.5f, 1.5f, 1.5f, -0.5f, 1.5f}, warpKf1.controlPoints, 1e-4f);
        assertArrayEquals(
                new float[] {-0.5f, -0.5f, 1.5f, -0.5f, 1.5f, 1.5f, -0.5f, 1.5f}, warpKf2.controlPoints, 1e-4f);
        // RotationDeformer both keyforms scaled by 2.0.
        assertEquals(2.0f, rotKf1.scale, 1e-4f);
        assertEquals(4.0f, rotKf2.scale, 1e-4f);

        // Single-step Undo/Redo restores and reapplies all 4 object types.
        host.undoManager.undo();
        assertArrayEquals(new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f}, meshKf1.positions, 1e-4f);
        assertArrayEquals(new float[] {10f, 10f, 20f, 10f, 20f, 30f, 10f, 30f}, meshKf2.positions, 1e-4f);
        assertEquals(0f, apKf1.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(10f, apKf2.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertArrayEquals(new float[] {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f}, warpKf1.controlPoints, 1e-4f);
        assertArrayEquals(new float[] {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f}, warpKf2.controlPoints, 1e-4f);
        assertEquals(1.0f, rotKf1.scale, 1e-4f);
        assertEquals(2.0f, rotKf2.scale, 1e-4f);

        host.undoManager.redo();
        assertArrayEquals(new float[] {-5f, -10f, 15f, -10f, 15f, 30f, -5f, 30f}, meshKf1.positions, 1e-4f);
        assertEquals(2.0f, rotKf1.scale, 1e-4f);
        assertEquals(4.0f, rotKf2.scale, 1e-4f);
        host.undoManager.undo();

        // 2. Single-keyform scope (currentKeyformOnly = true): only current keyform is scaled.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(1.5, 1.5, true))
                        .status());
        assertArrayEquals(new float[] {-2.5f, -5f, 12.5f, -5f, 12.5f, 25f, -2.5f, 25f}, meshKf1.positions, 1e-4f);
        assertArrayEquals(
                new float[] {10f, 10f, 20f, 10f, 20f, 30f, 10f, 30f},
                meshKf2.positions,
                1e-4f,
                "non-current ArtMesh keyform must remain untouched");
        assertArrayEquals(
                new float[] {-0.25f, -0.25f, 1.25f, -0.25f, 1.25f, 1.25f, -0.25f, 1.25f}, warpKf1.controlPoints, 1e-4f);
        assertArrayEquals(
                new float[] {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f},
                warpKf2.controlPoints,
                1e-4f,
                "non-current WarpDeformer keyform must remain untouched");
        assertEquals(1.5f, rotKf1.scale, 1e-4f);
        assertEquals(2.0f, rotKf2.scale, 1e-4f, "non-current RotationDeformer keyform must remain untouched");
        host.undoManager.undo();

        // 3. Non-uniform scaling with RotationDeformer fails fast before mutating any object.
        int posBeforeNonUniform = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 0.5, false))
                        .status());
        assertEquals(posBeforeNonUniform, host.undoManager.pos);
        assertArrayEquals(new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f}, meshKf1.positions, 1e-4f);
        assertEquals(1.0f, rotKf1.scale, 1e-4f);

        // 4. Non-uniform scaling on WarpDeformer + ArtMesh (without RotationDeformer) succeeds.
        host.selector.setItems(List.of(host.selectable, warpDeformer));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 0.5, true))
                        .status());
        assertArrayEquals(new float[] {-5f, 5f, 15f, 5f, 15f, 15f, -5f, 15f}, meshKf1.positions, 1e-4f);
        assertArrayEquals(
                new float[] {-0.5f, 0.25f, 1.5f, 0.25f, 1.5f, 0.75f, -0.5f, 0.75f}, warpKf1.controlPoints, 1e-4f);
        host.undoManager.undo();

        // 5. CUB3-1019 (all selected objects missing current keyform) & CUB3-1020 (partial missing).
        int posBeforeMissing = host.undoManager.pos;
        host.selectable.currentKeyform = null;
        warpDeformer.currentKeyform = null;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0, true))
                        .status());
        assertEquals(posBeforeMissing, host.undoManager.pos);

        host.selectable.currentKeyform = meshKf1; // partial missing: warpDeformer still null
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0, true))
                        .status());
        assertEquals(posBeforeMissing, host.undoManager.pos);
        assertArrayEquals(
                new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f},
                meshKf1.positions,
                1e-4f,
                "CUB3-1020 must fail before mutating any object");
        warpDeformer.currentKeyform = warpKf1;

        // 6. CUB3-1018 (empty selection).
        host.selector.setItems(List.of());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0, false))
                        .status());
        host.selector.setItems(List.of(host.selectable));

        // 7. CUB3-2246 (CEViewContext_FormAnimationView) fails closed before entering edit transaction.
        int beginCallsBefore = host.editMode.beginEditCalls;
        host.app.vc = new FakeFormAnimationViewContext(host.document, host.model);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 2.0, false))
                        .status());
        assertEquals(beginCallsBefore, host.editMode.beginEditCalls);
        assertArrayEquals(new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f}, meshKf1.positions, 1e-4f);
        host.app.vc = host.viewContext;
    }

    @Test
    void modelingMeshCommandsExecuteValidateActiveEditVersionGateAndRollBack() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // RESIZE_ARTMESH_WITH_SCALE: scales vertices around bounding-box center, updates instances,
        // marks dirty, and supports single-step Undo/Redo.
        float[] originalPositions = host.form.positions.clone();
        int dirtyBefore = host.document.dirtyCount;
        int instancesBefore = host.document.updateInstancesCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(2.0, 0.5))
                        .status());
        float[] expectedScaled = new float[] {-5f, 5f, 15f, 5f, 15f, 15f, -5f, 15f};
        assertArrayEquals(expectedScaled, host.form.positions, 1e-4f);
        assertArrayEquals(
                originalPositions, host.unselectedForm.positions, 1e-4f, "unselected mesh must remain untouched");
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);
        assertEquals(instancesBefore + 1, host.document.updateInstancesCalls);
        assertEquals(1, host.inspectorUpdates);

        // Undo/Redo round-trip on RESIZE_ARTMESH_WITH_SCALE.
        host.undoManager.undo();
        assertArrayEquals(originalPositions, host.form.positions, 1e-4f, "Undo must restore original vertices");
        host.undoManager.redo();
        assertArrayEquals(expectedScaled, host.form.positions, 1e-4f, "Redo must re-apply scaled vertices");

        // Ineligible selection (neither deformer nor drawable, CUB3-1018) fails closed with
        // INVALID_STATE without leaving an Undo entry.
        int posBeforeIneligible = host.undoManager.pos;
        host.selector.setItems(List.of(new FakePartSource("part-ineligible")));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(1.5, 1.5))
                        .status());
        assertEquals(posBeforeIneligible, host.undoManager.pos, "no empty undo entry may remain");
        host.selector.setItems(List.of(host.selectable));

        // Active edit blocks mutation with INVALID_STATE.
        host.editMode.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(1.0, 1.0))
                        .status());
        host.editMode.editing = false;

        // Rollback on resize failure restores original vertex coordinates.
        host.failOnSetPositions = true;
        int undosBeforeResizeFail = host.undoManager.undoCount;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(3.0, 3.0))
                        .status());
        assertEquals(undosBeforeResizeFail + 1, host.undoManager.undoCount);
        assertArrayEquals(expectedScaled, host.form.positions, 1e-4f);
        host.failOnSetPositions = false;

        // GENERATE_MESH_IN_MODELING_MODE: attaches missing CMeshGeneratorExtension (distinct type
        // from CArtMeshSource), passes non-null event + callback on 5.3.05 (2-arg).
        // 3-arg constructor must preserve existing optional MeshGenerateSetting fields without clobbering.
        assertTrue(host.selectable.getExtensions().isEmpty());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorGenerateMeshInModelingModeRequest(20, 15, 5))
                        .status());
        assertEquals(1, host.selectable.getExtensions().size());
        FakeMeshGeneratorExtension attachedExt =
                (FakeMeshGeneratorExtension) host.selectable.getExtensions().get(0);
        assertEquals(20, attachedExt.meshSetting().outerDensity);
        assertEquals(15, attachedExt.meshSetting().innerDensity);
        assertEquals(5, attachedExt.meshSetting().margin);
        assertEquals(FakeMeshSetting.DEFAULT_INNER_MARGIN, attachedExt.meshSetting().innerMargin);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_MARGIN, attachedExt.meshSetting().minMargin);
        assertEquals(FakeMeshSetting.DEFAULT_DENSITY_SCALE, attachedExt.meshSetting().densityScale);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_BOUNDS_PT, attachedExt.meshSetting().minBoundsPt);
        assertEquals(FakeMeshSetting.DEFAULT_THRESHOLD_ALPHA, attachedExt.meshSetting().thresholdAlpha);
        assertEquals(1, host.meshUpdate2ArgCalls);
        assertEquals(1, host.meshCallbackInvocations);
        assertEquals(FakeUiEvent.UPDATED_DIRECTLY, host.lastMeshUpdateEvent);

        // Full 8-param write in modeling mode (including innerDensity = 0) and Undo/Redo restoration.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorGenerateMeshInModelingModeRequest(24, 0, 6, 4, 2, 1.5f, 12, 64))
                        .status());
        assertEquals(24, attachedExt.meshSetting().outerDensity);
        assertEquals(0, attachedExt.meshSetting().innerDensity);
        assertEquals(6, attachedExt.meshSetting().margin);
        assertEquals(4, attachedExt.meshSetting().innerMargin);
        assertEquals(2, attachedExt.meshSetting().minMargin);
        assertEquals(1.5f, attachedExt.meshSetting().densityScale);
        assertEquals(12, attachedExt.meshSetting().minBoundsPt);
        assertEquals(64, attachedExt.meshSetting().thresholdAlpha);
        host.undoManager.undo();
        assertEquals(20, attachedExt.meshSetting().outerDensity);
        assertEquals(15, attachedExt.meshSetting().innerDensity);
        assertEquals(5, attachedExt.meshSetting().margin);
        assertEquals(FakeMeshSetting.DEFAULT_INNER_MARGIN, attachedExt.meshSetting().innerMargin);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_MARGIN, attachedExt.meshSetting().minMargin);
        assertEquals(FakeMeshSetting.DEFAULT_DENSITY_SCALE, attachedExt.meshSetting().densityScale);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_BOUNDS_PT, attachedExt.meshSetting().minBoundsPt);
        assertEquals(FakeMeshSetting.DEFAULT_THRESHOLD_ALPHA, attachedExt.meshSetting().thresholdAlpha);

        // GENERATE_MESH_IN_MESH_EDITOR_MODE fails closed when in modeling mode.
        int posBeforeWrongMode = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorGenerateMeshInMeshEditorModeRequest(30, 10, 2))
                        .status());
        assertEquals(posBeforeWrongMode, host.undoManager.pos);

        // Switch to mesh-editor mode: modeling-mode command fails closed, mesh-editor command succeeds
        // with full preset fields and Undo/Redo restores all 8 fields.
        host.document.activeEditMode = host.meshEditorEditMode;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorGenerateMeshInModelingModeRequest(18, 12, 4))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(EditorGenerateMeshInMeshEditorModeRequest.fromPreset("heavy"))
                        .status());
        assertEquals(3, host.meshUpdate2ArgCalls);
        assertEquals(3, host.meshCallbackInvocations);
        assertEquals(25, attachedExt.meshSetting().outerDensity);
        assertEquals(25, attachedExt.meshSetting().innerDensity);
        assertEquals(3, attachedExt.meshSetting().margin);
        assertEquals(2, attachedExt.meshSetting().innerMargin);
        assertEquals(2, attachedExt.meshSetting().minMargin);
        assertEquals(1.0f, attachedExt.meshSetting().densityScale);
        assertEquals(5, attachedExt.meshSetting().minBoundsPt);
        assertEquals(0, attachedExt.meshSetting().thresholdAlpha);

        // Undo/Redo in mesh-editor mode restores all 8 prior settings.
        host.meshEditorUndoManager.undo();
        assertEquals(20, attachedExt.meshSetting().outerDensity);
        assertEquals(15, attachedExt.meshSetting().innerDensity);
        assertEquals(5, attachedExt.meshSetting().margin);
        assertEquals(FakeMeshSetting.DEFAULT_INNER_MARGIN, attachedExt.meshSetting().innerMargin);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_MARGIN, attachedExt.meshSetting().minMargin);
        assertEquals(FakeMeshSetting.DEFAULT_DENSITY_SCALE, attachedExt.meshSetting().densityScale);
        assertEquals(FakeMeshSetting.DEFAULT_MIN_BOUNDS_PT, attachedExt.meshSetting().minBoundsPt);
        assertEquals(FakeMeshSetting.DEFAULT_THRESHOLD_ALPHA, attachedExt.meshSetting().thresholdAlpha);
        host.meshEditorUndoManager.redo();
        assertEquals(25, attachedExt.meshSetting().outerDensity);
        assertEquals(2, attachedExt.meshSetting().innerMargin);
        assertEquals(5, attachedExt.meshSetting().minBoundsPt);
        host.document.activeEditMode = host.editMode;

        // Cubism 5.0.06 uses 3-arg updateMesh(CECompletePack, z, Function0) with all non-null args.
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.06");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter50
                        .execute(new EditorGenerateMeshInModelingModeRequest(12, 8, 3))
                        .status());
        assertEquals(1, host.meshUpdate3ArgCalls);
        assertEquals(4, host.meshCallbackInvocations);
        assertNotNull(host.lastMeshUpdatePack);
        assertEquals(FakeUiEvent.UPDATED_DIRECTLY, host.lastMeshUpdateEvent);

        // CHANGE_MESH_DRAW_ORDER & CHANGE_ALL_MESH_DRAW_ORDER: version-gated to 5.2.03+.
        VerifiedEditorCommandAdapter adapter5200 = host.adapter("5.2.00");
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter5200
                        .execute(EditorChangeMeshDrawOrderRequest.of(550, 10))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter5200
                        .execute(EditorChangeAllMeshDrawOrderRequest.autoStep())
                        .status());

        // CHANGE_MESH_DRAW_ORDER updates ONLY the selected ArtMesh and registers SimpleUndo.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(EditorChangeMeshDrawOrderRequest.of(550, 0)).status());
        assertEquals(550, host.form.drawOrder);
        assertEquals(500, host.unselectedForm.drawOrder, "unselected mesh must remain at 500");
        host.undoManager.undo();
        assertEquals(500, host.form.drawOrder, "Undo must restore drawOrder to 500");
        host.undoManager.redo();
        assertEquals(550, host.form.drawOrder, "Redo must restore drawOrder to 550");

        // CHANGE_ALL_MESH_DRAW_ORDER succeeds with empty selection and redistributes ALL eligible
        // ArtMeshes in part-tree order (2 meshes -> auto step 10, start = 500 + (2/2)*10 = 510 -> 510, 500).
        host.selector.setItems(List.of());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(EditorChangeMeshDrawOrderRequest.of(600, 10)).status(),
                "selected-only draw order must fail closed when selection is empty");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(EditorChangeAllMeshDrawOrderRequest.autoStep())
                        .status());
        assertEquals(510, host.form.drawOrder);
        assertEquals(500, host.unselectedForm.drawOrder);

        // Undo/Redo on CHANGE_ALL_MESH_DRAW_ORDER restores both meshes accurately.
        host.undoManager.undo();
        assertEquals(550, host.form.drawOrder);
        assertEquals(500, host.unselectedForm.drawOrder);
        host.undoManager.redo();
        assertEquals(510, host.form.drawOrder);
        assertEquals(500, host.unselectedForm.drawOrder);

        // Mid-execution failure on the 2nd ArtMesh rolls back the 1st ArtMesh's drawOrder.
        host.failOnDrawOrderCallNumber = 2;
        host.drawOrderSetCalls = 0;
        int undosBefore = host.undoManager.undoCount;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(EditorChangeAllMeshDrawOrderRequest.manualStep(25))
                        .status());
        assertEquals(undosBefore + 1, host.undoManager.undoCount, "partial edit must roll back");
        assertEquals(510, host.form.drawOrder, "first mesh drawOrder must be restored by rollback");
        assertEquals(500, host.unselectedForm.drawOrder, "second mesh drawOrder must remain 500");
        host.failOnDrawOrderCallNumber = 0;
        host.selector.setItems(List.of(host.selectable));
    }

    @Test
    void changeMeshDrawOrderFollowsNativePartTreeSemanticsAndSkipsProtectedSubtrees() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter5202 = host.adapter("5.2.02");
        VerifiedEditorCommandAdapter adapter5203 = host.adapter("5.2.03");
        VerifiedEditorCommandAdapter adapter5305 = host.adapter("5.3.05");

        FakeForm formA1 = new FakeForm();
        FakeForm formA2 = new FakeForm();
        FakeArtMeshSource meshA = new FakeArtMeshSource(host, "mesh-a", "MeshA", formA1);
        meshA.customForms = List.of(formA1, formA2);

        FakeForm formB = new FakeForm();
        FakeArtMeshSource meshB = new FakeArtMeshSource(host, "mesh-b", "MeshB", formB);

        FakeForm formC = new FakeForm();
        FakeArtMeshSource meshC = new FakeArtMeshSource(host, "mesh-c", "MeshC", formC);

        FakeForm formD = new FakeForm();
        FakeArtMeshSource meshD = new FakeArtMeshSource(host, "mesh-d", "MeshD", formD);

        FakeForm sketchForm = new FakeForm();
        sketchForm.drawOrder = 777;
        FakeArtMeshSource sketchMesh = new FakeArtMeshSource(host, "mesh-sketch", "MeshSketch", sketchForm);
        FakeForm sketchNestedForm = new FakeForm();
        sketchNestedForm.drawOrder = 778;
        FakeArtMeshSource sketchNestedMesh =
                new FakeArtMeshSource(host, "mesh-sketch-nested", "MeshSketchNested", sketchNestedForm);

        FakeForm groupForm = new FakeForm();
        groupForm.drawOrder = 888;
        FakeArtMeshSource groupMesh = new FakeArtMeshSource(host, "mesh-group", "MeshGroup", groupForm);
        FakeForm groupNestedForm = new FakeForm();
        groupNestedForm.drawOrder = 889;
        FakeArtMeshSource groupNestedMesh =
                new FakeArtMeshSource(host, "mesh-group-nested", "MeshGroupNested", groupNestedForm);

        // Part tree DFS order for eligible meshes: [meshA, meshB, meshC, meshD]
        // Protected subtrees: sketchPart (isSketch = true) and groupPart (enableDrawOrderGroup = true)
        FakePartSource nestedNormalPart = new FakePartSource(false, false, List.of(meshC));
        FakePartSource normalPart = new FakePartSource(false, false, List.of(meshB, nestedNormalPart));
        FakePartSource nestedInsideSketch = new FakePartSource(false, false, List.of(sketchNestedMesh));
        FakePartSource sketchPart = new FakePartSource(true, false, List.of(sketchMesh, nestedInsideSketch));
        FakePartSource nestedInsideGroup = new FakePartSource(false, false, List.of(groupNestedMesh));
        FakePartSource drawOrderGroupPart = new FakePartSource(false, true, List.of(groupMesh, nestedInsideGroup));
        host.document.rootPart =
                new FakePartSource(false, false, List.of(meshA, normalPart, sketchPart, drawOrderGroupPart, meshD));

        // 5.2.02 must be rejected by version gate without touching any mesh.
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter5202
                        .execute(EditorChangeAllMeshDrawOrderRequest.autoStep())
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter5202
                        .execute(EditorChangeMeshDrawOrderRequest.of(600, 10))
                        .status());
        assertEquals(500, formA1.drawOrder);
        assertEquals(777, sketchForm.drawOrder);
        assertEquals(888, groupForm.drawOrder);

        // 1. All-mesh AUTO step on 5.2.03: 4 eligible meshes -> step=10, start=500+(4/2)*10=520 -> 520, 510, 500, 490.
        host.selector.setItems(List.of());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5203
                        .execute(EditorChangeAllMeshDrawOrderRequest.autoStep())
                        .status());
        assertEquals(520, formA1.drawOrder);
        assertEquals(520, formA2.drawOrder, "all keyforms of meshA must receive 520");
        assertEquals(510, formB.drawOrder);
        assertEquals(500, formC.drawOrder);
        assertEquals(490, formD.drawOrder);
        assertEquals(777, sketchForm.drawOrder, "sketch part mesh must be skipped");
        assertEquals(778, sketchNestedForm.drawOrder, "nested mesh under sketch part must be skipped");
        assertEquals(888, groupForm.drawOrder, "draw-order-group part mesh must be skipped");
        assertEquals(889, groupNestedForm.drawOrder, "nested mesh under draw-order-group part must be skipped");

        // Single GroupUndo restores all keyforms across all 4 meshes atomically.
        host.undoManager.undo();
        assertEquals(500, formA1.drawOrder);
        assertEquals(500, formA2.drawOrder);
        assertEquals(500, formB.drawOrder);
        assertEquals(500, formC.drawOrder);
        assertEquals(500, formD.drawOrder);

        // 2. All-mesh MANUAL step on 5.3.05: 4 eligible meshes, step=25 -> start=500+(4/2)*25=550 -> 550, 525, 500,
        // 475.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5305
                        .execute(EditorChangeAllMeshDrawOrderRequest.manualStep(25))
                        .status());
        assertEquals(550, formA1.drawOrder);
        assertEquals(550, formA2.drawOrder);
        assertEquals(525, formB.drawOrder);
        assertEquals(500, formC.drawOrder);
        assertEquals(475, formD.drawOrder);
        assertEquals(777, sketchForm.drawOrder);
        assertEquals(888, groupForm.drawOrder);

        // 3. Selected-mesh mode: reverse selection [meshD, meshB, meshA] is sorted to part-tree order [meshA, meshB,
        // meshD].
        // startValue=15, stepValue=10 -> 15, 5, 0 (clamped at 0). meshC remains untouched (500).
        host.selector.setItems(List.of(meshD, meshB, meshA));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5305.execute(EditorChangeMeshDrawOrderRequest.of(15, 10)).status());
        assertEquals(15, formA1.drawOrder);
        assertEquals(15, formA2.drawOrder);
        assertEquals(5, formB.drawOrder);
        assertEquals(500, formC.drawOrder, "unselected meshC must remain untouched");
        assertEquals(0, formD.drawOrder, "negative computed draw order must clamp to 0");

        // Single GroupUndo restores previous values cleanly.
        host.undoManager.undo();
        assertEquals(550, formA1.drawOrder);
        assertEquals(550, formA2.drawOrder);
        assertEquals(525, formB.drawOrder);
        assertEquals(475, formD.drawOrder);

        // 4. Selected-mesh mode with stepValue = 0 aligns all selected meshes to startValue.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5305.execute(EditorChangeMeshDrawOrderRequest.of(720, 0)).status());
        assertEquals(720, formA1.drawOrder);
        assertEquals(720, formA2.drawOrder);
        assertEquals(720, formB.drawOrder);
        assertEquals(720, formD.drawOrder);
        assertEquals(500, formC.drawOrder);

        // 5. All-mesh mode upper/lower [0, 1000] clamping: 14 meshes with manualStep(100) -> start = 500 + 7*100 =
        // 1200.
        List<FakeForm> clampForms = new ArrayList<>();
        List<Object> clampMeshes = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            FakeForm f = new FakeForm();
            clampForms.add(f);
            clampMeshes.add(new FakeArtMeshSource(host, "clamp-" + i, "Clamp_" + i, f));
        }
        host.document.rootPart = new FakePartSource(false, false, clampMeshes);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5305
                        .execute(EditorChangeAllMeshDrawOrderRequest.manualStep(100))
                        .status());
        int[] expectedClamped = {1000, 1000, 1000, 900, 800, 700, 600, 500, 400, 300, 200, 100, 0, 0};
        for (int i = 0; i < expectedClamped.length; i++) {
            assertEquals(expectedClamped[i], clampForms.get(i).drawOrder, "clamped drawOrder mismatch at index " + i);
        }
    }

    @Test
    void modelingKeyformCommandsExecuteVersionGateAndRollBack() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, true, true, true))
                        .status());
        assertEquals(1, host.autoBlendCalls);
        assertEquals(FakeTargetType.SELECTED_OBJECT, host.lastAutoBlendTargetType);
        assertEquals(FakeBaseType.USE_DEFAULT_VALUE_OF_PARAM, host.lastAutoBlendBaseType);
        assertFalse(host.lastAutoBlendIgnoreLocked);
        assertFalse(host.lastAutoBlendIgnoreInvisible);

        // Single-type legacy requests MUST stay in SELECTED_OBJECT scope and filter types in-place.
        host.selector.setItems(List.of(host.selectable, host.rotationDeformerSource));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, false, false, false))
                        .status());
        assertEquals(FakeTargetType.SELECTED_OBJECT, host.lastAutoBlendTargetType);
        assertEquals(List.of(host.selectable), host.lastAutoBlendTargets);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(false, true, false, false))
                        .status());
        assertEquals(FakeTargetType.SELECTED_OBJECT, host.lastAutoBlendTargetType);
        assertEquals(List.of(host.rotationDeformerSource), host.lastAutoBlendTargets);
        host.selector.setItems(List.of(host.selectable));

        // Null editData from setupEditData fails closed with INVALID_STATE and rolls back.
        host.returnNullAutoBlendEditData = true;
        int undosBeforeNullEditData = host.undoManager.undoCount;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, true, true, true))
                        .status());
        assertEquals(undosBeforeNullEditData + 1, host.undoManager.undoCount);
        host.returnNullAutoBlendEditData = false;

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                8,
                                1.0f))
                        .status());
        assertEquals(1, host.extendedInterpCalls);
        assertEquals(host.paramAngleX.guid, host.lastExtendedInterpGuid);
        assertEquals(FakeExtendedInterp.ELLIPSE, host.lastExtendedInterpType);
        assertEquals(8, host.lastExtendedInterpDivisionCount);
        assertEquals(1.0f, host.lastExtendedInterpRadius);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                                12,
                                1.5f))
                        .status());
        assertEquals(2, host.extendedInterpCalls);
        assertEquals(FakeExtendedInterp.SNS_CURVE, host.lastExtendedInterpType);
        assertEquals(12, host.lastExtendedInterpDivisionCount);
        assertEquals(1.5f, host.lastExtendedInterpRadius);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR,
                                0,
                                1.0f))
                        .status());
        assertEquals(3, host.extendedInterpCalls);
        assertEquals(FakeExtendedInterp.LINEAR, host.lastExtendedInterpType);
        assertEquals(0, host.lastExtendedInterpDivisionCount);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamDoesNotExist",
                                EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR,
                                4,
                                1.0f))
                        .status());

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorInversionOfMovementRequest("ParamAngleX", true, false))
                        .status());
        assertEquals(1, host.reflectionCalls);
        assertTrue(host.lastReflectH);
        assertFalse(host.lastReflectV);
        assertTrue(host.lastReflectedParams.contains(host.paramAngleX));
        assertEquals(List.of(host.selectable.guid), host.lastReflectedTargetGuids);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorInversionOfMovementRequest("ParamDoesNotExist", true, false))
                        .status());

        // Multi-parameter atomic inversion + OptionSetting controls on 5.3.00+
        int beforeMultiReflectionCalls = host.reflectionCalls;
        int beforeMultiBeginEditCalls = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX", "ParamAngleY"), true, true, true, Optional.of(false)))
                        .status());
        assertEquals(beforeMultiReflectionCalls + 1, host.reflectionCalls);
        assertEquals(beforeMultiBeginEditCalls + 1, host.editMode.beginEditCalls);
        assertTrue(host.lastReflectH);
        assertTrue(host.lastReflectV);
        assertEquals(Set.of(host.paramAngleX, host.paramAngleY), host.lastReflectedParams);
        assertTrue(host.lastSkipSetupCulling);
        assertFalse(host.lastReflectRotDeformerPosition);
        assertEquals(1, host.lastReflectRotDeformerPositionSetCalls);

        // Explicit reflectRotDeformerPosition = true on 5.3.00+
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX"), false, true, false, Optional.of(true)))
                        .status());
        assertFalse(host.lastSkipSetupCulling);
        assertTrue(host.lastReflectRotDeformerPosition);
        assertEquals(1, host.lastReflectRotDeformerPositionSetCalls);

        // Omitted reflectRotDeformerPosition preserves host default (true) without invoking setter
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX"), true, false, true, Optional.empty()))
                        .status());
        assertTrue(host.lastSkipSetupCulling);
        assertTrue(host.lastReflectRotDeformerPosition);
        assertEquals(0, host.lastReflectRotDeformerPositionSetCalls);

        // Partial missing parameter fails atomically without invoking ModelingUtil_Reflection.a
        int beforePartialMissingCalls = host.reflectionCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX", "ParamDoesNotExist"), true, false, false, Optional.empty()))
                        .status());
        assertEquals(beforePartialMissingCalls, host.reflectionCalls);

        // Pre-5.3.00 host: omitted reflectRotDeformerPosition succeeds with multi-param + skipSetupCulling
        VerifiedEditorCommandAdapter adapter52 = host.adapter("5.2.03");
        int before52ReflectionCalls = host.reflectionCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter52
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX", "ParamAngleY"), true, false, true, Optional.empty()))
                        .status());
        assertEquals(before52ReflectionCalls + 1, host.reflectionCalls);
        assertEquals(Set.of(host.paramAngleX, host.paramAngleY), host.lastReflectedParams);
        assertTrue(host.lastSkipSetupCulling);
        assertEquals(0, host.lastReflectRotDeformerPositionSetCalls);

        // Pre-5.3.00 host: explicit reflectRotDeformerPosition fails fast with UNSUPPORTED_VERSION before edit
        // transaction
        int beforeUnsupportedBeginEdit = host.editMode.beginEditCalls;
        int beforeUnsupportedReflection = host.reflectionCalls;
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter52
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX"), true, false, false, Optional.of(false)))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter52
                        .execute(new EditorInversionOfMovementRequest(
                                List.of("ParamAngleX"), true, false, false, Optional.of(true)))
                        .status());
        assertEquals(beforeUnsupportedBeginEdit, host.editMode.beginEditCalls);
        assertEquals(beforeUnsupportedReflection, host.reflectionCalls);

        // Selection containing null elements skips null and reflects remaining valid targets
        int beforeNullMixedReflection = host.reflectionCalls;
        host.selector.setItems(java.util.Arrays.asList(null, host.selectable));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorInversionOfMovementRequest("ParamAngleX", true, false))
                        .status());
        assertEquals(beforeNullMixedReflection + 1, host.reflectionCalls);
        assertEquals(List.of(host.selectable.guid), host.lastReflectedTargetGuids);

        // Selection containing only null elements returns INVALID_STATE and rolls back cleanly
        int beforeNullOnlyReflection = host.reflectionCalls;
        int beforeNullOnlyUndoPos = host.undoManager.pos;
        int beforeNullOnlyUndoCount = host.undoManager.undoCount;
        host.selector.setItems(java.util.Collections.singletonList(null));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorInversionOfMovementRequest("ParamAngleX", true, false))
                        .status());
        assertEquals(beforeNullOnlyReflection, host.reflectionCalls);
        assertFalse(host.editMode.editing, "edit mode must be closed after null-selection rollback");
        assertEquals(beforeNullOnlyUndoPos, host.undoManager.pos, "undo position must be restored");
        assertEquals(beforeNullOnlyUndoCount + 1, host.undoManager.undoCount, "partial edit must be undone");
        host.selector.setItems(List.of(host.selectable));

        // Null mainSetting returns INVALID_STATE and rolls back cleanly without invoking apply
        int beforeNullMainSettingReflection = host.reflectionCalls;
        int beforeNullMainSettingUndoPos = host.undoManager.pos;
        int beforeNullMainSettingUndoCount = host.undoManager.undoCount;
        host.returnNullReflectionMainSetting = true;
        try {
            assertEquals(
                    EditorCommandResult.Status.INVALID_STATE,
                    adapter53
                            .execute(new EditorInversionOfMovementRequest("ParamAngleX", true, false))
                            .status());
        } finally {
            host.returnNullReflectionMainSetting = false;
        }
        assertEquals(beforeNullMainSettingReflection, host.reflectionCalls);
        assertFalse(host.editMode.editing, "edit mode must be closed after null-mainSetting rollback");
        assertEquals(beforeNullMainSettingUndoPos, host.undoManager.pos, "undo position must be restored");
        assertEquals(beforeNullMainSettingUndoCount + 1, host.undoManager.undoCount, "partial edit must be undone");

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamAngleX"))
                        .status());
        assertEquals(1, host.reverseCalls);
        assertEquals(host.paramAngleX.guid, host.lastReversedGuid);
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamAngleY"))
                        .status(),
                "parameter not bound to selected grid must return INVALID_STATE");
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamDoesNotExist"))
                        .status());

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.75f), Optional.of(420)))
                        .status());
        assertEquals(0.75f, host.form.opacity, 1e-4f);
        assertEquals(420, host.form.drawOrder);

        host.selector.setItems(List.of(host.selectable, host.artPath));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(
                                List.of(new EditorEditMultiKeyRequest.ParameterKeySelection(
                                        "ParamAngleX", List.of(30.0f))),
                                List.of()))
                        .status());
        host.selector.setItems(List.of(host.selectable));

        // AUTO_CREATE_DEFORMERS: version-gated to 5.1.00+; delegates to NativeDeformerLifecycleBridge.autoCreate.
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.06");
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter50
                        .execute(new EditorAutoCreateDeformersRequest("ParentDeformer", true))
                        .status());
        VerifiedEditorCommandAdapter adapterNoBridge = host.adapterWithoutAutoDeformerBridge("5.3.05");
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                adapterNoBridge
                        .execute(new EditorAutoCreateDeformersRequest("ParentDeformer", true))
                        .status());
        host.selectable.visible = false;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAutoCreateDeformersRequest("ParentDeformer", false))
                        .status(),
                "hidden selection with includeHiddenObjects=false must return INVALID_STATE");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoCreateDeformersRequest("ParentDeformer", true))
                        .status());
        assertEquals(Map.of(new ArtMeshId("ArtMesh_0"), AutoDeformerSlot.FACE), host.lastAutoDeformerAssignments);
        host.selectable.visible = true;

        // Explicit slotAssignments pass straight through to the native autoCreate bridge.
        Map<ArtMeshId, AutoDeformerSlot> explicitSlots = Map.of(
                new ArtMeshId("ArtMesh_EyeL"), AutoDeformerSlot.LEFT_EYE,
                new ArtMeshId("ArtMesh_Mouth"), AutoDeformerSlot.MOUTH);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoCreateDeformersRequest("Body", false, explicitSlots))
                        .status());
        assertEquals(explicitSlots, host.lastAutoDeformerAssignments);

        // ADD_PARAMETER_FOR_ROTATION_DEFORMER: exact parameterId/parameterName & KeyformUtils on 5.3.05,
        // KeyformGridSource.addKey on 5.1.03, and clamped insertIndex on both.
        host.selector.setItems(List.of(host.rotationDeformerSource));
        ((FakeRotationDeformerForm) host.rotationDeformerSource.currentKeyform).angle = 12.0f;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 30.0f, 2))
                        .status());
        assertEquals(1, host.keyformUtilsAddKeyCalls);
        assertEquals(2, host.lastAddedParameterIndex);
        FakeParameter created53 = host.document.getParameterSourceSet().get(new FakeId("ParamArmRot"));
        assertNotNull(created53);
        assertEquals("ParamArmRot", created53.getId().getIdString());
        assertEquals("ArmRot", created53.name);
        assertEquals(-30.0f, created53.getMinValue(), 1e-4f);
        assertEquals(30.0f, created53.getMaxValue(), 1e-4f);
        assertEquals(0.0f, created53.getDefaultValue(), 1e-4f);
        assertEquals(FakeParameterType.NORMAL, created53.type);

        VerifiedEditorCommandAdapter adapter5103 = host.adapter("5.1.03");
        int gridAddCallsBefore = host.gridAddKeyCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5103
                        .execute(new EditorAddParameterForRotationDeformerRequest(
                                "ArmRotLegacy", "ParamArmRotLegacy", 25.0f, 999))
                        .status());
        assertEquals(gridAddCallsBefore + 3, host.gridAddKeyCalls);
        FakeParameter created51 = host.document.getParameterSourceSet().get(new FakeId("ParamArmRotLegacy"));
        assertNotNull(created51);
        assertEquals("ArmRotLegacy", created51.name);
        assertEquals(host.document.getRootParameterGroup().getChildren().size() - 1, host.lastAddedParameterIndex);
        host.selector.setItems(List.of(host.selectable));

        // Rollback on failure.
        host.failOnAutoBlend = true;
        int undosBefore = host.undoManager.undoCount;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, true, true, true))
                        .status());
        assertEquals(undosBefore + 1, host.undoManager.undoCount, "partial keyform edit must roll back");
    }

    @Test
    void editExtensionInterpolationFiltersPartSourceAndAdmitsSimpleUndo() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        FakePartSource partSource = new FakePartSource("Part0");

        // Selection containing only CPartSource fails closed with INVALID_STATE (never ClassCastException).
        host.selector.setItems(List.of(partSource));
        int beginBefore = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR,
                                4,
                                1.0f))
                        .status());
        assertEquals(beginBefore, host.editMode.beginEditCalls, "part-only selection must not open Undo");

        // Mixed selection with CPartSource + ArtMesh filters out CPartSource and records grid-edit undo
        // (and Undo_AddOrRemove_Extension when host mounts CExtendedInterpolationExtension) instead of object
        // SimpleUndo.
        host.selector.setItems(List.of(partSource, host.selectable));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                8,
                                1.0f))
                        .status());
        assertEquals(1, host.extendedInterpCalls);
        assertEquals(List.of(host.selectable), host.lastExtendedInterpTargets);
        assertEquals(FakeExtendedInterp.ELLIPSE, host.lastExtendedInterpType);
        assertEquals(1, host.gridEditUndoCreatedCount);
        assertEquals(1, host.addRemoveExtensionUndoCreatedCount);
        assertEquals(1, host.selectable.getExtensions().size());
        assertTrue(host.selectable.getExtensions().get(0) instanceof FakeExtendedInterpolationExtension);
    }

    @Test
    void editExtensionInterpolationReusesHostUndoProtocolForExistingExtensionAndBlendShape() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        FakeParameter blendParam =
                new FakeParameter("ParamBlendSmile", new FakeParameterGuid("guid-blend-smile"), 0f, 1f, 0f, true);
        host.document.parameters.add(blendParam);
        host.morphTargetParamGuids.add(blendParam.guid);

        FakeExtendedInterpolationExtension existingExt = new FakeExtendedInterpolationExtension(host.selectable);
        existingExt.normalSettings.put(host.paramAngleX.guid, "HOST_LINEAR:4:1.0");
        existingExt.morphSettings.put(blendParam.guid, "HOST_LINEAR:4:1.0");
        host.selectable.normalGridBindings.put(host.paramAngleX.guid, "HOST_LINEAR:4:1.0");
        host.selectable.getExtensions().add(existingExt);
        host.selector.setItems(List.of(host.selectable));

        // 1. Normal parameter edit on object with existing extension uses host extendedInterp.addUndo protocol.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                8,
                                1.25f))
                        .status());
        assertEquals(1, host.extendedInterpUndoCalls);
        assertEquals(List.of(host.selectable), host.lastExtendedInterpUndoTargets);
        assertEquals(0, host.addRemoveExtensionUndoCreatedCount);
        assertEquals("HOST_ELLIPSE:8:1.25", host.selectable.normalGridBindings.get(host.paramAngleX.guid));
        assertEquals("HOST_ELLIPSE:8:1.25", existingExt.normalSettings.get(host.paramAngleX.guid));

        int setupBeforeUndo = existingExt.setupFormStructureCalls;
        host.undoManager.undo();
        assertEquals("HOST_LINEAR:4:1.0", host.selectable.normalGridBindings.get(host.paramAngleX.guid));
        assertEquals("HOST_LINEAR:4:1.0", existingExt.normalSettings.get(host.paramAngleX.guid));
        assertTrue(existingExt.setupFormStructureCalls > setupBeforeUndo, "Undo must rebuild extension cache");
        assertTrue(existingExt.cacheConsistent);

        int setupBeforeRedo = existingExt.setupFormStructureCalls;
        host.undoManager.redo();
        assertEquals("HOST_ELLIPSE:8:1.25", host.selectable.normalGridBindings.get(host.paramAngleX.guid));
        assertEquals("HOST_ELLIPSE:8:1.25", existingExt.normalSettings.get(host.paramAngleX.guid));
        assertTrue(existingExt.setupFormStructureCalls > setupBeforeRedo, "Redo must rebuild extension cache");
        assertTrue(existingExt.cacheConsistent);

        // 2. BlendShape (MORPH_TARGET) parameter edit on object with existing extension reverts cleanly on Undo/Redo.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamBlendSmile",
                                EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                                6,
                                0.75f))
                        .status());
        assertEquals(2, host.extendedInterpUndoCalls);
        assertEquals("HOST_SNS_CURVE:6:0.75", existingExt.morphSettings.get(blendParam.guid));

        int morphSetupBeforeUndo = existingExt.setupFormStructureCalls;
        host.undoManager.undo();
        assertEquals("HOST_LINEAR:4:1.0", existingExt.morphSettings.get(blendParam.guid));
        assertTrue(existingExt.setupFormStructureCalls > morphSetupBeforeUndo, "BlendShape Undo must rebuild cache");

        int morphSetupBeforeRedo = existingExt.setupFormStructureCalls;
        host.undoManager.redo();
        assertEquals("HOST_SNS_CURVE:6:0.75", existingExt.morphSettings.get(blendParam.guid));
        assertTrue(existingExt.setupFormStructureCalls > morphSetupBeforeRedo, "BlendShape Redo must rebuild cache");
    }

    @Test
    void editExtensionInterpolationTracksFirstMountAddRemoveUndoAndSyncsOnUndoRedo() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        FakeParameter blendParam =
                new FakeParameter("ParamBlendBlink", new FakeParameterGuid("guid-blend-blink"), 0f, 1f, 0f, true);
        host.document.parameters.add(blendParam);
        host.morphTargetParamGuids.add(blendParam.guid);

        FakeArtMeshSource meshNoExt = host.selectable;
        FakeArtMeshSource meshUnaffected = new FakeArtMeshSource(host, "MESH_UNAFFECTED", host.form);
        host.unaffectedByExtendedInterp.add(meshUnaffected);
        meshNoExt.normalGridBindings.put(host.paramAngleX.guid, "HOST_LINEAR:2:1.0");
        host.selector.setItems(List.of(meshNoExt, meshUnaffected));

        // First-time mount for normal parameter on meshNoExt; meshUnaffected stays clean without extension.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                10,
                                1.5f))
                        .status());
        assertEquals(0, host.extendedInterpUndoCalls, "targets without prior extension must not call addUndo");
        assertEquals(2, host.gridEditUndoCreatedCount);
        assertEquals(
                1, host.addRemoveExtensionUndoCreatedCount, "only actually mounted extension gets add/remove undo");
        assertEquals(1, meshNoExt.getExtensions().size());
        assertTrue(meshUnaffected.getExtensions().isEmpty(), "unaffected target must not be polluted with extension");
        FakeExtendedInterpolationExtension mounted =
                (FakeExtendedInterpolationExtension) meshNoExt.getExtensions().get(0);

        int syncBeforeUndo = host.extendedInterpSyncCalls;
        int instancesBeforeUndo = host.document.updateInstancesCalls;
        host.undoManager.undo();
        assertTrue(meshNoExt.getExtensions().isEmpty(), "Undo must remove newly mounted extension");
        assertEquals("HOST_LINEAR:2:1.0", meshNoExt.normalGridBindings.get(host.paramAngleX.guid));
        assertEquals(syncBeforeUndo + 1, host.extendedInterpSyncCalls);
        assertEquals(instancesBeforeUndo + 1, host.document.updateInstancesCalls);

        int syncBeforeRedo = host.extendedInterpSyncCalls;
        int setupBeforeRedo = mounted.setupFormStructureCalls;
        int instancesBeforeRedo = host.document.updateInstancesCalls;
        host.undoManager.redo();
        assertEquals(1, meshNoExt.getExtensions().size(), "Redo must re-mount extension");
        org.junit.jupiter.api.Assertions.assertSame(
                mounted, meshNoExt.getExtensions().get(0));
        assertEquals("HOST_ELLIPSE:10:1.5", meshNoExt.normalGridBindings.get(host.paramAngleX.guid));
        assertEquals(syncBeforeRedo + 1, host.extendedInterpSyncCalls);
        assertEquals(List.of(meshNoExt), host.lastExtendedInterpSyncTargets);
        assertTrue(host.lastExtendedInterpSyncFlag);
        assertTrue(mounted.setupFormStructureCalls > setupBeforeRedo, "Redo listener must rebuild extension cache");
        assertEquals(instancesBeforeRedo + 1, host.document.updateInstancesCalls);

        // First-time mount for BlendShape parameter on a fresh target also removes extension on Undo and restores on
        // Redo.
        FakeArtMeshSource meshBlendFirst = new FakeArtMeshSource(host, "MESH_BLEND_FIRST", host.form);
        host.selector.setItems(List.of(meshBlendFirst));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamBlendBlink",
                                EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                                5,
                                0.5f))
                        .status());
        assertEquals(1, meshBlendFirst.getExtensions().size());
        FakeExtendedInterpolationExtension blendMounted = (FakeExtendedInterpolationExtension)
                meshBlendFirst.getExtensions().get(0);
        assertEquals("HOST_SNS_CURVE:5:0.5", blendMounted.morphSettings.get(blendParam.guid));

        host.undoManager.undo();
        assertTrue(meshBlendFirst.getExtensions().isEmpty(), "BlendShape first-mount Undo must remove extension");
        host.undoManager.redo();
        assertEquals(1, meshBlendFirst.getExtensions().size(), "BlendShape first-mount Redo must restore extension");
        assertEquals("HOST_SNS_CURVE:5:0.5", blendMounted.morphSettings.get(blendParam.guid));
    }

    @Test
    void editExtensionInterpolationRollsBackNewlyMountedExtensionsOnMidBatchException() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        FakeArtMeshSource firstTarget = host.selectable;
        FakeArtMeshSource secondTarget = new FakeArtMeshSource(host, "MESH_FAIL_SECOND", host.form);
        firstTarget.normalGridBindings.put(host.paramAngleX.guid, "HOST_LINEAR:2:1.0");
        host.failExtendedInterpOnTarget = secondTarget;
        host.selector.setItems(List.of(firstTarget, secondTarget));

        int undosBefore = host.undoManager.undoCount;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                8,
                                1.0f))
                        .status());
        assertEquals(undosBefore + 1, host.undoManager.undoCount, "mid-batch failure must trigger rollbackEdit");
        assertTrue(
                firstTarget.getExtensions().isEmpty(),
                "rollback must remove extension dynamically mounted on earlier target before failure");
        assertEquals(
                "HOST_LINEAR:2:1.0",
                firstTarget.normalGridBindings.get(host.paramAngleX.guid),
                "rollback must restore KeyformGridSource binding on earlier target");
        assertEquals(1, host.addRemoveExtensionUndoCreatedCount);
    }

    @Test
    void editExtensionInterpolationFailsClosedWhenExtensionUndoSelectorMissing() {
        FakeModelingHost host = new FakeModelingHost();
        FakeModelingHost.CURRENT = host;
        VerifiedMemberResolver modelingMissingExtUndo = host.modelingResolverWithout(
                "5.3.05",
                VerifiedModelingKeyformCommandExecutor.MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR);
        VerifiedEditorCommandAdapter adapterMissing = host.adapterWithModeling("5.3.05", modelingMissingExtUndo);
        int beginBefore = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                adapterMissing
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.ELLIPTICAL,
                                8,
                                1.0f))
                        .status());
        assertEquals(beginBefore, host.editMode.beginEditCalls, "missing undo selector must fail before opening Undo");
    }

    @Test
    void editExtensionInterpolationReturnsUnavailableWhenNamedEnumFieldIsMissingOrNull() {
        FakeModelingHost host = new FakeModelingHost();
        FakeModelingHost.CURRENT = host;
        VerifiedMemberResolver modelingMissingSns =
                host.modelingResolverWithout("5.3.05", Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE);
        VerifiedEditorCommandAdapter adapterMissing = host.adapterWithModeling("5.3.05", modelingMissingSns);
        int beginBeforeMissing = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                adapterMissing
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                                8,
                                1.0f))
                        .status());
        assertEquals(
                beginBeforeMissing,
                host.editMode.beginEditCalls,
                "missing named enum selector must fail before opening Undo");

        VerifiedMemberResolver modelingNullSns = host.modelingResolverWithNullSnsCurve("5.3.05");
        VerifiedEditorCommandAdapter adapterNull = host.adapterWithModeling("5.3.05", modelingNullSns);
        int beginBeforeNull = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                adapterNull
                        .execute(new EditorEditExtensionInterpolationRequest(
                                "ParamAngleX",
                                EditorEditExtensionInterpolationRequest.InterpolationType.SNS_CURVE,
                                8,
                                1.0f))
                        .status());
        assertEquals(
                beginBeforeNull, host.editMode.beginEditCalls, "null named enum field must fail before opening Undo");
    }

    @Test
    void editReverseAllKeysAdmitsSimpleUndoForKeyformGrid() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamAngleX"))
                        .status());
        assertEquals(1, host.reverseCalls);
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.grid),
                "EDIT_REVERSE_ALL_KEYS must admit native SimpleUndo for KeyformGridSource");
    }

    @Test
    void editReverseAllKeysOperatesModelWideSupportsMultiParamBlendShapeExtendedInterpAndUndoRedo() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Configure unselected mesh with ParamAngleY grid + BlendShape morph targets (including negative & positive).
        host.unselectedMesh.customGrid = new FakeGrid(Set.of(host.paramAngleY.guid));
        FakeMorphTarget blendPos = new FakeMorphTarget(0.75f, "kf-blend-pos");
        FakeMorphTarget blendNeg = new FakeMorphTarget(-0.25f, "kf-blend-neg");
        host.unselectedMesh.morphTargetSet.add(host.paramBlendA.guid, blendPos);
        host.unselectedMesh.morphTargetSet.add(host.paramBlendA.guid, blendNeg);

        // Include a WarpDeformer in getAllObjects() bound to ParamAngleX + ParamAngleY, and an ArtPath bound to
        // ParamBlendA.
        FakeWarpDeformer deformer = new FakeWarpDeformer(host.document);
        deformer.customGrid = new FakeGrid(Set.of(host.paramAngleX.guid, host.paramAngleY.guid));
        host.document.deformers.add(deformer);
        FakeMorphTarget artPathBlend = new FakeMorphTarget(1.0f, "kf-ap-blend");
        host.artPath.morphTargetSet.add(host.paramBlendA.guid, artPathBlend);
        host.document.extraObjects.add(host.artPath);

        // Empty selection: EDIT_REVERSE_ALL_KEYS must still operate model-wide across CModelSource.getAllObjects().
        host.selector.setItems(List.of());
        int undoPosBefore = host.undoManager.pos;
        int dirtyBefore = host.document.dirtyCount;
        int updateInstancesBefore = host.document.updateInstancesCalls;

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest(
                                List.of("ParamAngleX", "ParamAngleY", "ParamBlendA")))
                        .status());

        // Single atomic GroupUndo, model instances updated, document marked dirty.
        assertEquals(undoPosBefore + 1, host.undoManager.pos, "must record a single atomic GroupUndo");
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);
        assertEquals(updateInstancesBefore + 1, host.document.updateInstancesCalls);

        // Normal grids reversed across ALL affected objects regardless of selection:
        // - selectable: ParamAngleX
        // - unselectedMesh: ParamAngleY
        // - deformer: ParamAngleX, ParamAngleY
        assertEquals(List.of(host.paramAngleX.guid), host.grid.reversedParams);
        assertEquals(List.of(host.paramAngleY.guid), host.unselectedMesh.customGrid.reversedParams);
        assertEquals(List.of(host.paramAngleX.guid, host.paramAngleY.guid), deformer.customGrid.reversedParams);

        // BlendShape morph targets negated across unselectedMesh and artPath.
        assertEquals(-0.75f, blendPos.keyValue, 1e-4f);
        assertEquals(0.25f, blendNeg.keyValue, 1e-4f);
        assertEquals(-1.0f, artPathBlend.keyValue, 1e-4f);
        assertEquals(3, host.morphTargetReverseCalls);

        // Extended interpolation undo registered BEFORE mutations, and sync called AFTER with recalculate=true.
        assertEquals(1, host.extendedInterpUndoCalls);
        assertTrue(
                host.extendedInterpUndoBeforeReverse,
                "extended interpolation undo must be registered before mutating grids/morph targets");
        assertEquals(
                List.of(host.selectable, deformer, host.artPath, host.unselectedMesh),
                host.lastExtendedInterpUndoTargets);
        assertEquals(1, host.extendedInterpSyncCalls);
        assertEquals(
                List.of(host.selectable, deformer, host.artPath, host.unselectedMesh),
                host.lastExtendedInterpSyncTargets);
        assertTrue(host.lastExtendedInterpSyncFlag);

        // Single Undo restores normal grids, BlendShape morph targets, and extended interpolation undo.
        host.undoManager.undo();
        assertTrue(host.grid.reversedParams.isEmpty(), "undo must restore selectable grid");
        assertTrue(host.unselectedMesh.customGrid.reversedParams.isEmpty(), "undo must restore unselected mesh grid");
        assertTrue(deformer.customGrid.reversedParams.isEmpty(), "undo must restore deformer grid");
        assertEquals(0.75f, blendPos.keyValue, 1e-4f, "undo must restore positive BlendShape key");
        assertEquals(-0.25f, blendNeg.keyValue, 1e-4f, "undo must restore negative BlendShape key");
        assertEquals(1.0f, artPathBlend.keyValue, 1e-4f, "undo must restore ArtPath BlendShape key");
        assertEquals(1, host.extendedInterpUndoRevertedCount);

        // Single Redo re-applies all normal grids, BlendShape morph targets, and extended interpolation undo.
        host.undoManager.redo();
        assertEquals(List.of(host.paramAngleX.guid), host.grid.reversedParams);
        assertEquals(List.of(host.paramAngleY.guid), host.unselectedMesh.customGrid.reversedParams);
        assertEquals(List.of(host.paramAngleX.guid, host.paramAngleY.guid), deformer.customGrid.reversedParams);
        assertEquals(-0.75f, blendPos.keyValue, 1e-4f);
        assertEquals(0.25f, blendNeg.keyValue, 1e-4f);
        assertEquals(-1.0f, artPathBlend.keyValue, 1e-4f);
        assertEquals(1, host.extendedInterpUndoRedoneCount);

        // Partial-missing parameter list fails closed with INVALID_STATE and rolls back cleanly without dirtying.
        int reverseBeforeMissing = host.reverseCalls;
        int morphBeforeMissing = host.morphTargetReverseCalls;
        int dirtyBeforeMissing = host.document.dirtyCount;
        int undoPosBeforeMissing = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest(List.of("ParamAngleX", "ParamMissing")))
                        .status());
        assertEquals(reverseBeforeMissing, host.reverseCalls, "missing param must not reverse any grid");
        assertEquals(morphBeforeMissing, host.morphTargetReverseCalls, "missing param must not reverse any morph");
        assertEquals(dirtyBeforeMissing, host.document.dirtyCount, "missing param must not mark dirty");
        assertEquals(undoPosBeforeMissing, host.undoManager.pos, "missing param must roll back undo history");

        // Valid parameter with zero bound normal grids and zero BlendShape targets returns INVALID_STATE cleanly.
        FakeParameter unboundParam =
                new FakeParameter("ParamUnbound", new FakeParameterGuid("guid-unbound"), -30f, 30f, 0f);
        host.document.parameters.add(unboundParam);
        int dirtyBeforeUnbound = host.document.dirtyCount;
        int undoPosBeforeUnbound = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamUnbound"))
                        .status());
        assertEquals(dirtyBeforeUnbound, host.document.dirtyCount, "unbound param must not mark dirty");
        assertEquals(undoPosBeforeUnbound, host.undoManager.pos, "unbound param must roll back undo history");
    }

    @Test
    void editReverseAllKeysRejectsFormAnimationViewAndMissingSelectorsFailClosed() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // FormAnimationView (CUB3-2246) must return INVALID_STATE before beginEdit or dirtying.
        host.app.vc = new FakeFormAnimationViewContext(host.document, host.model);
        int beginBefore = host.editMode.beginEditCalls;
        int dirtyBefore = host.document.dirtyCount;
        int reverseBefore = host.reverseCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditReverseAllKeysRequest("ParamAngleX"))
                        .status());
        assertEquals(beginBefore, host.editMode.beginEditCalls, "FormAnimationView must reject before beginEdit");
        assertEquals(dirtyBefore, host.document.dirtyCount, "FormAnimationView must not mark dirty");
        assertEquals(reverseBefore, host.reverseCalls, "FormAnimationView must not reverse keys");

        // Restore normal ModelingView and verify missing required selectors fail closed with UNAVAILABLE before
        // beginEdit.
        host.app.vc = host.viewContext;
        for (String requiredAlias : List.of(
                ReverseAllKeysSupport.MODELING_MODEL_SOURCE_ALL_OBJECTS,
                ReverseAllKeysSupport.MODELING_MORPH_TARGET_SET_CONTAINS_PARAMETER,
                ReverseAllKeysSupport.MODELING_MORPH_TARGET_UTILS_CHANGE_PARAMETER,
                ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_ADD_UNDO,
                ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_SYNC_OBJECTS)) {
            VerifiedMemberResolver missing = host.modelingResolverWithout("5.3.05", requiredAlias);
            VerifiedEditorCommandAdapter missingAdapter = host.adapterWithModeling("5.3.05", missing);
            int beginBeforeMissing = host.editMode.beginEditCalls;
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    missingAdapter
                            .execute(new EditorEditReverseAllKeysRequest("ParamAngleX"))
                            .status(),
                    "missing selector must fail closed with UNAVAILABLE: " + requiredAlias);
            assertEquals(
                    beginBeforeMissing,
                    host.editMode.beginEditCalls,
                    "missing selector must fail before beginEdit: " + requiredAlias);
        }
    }

    @Test
    void autoBlend4CornerSupportsExplicitParametersSelectiveCornersAndOpacityDrawOrderSynthesis() {
        FakeModelingHost host = new FakeModelingHost();
        host.configure2DCornerGrid();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Explicit parameter1Id/parameter2Id + selective corner flags (only topLeft and bottomRight).
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true, false, true, true, "ParamAngleY", "ParamAngleX", true, false, false, true))
                        .status());
        assertEquals(host.paramAngleY, host.lastAutoBlendParam1);
        assertEquals(host.paramAngleX, host.lastAutoBlendParam2);
        assertTrue(host.lastAutoBlendTopLeft);
        assertFalse(host.lastAutoBlendTopRight);
        assertFalse(host.lastAutoBlendBottomLeft);
        assertTrue(host.lastAutoBlendBottomRight);

        // Verify opacity & drawOrder 4-corner synthesis:
        // center=(0,0): opacity=0.5, drawOrder=500
        // left=(-30,0): opacity=0.3, drawOrder=480; right=(+30,0): opacity=0.8, drawOrder=540
        // bottom=(0,-30): opacity=0.4, drawOrder=490; top=(0,+30): opacity=0.7, drawOrder=520
        // Note: param1=ParamAngleY (x axis), param2=ParamAngleX (y axis)
        // topLeft = (minY=-30, maxX=+30): edge1=(minY,0)=bottom(0.4,490), edge2=(0,maxX)=right(0.8,540),
        // center=(0.5,500)
        //   opacity = 0.4 + 0.8 - 0.5 = 0.7; drawOrder = 490 + 540 - 500 = 530
        // bottomRight = (maxY=+30, minX=-30): edge1=(maxY,0)=top(0.7,520), edge2=(0,minX)=left(0.3,480),
        // center=(0.5,500)
        //   opacity = 0.7 + 0.3 - 0.5 = 0.5; drawOrder = 520 + 480 - 500 = 500
        FakeForm topLeftForm = host.cornerForm(30f, -30f);
        FakeForm topRightForm = host.cornerForm(30f, 30f);
        FakeForm bottomLeftForm = host.cornerForm(-30f, -30f);
        FakeForm bottomRightForm = host.cornerForm(-30f, 30f);
        assertEquals(0.7f, topLeftForm.opacity, 1e-4f);
        assertEquals(530, topLeftForm.drawOrder);
        assertEquals(0.5f, bottomRightForm.opacity, 1e-4f);
        assertEquals(500, bottomRightForm.drawOrder);
        // Unselected corners must remain at initial values (1.0f / 500).
        assertEquals(1.0f, topRightForm.opacity, 1e-4f);
        assertEquals(1.0f, bottomLeftForm.opacity, 1e-4f);
        assertTrue(host.lastAdmittedUndoTargets().contains(topLeftForm));
        assertTrue(host.lastAdmittedUndoTargets().contains(bottomRightForm));

        // Undo restores corner forms via native SimpleUndo.
        host.undoManager.undo();
        assertEquals(1.0f, topLeftForm.opacity, 1e-4f);
        assertEquals(500, topLeftForm.drawOrder);

        // Opacity-only request (blendArtMesh=false, blendDeformer=false, blendOpacity=true, blendDrawOrder=false)
        // must NOT call native geometry apply4Corner, and must synthesize opacity on all 4 corners.
        int geometryCallsBefore = host.autoBlendCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                false, false, true, false, "ParamAngleX", "ParamAngleY", true, true, true, true))
                        .status());
        assertEquals(geometryCallsBefore, host.autoBlendCalls, "opacity-only blend should not run geometry blend");
        // For param1=ParamAngleX, param2=ParamAngleY:
        // topRight=(+30,+30): right(0.8) + top(0.7) - center(0.5) = 1.0
        assertEquals(1.0f, host.cornerForm(30f, 30f).opacity, 1e-4f);
        // bottomLeft=(-30,-30): left(0.3) + bottom(0.4) - center(0.5) = 0.2
        assertEquals(0.2f, host.cornerForm(-30f, -30f).opacity, 1e-4f);
        // DrawOrder must be untouched for opacity-only.
        assertEquals(500, host.cornerForm(-30f, -30f).drawOrder);

        // Unknown explicit parameterId fails closed with INVALID_STATE.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true, true, false, false, "ParamMissing", "ParamAngleY", true, true, true, true))
                        .status());
    }

    @Test
    void autoBlend4CornerSupportsAllScopesBaseTypesFiltersKeyformUndoAndConsistentTargets() {
        FakeModelingHost host = new FakeModelingHost();
        host.configure2DCornerGrid();
        // Configure unselectedMesh with its own 2D grid to verify zero mutation on SELECTED_OBJECT
        // and consistent geometry + property mutation on model-wide scopes.
        host.configure2DCornerGridFor(host.unselectedMesh, host.paramAngleX, host.paramAngleY, 0f, 0f);
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // 1. Default 4-arg request with blendMesh=true, blendDeformer=false on mixed selection:
        //    - TargetType is SELECTED_OBJECT (no promotion to ALL_DRAWABLE)
        //    - Only selected mesh is blended; selected deformer and unselected mesh are untouched.
        host.selector.setItems(List.of(host.selectable, host.rotationDeformerSource));
        int unselectedGenBefore = host.unselectedMesh.geometryBlendGeneration;
        int deformerGenBefore = host.rotationDeformerSource.geometryBlendGeneration;
        int selectedGenBefore = host.selectable.geometryBlendGeneration;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, false, true, false))
                        .status());
        assertEquals(FakeTargetType.SELECTED_OBJECT, host.lastAutoBlendTargetType);
        assertEquals(List.of(host.selectable), host.lastAutoBlendTargets);
        assertEquals(selectedGenBefore + 1, host.selectable.geometryBlendGeneration);
        assertEquals(deformerGenBefore, host.rotationDeformerSource.geometryBlendGeneration);
        assertEquals(unselectedGenBefore, host.unselectedMesh.geometryBlendGeneration);
        assertEquals(1.0f, host.unselectedMesh.keyformsByGuid.get("30.0,30.0").opacity, 1e-4f);
        assertTrue(
                host.lastKeyformUndoRegisteredBeforeApply,
                "createUndo_forKeyformEdit must be registered in GroupUndo before applyAutoBlend4Corner");
        assertTrue(host.lastAdmittedUndoTargets().contains(host.selectable));

        // Single native Undo restores both geometry and drawable property state.
        host.undoManager.undo();
        assertEquals(selectedGenBefore, host.selectable.geometryBlendGeneration);
        assertEquals(1.0f, host.cornerForm(30f, 30f).opacity, 1e-4f);

        // 2. Empty selection fails closed for SELECTED_OBJECT, but succeeds for ALL_OBJECT / ALL_DRAWABLE /
        // ALL_DEFORMER.
        host.selector.setItems(List.of());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(true, true, false, false))
                        .status());

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                true,
                                true,
                                false,
                                "ParamAngleX",
                                "ParamAngleY",
                                true,
                                true,
                                true,
                                true,
                                EditorAutoBlend4CornerRequest.TargetType.ALL_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false))
                        .status());
        assertEquals(FakeTargetType.ALL_OBJECT, host.lastAutoBlendTargetType);
        assertEquals(
                List.of(host.selectable, host.unselectedMesh, host.rotationDeformerSource), host.lastAutoBlendTargets);
        // Both selectable and unselectedMesh received consistent opacity synthesis.
        assertEquals(1.0f, host.cornerForm(30f, 30f).opacity, 1e-4f);
        assertEquals(0.2f, host.cornerForm(-30f, -30f).opacity, 1e-4f);
        assertEquals(0.2f, host.unselectedMesh.keyformsByGuid.get("-30.0,-30.0").opacity, 1e-4f);
        host.undoManager.undo();
        assertEquals(1.0f, host.unselectedMesh.keyformsByGuid.get("-30.0,-30.0").opacity, 1e-4f);

        // 3. ALL_DRAWABLE with ignoreLocked=true and ignoreInvisible=true filters both geometry and properties.
        host.selectable.locked = true;
        host.unselectedMesh.visible = true;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                false,
                                true,
                                false,
                                "ParamAngleX",
                                "ParamAngleY",
                                true,
                                true,
                                true,
                                true,
                                EditorAutoBlend4CornerRequest.TargetType.ALL_DRAWABLE,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                true,
                                true))
                        .status());
        assertEquals(FakeTargetType.ALL_DRAWABLE, host.lastAutoBlendTargetType);
        assertTrue(host.lastAutoBlendIgnoreLocked);
        assertTrue(host.lastAutoBlendIgnoreInvisible);
        assertEquals(List.of(host.unselectedMesh), host.lastAutoBlendTargets);
        // Locked selectable was skipped by both geometry and opacity synthesis.
        assertEquals(1.0f, host.cornerForm(-30f, -30f).opacity, 1e-4f);
        assertEquals(0.2f, host.unselectedMesh.keyformsByGuid.get("-30.0,-30.0").opacity, 1e-4f);
        host.undoManager.undo();
        host.selectable.locked = false;

        // 4. ALL_DEFORMER with empty selection targets only deformers.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                false,
                                true,
                                false,
                                false,
                                "ParamAngleX",
                                "ParamAngleY",
                                true,
                                true,
                                true,
                                true,
                                EditorAutoBlend4CornerRequest.TargetType.ALL_DEFORMER,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false))
                        .status());
        assertEquals(FakeTargetType.ALL_DEFORMER, host.lastAutoBlendTargetType);
        assertEquals(List.of(host.rotationDeformerSource), host.lastAutoBlendTargets);
        host.undoManager.undo();

        // 5. USE_CENTER_OF_PARAM uses midpoint (min + max) / 2 rather than defaultValue on asymmetric parameters.
        FakeParameter asymParam1 = new FakeParameter("ParamAsym1", new FakeParameterGuid("asym-1"), 0f, 100f, 20f);
        FakeParameter asymParam2 = new FakeParameter("ParamAsym2", new FakeParameterGuid("asym-2"), -10f, 30f, 0f);
        host.document.parameters.add(asymParam1);
        host.document.parameters.add(asymParam2);
        // Midpoint is (50, 10), distinct from default (20, 0).
        host.configure2DCornerGridFor(host.selectable, asymParam1, asymParam2, 50f, 10f);
        host.selector.setItems(List.of(host.selectable));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                false,
                                true,
                                true,
                                "ParamAsym1",
                                "ParamAsym2",
                                true,
                                false,
                                false,
                                false,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM,
                                false,
                                false))
                        .status());
        assertEquals(FakeBaseType.USE_CENTER_OF_PARAM, host.lastAutoBlendBaseType);
        // topLeft = (min1=0, max2=30): edge1=(0,10)=0.3/480, edge2=(50,30)=0.7/520, center=(50,10)=0.5/500
        // => opacity = 0.5, drawOrder = 500
        FakeForm asymTopLeft = host.selectable.keyformsByGuid.get("0.0,30.0");
        assertEquals(0.5f, asymTopLeft.opacity, 1e-4f);
        assertEquals(500, asymTopLeft.drawOrder);

        // 6. Mid-execution failure rolls back partial geometry mutations via pre-registered keyform undo.
        host.failOnAutoBlend = true;
        int genBeforeFailure = host.selectable.geometryBlendGeneration;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                false,
                                false,
                                false,
                                "ParamAsym1",
                                "ParamAsym2",
                                true,
                                true,
                                true,
                                true,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM,
                                false,
                                false))
                        .status());
        assertEquals(genBeforeFailure, host.selectable.geometryBlendGeneration, "failed apply must roll back geometry");
        host.failOnAutoBlend = false;
    }

    @Test
    void autoBlend4CornerPreservesDisabledAttributesDuringNativeGeometryBlendAndSupportsColorSynthesis() {
        FakeModelingHost host = new FakeModelingHost();
        host.configure2DCornerGrid();
        host.configure2DCornerGridForDeformer(host.rotationDeformerSource, host.paramAngleX, host.paramAngleY, 0f, 0f);
        host.simulateHostAttributeOverwrite = true;
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Set distinctive pre-existing corner attributes on both ArtMesh and Deformer.
        FakeForm meshTopRight = host.cornerForm(30f, 30f);
        meshTopRight.opacity = 0.77f;
        meshTopRight.drawOrder = 612;
        meshTopRight.multiplyColor.set(0.2f, 0.3f, 0.4f);
        meshTopRight.multiplyColor.a = 0.9f;
        meshTopRight.screenColor.set(0.11f, 0.22f, 0.33f);
        meshTopRight.screenColor.a = 0.8f;

        FakeDeformerForm defTopRight =
                (FakeDeformerForm) host.rotationDeformerSource.genericKeyformsByGuid.get("30.0,30.0");
        defTopRight.opacity = 0.66f;
        defTopRight.multiplyColor.set(0.5f, 0.4f, 0.3f);
        defTopRight.multiplyColor.a = 0.75f;
        defTopRight.screenColor.set(0.15f, 0.25f, 0.35f);
        defTopRight.screenColor.a = 0.65f;

        // 1. Native geometry-only blend (mesh=true, deformer=true, all 4 attribute flags=false):
        //    FakeAutoBlend simulates Cubism overwriting opacity/drawOrder/multiplyColor/screenColor,
        //    and executor MUST restore every disabled attribute on both Drawable and Deformer.
        host.selector.setItems(List.of(host.selectable, host.rotationDeformerSource));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                true,
                                false,
                                false,
                                "ParamAngleX",
                                "ParamAngleY",
                                true,
                                true,
                                true,
                                true,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false,
                                false,
                                false))
                        .status());
        assertEquals(0.77f, meshTopRight.opacity, 1e-4f, "disabled opacity must be preserved on Drawable");
        assertEquals(612, meshTopRight.drawOrder, "disabled drawOrder must be preserved on Drawable");
        assertEquals(0.2f, meshTopRight.multiplyColor.r, 1e-4f, "disabled multiplyColor.r must be preserved");
        assertEquals(0.3f, meshTopRight.multiplyColor.g, 1e-4f, "disabled multiplyColor.g must be preserved");
        assertEquals(0.4f, meshTopRight.multiplyColor.b, 1e-4f, "disabled multiplyColor.b must be preserved");
        assertEquals(0.9f, meshTopRight.multiplyColor.a, 1e-4f, "disabled multiplyColor.a must be preserved");
        assertEquals(0.11f, meshTopRight.screenColor.r, 1e-4f, "disabled screenColor.r must be preserved");
        assertEquals(0.22f, meshTopRight.screenColor.g, 1e-4f, "disabled screenColor.g must be preserved");
        assertEquals(0.33f, meshTopRight.screenColor.b, 1e-4f, "disabled screenColor.b must be preserved");
        assertEquals(0.8f, meshTopRight.screenColor.a, 1e-4f, "disabled screenColor.a must be preserved");

        assertEquals(0.66f, defTopRight.opacity, 1e-4f, "disabled opacity must be preserved on Deformer");
        assertEquals(0.5f, defTopRight.multiplyColor.r, 1e-4f, "disabled multiplyColor must be preserved on Deformer");
        assertEquals(0.75f, defTopRight.multiplyColor.a, 1e-4f);
        assertEquals(0.15f, defTopRight.screenColor.r, 1e-4f, "disabled screenColor must be preserved on Deformer");
        assertEquals(0.65f, defTopRight.screenColor.a, 1e-4f);

        // 2. Color-only synthesis (blendMultiplyColor=true, blendScreenColor=true; geometry/opacity/drawOrder=false):
        //    Configure center=(0,0), right=(30,0), top=(0,30) colors so topRight=(30,30) synthesizes and clamps [0,1].
        FakeForm center = host.cornerForm(0f, 0f);
        FakeForm right = host.cornerForm(30f, 0f);
        FakeForm top = host.cornerForm(0f, 30f);
        center.multiplyColor.set(0.5f, 0.5f, 0.2f);
        center.multiplyColor.a = 0.8f;
        right.multiplyColor.set(0.8f, 0.9f, 0.1f);
        right.multiplyColor.a = 0.9f;
        top.multiplyColor.set(0.4f, 0.9f, 0.0f);
        top.multiplyColor.a = 1.0f;
        // Expected topRight multiplyColor = right + top - center = (0.7, clamp(1.3)=1.0, clamp(-0.1)=0.0,
        // clamp(1.1)=1.0)
        center.screenColor.set(0.1f, 0.2f, 0.3f);
        center.screenColor.a = 0.5f;
        right.screenColor.set(0.25f, 0.3f, 0.4f);
        right.screenColor.a = 0.6f;
        top.screenColor.set(0.15f, 0.4f, 0.5f);
        top.screenColor.a = 0.7f;
        // Expected topRight screenColor = right + top - center = (0.3, 0.5, 0.6, 0.8)

        int autoBlendCallsBefore = host.autoBlendCalls;
        host.selector.setItems(List.of(host.selectable));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                false,
                                false,
                                false,
                                false,
                                "ParamAngleX",
                                "ParamAngleY",
                                false,
                                true,
                                false,
                                false,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false,
                                true,
                                true))
                        .status());
        assertEquals(
                autoBlendCallsBefore, host.autoBlendCalls, "color-only blend must not invoke native geometry blend");
        assertEquals(0.7f, meshTopRight.multiplyColor.r, 1e-4f);
        assertEquals(1.0f, meshTopRight.multiplyColor.g, 1e-4f);
        assertEquals(0.0f, meshTopRight.multiplyColor.b, 1e-4f);
        assertEquals(1.0f, meshTopRight.multiplyColor.a, 1e-4f);
        assertEquals(0.3f, meshTopRight.screenColor.r, 1e-4f);
        assertEquals(0.5f, meshTopRight.screenColor.g, 1e-4f);
        assertEquals(0.6f, meshTopRight.screenColor.b, 1e-4f);
        assertEquals(0.8f, meshTopRight.screenColor.a, 1e-4f);
        // Opacity and drawOrder remain untouched.
        assertEquals(0.77f, meshTopRight.opacity, 1e-4f);
        assertEquals(612, meshTopRight.drawOrder);

        // Single native Undo restores original colors.
        host.undoManager.undo();
        assertEquals(0.2f, meshTopRight.multiplyColor.r, 1e-4f);
        assertEquals(0.11f, meshTopRight.screenColor.r, 1e-4f);
    }

    @Test
    void autoBlend4CornerFiltersNonGeometryTargetsAndLeavesGlueUntouched() {
        FakeModelingHost host = new FakeModelingHost();
        host.configure2DCornerGrid();
        host.configure2DCornerGridForDeformer(host.rotationDeformerSource, host.paramAngleX, host.paramAngleY, 0f, 0f);
        FakeOffscreenPartSource part = new FakeOffscreenPartSource("Part_Blend", false);
        host.configure2DCornerGridForPart(part, host.paramAngleX, host.paramAngleY, 0f, 0f);
        FakeAliasSource alias = new FakeAliasSource("Alias_Blend");
        host.configure2DCornerGridForAlias(alias, host.paramAngleX, host.paramAngleY, 0f, 0f);
        FakeGlueSource glue = new FakeGlueSource("Glue_Blend");
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Mixed selection containing ArtMesh, Deformer, Part, Alias, and Glue:
        // blendMesh=true, blendDeformer=true, blendOpacity=true, blendDrawOrder=true
        // Native applyAutoBlend4Corner MUST receive ONLY ArtMesh and Deformer (never Part, Alias, or Glue).
        host.selector.setItems(List.of(host.selectable, host.rotationDeformerSource, part, alias, glue));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true,
                                true,
                                true,
                                true,
                                "ParamAngleX",
                                "ParamAngleY",
                                false,
                                true,
                                false,
                                false,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false,
                                false,
                                false))
                        .status());
        assertEquals(List.of(host.selectable, host.rotationDeformerSource), host.lastAutoBlendTargets);
        assertEquals(0, part.geometryBlendGeneration, "Part must never be passed to native geometry blend");
        assertEquals(0, alias.geometryBlendGeneration, "Alias must never be passed to native geometry blend");
        assertEquals(0, glue.geometryBlendGeneration, "Glue must never be passed to native geometry blend");

        // Attribute synthesis still updated Part and Alias topRight=(30,30):
        // opacity = 0.8 + 0.7 - 0.5 = 1.0; drawOrder = 540 + 520 - 500 = 560
        FakePartForm partTopRight = (FakePartForm) part.genericKeyformsByGuid.get("30.0,30.0");
        FakeAliasForm aliasTopRight = (FakeAliasForm) alias.genericKeyformsByGuid.get("30.0,30.0");
        assertEquals(1.0f, partTopRight.opacity, 1e-4f);
        assertEquals(560, partTopRight.drawOrder);
        assertEquals(1.0f, aliasTopRight.opacity, 1e-4f);
        assertEquals(560, aliasTopRight.drawOrder);

        // Glue-only selection fails closed with INVALID_STATE (nothing blendable).
        host.selector.setItems(List.of(glue));
        int callsBefore = host.autoBlendCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                true, true, true, true, "ParamAngleX", "ParamAngleY", true, true, true, true))
                        .status());
        assertEquals(callsBefore, host.autoBlendCalls);
        assertEquals(0, glue.geometryBlendGeneration);
    }

    @Test
    void autoBlend4CornerSynthesizesPartAndAliasAttributesAcrossVersionBoundaries() {
        FakeModelingHost host = new FakeModelingHost();
        FakeOffscreenPartSource part = new FakeOffscreenPartSource("Part_Ver", false);
        host.configure2DCornerGridForPart(part, host.paramAngleX, host.paramAngleY, 0f, 0f);
        FakeAliasSource alias = new FakeAliasSource("Alias_Ver");
        host.configure2DCornerGridForAlias(alias, host.paramAngleX, host.paramAngleY, 0f, 0f);

        // On 5.0.00: Part supports drawOrder synthesis (5.0.00+), but NOT opacity/color (5.3.00+).
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.00");
        host.selector.setItems(List.of(part));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter50
                        .execute(new EditorAutoBlend4CornerRequest(
                                false,
                                false,
                                false,
                                true,
                                "ParamAngleX",
                                "ParamAngleY",
                                false,
                                true,
                                false,
                                false,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false,
                                false,
                                false))
                        .status());
        FakePartForm partTopRight = (FakePartForm) part.genericKeyformsByGuid.get("30.0,30.0");
        assertEquals(560, partTopRight.drawOrder, "Part drawOrder synthesis must work on 5.0.00");
        host.undoManager.undo();
        assertEquals(500, partTopRight.drawOrder);

        // On 5.0.00: Part opacity-only fails closed (INVALID_STATE) because CPartForm.getOpacity is 5.3.00+.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter50
                        .execute(new EditorAutoBlend4CornerRequest(
                                false, false, true, false, "ParamAngleX", "ParamAngleY", true, true, true, true))
                        .status());

        // On 5.0.00: Alias fails closed (INVALID_STATE) because CAliasSource/CAliasForm are 5.3.00+.
        host.selector.setItems(List.of(alias));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter50
                        .execute(new EditorAutoBlend4CornerRequest(
                                false, false, true, true, "ParamAngleX", "ParamAngleY", true, true, true, true))
                        .status());

        // On 5.3.05: Alias supports all 4 attributes (opacity, drawOrder, multiplyColor, screenColor) + Undo.
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        FakeAliasForm aliasCenter = (FakeAliasForm) alias.genericKeyformsByGuid.get("0.0,0.0");
        FakeAliasForm aliasRight = (FakeAliasForm) alias.genericKeyformsByGuid.get("30.0,0.0");
        FakeAliasForm aliasTop = (FakeAliasForm) alias.genericKeyformsByGuid.get("0.0,30.0");
        aliasCenter.multiplyColor.set(0.4f, 0.4f, 0.4f);
        aliasRight.multiplyColor.set(0.6f, 0.5f, 0.4f);
        aliasTop.multiplyColor.set(0.5f, 0.7f, 0.6f);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAutoBlend4CornerRequest(
                                false,
                                false,
                                true,
                                true,
                                "ParamAngleX",
                                "ParamAngleY",
                                false,
                                true,
                                false,
                                false,
                                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                                false,
                                false,
                                true,
                                false))
                        .status());
        FakeAliasForm aliasTopRight = (FakeAliasForm) alias.genericKeyformsByGuid.get("30.0,30.0");
        assertEquals(1.0f, aliasTopRight.opacity, 1e-4f);
        assertEquals(560, aliasTopRight.drawOrder);
        assertEquals(0.7f, aliasTopRight.multiplyColor.r, 1e-4f);
        assertEquals(0.8f, aliasTopRight.multiplyColor.g, 1e-4f);
        assertEquals(0.6f, aliasTopRight.multiplyColor.b, 1e-4f);
        host.undoManager.undo();
        assertEquals(500, aliasTopRight.drawOrder);
        assertEquals(1.0f, aliasTopRight.multiplyColor.r, 1e-4f);
    }

    @Test
    void addParameterForRotationDeformerMapsRuntimeInstancesFiltersMixedSelectionAndGuardsEmpty() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        FakeWarpDeformer warpDeformer = new FakeWarpDeformer(host.document);

        // Non-rotation selection returns INVALID_STATE without opening an Undo transaction.
        host.selector.setItems(List.of(host.selectable, host.artPath, warpDeformer));
        int beginCallsBefore = host.editMode.beginEditCalls;
        int dirtyBefore = host.document.dirtyCount;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 30.0f, 0))
                        .status());
        assertEquals(beginCallsBefore, host.editMode.beginEditCalls, "no edit transaction should open");
        assertEquals(dirtyBefore, host.document.dirtyCount, "document should not be marked dirty");

        // Mixed selection filters out non-rotation objects and binds only the rotation deformer.
        host.selector.setItems(List.of(host.selectable, warpDeformer, host.rotationDeformerSource, host.artPath));
        ((FakeRotationDeformerForm) host.rotationDeformerSource.currentKeyform).angle = 10.0f;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 45.0f, 1))
                        .status());
        assertEquals(1, host.keyformUtilsAddKeyCalls);
        assertEquals(1, host.lastAddedParameterIndex);
        FakeParameter created = host.document.getParameterSourceSet().get(new FakeId("ParamArmRot"));
        assertNotNull(created);
        assertEquals("ArmRot", created.name);
        assertTrue(host.rotationDeformerSource.keyformGrid().containsParameter(created.getGuid()));
        assertEquals(beginCallsBefore + 1, host.editMode.beginEditCalls);
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);
    }

    @Test
    void addParameterForRotationDeformerCreatesCustomParamClampsIndexBindsMultipleAndRollsBack() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.00");

        // Second selected rotation deformer with a distinct initial angle.
        FakeRotationDeformerSource secondSource = new FakeRotationDeformerSource("rot-deformer-2");
        FakeRotationDeformer secondInstance = new FakeRotationDeformer("rot-deformer-2", secondSource);
        host.model.registerRotationDeformer(secondSource.deformerGuid, secondInstance);
        ((FakeRotationDeformerForm) host.rotationDeformerSource.currentKeyform).angle = 15.0f;
        ((FakeRotationDeformerForm) secondSource.currentKeyform).angle = -10.0f;

        // Multi-selection + out-of-bounds insertIndex clamps to end of rootParameterGroup.
        int initialParamCount =
                host.document.getRootParameterGroup().getChildren().size();
        host.selector.setItems(List.of(host.rotationDeformerSource, secondSource));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest(
                                "Custom Arm", "ParamCustomArm", 30.0f, 999))
                        .status());
        assertEquals(initialParamCount, host.lastAddedParameterIndex);
        FakeParameter param = host.document.getParameterSourceSet().get(new FakeId("ParamCustomArm"));
        assertNotNull(param);
        assertEquals("ParamCustomArm", param.getId().getIdString());
        assertEquals("Custom Arm", param.name);
        assertEquals(-30.0f, param.getMinValue(), 1e-4f);
        assertEquals(30.0f, param.getMaxValue(), 1e-4f);
        assertEquals(0.0f, param.getDefaultValue(), 1e-4f);
        assertEquals(FakeParameterType.NORMAL, param.type);
        assertEquals(param, host.document.getRootParameterGroup().getChildren().get(initialParamCount));
        assertEquals(2, host.keyformUtilsAddKeyCalls);
        assertEquals(1, host.setupCalls);

        // Verify three-point angles (currentAngle - paramValue) on both selected rotation deformers.
        assertEquals(45.0f, rotationAngleFor(host.rotationDeformerSource, param.getGuid(), -30.0f), 1e-4f);
        assertEquals(15.0f, rotationAngleFor(host.rotationDeformerSource, param.getGuid(), 0.0f), 1e-4f);
        assertEquals(-15.0f, rotationAngleFor(host.rotationDeformerSource, param.getGuid(), 30.0f), 1e-4f);
        assertEquals(20.0f, rotationAngleFor(secondSource, param.getGuid(), -30.0f), 1e-4f);
        assertEquals(-10.0f, rotationAngleFor(secondSource, param.getGuid(), 0.0f), 1e-4f);
        assertEquals(-40.0f, rotationAngleFor(secondSource, param.getGuid(), 30.0f), 1e-4f);

        // Duplicate parameterId returns INVALID_STATE without opening a transaction or mutating the model.
        int beginBefore = host.editMode.beginEditCalls;
        int dirtyBefore = host.document.dirtyCount;
        int undoPosBefore = host.undoManager.pos;
        int countBefore = host.document.getRootParameterGroup().getChildren().size();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest(
                                "Duplicate", "ParamCustomArm", 20.0f, 0))
                        .status());
        assertEquals(beginBefore, host.editMode.beginEditCalls);
        assertEquals(dirtyBefore, host.document.dirtyCount);
        assertEquals(undoPosBefore, host.undoManager.pos);
        assertEquals(
                countBefore, host.document.getRootParameterGroup().getChildren().size());

        // 5.0.00 (pre-KeyformUtils) inserts at exact valid index 1 and binds via KeyformGridSource.addKey.
        FakeRotationDeformerSource legacySource = new FakeRotationDeformerSource("rot-deformer-legacy");
        FakeRotationDeformer legacyInstance = new FakeRotationDeformer("rot-deformer-legacy", legacySource);
        host.model.registerRotationDeformer(legacySource.deformerGuid, legacyInstance);
        ((FakeRotationDeformerForm) legacySource.currentKeyform).angle = 5.0f;
        host.selector.setItems(List.of(legacySource));
        int gridAddsBefore = host.gridAddKeyCalls;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter50
                        .execute(new EditorAddParameterForRotationDeformerRequest(
                                "Legacy Rot", "ParamLegacyRot", 20.0f, 1))
                        .status());
        assertEquals(gridAddsBefore + 3, host.gridAddKeyCalls);
        assertEquals(1, host.lastAddedParameterIndex);
        FakeParameter legacyParam = host.document.getParameterSourceSet().get(new FakeId("ParamLegacyRot"));
        assertNotNull(legacyParam);
        assertEquals(
                legacyParam, host.document.getRootParameterGroup().getChildren().get(1));
        assertEquals(25.0f, rotationAngleFor(legacySource, legacyParam.getGuid(), -20.0f), 1e-4f);
        assertEquals(5.0f, rotationAngleFor(legacySource, legacyParam.getGuid(), 0.0f), 1e-4f);
        assertEquals(-15.0f, rotationAngleFor(legacySource, legacyParam.getGuid(), 20.0f), 1e-4f);

        // Mid-transaction failure rolls back the entire GroupUndo (parameter + keyform grid).
        FakeRotationDeformerSource rollbackSource = new FakeRotationDeformerSource("rot-deformer-rollback");
        FakeRotationDeformer rollbackInstance = new FakeRotationDeformer("rot-deformer-rollback", rollbackSource);
        host.model.registerRotationDeformer(rollbackSource.deformerGuid, rollbackInstance);
        host.selector.setItems(List.of(rollbackSource));
        int paramsBeforeRollback =
                host.document.getRootParameterGroup().getChildren().size();
        int undoCountBefore = host.undoManager.undoCount;
        host.failOnSetAngle = true;
        try {
            assertEquals(
                    EditorCommandResult.Status.FAILED,
                    adapter53
                            .execute(new EditorAddParameterForRotationDeformerRequest(
                                    "Rollback Param", "ParamRollback", 30.0f, 0))
                            .status());
        } finally {
            host.failOnSetAngle = false;
        }
        assertEquals(undoCountBefore + 1, host.undoManager.undoCount, "partial transaction must roll back");
        assertEquals(
                paramsBeforeRollback,
                host.document.getRootParameterGroup().getChildren().size());
        assertNull(host.document.getParameterSourceSet().get(new FakeId("ParamRollback")));
        assertTrue(rollbackSource.keyformGrid().boundParameters.isEmpty());
        assertTrue(rollbackSource.keyformGrid().keyformsOnGrid.isEmpty());
    }

    private static float rotationAngleFor(
            final FakeRotationDeformerSource source, final FakeParameterGuid paramGuid, final float paramValue) {
        for (FakeKeyformOnGrid kfog : source.keyformGrid().keyformsOnGrid) {
            for (FakeKeyOnParameter kop : kfog.getAccessKey().getKeys()) {
                if (kop.getParameterGuid().equals(paramGuid) && Math.abs(kop.getValue() - paramValue) <= 1e-4f) {
                    return ((FakeRotationDeformerForm) source.getKeyform(kfog.getFormGuid())).angle;
                }
            }
        }
        throw new AssertionError("No rotation keyform found for " + paramGuid.value + " at " + paramValue);
    }

    @Test
    void editMultiKeySupportsAllFiveTargetTypesModesColorsKeyFiltersAndRollback() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        VerifiedEditorCommandAdapter adapter52 = host.adapter("5.2.03");
        FakeWarpDeformer warpDeformer = new FakeWarpDeformer(host.document);
        FakeOffscreenPartSource offscreenPart = new FakeOffscreenPartSource("part-offscreen", true);
        FakeOffscreenPartSource normalPart = new FakeOffscreenPartSource("part-normal", false);
        FakeGlueSource glue = new FakeGlueSource("glue-1");

        // Unsupported targets only (non-offscreen part + glue) return INVALID_STATE without opening a transaction.
        host.selector.setItems(List.of(normalPart, glue));
        int beginCallsBefore = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.4f), Optional.of(300)))
                        .status());
        assertEquals(beginCallsBefore, host.editMode.beginEditCalls, "unsupported-only selection must not beginEdit");

        // On 5.2.03 (pre-5.3.00), offscreenPart is not supported when offscreen part selectors are absent.
        host.selector.setItems(List.of(offscreenPart));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter52
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.4f), Optional.of(300)))
                        .status());

        // On 5.3.05, all 5 native target types (ArtMesh, ArtPath, WarpDeformer, RotationDeformer, offscreen Part)
        // are edited, while non-offscreen Part and Glue are skipped.
        host.form.opacity = 1.0f;
        host.form.drawOrder = 500;
        host.artPathForm.opacity = 0.9f;
        host.artPathForm.drawOrder = 510;
        warpDeformer.deformerForm.opacity = 0.8f;
        host.rotationDeformerSource.deformerForm.opacity = 0.7f;
        offscreenPart.partForm.opacity = 0.6f;
        offscreenPart.partForm.drawOrder = 520;
        normalPart.partForm.opacity = 0.5f;
        normalPart.partForm.drawOrder = 530;

        host.selector.setItems(List.of(
                host.selectable,
                host.artPath,
                warpDeformer,
                host.rotationDeformerSource,
                offscreenPart,
                normalPart,
                glue));
        int dirtyBefore = host.document.dirtyCount;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(
                                Optional.of(0.6f),
                                Optional.of(410),
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                Optional.of(new EditorEditMultiKeyRequest.MultiKeyColor(0.5f, 0.25f, 0.75f)),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                Optional.of(new EditorEditMultiKeyRequest.MultiKeyColor(0.1f, 0.2f, 0.3f)),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                List.of(),
                                List.of(),
                                EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS))
                        .status());
        assertEquals(0.6f, host.form.opacity, 1e-4f);
        assertEquals(410, host.form.drawOrder);
        assertEquals(0.5f, host.form.multiplyColor.r, 1e-4f);
        assertEquals(0.2f, host.form.screenColor.g, 1e-4f);
        assertEquals(0.6f, host.artPathForm.opacity, 1e-4f);
        assertEquals(410, host.artPathForm.drawOrder);
        assertEquals(0.6f, warpDeformer.deformerForm.opacity, 1e-4f);
        assertEquals(0.5f, warpDeformer.deformerForm.multiplyColor.r, 1e-4f);
        assertEquals(0.6f, host.rotationDeformerSource.deformerForm.opacity, 1e-4f);
        assertEquals(0.6f, offscreenPart.partForm.opacity, 1e-4f);
        assertEquals(410, offscreenPart.partForm.drawOrder);
        assertEquals(0.5f, offscreenPart.partForm.multiplyColor.r, 1e-4f);
        // Non-offscreen part must remain untouched.
        assertEquals(0.5f, normalPart.partForm.opacity, 1e-4f);
        assertEquals(530, normalPart.partForm.drawOrder);
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);

        // Undo/Redo round-trip restores all 5 target types.
        host.undoManager.undo();
        assertEquals(1.0f, host.form.opacity, 1e-4f);
        assertEquals(500, host.form.drawOrder);
        assertEquals(1.0f, host.form.multiplyColor.r, 1e-4f);
        assertEquals(0.8f, warpDeformer.deformerForm.opacity, 1e-4f);
        assertEquals(0.7f, host.rotationDeformerSource.deformerForm.opacity, 1e-4f);
        assertEquals(0.6f, offscreenPart.partForm.opacity, 1e-4f);
        assertEquals(520, offscreenPart.partForm.drawOrder);
        host.undoManager.redo();
        assertEquals(0.6f, host.form.opacity, 1e-4f);
        assertEquals(410, host.form.drawOrder);
        assertEquals(0.6f, warpDeformer.deformerForm.opacity, 1e-4f);
        assertEquals(0.6f, offscreenPart.partForm.opacity, 1e-4f);

        // Relative opacity/drawOrder clamping + MULTIPLY & SCREEN color blending.
        host.form.opacity = 0.8f;
        host.form.drawOrder = 950;
        host.form.multiplyColor.set(0.5f, 0.4f, 0.8f);
        host.form.screenColor.set(0.5f, 0.2f, 0.0f);
        host.selector.setItems(List.of(host.selectable));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(
                                Optional.of(0.5f),
                                Optional.of(100),
                                EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                                EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                                Optional.of(new EditorEditMultiKeyRequest.MultiKeyColor(0.5f, 0.5f, 0.5f)),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.MULTIPLY,
                                Optional.of(new EditorEditMultiKeyRequest.MultiKeyColor(0.5f, 0.5f, 0.25f)),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.SCREEN,
                                List.of(),
                                List.of(),
                                EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS))
                        .status());
        assertEquals(1.0f, host.form.opacity, 1e-4f, "relative opacity must clamp to 1.0");
        assertEquals(1000, host.form.drawOrder, "relative drawOrder must clamp to 1000");
        assertEquals(0.25f, host.form.multiplyColor.r, 1e-4f);
        assertEquals(0.20f, host.form.multiplyColor.g, 1e-4f);
        assertEquals(0.40f, host.form.multiplyColor.b, 1e-4f);
        assertEquals(0.75f, host.form.screenColor.r, 1e-4f);
        assertEquals(0.60f, host.form.screenColor.g, 1e-4f);
        assertEquals(0.25f, host.form.screenColor.b, 1e-4f);

        // Parameter key filtering (normal + blendshape) and UnfilteredKeyScope.CURRENT_KEYFORM.
        FakeForm kfNeg = new FakeForm();
        kfNeg.opacity = 1.0f;
        FakeForm kfPos = new FakeForm();
        kfPos.opacity = 1.0f;
        FakeForm kfMorph = new FakeForm();
        kfMorph.opacity = 1.0f;
        FakeGrid multiGrid = new FakeGrid(Set.of(host.paramAngleX.guid));
        multiGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "kf-neg", new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(host.paramAngleX.guid, -30f)))));
        multiGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "kf-pos", new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(host.paramAngleX.guid, 30f)))));
        host.selectable.keyformsByGuid.put("kf-neg", kfNeg);
        host.selectable.keyformsByGuid.put("kf-pos", kfPos);
        host.selectable.keyformsByGuid.put("kf-morph", kfMorph);
        host.selectable.customGrid = multiGrid;
        host.selectable.customForms = List.of(kfNeg, kfPos, kfMorph);
        host.selectable.morphTargetSet.add(host.paramBlendA.guid, new FakeMorphTarget(1.0f, "kf-morph"));

        // Filtered edit targeting ParamAngleX=30 + ParamBlendA=1.0 touches kfPos and kfMorph, NOT kfNeg.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(
                                Optional.of(0.35f),
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                List.of(new EditorEditMultiKeyRequest.ParameterKeySelection(
                                        "ParamAngleX", List.of(30.0f))),
                                List.of(new EditorEditMultiKeyRequest.ParameterKeySelection(
                                        "ParamBlendA", List.of(1.0f))),
                                EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS))
                        .status());
        assertEquals(1.0f, kfNeg.opacity, 1e-4f, "unmatched normal keyform must remain untouched");
        assertEquals(0.35f, kfPos.opacity, 1e-4f, "matched normal keyform must be updated");
        assertEquals(0.35f, kfMorph.opacity, 1e-4f, "matched blendshape keyform must be updated");

        // UnfilteredKeyScope.CURRENT_KEYFORM updates only the currently active keyform(s).
        host.model.parameterSet.setValue(host.paramAngleX.guid, -30.0f);
        host.model.parameterSet.setValue(host.paramBlendA.guid, 0.0f);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(
                                Optional.of(0.25f),
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                Optional.empty(),
                                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                                List.of(),
                                List.of(),
                                EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM))
                        .status());
        assertEquals(0.25f, kfNeg.opacity, 1e-4f, "current keyform must be updated");
        assertEquals(0.35f, kfPos.opacity, 1e-4f, "inactive keyform must remain untouched");

        // Mid-batch readback failure on 2nd keyform rolls back groupUndo and restores 1st keyform.
        FakeForm firstForm = new FakeForm();
        firstForm.opacity = 0.85f;
        firstForm.drawOrder = 610;
        FakeForm secondForm = new FakeForm();
        secondForm.opacity = 0.95f;
        secondForm.drawOrder = 620;
        secondForm.corruptOpacityReadback = true;
        host.selectable.customForms = List.of(firstForm, secondForm);
        host.selector.setItems(List.of(host.selectable));
        int undosBeforeFailure = host.undoManager.undoCount;
        int undoPosBeforeFailure = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.2f), Optional.of(120)))
                        .status());
        assertEquals(undosBeforeFailure + 1, host.undoManager.undoCount, "partial batch must roll back");
        assertEquals(undoPosBeforeFailure, host.undoManager.pos, "undo position must be restored");
        assertEquals(0.85f, firstForm.opacity, 1e-4f, "1st keyform opacity must be restored on rollback");
        assertEquals(610, firstForm.drawOrder, "1st keyform drawOrder must be restored on rollback");
        assertEquals(0.95f, secondForm.opacity, 1e-4f, "2nd keyform opacity must be restored on rollback");
        assertEquals(620, secondForm.drawOrder, "2nd keyform drawOrder must be restored on rollback");
    }

    @Test
    void editMultiKeyForArtPathProjectsControlPointsAcrossKeysWithSingleUndo() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        var normalSel = List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(30.0f)));
        var morphSel = List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamBlendA", List.of(1.0f)));

        // ArtMesh-only or ArtPath-only selection returns INVALID_STATE without opening a transaction.
        int beginBefore = host.editMode.beginEditCalls;
        host.selector.setItems(List.of(host.selectable));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, List.of()))
                        .status());
        host.selector.setItems(List.of(host.artPath));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, List.of()))
                        .status());
        assertEquals(beginBefore, host.editMode.beginEditCalls, "invalid selection must not beginEdit");

        // Configure ArtPath with original target deformer and two control points (only point 0 selected).
        FakeDeformerGuid originalDeformer = new FakeDeformerGuid("orig-deformer-1");
        host.artPath.drawableTargetDeformerGuid = originalDeformer;
        FakeArtPathPoint srcPt0 = host.artPath.sourcePoints.get(0);
        FakeArtPathPoint srcPt1 = host.artPath.sourcePoints.get(1);
        host.artPath.selection.pointSelector.selectedPoints.clear();
        host.artPath.selection.pointSelector.selectedPoints.add(srcPt0);

        // Remember current parameter values to verify they are restored after projection.
        host.model.parameterSet.setValue(host.paramAngleX.guid, -15.0f);
        host.model.parameterSet.setValue(host.paramBlendA.guid, 0.25f);
        host.selector.setItems(List.of(host.selectable, host.artPath));

        int undoPosBefore = host.undoManager.pos;
        int dirtyBefore = host.document.dirtyCount;
        // addMissingKeys=true, projectSelectedControlPointsOnly=true
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, morphSel, true, true))
                        .status());

        assertEquals(undoPosBefore + 1, host.undoManager.pos, "ArtPath projection must record a single Undo step");
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);
        // Target deformer must be restored to originalDeformer after temporary detach to ROOT.
        assertEquals(originalDeformer, host.artPath.drawableTargetDeformerGuid);
        assertTrue(
                host.artPath.detachedToRootCount >= 1,
                "ArtPath target deformer must be detached to ROOT during projection");
        // Parameter values must be restored.
        assertEquals(-15.0f, host.model.parameterSet.getValue(host.paramAngleX.guid), 1e-4f);
        assertEquals(0.25f, host.model.parameterSet.getValue(host.paramBlendA.guid), 1e-4f);

        // Verify projected normal keyform (saved ParamAngleX=-15 -> target 30 => dx = +45 on selected pt0, untouched
        // pt1).
        FakeForm projectedNormalForm = host.artPath.findNormalKeyform(host.paramAngleX.guid, 30.0f);
        assertNotNull(projectedNormalForm, "missing normal key must have been created");
        assertEquals(45.0f, projectedNormalForm.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(10.0f, projectedNormalForm.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);

        // Verify projected blendshape keyform (saved ParamBlendA=0.25 -> target 1.0 => dy = +3.75 on selected pt0,
        // untouched pt1).
        FakeForm projectedMorphForm = host.artPath.findMorphKeyform(host.paramBlendA.guid, 1.0f);
        assertNotNull(projectedMorphForm, "missing blendshape key must have been created");
        assertEquals(3.75f, projectedMorphForm.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(0.0f, projectedMorphForm.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // Single Undo restores original ArtPath grid, morph targets, and deformer.
        host.undoManager.undo();
        assertEquals(originalDeformer, host.artPath.drawableTargetDeformerGuid);
        assertEquals(1, host.artPath.keyformGrid().keyformsOnGrid.size(), "Undo must revert newly added normal keys");
        assertTrue(
                host.artPath
                        .morphTargetSet
                        .getMorphTargetListForParameter(host.paramBlendA.guid)
                        .isEmpty(),
                "Undo must revert newly added morph keys");

        // Now test projectSelectedControlPointsOnly=false: both control points must be projected (+45).
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, List.of(), true, false))
                        .status());
        FakeForm allPtsForm = host.artPath.findNormalKeyform(host.paramAngleX.guid, 30.0f);
        assertNotNull(allPtsForm);
        assertEquals(45.0f, allPtsForm.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(55.0f, allPtsForm.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
    }

    @Test
    void editMultiKeyForArtPathGroupsSharedParameterTuplesToEvaluateOncePerUniqueTuple() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // Create 3 ArtPaths (A = 3) sharing K = 2 parameter tuples: (ParamAngleX=30) and (ParamBlendA=1.0).
        FakeArtPathSource ap1 = host.artPath;
        FakeArtPathSource ap2 = host.addExtraArtPath("art-path-2");
        FakeArtPathSource ap3 = host.addExtraArtPath("art-path-3");
        FakeDeformerGuid def1 = new FakeDeformerGuid("orig-def-1");
        FakeDeformerGuid def2 = new FakeDeformerGuid("orig-def-2");
        FakeDeformerGuid def3 = new FakeDeformerGuid("orig-def-3");
        ap1.drawableTargetDeformerGuid = def1;
        ap2.drawableTargetDeformerGuid = def2;
        ap3.drawableTargetDeformerGuid = def3;

        host.model.parameterSet.setValue(host.paramAngleX.guid, -15.0f);
        host.model.parameterSet.setValue(host.paramBlendA.guid, 0.25f);
        host.selector.setItems(List.of(host.selectable, ap1, ap2, ap3));

        var normalSel = List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(30.0f)));
        var morphSel = List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamBlendA", List.of(1.0f)));

        int viewUpdatesBefore = FakeViewUpdater.INSTANCE.updateModelCalls.get();
        int meshSamplesBefore = host.meshVertexCollectionCalls;
        int projectorCtorsBefore = FakeMeshProjector.constructorCalls.get();
        int undoPosBefore = host.undoManager.pos;

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, morphSel, true, false))
                        .status());

        // K = 2 unique tuples across A = 3 ArtPaths (6 total keyforms):
        // - ViewUpdater: 1 initial base evaluation + K (2) projection evaluations + 1 finally restore = K + 2.
        // - Reference mesh vertex sampling: 1 baseVerts + K (2) deformedVerts = K + 1.
        // - MeshProjector ctor: strictly K (2), not A * K (6).
        assertEquals(
                2 + 2,
                FakeViewUpdater.INSTANCE.updateModelCalls.get() - viewUpdatesBefore,
                "ViewUpdater must run once per unique tuple (plus initial and finally restore)");
        assertEquals(
                2 + 1,
                host.meshVertexCollectionCalls - meshSamplesBefore,
                "collectReferenceMeshVertices must run once for baseVerts + once per unique tuple");
        assertEquals(
                2,
                FakeMeshProjector.constructorCalls.get() - projectorCtorsBefore,
                "MeshProjector must be constructed strictly K=2 times for A=3 ArtPaths sharing K=2 tuples");
        assertEquals(undoPosBefore + 1, host.undoManager.pos, "all ArtPaths must share a single Undo step");

        // All 3 ArtPaths must have identical projected points and restored deformers.
        for (FakeArtPathSource ap : List.of(ap1, ap2, ap3)) {
            assertTrue(ap.detachedToRootCount >= 1);
            FakeForm normalForm = ap.findNormalKeyform(host.paramAngleX.guid, 30.0f);
            assertNotNull(normalForm);
            assertEquals(45.0f, normalForm.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
            assertEquals(55.0f, normalForm.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);

            FakeForm morphForm = ap.findMorphKeyform(host.paramBlendA.guid, 1.0f);
            assertNotNull(morphForm);
            assertEquals(3.75f, morphForm.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
            assertEquals(3.75f, morphForm.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);
        }
        assertEquals(def1, ap1.drawableTargetDeformerGuid);
        assertEquals(def2, ap2.drawableTargetDeformerGuid);
        assertEquals(def3, ap3.drawableTargetDeformerGuid);
        assertEquals(-15.0f, host.model.parameterSet.getValue(host.paramAngleX.guid), 1e-4f);
        assertEquals(0.25f, host.model.parameterSet.getValue(host.paramBlendA.guid), 1e-4f);

        // Single Undo reverts all 3 ArtPaths.
        host.undoManager.undo();
        for (FakeArtPathSource ap : List.of(ap1, ap2, ap3)) {
            assertEquals(1, ap.keyformGrid().keyformsOnGrid.size());
            assertTrue(ap.morphTargetSet
                    .getMorphTargetListForParameter(host.paramBlendA.guid)
                    .isEmpty());
        }
        assertEquals(def1, ap1.drawableTargetDeformerGuid);
        assertEquals(def2, ap2.drawableTargetDeformerGuid);
        assertEquals(def3, ap3.drawableTargetDeformerGuid);
    }

    @Test
    void editMultiKeyForArtPathHandlesMixedSharedUnsharedSignedZeroAndSelectionFiltering() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        FakeArtPathSource ap1 = host.artPath;
        FakeArtPathSource ap2 = host.addExtraArtPath("art-path-mixed-2");
        FakeArtPathSource ap3 = host.addExtraArtPath("art-path-mixed-3");

        // Configure mixed shared & unshared keyforms with -0.0f vs +0.0f and reversed parameter key order:
        // ap1: {ParamAngleX: -0.0f, ParamAngleY: 15.0f} (shared with ap2) AND {ParamAngleX: 30.0f} (unique)
        FakeGrid grid1 = new FakeGrid(Set.of(host.paramAngleX.guid, host.paramAngleY.guid));
        grid1.owner = ap1;
        FakeForm ap1Shared = ap1.createDefaultArtPathKeyform();
        FakeForm ap1Unique = ap1.createDefaultArtPathKeyform();
        ap1.keyformsByGuid.put("ap1-shared", ap1Shared);
        ap1.keyformsByGuid.put("ap1-unique", ap1Unique);
        grid1.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "ap1-shared",
                new FakeKeyformGridAccessKey(List.of(
                        new FakeKeyOnParameter(host.paramAngleX.guid, -0.0f),
                        new FakeKeyOnParameter(host.paramAngleY.guid, 15.0f)))));
        grid1.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "ap1-unique",
                new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(host.paramAngleX.guid, 30.0f)))));
        ap1.customGrid = grid1;

        // ap2: {ParamAngleY: 15.0f, ParamAngleX: +0.0f} (reversed order + +0.0f, must merge with ap1-shared)
        //      AND morph {ParamBlendA: 1.0f} (shared with ap3)
        FakeGrid grid2 = new FakeGrid(Set.of(host.paramAngleX.guid, host.paramAngleY.guid));
        grid2.owner = ap2;
        FakeForm ap2Shared = ap2.createDefaultArtPathKeyform();
        FakeForm ap2Morph = ap2.createDefaultArtPathKeyform();
        ap2.keyformsByGuid.put("ap2-shared", ap2Shared);
        ap2.keyformsByGuid.put("ap2-morph", ap2Morph);
        grid2.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "ap2-shared",
                new FakeKeyformGridAccessKey(List.of(
                        new FakeKeyOnParameter(host.paramAngleY.guid, 15.0f),
                        new FakeKeyOnParameter(host.paramAngleX.guid, +0.0f)))));
        ap2.customGrid = grid2;
        ap2.morphTargetSet.add(host.paramBlendA.guid, new FakeMorphTarget(1.0f, "ap2-morph"));

        // ap3: morph {ParamBlendA: 1.0f} (shared with ap2) AND {ParamAngleX: -30.0f} (unique)
        FakeGrid grid3 = new FakeGrid(Set.of(host.paramAngleX.guid));
        grid3.owner = ap3;
        FakeForm ap3Unique = ap3.createDefaultArtPathKeyform();
        FakeForm ap3Morph = ap3.createDefaultArtPathKeyform();
        ap3.keyformsByGuid.put("ap3-unique", ap3Unique);
        ap3.keyformsByGuid.put("ap3-morph", ap3Morph);
        grid3.keyformsOnGrid.add(new FakeKeyformOnGrid(
                "ap3-unique",
                new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(host.paramAngleX.guid, -30.0f)))));
        ap3.customGrid = grid3;
        ap3.morphTargetSet.add(host.paramBlendA.guid, new FakeMorphTarget(1.0f, "ap3-morph"));

        // Select different control points on ap1 (pt0 only) vs ap2 (pt1 only) vs ap3 (none -> all points).
        ap1.selection.pointSelector.selectedPoints.clear();
        ap1.selection.pointSelector.selectedPoints.add(ap1.sourcePoints.get(0));
        ap2.selection.pointSelector.selectedPoints.clear();
        ap2.selection.pointSelector.selectedPoints.add(ap2.sourcePoints.get(1));
        ap3.selection.pointSelector.selectedPoints.clear();

        // Saved baseline: ParamAngleX = -10, ParamAngleY = 5, ParamBlendA = 0.2 -> base (dx=-10, dy=0.2*5 + 5*2 = 11).
        host.model.parameterSet.setValue(host.paramAngleX.guid, -10.0f);
        host.model.parameterSet.setValue(host.paramAngleY.guid, 5.0f);
        host.model.parameterSet.setValue(host.paramBlendA.guid, 0.2f);
        host.selector.setItems(List.of(host.selectable, ap1, ap2, ap3));

        var normalSel = List.of(
                new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(-30.0f, 0.0f, 30.0f)),
                new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleY", List.of(15.0f)));
        var morphSel = List.of(new EditorEditMultiKeyRequest.ParameterKeySelection("ParamBlendA", List.of(1.0f)));

        int viewUpdatesBefore = FakeViewUpdater.INSTANCE.updateModelCalls.get();
        int meshSamplesBefore = host.meshVertexCollectionCalls;
        int projectorCtorsBefore = FakeMeshProjector.constructorCalls.get();

        // 6 total keyforms across 3 ArtPaths -> K = 4 unique canonical tuples:
        // 1) (ParamAngleX=0, ParamAngleY=15) shared by ap1 & ap2
        // 2) (ParamAngleX=30) unique to ap1
        // 3) (ParamBlendA=1.0) shared by ap2 & ap3
        // 4) (ParamAngleX=-30) unique to ap3
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(normalSel, morphSel, false, true))
                        .status());

        assertEquals(4 + 2, FakeViewUpdater.INSTANCE.updateModelCalls.get() - viewUpdatesBefore);
        assertEquals(4 + 1, host.meshVertexCollectionCalls - meshSamplesBefore);
        assertEquals(4, FakeMeshProjector.constructorCalls.get() - projectorCtorsBefore);

        // Tuple (ParamAngleX=0, ParamAngleY=15): target (0, 30) - base (-10, 11) => delta (+10, +19)
        // ap1 has only pt0 selected: pt0 -> (10, 19), pt1 untouched -> (10, 0)
        assertEquals(10.0f, ap1Shared.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(19.0f, ap1Shared.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(10.0f, ap1Shared.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(0.0f, ap1Shared.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // ap2 has only pt1 selected: pt0 untouched -> (0, 0), pt1 -> (20, 19)
        assertEquals(0.0f, ap2Shared.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(0.0f, ap2Shared.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(20.0f, ap2Shared.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(19.0f, ap2Shared.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // Tuple (ParamAngleX=30): target (30, 0) - base (-10, 11) => delta (+40, -11)
        assertEquals(40.0f, ap1Unique.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-11.0f, ap1Unique.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(10.0f, ap1Unique.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(0.0f, ap1Unique.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // Tuple (ParamBlendA=1.0): target (0, 5) - base (-10, 11) => delta (+10, -6)
        assertEquals(0.0f, ap2Morph.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(0.0f, ap2Morph.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(20.0f, ap2Morph.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-6.0f, ap2Morph.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // ap3 has empty selection -> all control points projected
        assertEquals(10.0f, ap3Morph.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-6.0f, ap3Morph.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(20.0f, ap3Morph.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-6.0f, ap3Morph.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);

        // Tuple (ParamAngleX=-30): target (-30, 0) - base (-10, 11) => delta (-20, -11)
        assertEquals(-20.0f, ap3Unique.artPathPoints.get(0).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-11.0f, ap3Unique.artPathPoints.get(0).sourcePoint.curvePosition.y, 1e-4f);
        assertEquals(-10.0f, ap3Unique.artPathPoints.get(1).sourcePoint.curvePosition.x, 1e-4f);
        assertEquals(-11.0f, ap3Unique.artPathPoints.get(1).sourcePoint.curvePosition.y, 1e-4f);
    }

    @Test
    void animationEffectCommandsExecuteVersionGateGuardActiveEditAndRollBack() {
        FakeAnimationHost host = new FakeAnimationHost();
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.00");
        VerifiedEditorCommandAdapter adapter52 = host.adapter("5.2.03");
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // FADE_SETTING & REFLECT_FADE are version-gated to 5.3.00+ (UNSUPPORTED_VERSION on 5.0.00-5.2.03).
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter50.execute(new EditorFadeSettingRequest(150, 300)).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter50.execute(new EditorReflectFadeRequest(true, true)).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter52.execute(new EditorFadeSettingRequest(200, 400)).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                adapter52.execute(new EditorReflectFadeRequest(true, false)).status());
        assertEquals(0, host.sceneDoc.dirtyCount, "unsupported version must not mark scene dirty");
        assertEquals(0, host.undoManager.pos, "unsupported version must not push undo");

        // FADE_SETTING (SCENE scope) executes on 5.3.05, supports -1 inherit, marks dirty/repaints, Undo/Redo.
        final int dirtyBeforeFadeSetting = host.sceneDoc.dirtyCount;
        final int repaintBeforeFadeSetting = host.updateManager.repaintCount;
        final int undoPosBeforeFadeSetting = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(new EditorFadeSettingRequest(250, 500)).status());
        assertEquals(250, host.movieInfo.fadeIn);
        assertEquals(500, host.movieInfo.fadeOut);
        assertEquals(dirtyBeforeFadeSetting + 1, host.sceneDoc.dirtyCount, "fadeSetting must mark scene dirty");
        assertEquals(
                repaintBeforeFadeSetting + 1, host.updateManager.repaintCount, "fadeSetting must repaint timeline");
        assertEquals(undoPosBeforeFadeSetting + 1, host.undoManager.pos, "fadeSetting must register native undo");

        // Undo/Redo round-trip on FADE_SETTING (SCENE).
        host.undoManager.undo();
        assertEquals(0, host.movieInfo.fadeIn);
        assertEquals(0, host.movieInfo.fadeOut);
        host.undoManager.redo();
        assertEquals(250, host.movieInfo.fadeIn);
        assertEquals(500, host.movieInfo.fadeOut);

        // -1 (INHERIT_MILLIS) is accepted on SCENE scope.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                EditorFadeSettingRequest.INHERIT_MILLIS, 500, EditorFadeSettingRequest.FadeScope.SCENE))
                        .status());
        assertEquals(-1, host.movieInfo.fadeIn);
        assertEquals(500, host.movieInfo.fadeOut);
        host.undoManager.undo();
        assertEquals(250, host.movieInfo.fadeIn);
        assertEquals(500, host.movieInfo.fadeOut);

        // FADE_SETTING (SELECTED_PARAMETERS): requires single selected track and non-empty editable selected attrs.
        host.editMode.selector.selectedGuids.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                120, 240, EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        host.editMode.selector.selectedGuids.addAll(List.of(host.modelTrackA.getGuid(), host.modelTrackB.getGuid()));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                120, 240, EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        host.editMode.selector.selectedGuids.clear();
        host.editMode.selector.selectedGuids.add(host.modelTrackA.getGuid());
        host.sceneSource.timelineInfo.activeTrack = host.modelTrackA;
        host.sceneSource.timelineInfo.selectedAttrs.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                120, 240, EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        host.sceneSource.timelineInfo.selectedAttrs.addAll(
                List.of(host.modelTrackA.mouthOpenAttr, host.modelTrackA.readOnlyAttr));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                120,
                                EditorFadeSettingRequest.INHERIT_MILLIS,
                                EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        assertEquals(120, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(-1, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(null, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(null, host.modelTrackA.readOnlyAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        host.undoManager.undo();
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        host.undoManager.redo();
        assertEquals(120, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));

        // FADE_SETTING (ALL_TRACK_PARAMETERS): writes all editable attrs on single selected model track.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                333, 444, EditorFadeSettingRequest.FadeScope.ALL_TRACK_PARAMETERS))
                        .status());
        assertEquals(333, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(444, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(333, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(444, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(null, host.modelTrackA.readOnlyAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(null, host.modelTrackB.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));

        // Negative & regression guard: non-scene view context or raw FakeSceneDoc must fail closed with INVALID_STATE.
        host.app.viewContext = new Object();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorFadeSettingRequest(100, 100)).status());
        host.app.viewContext = host.sceneDoc;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorFadeSettingRequest(100, 100)).status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());
        host.app.viewContext = host.sceneView;

        // REFLECT_FADE (CUB3-4178): 0 selected, >1 selected, or non-Live2D-model track selected -> INVALID_STATE.
        host.editMode.selector.selectedGuids.clear();
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());
        host.editMode.selector.selectedGuids.addAll(List.of(host.modelTrackA.getGuid(), host.modelTrackB.getGuid()));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());
        host.editMode.selector.selectedGuids.clear();
        host.editMode.selector.selectedGuids.add(host.audioTrack.getGuid());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());

        // REFLECT_FADE across scenes: syncs CMvMovieInfo + CAttrId-matched editable attrs on matching model tracks.
        host.editMode.selector.selectedGuids.clear();
        host.editMode.selector.selectedGuids.add(host.modelTrackA.getGuid());
        final int target1DirtyBefore = host.targetScene1.sceneDoc.dirtyCount;
        final int target2DirtyBefore = host.targetScene2.sceneDoc.dirtyCount;
        final int target1UndoBefore = host.targetScene1.undoManager.pos;
        final int target2UndoBefore = host.targetScene2.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());
        assertEquals(250, host.targetScene1.movieInfo.fadeIn);
        assertEquals(500, host.targetScene1.movieInfo.fadeOut);
        assertEquals(250, host.targetScene2.movieInfo.fadeIn);
        assertEquals(500, host.targetScene2.movieInfo.fadeOut);
        assertEquals(333, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(444, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(333, host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(444, host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(
                null,
                host.targetScene1.modelTrackA.readOnlyAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN),
                "read-only target attr must remain untouched");
        assertEquals(
                null,
                host.targetScene1.modelTrackB.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN),
                "non-matching model track in target scene must remain untouched");
        assertEquals(
                null,
                host.modelTrackB.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN),
                "non-selected model track in source scene must remain untouched");
        assertEquals(target1DirtyBefore + 1, host.targetScene1.sceneDoc.dirtyCount);
        assertEquals(target2DirtyBefore + 1, host.targetScene2.sceneDoc.dirtyCount);
        assertEquals(target1UndoBefore + 1, host.targetScene1.undoManager.pos);
        assertEquals(target2UndoBefore + 1, host.targetScene2.undoManager.pos);

        // Undo/Redo round-trip on target scenes after REFLECT_FADE.
        host.targetScene1.undoManager.undo();
        assertEquals(10, host.targetScene1.movieInfo.fadeIn);
        assertEquals(20, host.targetScene1.movieInfo.fadeOut);
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        host.targetScene1.undoManager.redo();
        assertEquals(250, host.targetScene1.movieInfo.fadeIn);
        assertEquals(500, host.targetScene1.movieInfo.fadeOut);
        assertEquals(333, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));

        // Partial reflectFade (fade-in only) with explicit targetSceneNames & sourceModelTrackName (no UI selection).
        host.editMode.selector.selectedGuids.clear();
        host.movieInfo.fadeIn = 120;
        host.movieInfo.fadeOut = 999;
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, 77);
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, 88);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorReflectFadeRequest(true, false, Optional.of("HeroModel"), List.of("Scene2")))
                        .status());
        assertEquals(120, host.targetScene1.movieInfo.fadeIn);
        assertEquals(500, host.targetScene1.movieInfo.fadeOut);
        assertEquals(77, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(444, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(250, host.targetScene2.movieInfo.fadeIn, "unselected target scene Scene3 must remain untouched");
        assertEquals(333, host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));

        // Unknown targetSceneName returns INVALID_STATE.
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorReflectFadeRequest(
                                true, true, Optional.of("HeroModel"), List.of("NoSuchScene")))
                        .status());

        // Pre-flight isEditing check on ANY target scene returns INVALID_STATE without mutating Scene2.
        host.targetScene2.editMode.editing = true;
        final int scene1FadeBeforePreFlight = host.targetScene1.movieInfo.fadeIn;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorReflectFadeRequest(true, true, Optional.of("HeroModel"), List.of()))
                        .status());
        assertEquals(scene1FadeBeforePreFlight, host.targetScene1.movieInfo.fadeIn);
        host.targetScene2.editMode.editing = false;

        // Atomic multi-scene rollback: failure on Scene3 rolls back BOTH Scene3 and already-committed Scene2.
        host.movieInfo.fadeIn = 600;
        host.movieInfo.fadeOut = 700;
        final int s1UndoBeforeFail = host.targetScene1.undoManager.pos;
        final int s2UndoBeforeFail = host.targetScene2.undoManager.pos;
        final int s1FadeInBeforeFail = host.targetScene1.movieInfo.fadeIn;
        final int s2FadeInBeforeFail = host.targetScene2.movieInfo.fadeIn;
        host.targetScene2.failOnSetFadeOut = true;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorReflectFadeRequest(true, true, Optional.of("HeroModel"), List.of()))
                        .status());
        host.targetScene2.failOnSetFadeOut = false;
        assertEquals(s1UndoBeforeFail, host.targetScene1.undoManager.pos, "Scene2 undo pos must roll back");
        assertEquals(s2UndoBeforeFail, host.targetScene2.undoManager.pos, "Scene3 undo pos must roll back");
        assertEquals(s1FadeInBeforeFail, host.targetScene1.movieInfo.fadeIn, "Scene2 fadeIn must roll back");
        assertEquals(s2FadeInBeforeFail, host.targetScene2.movieInfo.fadeIn, "Scene3 fadeIn must roll back");

        // Restore selection for subsequent tests.
        host.editMode.selector.selectedGuids.add(host.modelTrackA.getGuid());

        // Active edit returns INVALID_STATE.
        host.editMode.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53.execute(new EditorFadeSettingRequest(100, 100)).status());
        host.editMode.editing = false;

        // LIPSYNC executes on 5.2.03 and 5.3.05 and modifies ONLY the matching model track.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter52
                        .execute(new EditorLipSyncRequest("HeroModel", true, false))
                        .status());
        assertTrue(host.modelTrackA.lipSync.invert);
        assertFalse(host.modelTrackA.lipSync.relative);
        assertFalse(host.modelTrackB.lipSync.invert, "other model track must remain untouched");
        assertFalse(host.modelTrackB.lipSync.relative, "other model track must remain untouched");

        // Optional parameterIds binding with readback verification.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorLipSyncRequest(
                                "HeroModel", false, true, List.of("ParamMouthOpenY", "ParamMouthForm")))
                        .status());
        assertFalse(host.modelTrackA.lipSync.invert);
        assertTrue(host.modelTrackA.lipSync.relative);
        assertEquals(
                List.of("live2dParam_ParamMouthOpenY", "live2dParam_ParamMouthForm"),
                host.modelTrackA.lipSync.getEffectParameterAttrIds().stream()
                        .map(id -> ((FakeAttrId) id).getIdString())
                        .toList());
        assertTrue(host.modelTrackB.lipSync.getEffectParameterAttrIds().isEmpty());

        // LIPSYNC with soundTrackName + effectLevel/lipSyncBase/lipSyncScale/soundLevel + Undo/Redo.
        final int undoPosBeforeFullLipSync = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorLipSyncRequest(
                                "HeroModel",
                                true,
                                false,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.of(75.0),
                                Optional.of(0.25),
                                Optional.of(1.5),
                                Optional.of(0.6)))
                        .status());
        assertEquals(undoPosBeforeFullLipSync + 1, host.undoManager.pos);
        assertTrue(host.modelTrackA.lipSync.invert);
        assertFalse(host.modelTrackA.lipSync.relative);
        assertEquals(host.audioTrack.getGuid(), host.modelTrackA.lipSync.syncTrackGuidValue());
        assertEquals(75.0, (Double) host.modelTrackA.lipSync.effectLevelAttr.getValue(0), 1e-6);
        assertEquals(0.25, (Double) host.modelTrackA.lipSync.lipSyncBaseAttr.getValue(0), 1e-6);
        assertEquals(1.5, (Double) host.modelTrackA.lipSync.lipSyncScaleAttr.getValue(0), 1e-6);
        assertEquals(0.6, (Double) host.modelTrackA.lipSync.soundLevelAttr.getValue(0), 1e-6);

        // Undo restores invert, relative, parameterIds, syncTrackGuid, and all 4 attributes; Redo reapplies.
        host.undoManager.undo();
        assertFalse(host.modelTrackA.lipSync.invert);
        assertTrue(host.modelTrackA.lipSync.relative);
        assertEquals(2, host.modelTrackA.lipSync.getEffectParameterAttrIds().size());
        assertEquals(null, host.modelTrackA.lipSync.syncTrackGuidValue());
        assertEquals(100.0, (Double) host.modelTrackA.lipSync.effectLevelAttr.getValue(0), 1e-6);
        assertEquals(0.0, (Double) host.modelTrackA.lipSync.lipSyncBaseAttr.getValue(0), 1e-6);
        assertEquals(2.0, (Double) host.modelTrackA.lipSync.lipSyncScaleAttr.getValue(0), 1e-6);
        assertEquals(0.0, (Double) host.modelTrackA.lipSync.soundLevelAttr.getValue(0), 1e-6);

        host.undoManager.redo();
        assertTrue(host.modelTrackA.lipSync.invert);
        assertFalse(host.modelTrackA.lipSync.relative);
        assertEquals(1, host.modelTrackA.lipSync.getEffectParameterAttrIds().size());
        assertEquals(host.audioTrack.getGuid(), host.modelTrackA.lipSync.syncTrackGuidValue());
        assertEquals(75.0, (Double) host.modelTrackA.lipSync.effectLevelAttr.getValue(0), 1e-6);
        assertEquals(0.25, (Double) host.modelTrackA.lipSync.lipSyncBaseAttr.getValue(0), 1e-6);
        assertEquals(1.5, (Double) host.modelTrackA.lipSync.lipSyncScaleAttr.getValue(0), 1e-6);
        assertEquals(0.6, (Double) host.modelTrackA.lipSync.soundLevelAttr.getValue(0), 1e-6);

        // Missing or ambiguous sound track returns INVALID_STATE without pushing an empty Undo.
        final int undoPosBeforeBadAudio = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of(),
                                Optional.of("missing.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()))
                        .status());
        host.sceneSource.tracks.add(new FakeAudioTrack("voice.wav", "audio-guid-dup"));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of(),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()))
                        .status());
        host.sceneSource.tracks.remove(host.sceneSource.tracks.size() - 1);
        assertEquals(undoPosBeforeBadAudio, host.undoManager.pos);

        // Invalid parameterId fails validation and rolls back Undo (preserving prior state).
        final int undosBeforeBadParam = host.undoManager.undoCount;
        final int undoPosBeforeBadParam = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamDoesNotExist"),
                                Optional.of("voice.wav"),
                                Optional.of(50.0),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()))
                        .status());
        assertEquals(undosBeforeBadParam + 1, host.undoManager.undoCount);
        assertEquals(undoPosBeforeBadParam, host.undoManager.pos);
        assertTrue(host.modelTrackA.lipSync.invert, "rollback must restore invert");
        assertFalse(host.modelTrackA.lipSync.relative, "rollback must restore relative");
        assertEquals(1, host.modelTrackA.lipSync.getEffectParameterAttrIds().size());
        assertEquals(75.0, (Double) host.modelTrackA.lipSync.effectLevelAttr.getValue(0), 1e-6);

        // Missing track name or non-model track name returns INVALID_STATE without empty Undo.
        final int undoPosBeforeMissing = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorLipSyncRequest("NoSuchModel", true, false))
                        .status());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorLipSyncRequest("voice.wav", true, false))
                        .status());
        assertEquals(undoPosBeforeMissing, host.undoManager.pos);

        // MOC3 track implementing IMotion3Exportable supports LIPSYNC (with parameters), while
        // REFLECT_FADE is strictly Live2D model track (CMvTrack_Live2DModel_Source) per Cubism 5.3 native semantics.
        final FakeMoc3Track moc3Track = new FakeMoc3Track("Moc3Avatar", new FakeLipSync());
        final FakeAnimationHost moc3Host =
                new FakeAnimationHost(List.of(new FakeAudioTrack("voice.wav", "audio-guid-moc3"), moc3Track));
        moc3Host.editMode.selector.selectedGuids.add(moc3Track.getGuid());
        final VerifiedEditorCommandAdapter moc3Adapter = moc3Host.adapter("5.3.05");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                moc3Adapter
                        .execute(new EditorLipSyncRequest("Moc3Avatar", true, false, List.of("ParamMouthOpenY")))
                        .status());
        assertTrue(moc3Track.lipSync.invert);
        assertFalse(moc3Track.lipSync.relative);
        assertEquals(
                List.of("live2dParam_ParamMouthOpenY"),
                moc3Track.lipSync.getEffectParameterAttrIds().stream()
                        .map(id -> ((FakeAttrId) id).getIdString())
                        .toList());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                moc3Adapter.execute(new EditorReflectFadeRequest(true, true)).status());
        FakeAnimationHost.CURRENT = host;

        // Duplicate model track names (ambiguous) return INVALID_STATE without empty Undo.
        host.sceneSource.tracks.add(new FakeModelTrack("HeroModel", new FakeLipSync()));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorLipSyncRequest("HeroModel", true, false))
                        .status());
        assertEquals(undoPosBeforeMissing, host.undoManager.pos);
        host.sceneSource.tracks.remove(host.sceneSource.tracks.size() - 1);

        // REFLECT_FADE with no writable model attributes returns INVALID_STATE without empty Undo.
        final FakeAnimationHost emptyHost =
                new FakeAnimationHost(List.of(new FakeAudioTrack("voice.wav", "audio-guid-empty")));
        final VerifiedEditorCommandAdapter emptyAdapter = emptyHost.adapter("5.3.05");
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                emptyAdapter.execute(new EditorReflectFadeRequest(true, true)).status());
        assertEquals(0, emptyHost.undoManager.pos, "no empty undo record may remain");
        FakeAnimationHost.CURRENT = host;

        // Rollback on failure restores fadeIn/fadeOut and undo position.
        final int prevFadeInBeforeFail = host.movieInfo.fadeIn;
        final int prevFadeOutBeforeFail = host.movieInfo.fadeOut;
        host.failOnSetFadeOut = true;
        int undosBefore = host.undoManager.undoCount;
        int undoPosBeforeFail = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53.execute(new EditorFadeSettingRequest(300, 400)).status());
        host.failOnSetFadeOut = false;
        assertEquals(undosBefore + 1, host.undoManager.undoCount, "partial animation edit must roll back");
        assertEquals(undoPosBeforeFail, host.undoManager.pos, "undo position must be restored after rollback");
        assertEquals(prevFadeInBeforeFail, host.movieInfo.fadeIn, "fadeIn must be restored on rollback");
        assertEquals(prevFadeOutBeforeFail, host.movieInfo.fadeOut, "fadeOut must be restored on rollback");

        // Missing animation slice returns UNAVAILABLE.
        VerifiedEditorCommandAdapter noSlice = new VerifiedEditorCommandAdapter(
                host.baseResolver("5.3.05"),
                host.baseResolver("5.3.05"),
                host.baseResolver("5.3.05"),
                null,
                null,
                null,
                null,
                null,
                null);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noSlice.execute(new EditorLipSyncRequest("HeroModel", false, false))
                        .status());
    }

    @Test
    void fadeSettingAndReflectFadeUndoAndRollbackRestoreSentinelForUnsetAndPreserveNonNullValues() {
        final FakeAnimationHost host = new FakeAnimationHost();
        final VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // FakeAttr.setOptionParam enforces Kotlin non-null parameter contract matching ICMvAttr.setOptionParam.
        assertThrows(NullPointerException.class, () -> host.modelTrackA.mouthOpenAttr.setOptionParam(null, 100));
        assertThrows(
                NullPointerException.class,
                () -> host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, null));

        // 1. Parameter-level FADE_SETTING with initial null options: undo restores INHERIT_MILLIS (-1).
        host.editMode.selector.selectedGuids.clear();
        host.editMode.selector.selectedGuids.add(host.modelTrackA.getGuid());
        host.sceneSource.timelineInfo.activeTrack = host.modelTrackA;
        host.sceneSource.timelineInfo.selectedAttrs.clear();
        host.sceneSource.timelineInfo.selectedAttrs.add(host.modelTrackA.mouthOpenAttr);
        assertEquals(null, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(null, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                180, 260, EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        assertEquals(180, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(260, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        host.undoManager.undo();
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        // 2. Parameter-level FADE_SETTING failure rollback when initial options are null:
        // mouthFormAttr has null options; fail on fadeOut write after fadeIn was written and verify rollback to -1.
        host.sceneSource.timelineInfo.selectedAttrs.clear();
        host.sceneSource.timelineInfo.selectedAttrs.add(host.modelTrackA.mouthFormAttr);
        assertEquals(null, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(null, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        final int undoPosBeforeParamFail = host.undoManager.pos;
        host.modelTrackA.mouthFormAttr.failNextSetOptionKey = FakeEffectCompanion.KEY_FADE_OUT;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                210, 320, EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS))
                        .status());
        assertEquals(undoPosBeforeParamFail, host.undoManager.pos, "undo position must roll back on param failure");
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        // 3. Parameter-level FADE_SETTING with non-null previous values (0, positive ms, -1): undo restores verbatim.
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, 0);
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, 450);
        host.modelTrackA.mouthFormAttr.setOptionParam(
                FakeEffectCompanion.KEY_FADE_IN, EditorFadeSettingRequest.INHERIT_MILLIS);
        host.modelTrackA.mouthFormAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, "275");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorFadeSettingRequest(
                                500, 600, EditorFadeSettingRequest.FadeScope.ALL_TRACK_PARAMETERS))
                        .status());
        assertEquals(500, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(600, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(500, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(600, host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        host.undoManager.undo();
        assertEquals(0, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(450, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals("275", host.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));

        // 4. Cross-scene REFLECT_FADE multi-scene failure rollback when target attrs start as null and non-null.
        host.movieInfo.fadeIn = 300;
        host.movieInfo.fadeOut = 400;
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, 150);
        host.modelTrackA.mouthOpenAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, 250);
        host.modelTrackA.mouthFormAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, 350);
        host.modelTrackA.mouthFormAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, 450);

        // Scene2: mouthOpenAttr unset (null), mouthFormAttr has non-null (0, 90).
        assertEquals(null, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                null, host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        host.targetScene1.modelTrackA.mouthFormAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_IN, 0);
        host.targetScene1.modelTrackA.mouthFormAttr.setOptionParam(FakeEffectCompanion.KEY_FADE_OUT, 90);

        // Scene3: mouthOpenAttr unset (null), fails on fadeOut write after fadeIn is written.
        assertEquals(null, host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                null, host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        host.targetScene2.modelTrackA.mouthOpenAttr.failNextSetOptionKey = FakeEffectCompanion.KEY_FADE_OUT;

        final int s1UndoBefore = host.targetScene1.undoManager.pos;
        final int s2UndoBefore = host.targetScene2.undoManager.pos;
        final int s1SceneFadeInBefore = host.targetScene1.movieInfo.fadeIn;
        final int s1SceneFadeOutBefore = host.targetScene1.movieInfo.fadeOut;
        final int s2SceneFadeInBefore = host.targetScene2.movieInfo.fadeIn;
        final int s2SceneFadeOutBefore = host.targetScene2.movieInfo.fadeOut;

        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter53
                        .execute(new EditorReflectFadeRequest(true, true, Optional.of("HeroModel"), List.of()))
                        .status());

        assertEquals(s1UndoBefore, host.targetScene1.undoManager.pos, "committed Scene2 undo pos must roll back");
        assertEquals(s2UndoBefore, host.targetScene2.undoManager.pos, "failed Scene3 undo pos must roll back");
        assertEquals(s1SceneFadeInBefore, host.targetScene1.movieInfo.fadeIn);
        assertEquals(s1SceneFadeOutBefore, host.targetScene1.movieInfo.fadeOut);
        assertEquals(s2SceneFadeInBefore, host.targetScene2.movieInfo.fadeIn);
        assertEquals(s2SceneFadeOutBefore, host.targetScene2.movieInfo.fadeOut);
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene1.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(0, host.targetScene1.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(90, host.targetScene1.modelTrackA.mouthFormAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_IN));
        assertEquals(
                EditorFadeSettingRequest.INHERIT_MILLIS,
                host.targetScene2.modelTrackA.mouthOpenAttr.getOptionParam(FakeEffectCompanion.KEY_FADE_OUT));
    }

    @Test
    void lipSyncSupportsMoc3NestedSceneTrackNonZeroTargetFrameVolumeTypeAndAudioKeyframeBakingWithUndoRedo() {
        final FakeAudioTrack audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-bake");
        audioTrack.startFrame = 0;
        audioTrack.endFrame = 10;
        audioTrack.soundStartFrame = 0;
        audioTrack.soundLevel = new FakeMovieSoundLevel(t -> 0.8);
        // -6.0206 dB ~= 0.5x amplitude
        for (int f = 0; f <= 10; f++) {
            audioTrack.soundEffect.attrVolume.setValueAuto(f, -6.020599913279624);
        }

        final FakeSceneTrack nestedSceneTrack = new FakeSceneTrack("NestedVoiceScene", "scene-guid-bake");
        nestedSceneTrack.startFrame = 0;
        nestedSceneTrack.endFrame = 6;
        nestedSceneTrack.soundStartFrame = 0;
        nestedSceneTrack.muted = true;
        nestedSceneTrack.soundLevel = new FakeMovieSoundLevel(t -> 0.6);

        final FakeModelTrack modelTrack = new FakeModelTrack("HeroModel", new FakeLipSync());
        final FakeMoc3Track moc3Track = new FakeMoc3Track("Moc3Avatar", new FakeLipSync());

        final FakeAnimationHost host =
                new FakeAnimationHost(List.of(audioTrack, nestedSceneTrack, modelTrack, moc3Track));
        final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");

        // 1) Non-zero targetFrame (frame 15) writes static LipSync attributes at frame 15 without touching frame 0,
        //    and Undo/Redo cleanly restores frame 15.
        final int undoBeforeFrame15 = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                true,
                                false,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.of(80.0),
                                Optional.of(0.15),
                                Optional.of(1.75),
                                Optional.of(0.55),
                                15,
                                false,
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                EditorLipSyncRequest.DEFAULT_BAKE_FRAME_STEP,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE)))
                        .status());
        assertEquals(undoBeforeFrame15 + 1, host.undoManager.pos);
        assertEquals(80.0, (Double) modelTrack.lipSync.effectLevelAttr.getValue(15), 1e-6);
        assertEquals(0.15, (Double) modelTrack.lipSync.lipSyncBaseAttr.getValue(15), 1e-6);
        assertEquals(1.75, (Double) modelTrack.lipSync.lipSyncScaleAttr.getValue(15), 1e-6);
        assertEquals(0.55, (Double) modelTrack.lipSync.soundLevelAttr.getValue(15), 1e-6);
        assertEquals(100.0, (Double) modelTrack.lipSync.effectLevelAttr.getValue(0), 1e-6);
        assertEquals(1, modelTrack.lipSync.soundLevelAttr.getOptionParam("lipSyncVolumeType"));

        host.undoManager.undo();
        assertEquals(100.0, (Double) modelTrack.lipSync.effectLevelAttr.getValue(15), 1e-6);
        assertEquals(0.0, (Double) modelTrack.lipSync.soundLevelAttr.getValue(15), 1e-6);
        assertEquals(null, modelTrack.lipSync.soundLevelAttr.getOptionParam("lipSyncVolumeType"));

        host.undoManager.redo();
        assertEquals(80.0, (Double) modelTrack.lipSync.effectLevelAttr.getValue(15), 1e-6);
        assertEquals(1, modelTrack.lipSync.soundLevelAttr.getOptionParam("lipSyncVolumeType"));

        // 2) Audio keyframe baking onto LIVE2D_MODEL track from standard FakeAudioTrack with TRACK_OUTPUT (-6 dB =>
        // 0.4)
        //    Pre-populate stale keyframe at frame 3 inside [0, 10] and untouched keyframe at frame 20 outside [0, 10].
        modelTrack.lipSync.soundLevelAttr.valueData.setDoubleValueAuto(3, 0.99);
        modelTrack.lipSync.soundLevelAttr.valueData.setDoubleValueAuto(20, 0.77);
        final int undoBeforeBake = host.undoManager.pos;
        final int forceUpdatesBefore = modelTrack.lipSync.soundLevelAttr.valueData.forceUpdateCount;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(0),
                                OptionalInt.of(10),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT)))
                        .status());
        assertEquals(undoBeforeBake + 1, host.undoManager.pos);
        assertTrue(modelTrack.lipSync.soundLevelAttr.valueData.forceUpdateCount > forceUpdatesBefore);
        assertEquals(0, modelTrack.lipSync.soundLevelAttr.getOptionParam("lipSyncVolumeType"));
        assertFalse(modelTrack.lipSync.soundLevelAttr.valueData.keyframes.containsKey(3), "stale keyframe cleared");
        assertEquals(0.77, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(20), 1e-6);
        for (int f = 0; f <= 10; f += 2) {
            assertEquals(0.4, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(f), 1e-4);
        }

        // Undo restores exact pre-bake curve (frame 3 restored, baked frames removed); Redo replays baked curve.
        host.undoManager.undo();
        assertEquals(0.99, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(3), 1e-6);
        assertFalse(modelTrack.lipSync.soundLevelAttr.valueData.keyframes.containsKey(0));
        assertFalse(modelTrack.lipSync.soundLevelAttr.valueData.keyframes.containsKey(10));
        assertEquals(0.77, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(20), 1e-6);

        host.undoManager.redo();
        assertFalse(modelTrack.lipSync.soundLevelAttr.valueData.keyframes.containsKey(3));
        assertEquals(0.4, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-4);
        assertEquals(0.4, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(10), 1e-4);

        // 3) Audio keyframe baking onto MOC3 track from muted nested FakeSceneTrack:
        //    - TRACK_OUTPUT => 0.0 (muted)
        //    - SOUND_SOURCE => 0.6 (raw level ignoring mute)
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "Moc3Avatar",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("NestedVoiceScene"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT)))
                        .status());
        assertEquals(nestedSceneTrack.getGuid(), moc3Track.lipSync.syncTrackGuidValue());
        assertEquals(0.0, moc3Track.lipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-6);
        assertEquals(0.0, moc3Track.lipSync.soundLevelAttr.valueData.getDoubleValue(6), 1e-6);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "Moc3Avatar",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("NestedVoiceScene"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE)))
                        .status());
        assertEquals(0.6, moc3Track.lipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-5);
        assertEquals(0.6, moc3Track.lipSync.soundLevelAttr.valueData.getDoubleValue(6), 1e-5);
        assertEquals(1, moc3Track.lipSync.soundLevelAttr.getOptionParam("lipSyncVolumeType"));

        // 4) Fail-fast INVALID_STATE with zero Undo pollution when MovieSoundLevel is null or isEditing is true.
        audioTrack.soundLevel = null;
        final int undoPosBeforeNullLevel = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of(),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.empty(),
                                OptionalInt.empty(),
                                2,
                                Optional.empty()))
                        .status());
        assertEquals(undoPosBeforeNullLevel, host.undoManager.pos);
        audioTrack.soundLevel = new FakeMovieSoundLevel(t -> 0.8);

        host.editMode.editing = true;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(new EditorLipSyncRequest("HeroModel", true, false))
                        .status());
        assertEquals(undoPosBeforeNullLevel, host.undoManager.pos);
        host.editMode.editing = false;

        // 5) Rollback on mid-bake write failure restores undo position and pre-bake keyframes.
        modelTrack.lipSync.soundLevelAttr.valueData.failOnWrite = true;
        final int undoPosBeforeWriteFail = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of(),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(0),
                                OptionalInt.of(4),
                                2,
                                Optional.empty()))
                        .status());
        modelTrack.lipSync.soundLevelAttr.valueData.failOnWrite = false;
        assertEquals(undoPosBeforeWriteFail, host.undoManager.pos);
        assertEquals(0.4, modelTrack.lipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-4);
    }

    @Test
    void lipSyncCurveFittingPartialRangeSpliceRawModeAndSimpleUndoBezierPreservation() {
        final FakeAudioTrack audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-bezier");
        audioTrack.startFrame = 0;
        audioTrack.endFrame = 10;
        audioTrack.soundStartFrame = 0;
        audioTrack.soundLevel = new FakeMovieSoundLevel(t -> 0.8);
        for (int f = 0; f <= 10; f++) {
            audioTrack.soundEffect.attrVolume.setValueAuto(f, -6.020599913279624);
        }
        final FakeModelTrack modelTrack = new FakeModelTrack("HeroModel", new FakeLipSync());
        final FakeAnimationHost host = new FakeAnimationHost(List.of(audioTrack, modelTrack));
        final VerifiedEditorCommandAdapter adapter = host.adapter("5.3.05");
        final FakeMutableSequence seq = modelTrack.lipSync.soundLevelAttr.valueData;

        // 1) Full-range bake with default fitCurve = true invokes optimizeCurve and reduces constant curve to Bezier
        // endpoints.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(0),
                                OptionalInt.of(10),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT),
                                true))
                        .status());
        assertEquals(1, seq.optimizeCurveCount);
        assertEquals(Set.of(0, 10), seq.keyframes.keySet());
        assertEquals(FakeCurveType.BEZIER, seq.getCurveType(0));

        // 2) Raw mode (fitCurve = false) writes all 6 raw sampled frames without invoking optimizeCurve.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(0),
                                OptionalInt.of(10),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT),
                                false))
                        .status());
        assertEquals(1, seq.optimizeCurveCount);
        assertEquals(Set.of(0, 2, 4, 6, 8, 10), seq.keyframes.keySet());

        // 3) Partial-range fitted bake [2, 10] preserves out-of-range keyframes (0 and 20), exterior boundary Bezier
        // handles,
        //    and SimpleUndo Undo/Redo restores pre-bake Bezier handles and curve types losslessly.
        seq.clear();
        seq.setDoubleValueAuto(0, 0.15);
        seq.setDoubleValueAuto(2, 0.2);
        seq.setDoubleValueAuto(4, 0.9);
        seq.setDoubleValueAuto(10, 0.3);
        seq.setDoubleValueAuto(20, 0.77);
        seq.setCurveType(2, FakeCurveType.BEZIER);
        seq.setCurveType(4, FakeCurveType.BEZIER);
        seq.setCurveType(10, FakeCurveType.BEZIER);
        seq.getPoint(2).getPrev().setPos(0.5F);
        seq.getPoint(2).getPrev().setValue(0.11);
        seq.getPoint(2).getPrev().setCorner(true);
        seq.getPoint(4).getNext().setPos(5.75F);
        seq.getPoint(4).getNext().setValue(0.95);
        seq.getPoint(4).getNext().setCorner(true);
        seq.getPoint(10).getNext().setPos(13.5F);
        seq.getPoint(10).getNext().setValue(0.88);
        seq.getPoint(10).getNext().setCorner(true);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(2),
                                OptionalInt.of(10),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT),
                                true))
                        .status());
        assertEquals(Set.of(0, 2, 10, 20), seq.keyframes.keySet());
        assertEquals(0.15, seq.getDoubleValue(0), 1e-6);
        assertEquals(0.77, seq.getDoubleValue(20), 1e-6);
        assertEquals(FakeCurveType.BEZIER, seq.getCurveType(2));
        assertEquals(FakeCurveType.BEZIER, seq.getCurveType(10));
        assertEquals(0.5F, seq.getPoint(2).getPrev().getPos(), 1e-5F);
        assertEquals(0.11, seq.getPoint(2).getPrev().getValue(), 1e-6);
        assertTrue(seq.getPoint(2).getPrev().isCorner());
        assertEquals(13.5F, seq.getPoint(10).getNext().getPos(), 1e-5F);
        assertEquals(0.88, seq.getPoint(10).getNext().getValue(), 1e-6);
        assertTrue(seq.getPoint(10).getNext().isCorner());

        // Undo via SimpleUndo restores pre-bake keyframe 4 AND its custom Bezier control handle!
        host.undoManager.undo();
        assertEquals(Set.of(0, 2, 4, 10, 20), seq.keyframes.keySet());
        assertEquals(0.9, seq.getDoubleValue(4), 1e-6);
        assertEquals(FakeCurveType.BEZIER, seq.getCurveType(4));
        assertEquals(5.75F, seq.getPoint(4).getNext().getPos(), 1e-5F);
        assertEquals(0.95, seq.getPoint(4).getNext().getValue(), 1e-6);
        assertTrue(seq.getPoint(4).getNext().isCorner());

        // Redo via SimpleUndo replays the fitted spliced curve with preserved exterior boundary handles!
        host.undoManager.redo();
        assertEquals(Set.of(0, 2, 10, 20), seq.keyframes.keySet());
        assertEquals(0.5F, seq.getPoint(2).getPrev().getPos(), 1e-5F);
        assertEquals(13.5F, seq.getPoint(10).getNext().getPos(), 1e-5F);

        // Rollback on failure also restores Bezier handles cleanly via SimpleUndo!
        host.undoManager.undo();
        seq.failOnWrite = true;
        final int undoPosBeforeFail = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new EditorLipSyncRequest(
                                "HeroModel",
                                false,
                                true,
                                List.of("ParamMouthOpenY"),
                                Optional.of("voice.wav"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                0,
                                true,
                                OptionalInt.of(2),
                                OptionalInt.of(10),
                                2,
                                Optional.of(
                                        dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT),
                                true))
                        .status());
        seq.failOnWrite = false;
        assertEquals(undoPosBeforeFail, host.undoManager.pos);
        assertEquals(Set.of(0, 2, 4, 10, 20), seq.keyframes.keySet());
        assertEquals(5.75F, seq.getPoint(4).getNext().getPos(), 1e-5F);
        assertEquals(0.95, seq.getPoint(4).getNext().getValue(), 1e-6);
        assertTrue(seq.getPoint(4).getNext().isCorner());
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    // ---- Modeling Test Doubles ----

    public static final class FakeModelingHost {
        final FakeUndoManager undoManager = new FakeUndoManager();
        final FakeUndoManager meshEditorUndoManager = new FakeUndoManager();
        final FakeEditMode editMode = new FakeEditMode(undoManager);
        final FakeParameter paramAngleX =
                new FakeParameter("ParamAngleX", new FakeParameterGuid("guid-angle-x"), -30f, 30f, 0f);
        final FakeParameter paramAngleY =
                new FakeParameter("ParamAngleY", new FakeParameterGuid("guid-angle-y"), -30f, 30f, 0f);
        final FakeParameter paramBlendA =
                new FakeParameter("ParamBlendA", new FakeParameterGuid("guid-blend-a"), 0f, 1f, 0f, true);
        final FakeForm form = new FakeForm();
        final FakeForm unselectedForm = new FakeForm();
        final FakeForm artPathForm = new FakeForm();
        final FakeGrid grid = new FakeGrid(Set.of(paramAngleX.guid));
        final FakeArtMeshSource selectable = new FakeArtMeshSource(this, "sel-guid-1", "ArtMesh_0", form);
        final FakeArtMeshSource unselectedMesh =
                new FakeArtMeshSource(this, "unsel-guid-2", "ArtMesh_1", unselectedForm);
        final FakeArtPathSource artPath = new FakeArtPathSource(this, "artpath-guid-1", artPathForm);
        final List<FakeArtPathSource> extraArtPaths = new ArrayList<>();
        int meshVertexCollectionCalls;

        FakeArtPathSource addExtraArtPath(final String guid) {
            FakeArtPathSource extra = new FakeArtPathSource(this, guid, new FakeForm());
            extraArtPaths.add(extra);
            return extra;
        }

        final FakeRotationDeformerSource rotationDeformerSource = new FakeRotationDeformerSource("rot-deformer-1");
        final FakeRotationDeformer rotationDeformerInstance =
                new FakeRotationDeformer("rot-deformer-1", rotationDeformerSource);
        final FakeMeshEditorEditMode meshEditorEditMode =
                new FakeMeshEditorEditMode(meshEditorUndoManager, List.of(new FakeMeshEditData(selectable)));
        final FakeDocument document = new FakeDocument(
                editMode, List.of(paramAngleX, paramAngleY, paramBlendA), List.of(selectable, unselectedMesh));
        final FakeModel model = new FakeModel(this);
        final FakeViewContext viewContext = new FakeViewContext(document, model);
        final FakeApp app = new FakeApp(viewContext);
        final FakeSelector selector = new FakeSelector(List.of(selectable));
        final FakeUpdateManager updateManager = new FakeUpdateManager();

        {
            unselectedMesh.customGrid = new FakeGrid(Set.of());
            model.registerRotationDeformer(rotationDeformerSource.deformerGuid, rotationDeformerInstance);
            model.parameterSet.setDefault(paramAngleX.guid, 0f);
            model.parameterSet.setDefault(paramAngleY.guid, 0f);
            model.parameterSet.setDefault(paramBlendA.guid, 0f);
        }

        int inspectorUpdates;
        int meshUpdate2ArgCalls;
        int meshUpdate3ArgCalls;
        int meshCallbackInvocations;
        Object lastMeshUpdatePack;
        FakeUiEvent lastMeshUpdateEvent;
        int autoBlendCalls;
        FakeTargetType lastAutoBlendTargetType;
        FakeBaseType lastAutoBlendBaseType;
        boolean lastAutoBlendIgnoreLocked;
        boolean lastAutoBlendIgnoreInvisible;
        List<Object> lastAutoBlendTargets = List.of();
        boolean lastKeyformUndoRegisteredBeforeApply;
        FakeParameter lastAutoBlendParam1;
        FakeParameter lastAutoBlendParam2;
        boolean lastAutoBlendTopLeft;
        boolean lastAutoBlendTopRight;
        boolean lastAutoBlendBottomLeft;
        boolean lastAutoBlendBottomRight;
        int extendedInterpCalls;
        FakeParameterGuid lastExtendedInterpGuid;
        List<?> lastExtendedInterpTargets = List.of();
        Object lastExtendedInterpType;
        Integer lastExtendedInterpDivisionCount;
        Float lastExtendedInterpRadius;
        Map<ArtMeshId, AutoDeformerSlot> lastAutoDeformerAssignments = Map.of();
        final Map<String, FakeForm> cornerForms = new LinkedHashMap<>();
        int reflectionCalls;
        boolean lastReflectH;
        boolean lastReflectV;
        boolean lastSkipSetupCulling;
        boolean lastReflectRotDeformerPosition;
        int lastReflectRotDeformerPositionSetCalls;
        Set<Object> lastReflectedParams = Set.of();
        List<?> lastReflectedTargetGuids = List.of();
        int reverseCalls;
        FakeParameterGuid lastReversedGuid;
        int morphTargetReverseCalls;
        int extendedInterpUndoCalls;
        boolean extendedInterpUndoBeforeReverse;
        List<Object> lastExtendedInterpUndoTargets = List.of();
        int extendedInterpUndoRevertedCount;
        int extendedInterpUndoRedoneCount;
        int extendedInterpSyncCalls;
        List<Object> lastExtendedInterpSyncTargets = List.of();
        boolean lastExtendedInterpSyncFlag;
        int keyformUtilsAddKeyCalls;
        int gridAddKeyCalls;
        int setupCalls;
        int lastAddedParameterIndex = -1;
        int gridEditUndoCreatedCount;
        int addRemoveExtensionUndoCreatedCount;
        final Set<FakeParameterGuid> morphTargetParamGuids = new java.util.LinkedHashSet<>();
        final Set<FakeControllable> unaffectedByExtendedInterp =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        FakeControllable failExtendedInterpOnTarget;
        int drawOrderSetCalls;
        int failOnDrawOrderCallNumber;
        boolean failOnSetPositions;
        boolean failOnSetup;
        boolean failOnSetAngle;
        boolean failOnAutoBlend;
        boolean returnNullAutoBlendEditData;
        boolean returnNullReflectionMainSetting;
        boolean simulateHostAttributeOverwrite;

        public static FakeModelingHost CURRENT;
        public static final FakeAutoBlend AUTO_BLEND = new FakeAutoBlend();
        public static final FakeExtendedInterp EXTENDED_INTERP = new FakeExtendedInterp();
        public static final FakeKeyformUtils KEYFORM_UTILS = new FakeKeyformUtils();
        public static final FakeReflection REFLECTION = new FakeReflection();

        VerifiedEditorCommandAdapter adapter(final String version) {
            return adapterWithModeling(version, modelingResolver(version));
        }

        VerifiedEditorCommandAdapter adapterWithModeling(final String version, final VerifiedMemberResolver modeling) {
            CURRENT = this;
            VerifiedMemberResolver base = baseResolver(version);
            return new VerifiedEditorCommandAdapter(
                    base,
                    base,
                    base,
                    null,
                    modeling,
                    null,
                    null,
                    null,
                    null,
                    null,
                    assignments -> {
                        lastAutoDeformerAssignments = Map.copyOf(assignments);
                        return new AutoCreateDeformersResult(Map.of(AutoDeformerSlot.FACE, new DeformerId("D_AUTO_0")));
                    },
                    null);
        }

        VerifiedEditorCommandAdapter adapterWithoutAutoDeformerBridge(final String version) {
            CURRENT = this;
            VerifiedMemberResolver base = baseResolver(version);
            VerifiedMemberResolver modeling = modelingResolver(version);
            return new VerifiedEditorCommandAdapter(base, base, base, null, modeling, null, null, null, null);
        }

        List<Object> lastAdmittedUndoTargets() {
            if (undoManager.pos <= 0 || undoManager.pos > undoManager.history.size()) {
                return List.of();
            }
            return undoManager.history.get(undoManager.pos - 1).items.stream()
                    .map(edit -> edit.target)
                    .toList();
        }

        void configure2DCornerGrid() {
            configure2DCornerGridFor(selectable, paramAngleX, paramAngleY, 0f, 0f);
            cornerForms.clear();
            cornerForms.putAll(selectable.keyformsByGuid.entrySet().stream()
                    .collect(java.util.stream.Collectors.toMap(e -> e.getKey().toString(), Map.Entry::getValue)));
        }

        void configure2DCornerGridFor(
                final FakeArtMeshSource mesh,
                final FakeParameter p1,
                final FakeParameter p2,
                final float base1,
                final float base2) {
            FakeGrid targetGrid =
                    (mesh == selectable) ? grid : (mesh.customGrid = new FakeGrid(new java.util.HashSet<>()));
            targetGrid.boundParameters.add(p1.guid);
            targetGrid.boundParameters.add(p2.guid);
            targetGrid.keyformsOnGrid.clear();
            mesh.keyformsByGuid.clear();
            float[] xs = {p1.minValue, base1, p1.maxValue};
            float[] ys = {p2.minValue, base2, p2.maxValue};
            for (float x : xs) {
                for (float y : ys) {
                    String key = cornerKey(x, y);
                    FakeForm cornerForm = new FakeForm();
                    if (x == base1 && y == base2) {
                        cornerForm.opacity = 0.5f;
                        cornerForm.drawOrder = 500;
                    } else if (x == p1.minValue && y == base2) {
                        cornerForm.opacity = 0.3f;
                        cornerForm.drawOrder = 480;
                    } else if (x == p1.maxValue && y == base2) {
                        cornerForm.opacity = 0.8f;
                        cornerForm.drawOrder = 540;
                    } else if (x == base1 && y == p2.minValue) {
                        cornerForm.opacity = 0.4f;
                        cornerForm.drawOrder = 490;
                    } else if (x == base1 && y == p2.maxValue) {
                        cornerForm.opacity = 0.7f;
                        cornerForm.drawOrder = 520;
                    } else {
                        cornerForm.opacity = 1.0f;
                        cornerForm.drawOrder = 500;
                    }
                    mesh.keyformsByGuid.put(key, cornerForm);
                    targetGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                            key,
                            new FakeKeyformGridAccessKey(
                                    List.of(new FakeKeyOnParameter(p1.guid, x), new FakeKeyOnParameter(p2.guid, y)))));
                }
            }
        }

        void configure2DCornerGridForDeformer(
                final FakeControllable deformer,
                final FakeParameter p1,
                final FakeParameter p2,
                final float base1,
                final float base2) {
            FakeGrid targetGrid = deformer.customGrid = new FakeGrid(new java.util.HashSet<>());
            targetGrid.boundParameters.add(p1.guid);
            targetGrid.boundParameters.add(p2.guid);
            deformer.genericKeyformsByGuid.clear();
            float[] xs = {p1.minValue, base1, p1.maxValue};
            float[] ys = {p2.minValue, base2, p2.maxValue};
            for (float x : xs) {
                for (float y : ys) {
                    String key = cornerKey(x, y);
                    FakeDeformerForm form = new FakeDeformerForm();
                    if (x == base1 && y == base2) {
                        form.opacity = 0.5f;
                    } else if (x == p1.minValue && y == base2) {
                        form.opacity = 0.3f;
                    } else if (x == p1.maxValue && y == base2) {
                        form.opacity = 0.8f;
                    } else if (x == base1 && y == p2.minValue) {
                        form.opacity = 0.4f;
                    } else if (x == base1 && y == p2.maxValue) {
                        form.opacity = 0.7f;
                    } else {
                        form.opacity = 1.0f;
                    }
                    deformer.genericKeyformsByGuid.put(key, form);
                    targetGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                            key,
                            new FakeKeyformGridAccessKey(
                                    List.of(new FakeKeyOnParameter(p1.guid, x), new FakeKeyOnParameter(p2.guid, y)))));
                }
            }
        }

        void configure2DCornerGridForPart(
                final FakeOffscreenPartSource part,
                final FakeParameter p1,
                final FakeParameter p2,
                final float base1,
                final float base2) {
            FakeGrid targetGrid = part.customGrid = new FakeGrid(new java.util.HashSet<>());
            targetGrid.boundParameters.add(p1.guid);
            targetGrid.boundParameters.add(p2.guid);
            part.genericKeyformsByGuid.clear();
            float[] xs = {p1.minValue, base1, p1.maxValue};
            float[] ys = {p2.minValue, base2, p2.maxValue};
            for (float x : xs) {
                for (float y : ys) {
                    String key = cornerKey(x, y);
                    FakePartForm form = new FakePartForm();
                    if (x == base1 && y == base2) {
                        form.opacity = 0.5f;
                        form.drawOrder = 500;
                    } else if (x == p1.minValue && y == base2) {
                        form.opacity = 0.3f;
                        form.drawOrder = 480;
                    } else if (x == p1.maxValue && y == base2) {
                        form.opacity = 0.8f;
                        form.drawOrder = 540;
                    } else if (x == base1 && y == p2.minValue) {
                        form.opacity = 0.4f;
                        form.drawOrder = 490;
                    } else if (x == base1 && y == p2.maxValue) {
                        form.opacity = 0.7f;
                        form.drawOrder = 520;
                    } else {
                        form.opacity = 1.0f;
                        form.drawOrder = 500;
                    }
                    part.genericKeyformsByGuid.put(key, form);
                    targetGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                            key,
                            new FakeKeyformGridAccessKey(
                                    List.of(new FakeKeyOnParameter(p1.guid, x), new FakeKeyOnParameter(p2.guid, y)))));
                }
            }
        }

        void configure2DCornerGridForAlias(
                final FakeAliasSource alias,
                final FakeParameter p1,
                final FakeParameter p2,
                final float base1,
                final float base2) {
            FakeGrid targetGrid = alias.customGrid = new FakeGrid(new java.util.HashSet<>());
            targetGrid.boundParameters.add(p1.guid);
            targetGrid.boundParameters.add(p2.guid);
            alias.genericKeyformsByGuid.clear();
            float[] xs = {p1.minValue, base1, p1.maxValue};
            float[] ys = {p2.minValue, base2, p2.maxValue};
            for (float x : xs) {
                for (float y : ys) {
                    String key = cornerKey(x, y);
                    FakeAliasForm form = new FakeAliasForm();
                    if (x == base1 && y == base2) {
                        form.opacity = 0.5f;
                        form.drawOrder = 500;
                    } else if (x == p1.minValue && y == base2) {
                        form.opacity = 0.3f;
                        form.drawOrder = 480;
                    } else if (x == p1.maxValue && y == base2) {
                        form.opacity = 0.8f;
                        form.drawOrder = 540;
                    } else if (x == base1 && y == p2.minValue) {
                        form.opacity = 0.4f;
                        form.drawOrder = 490;
                    } else if (x == base1 && y == p2.maxValue) {
                        form.opacity = 0.7f;
                        form.drawOrder = 520;
                    } else {
                        form.opacity = 1.0f;
                        form.drawOrder = 500;
                    }
                    alias.genericKeyformsByGuid.put(key, form);
                    targetGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                            key,
                            new FakeKeyformGridAccessKey(
                                    List.of(new FakeKeyOnParameter(p1.guid, x), new FakeKeyOnParameter(p2.guid, y)))));
                }
            }
        }

        FakeForm cornerForm(final float x, final float y) {
            return cornerForms.get(cornerKey(x, y));
        }

        private static String cornerKey(final float x, final float y) {
            return x + "," + y;
        }

        VerifiedMemberResolver baseResolver(final String version) {
            String appC = internalName(FakeApp.class);
            String vcC = internalName(FakeViewContext.class);
            String docC = internalName(FakeDocument.class);
            String editBaseC = internalName(FakeEditModeBase.class);
            String editC = internalName(FakeEditMode.class);
            String undoC = internalName(FakeUndoManager.class);
            String groupC = internalName(FakeGroupUndo.class);
            String simpleUndoC = internalName(FakeSimpleUndo.class);
            List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            "cubism.ui-top-menu.app-controller.instance",
                            appC,
                            "instance",
                            "()L" + appC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.CANVAS_CURRENT_VIEW_CONTEXT, appC, "currentViewContext", "()L" + vcC + ";", PUB),
                    StaticSelector.classSelector(Aliases.CANVAS_MODELING_VIEW, vcC),
                    StaticSelector.classSelector(
                            Aliases.CANVAS_FORM_ANIMATION_VIEW, internalName(FakeFormAnimationViewContext.class)),
                    StaticSelector.method(Aliases.CANVAS_MODELING_DOC, vcC, "modelingDoc", "()L" + docC + ";", PUB),
                    StaticSelector.method(Aliases.CANVAS_EDIT_MODE, docC, "editMode", "()L" + editBaseC + ";", PUB),
                    StaticSelector.classSelector(Aliases.CANVAS_EDIT_MODE_MAIN, editC),
                    StaticSelector.method(Aliases.CANVAS_MODEL_SOURCE, docC, "modelSource", "()L" + docC + ";", PUB),
                    StaticSelector.method(Aliases.CANVAS_CANVAS, docC, "canvas", "()Ljava/lang/Object;", PUB),
                    StaticSelector.method(Aliases.CANVAS_MODEL, vcC, "model", "()Ljava/lang/Object;", PUB),
                    StaticSelector.method(Aliases.CANVAS_IS_EDITING, editBaseC, "isEditing", "()Z", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO_MANAGER, editC, "undoManager", "()L" + undoC + ";", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO_POS, undoC, "position", "()I", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO, undoC, "undo", "()V", PUB),
                    StaticSelector.constructor(
                            Aliases.CANVAS_SIMPLE_UNDO,
                            simpleUndoC,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.CANVAS_GROUP_ADD, groupC, "plusAssign", "(L" + simpleUndoC + ";)V", PUB),
                    StaticSelector.method(Aliases.CANVAS_MARK_DIRTY, docC, "updateLastModifiedTime", "()V", PUB),
                    StaticSelector.staticMethod(
                            Aliases.CANVAS_END_EDIT_DEFAULT,
                            editBaseC,
                            "endEditDefault",
                            "(L" + editBaseC + ";ZLjava/lang/Object;ILjava/lang/Object;)Z",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.CANVAS_COMPLETE_PACK, appC, "completePack", "()Ljava/lang/Object;", PUB));
            return TestVerifiedResolvers.create(
                    version,
                    TopMenuVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(TopMenuVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeModelingHost.class.getClassLoader());
        }

        VerifiedMemberResolver modelingResolver(final String version) {
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandModelingVerificationManifest.CAPABILITY_ID),
                    modelingSelectors(version),
                    FakeModelingHost.class.getClassLoader());
        }

        VerifiedMemberResolver modelingResolverWithout(final String version, final String excludedAlias) {
            List<StaticSelector> selectors = modelingSelectors(version).stream()
                    .filter(selector -> !excludedAlias.equals(selector.alias()))
                    .toList();
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandModelingVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeModelingHost.class.getClassLoader());
        }

        VerifiedMemberResolver modelingResolverWithNullSnsCurve(final String version) {
            String eiC = internalName(FakeExtendedInterp.class);
            List<StaticSelector> selectors = new ArrayList<>();
            for (StaticSelector selector : modelingSelectors(version)) {
                if (Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE.equals(selector.alias())) {
                    selectors.add(StaticSelector.field(
                            Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE,
                            eiC,
                            "NULL_TYPE",
                            "Ljava/lang/Object;",
                            PUB_STATIC));
                } else {
                    selectors.add(selector);
                }
            }
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandModelingVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeModelingHost.class.getClassLoader());
        }

        private List<StaticSelector> modelingSelectors(final String version) {
            boolean is50 = version.startsWith("5.0.");
            boolean is53 = version.startsWith("5.3.");
            String docC = internalName(FakeDocument.class);
            String hostC = internalName(FakeModelingHost.class);
            String appC = internalName(FakeApp.class);
            String editBaseC = internalName(FakeEditModeBase.class);
            String editC = internalName(FakeEditMode.class);
            String meshEditC = internalName(FakeMeshEditorEditMode.class);
            String meshEditDataC = internalName(FakeMeshEditData.class);
            String undoC = internalName(FakeUndoManager.class);
            String groupC = internalName(FakeGroupUndo.class);
            String selC = internalName(FakeSelector.class);
            String mgrC = internalName(FakeUpdateManager.class);
            String meshC = internalName(FakeArtMeshSource.class);
            String extC = internalName(FakeMeshGeneratorExtension.class);
            String eventC = internalName(FakeUiEvent.class);
            String fn0C = internalName(FakeFunction0.class);
            String formC = internalName(FakeForm.class);
            String gridC = internalName(FakeGrid.class);
            String msC = internalName(FakeMeshSetting.class);
            String abC = internalName(FakeAutoBlend.class);
            String abSetC = internalName(FakeAutoBlendSetting.class);
            String abPgC = internalName(FakeAutoBlendParamGroup.class);
            String abPsC = internalName(FakeAutoBlendParamSelection.class);
            String abOgC = internalName(FakeAutoBlendOptionGroup.class);
            String abTtC = internalName(FakeTargetType.class);
            String abBgC = internalName(FakeAutoBlendBaseGroup.class);
            String abBtC = internalName(FakeBaseType.class);
            String abTkgC = internalName(FakeAutoBlendTargetKeyGroup.class);
            String abEdC = internalName(FakeAutoBlendEditData.class);
            String ctrlHandlerC = internalName(FakeControllableHandler.class);
            String simpleUndoC = internalName(FakeSimpleUndo.class);
            String eiC = internalName(FakeExtendedInterp.class);
            String kuC = internalName(FakeKeyformUtils.class);
            String kuParamC = internalName(FakeKeyformUtilsParam.class);
            String pC = internalName(FakeParameter.class);
            String pTypeC = internalName(FakeParameterType.class);
            String pSetSrcC = internalName(FakeParameterSourceSet.class);
            String pGroupC = internalName(FakeParameterGroup.class);
            String modelHandlerC = internalName(FakeModelHandler.class);
            String idC = internalName(FakeId.class);
            String pGuidC = internalName(FakeParameterGuid.class);
            String refC = internalName(FakeReflection.class);
            String refDataC = internalName(FakeReflectData.class);
            String refSetC = internalName(FakeReflectionSetting.class);
            String refMainC = internalName(FakeReflectionMainSetting.class);
            String refOptC = internalName(FakeReflectionOptionSetting.class);
            String refPsC = internalName(FakeReflectParamSelector.class);
            String wdC = internalName(FakeWarpDeformer.class);
            String ctrlC = internalName(FakeControllable.class);
            String drawableC = internalName(FakeDrawableSource.class);
            String artPathC = internalName(FakeArtPathSource.class);
            String deformerC = internalName(FakeDeformerSource.class);
            String rotSrcC = internalName(FakeRotationDeformerSource.class);
            String defGuidC = internalName(FakeDeformerGuid.class);
            String rotInstC = internalName(FakeRotationDeformer.class);
            String modelC = internalName(FakeModel.class);
            String kfogC = internalName(FakeKeyformOnGrid.class);
            String kfAkC = internalName(FakeKeyformGridAccessKey.class);
            String kopC = internalName(FakeKeyOnParameter.class);

            List<StaticSelector> selectors = new ArrayList<>(List.of(
                    StaticSelector.method(Aliases.MODELING_SELECTOR, editC, "selector", "()L" + selC + ";", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_SELECTED_OBJECTS, selC, "selected", "()Ljava/util/List;", PUB),
                    StaticSelector.method(Aliases.MODELING_EDIT_MODE_IS_EDITING, editBaseC, "isEditing", "()Z", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                            editC,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + groupC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_END_EDIT, editC, "endEdit", "(ZLjava/util/List;)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_BASE_BEGIN_EDIT,
                            editBaseC,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + groupC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_BASE_END_EDIT,
                            editBaseC,
                            "endEdit",
                            "(ZLjava/util/List;)V",
                            PUB),
                    StaticSelector.classSelector(Aliases.MODELING_EDIT_MODE_MESH_EDITOR_CLASS, meshEditC),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_LIST,
                            meshEditC,
                            "getEditDataList",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_ART_MESH,
                            meshEditDataC,
                            "artMesh",
                            "()L" + meshC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER,
                            meshEditC,
                            "undoManager",
                            "()L" + undoC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_UPDATE_MANAGER, appC, "updateManager", "()L" + mgrC + ";", PUB),
                    StaticSelector.staticMethod(
                            Aliases.MODELING_UPDATE_INSPECTOR,
                            mgrC,
                            "updateInspector",
                            "(L" + mgrC + ";IILjava/lang/Object;)V",
                            PUB_STATIC),
                    StaticSelector.classSelector(Aliases.MODELING_ART_MESH_CLASS, meshC),
                    StaticSelector.method(
                            Aliases.MODELING_ART_MESH_KEYFORMS, meshC, "keyforms", "()Ljava/util/List;", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_ART_MESH_FORM_GET_POSITIONS, formC, "getPositions", "()[F", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_ART_MESH_FORM_SET_POSITIONS, formC, "setPositions", "([F)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MODEL_SOURCE_ALL_ART_MESHES,
                            docC,
                            "getAllArtMeshes",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MODEL_SOURCE_ROOT_PART,
                            docC,
                            "getRootPart",
                            "()L" + FakePartSource.class.getName().replace('.', '/') + ";",
                            PUB),
                    StaticSelector.classSelector(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_CLASS,
                            internalName(FakePartSourceBase.class)),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_CHILDREN,
                            internalName(FakePartSourceBase.class),
                            "getChildren",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_IS_SKETCH,
                            internalName(FakePartSourceBase.class),
                            "isSketch",
                            "()Z",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_ENABLE_DRAW_ORDER_GROUP,
                            internalName(FakePartSourceBase.class),
                            "getEnableDrawOrderGroup",
                            "()Z",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES, docC, "updateModelInstances", "()V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, formC, "getDrawOrder", "()I", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, formC, "setDrawOrder", "(I)V", PUB),
                    StaticSelector.method(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, formC, "getOpacity", "()F", PUB),
                    StaticSelector.method(Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY, formC, "setOpacity", "(F)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, ctrlC, "keyformGrid", "()L" + gridC + ";", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_KEYFORMS, ctrlC, "keyforms", "()Ljava/util/List;", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_GET_EXTENSIONS,
                            ctrlC,
                            "getExtensions",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_ADD_EXTENSION,
                            ctrlC,
                            "addExtension",
                            "(Ljava/lang/Object;I)V",
                            PUB),
                    StaticSelector.classSelector(Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS, rotSrcC),
                    StaticSelector.method(
                            Aliases.MODELING_DEFORMER_SOURCE_GUID,
                            deformerC,
                            "getDeformerGuid",
                            "()L" + defGuidC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MODEL_GET_ROTATION_DEFORMER,
                            modelC,
                            "getRotationDeformer",
                            "(L" + defGuidC + ";)L" + rotInstC + ";",
                            PUB),
                    StaticSelector.classSelector(Aliases.MODELING_DRAWABLE_SOURCE_CLASS, drawableC),
                    StaticSelector.classSelector(Aliases.MODELING_ART_PATH_SOURCE_CLASS, artPathC),
                    StaticSelector.classSelector(Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS, ctrlC),
                    StaticSelector.classSelector(Aliases.MODELING_ART_MESH_SOURCE_CLASS, meshC),
                    StaticSelector.method(Aliases.MODELING_CONTROLLABLE_ID, ctrlC, "getId", "()L" + idC + ";", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_KEYFORM,
                            ctrlC,
                            "getKeyform",
                            "(Ljava/lang/Object;)Ljava/lang/Object;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                            gridC,
                            "getKeyformsOnGrid",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                            kfogC,
                            "getAccessKey",
                            "()L" + kfAkC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                            kfogC,
                            "getFormGuid",
                            "()Ljava/lang/Object;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS, kfAkC, "getKeys", "()Ljava/util/List;", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEY_ON_PARAMETER_GUID,
                            kopC,
                            "getParameterGuid",
                            "()L" + pGuidC + ";",
                            PUB),
                    StaticSelector.method(Aliases.MODELING_KEY_ON_PARAMETER_VALUE, kopC, "getValue", "()F", PUB),
                    StaticSelector.method(Aliases.MODELING_PARAMETER_MIN_VALUE, pC, "getMinValue", "()F", PUB),
                    StaticSelector.method(Aliases.MODELING_PARAMETER_MAX_VALUE, pC, "getMaxValue", "()F", PUB),
                    StaticSelector.method(Aliases.MODELING_PARAMETER_DEFAULT_VALUE, pC, "getDefaultValue", "()F", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER,
                            gridC,
                            "reverseOnParameter",
                            "(L" + pGuidC + ";)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
                            gridC,
                            "containsParameter",
                            "(L" + pGuidC + ";)Z",
                            PUB),
                    StaticSelector.classSelector(Aliases.MODELING_MESH_GENERATOR_CLASS, extC),
                    StaticSelector.constructor(Aliases.MODELING_MESH_GENERATOR_CTOR, extC, "(L" + meshC + ";)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MESH_GENERATOR_SETTING, extC, "meshSetting", "()L" + msC + ";", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY, msC, "setOuterDensity", "(I)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY, msC, "setInnerDensity", "(I)V", PUB),
                    StaticSelector.method(Aliases.MODELING_MESH_GENERATOR_SET_MARGIN, msC, "setMargin", "(I)V", PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MESH_GENERATOR_SET_INNER_MARGIN,
                            msC,
                            "setInnerMargin",
                            "(I)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MESH_GENERATOR_SET_MIN_MARGIN,
                            msC,
                            "setMinMargin",
                            "(I)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MESH_GENERATOR_SET_DENSITY_SCALE,
                            msC,
                            "setDensityScale",
                            "(F)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MESH_GENERATOR_SET_MIN_BOUNDS_PT,
                            msC,
                            "setMinBoundsPt",
                            "(I)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_MESH_GENERATOR_SET_THRESHOLD_ALPHA,
                            msC,
                            "setThresholdAlpha",
                            "(I)V",
                            PUB),
                    StaticSelector.field(
                            Aliases.MODELING_UI_EVENT_UPDATED_DIRECTLY,
                            eventC,
                            "UPDATED_DIRECTLY",
                            "L" + eventC + ";",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_INSTANCE, hostC, "AUTO_BLEND", "L" + abC + ";", PUB_STATIC),
                    StaticSelector.constructor(
                            Aliases.MODELING_AUTO_BLEND_SETTING_CTOR,
                            abSetC,
                            "(L" + editC + ";Ljava/util/List;)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP,
                            abSetC,
                            "getParamGroup",
                            "()L" + abPgC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1,
                            abPgC,
                            "getParameter1",
                            "()L" + abPsC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2,
                            abPgC,
                            "getParameter2",
                            "()L" + abPsC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET,
                            abPsC,
                            "setSelectedParameter",
                            "(L" + pC + ";)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP,
                            abSetC,
                            "getOptionGroup",
                            "()L" + abOgC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE,
                            abOgC,
                            "setTargetType",
                            "(L" + abTtC + ";)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_LOCKED,
                            abOgC,
                            "setIgnoreLocked",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_INVISIBLE,
                            abOgC,
                            "setIgnoreInvisible",
                            "(Z)V",
                            PUB),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_OBJECT,
                            abTtC,
                            "ALL_OBJECT",
                            "L" + abTtC + ";",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE,
                            abTtC,
                            "ALL_DRAWABLE",
                            "L" + abTtC + ";",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER,
                            abTtC,
                            "ALL_DEFORMER",
                            "L" + abTtC + ";",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT,
                            abTtC,
                            "SELECTED_OBJECT",
                            "L" + abTtC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_SETTING_BASE_GROUP,
                            abSetC,
                            "getBaseGroup",
                            "()L" + abBgC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_BASE_GROUP_SET_BASE_SELECTION,
                            abBgC,
                            "setBaseSelection",
                            "(L" + abBtC + ";)V",
                            PUB),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_DEFAULT_VALUE,
                            abBtC,
                            "USE_DEFAULT_VALUE_OF_PARAM",
                            "L" + abBtC + ";",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_CENTER,
                            abBtC,
                            "USE_CENTER_OF_PARAM",
                            "L" + abBtC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_EDIT_DATA_TARGET_OBJECTS,
                            abEdC,
                            "getTargetObjects",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_GET_HANDLER,
                            ctrlC,
                            "getHandler",
                            "()L" + ctrlHandlerC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT,
                            ctrlHandlerC,
                            "createUndo_forKeyformEdit",
                            "(Ljava/lang/String;)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.classSelector(Aliases.MODELING_DEFORMER_SOURCE_CLASS, deformerC),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP,
                            abSetC,
                            "getTargetKeyGroup",
                            "()L" + abTkgC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT,
                            abTkgC,
                            "setApplyTopLeft",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT,
                            abTkgC,
                            "setApplyTopRight",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT,
                            abTkgC,
                            "setApplyBottomLeft",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT,
                            abTkgC,
                            "setApplyBottomRight",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA,
                            abC,
                            "setupEditData",
                            "(L" + abSetC + ";L" + editC + ";L" + abEdC + ";)L" + abEdC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                            abC,
                            "apply4Corner",
                            "(L" + abSetC + ";L" + editC + ";L" + abEdC + ";Ljava/lang/Object;)V",
                            PUB),
                    StaticSelector.field(
                            Aliases.MODELING_EXTENDED_INTERP_INSTANCE,
                            hostC,
                            "EXTENDED_INTERP",
                            "L" + eiC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_EXTENDED_INTERP_APPLY,
                            eiC,
                            "apply",
                            "(Ljava/util/List;L" + pGuidC + ";Ljava/lang/Object;Ljava/lang/Integer;Ljava/lang/Float;)V",
                            PUB),
                    StaticSelector.method(
                            ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_ADD_UNDO,
                            eiC,
                            "addUndo",
                            "(Ljava/lang/Iterable;L" + groupC + ";)V",
                            PUB),
                    StaticSelector.method(
                            ReverseAllKeysSupport.MODELING_EXTENDED_INTERP_SYNC_OBJECTS,
                            eiC,
                            "syncObjects",
                            "(Ljava/util/List;Z)V",
                            PUB),
                    StaticSelector.classSelector(
                            VerifiedModelingKeyformCommandExecutor.MODELING_EXTENDED_INTERP_EXTENSION_CLASS,
                            internalName(FakeExtendedInterpolationExtension.class)),
                    StaticSelector.constructor(
                            VerifiedModelingKeyformCommandExecutor
                                    .MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR,
                            internalName(FakeUndoAddOrRemoveExtension.class),
                            "(L" + ctrlC + ";Ljava/lang/Object;IZ)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingKeyformCommandExecutor.MODELING_UNDOABLE_ADD_LISTENER,
                            groupC,
                            "addUndoRedoListener",
                            "(L" + internalName(FakeUndoListener.class) + ";)Z",
                            PUB),
                    StaticSelector.classSelector(
                            VerifiedModelingKeyformCommandExecutor.MODELING_UNDO_LISTENER_CLASS,
                            internalName(FakeUndoListener.class)),
                    StaticSelector.field(
                            Aliases.MODELING_EXTENDED_INTERP_TYPE_LINEAR,
                            eiC,
                            "LINEAR",
                            "Ljava/lang/Object;",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_EXTENDED_INTERP_TYPE_ELLIPSE,
                            eiC,
                            "ELLIPSE",
                            "Ljava/lang/Object;",
                            PUB_STATIC),
                    StaticSelector.field(
                            Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE,
                            eiC,
                            "SNS_CURVE",
                            "Ljava/lang/Object;",
                            PUB_STATIC),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_PARAMETER_SOURCE_SET,
                            docC,
                            "getParameterSourceSet",
                            "()L" + pSetSrcC + ";",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_ROOT_PARAMETER_GROUP,
                            docC,
                            "getRootParameterGroup",
                            "()L" + pGroupC + ";",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_HANDLER,
                            docC,
                            "getHandler",
                            "()L" + modelHandlerC + ";",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_SETUP,
                            docC,
                            "setup",
                            "()V",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_SET_GET_BY_ID,
                            pSetSrcC,
                            "get",
                            "(L" + idC + ";)L" + pC + ";",
                            PUB),
                    StaticSelector.constructor(
                            ModelingRotationParameterSelectorContract.MODELING_PARAMETER_ID_CTOR,
                            idC,
                            "(Ljava/lang/String;)V",
                            PUB),
                    StaticSelector.constructor(
                            ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_CTOR,
                            pC,
                            "(L" + idC + ";Ljava/lang/String;FFFLjava/lang/String;L" + pGuidC + ";L" + pTypeC + ";)V",
                            PUB),
                    StaticSelector.field(
                            ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_TYPE_NORMAL,
                            pTypeC,
                            "NORMAL",
                            "L" + pTypeC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_PARAMETER_GROUP_CHILDREN,
                            pGroupC,
                            "getChildren",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_MODEL_HANDLER_ADD_PARAMETER,
                            modelHandlerC,
                            "addParameter",
                            "(L" + pGroupC + ";L" + pC + ";I)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_ROTATION_DEFORMER_FORM_GET_ANGLE,
                            internalName(FakeRotationDeformerForm.class),
                            "getAngle",
                            "()F",
                            PUB),
                    StaticSelector.method(
                            ModelingRotationParameterSelectorContract.MODELING_ROTATION_DEFORMER_FORM_SET_ANGLE,
                            internalName(FakeRotationDeformerForm.class),
                            "setAngle",
                            "(F)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                            docC,
                            "getAllParameters",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            ReverseAllKeysSupport.MODELING_MODEL_SOURCE_ALL_OBJECTS,
                            docC,
                            "getAllObjects",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(Aliases.MODELING_PARAMETER_GUID, pC, "getGuid", "()L" + pGuidC + ";", PUB),
                    StaticSelector.method(Aliases.MODELING_PARAMETER_ID, pC, "getId", "()L" + idC + ";", PUB),
                    StaticSelector.method(Aliases.MODELING_ID_STRING, idC, "getIdString", "()Ljava/lang/String;", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_CONTROLLABLE_GUID, ctrlC, "getGuid", "()Ljava/lang/String;", PUB),
                    StaticSelector.field(
                            Aliases.MODELING_REFLECTION_INSTANCE, hostC, "REFLECTION", "L" + refC + ";", PUB_STATIC),
                    StaticSelector.constructor(
                            Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR, refDataC, "(Ljava/lang/Object;)V", PUB),
                    StaticSelector.constructor(
                            Aliases.MODELING_REFLECTION_SETTING_CTOR, refSetC, "(L" + editC + ";)V", PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING,
                            refSetC,
                            "getMainSetting",
                            "()L" + refMainC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_SETTING_OPTION_SETTING,
                            refSetC,
                            "getOptionSetting",
                            "()L" + refOptC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_SKIP_SETUP_CULLING,
                            refOptC,
                            "setSkipSetupCulling",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H,
                            refMainC,
                            "setReflectH",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V,
                            refMainC,
                            "setReflectV",
                            "(Z)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_PARAMS,
                            refMainC,
                            "getParametersToReflect",
                            "()L" + refPsC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_PARAM_SELECTOR_SELECTED,
                            refPsC,
                            "getSelectedParams",
                            "()Ljava/util/HashSet;",
                            PUB),
                    StaticSelector.method(
                            Aliases.MODELING_REFLECTION_APPLY,
                            refC,
                            "apply",
                            "(L" + refDataC + ";L" + refSetC + ";Ljava/util/List;Ljava/lang/Object;)V",
                            PUB)));

            if (!is50) {
                selectors.add(
                        StaticSelector.constructor(Aliases.MODELING_WARP_DEFORMER_CTOR, wdC, "(L" + docC + ";)V", PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_CONTROLLABLE_SET_LOCAL_NAME,
                        ctrlC,
                        "setLocalName",
                        "(Ljava/lang/String;)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_CONTROLLABLE_GET_LOCAL_NAME,
                        ctrlC,
                        "getLocalName",
                        "()Ljava/lang/String;",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_CONTROLLABLE_IS_VISIBLE, ctrlC, "isVisible", "()Z", PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_CONTROLLABLE_SET_TARGET_DEFORMER_GUID,
                        ctrlC,
                        "setTargetDeformerGuid",
                        "(Ljava/lang/String;)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_CONTROLLABLE_GET_TARGET_DEFORMER_GUID,
                        ctrlC,
                        "getTargetDeformerGuid",
                        "()Ljava/lang/String;",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_MODEL_SOURCE_ADD_CONTROLLABLE,
                        docC,
                        "addParameterControllableSource",
                        "(L" + ctrlC + ";)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_MODEL_SOURCE_ALL_DEFORMERS,
                        docC,
                        "getAllDeformers",
                        "()Ljava/util/List;",
                        PUB));
            }

            if (is50) {
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                        extC,
                        "updateMesh3",
                        "(Ljava/lang/Object;L" + eventC + ";L" + fn0C + ";)V",
                        PUB));
            } else {
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                        extC,
                        "updateMesh2",
                        "(L" + eventC + ";L" + fn0C + ";)V",
                        PUB));
            }

            String defFormC = internalName(FakeDeformerForm.class);
            String partSrcC = internalName(FakePartSourceBase.class);
            String partFormC = internalName(FakePartForm.class);
            String aliasSrcC = internalName(FakeAliasSource.class);
            String aliasFormC = internalName(FakeAliasForm.class);
            String floatColorC = internalName(FakeFloatColor.class);
            String paramSetC = internalName(FakeParameterSet.class);
            String morphSetC = internalName(FakeMorphTargetSet.class);
            String morphTargetC = internalName(FakeMorphTarget.class);
            String morphUtilsC = internalName(FakeMorphTargetUtils.class);
            String defGuidCompC = internalName(FakeDeformerGuid.CompanionClass.class);
            String artMeshInstC = internalName(FakeArtMeshInstance.class);
            String artPathInstC = internalName(FakeArtPathInstance.class);
            String meshPtExC = internalName(FakeMeshPointRefEx.class);
            String artPathPtExC = internalName(FakeArtPathPointRefEx.class);
            String gvec2C = internalName(FakeGVector2.class);
            String ctrlSelC = internalName(FakeControllableSelection.class);
            String ptSelC = internalName(FakePointSelector.class);
            String artPathPtRefC = internalName(FakeArtPathPointRef.class);
            String artPathPtC = internalName(FakeArtPathPoint.class);
            String splinePtC = internalName(FakeSplineCurvePoint.class);
            String projectorC = internalName(FakeMeshProjector.class);
            String viewUpdaterC = internalName(FakeViewUpdater.class);
            String modelUpdateCtxC = internalName(FakeModelUpdateContext.class);
            String ctrlInstC = internalName(FakeControllableInstance.class);
            String warpFormC = internalName(FakeWarpDeformerForm.class);
            String rotFormC = internalName(FakeRotationDeformerForm.class);
            String grectFC = internalName(FakeGRectF.class);
            String caffineC = internalName(FakeCAffine.class);
            String affineTxC = internalName(FakeAffineTransform.class);
            String formTxC = internalName(FakeFormTransform.class);

            selectors.addAll(List.of(
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_MODEL_GET_OBJECT,
                            modelC,
                            "getObject",
                            "(Ljava/lang/String;)L" + ctrlInstC + ";",
                            PUB),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_CONTROLLABLE_CURRENT_KEYFORM,
                            ctrlInstC,
                            "getCurrentKeyform",
                            "()Ljava/lang/Object;",
                            PUB),
                    StaticSelector.classSelector(
                            ModelingScaleSelectorContract.MODELING_WARP_DEFORMER_FORM_CLASS, warpFormC),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_DRAWABLE_FORM_BOUNDS_RECT,
                            formC,
                            "getBoundsRect",
                            "()L" + grectFC + ";",
                            PUB),
                    StaticSelector.constructor(
                            ModelingScaleSelectorContract.MODELING_GRECTF_CTOR, grectFC, "(FFFF)V", PUB),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_GRECTF_GET_CENTER,
                            grectFC,
                            "getCenter",
                            "()L" + gvec2C + ";",
                            PUB),
                    StaticSelector.constructor(
                            ModelingScaleSelectorContract.MODELING_CAFFINE_CTOR, caffineC, "()V", PUB),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_CAFFINE_TRANSLATE,
                            caffineC,
                            "translate",
                            "(FF)V",
                            PUB),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_CAFFINE_SCALE, caffineC, "scale", "(FF)V", PUB),
                    StaticSelector.constructor(
                            ModelingScaleSelectorContract.MODELING_AFFINE_TRANSFORM_CTOR,
                            affineTxC,
                            "(L" + caffineC + ";)V",
                            PUB),
                    StaticSelector.staticMethod(
                            ModelingScaleSelectorContract.MODELING_ACFORM_TRANSFORM_DEFAULT,
                            formTxC,
                            "transformDefault",
                            "(Ljava/lang/Object;L" + affineTxC
                                    + ";Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            PUB_STATIC),
                    StaticSelector.staticMethod(
                            ModelingScaleSelectorContract.MODELING_COPYABLE_COPY_DEFAULT,
                            formTxC,
                            "copyDefault",
                            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)V",
                            PUB_STATIC),
                    StaticSelector.classSelector(
                            ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_CLASS, rotFormC),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_GET_SCALE,
                            rotFormC,
                            "getScale",
                            "()F",
                            PUB),
                    StaticSelector.method(
                            ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_SET_SCALE,
                            rotFormC,
                            "setScale",
                            "(F)V",
                            PUB),
                    StaticSelector.classSelector(MultiKeyCommandAliases.MODELING_WARP_DEFORMER_SOURCE_CLASS, wdC),
                    StaticSelector.classSelector(MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_CLASS, formC),
                    StaticSelector.classSelector(MultiKeyCommandAliases.MODELING_DEFORMER_FORM_CLASS, defFormC),
                    StaticSelector.classSelector(MultiKeyCommandAliases.MODELING_PART_FORM_CLASS, partFormC),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_IS_NORMAL, pC, "isNormal", "()Z", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_IS_MORPH_TARGET, pC, "isMorphTarget", "()Z", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET,
                            ctrlC,
                            "getMorphTargetSet",
                            "()L" + morphSetC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_KEYFORM_GRID_FIND_KEYFORM,
                            gridC,
                            "findKeyform",
                            "(L" + paramSetC + ";)L" + kfogC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ADD_KEY,
                            gridC,
                            "addKey",
                            "(FL" + pGuidC + ";)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
                            morphSetC,
                            "getMorphTargetListForParameter",
                            "(L" + pGuidC + ";)Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            ReverseAllKeysSupport.MODELING_MORPH_TARGET_SET_CONTAINS_PARAMETER,
                            morphSetC,
                            "contains",
                            "(L" + pGuidC + ";)Z",
                            PUB),
                    StaticSelector.method(
                            ReverseAllKeysSupport.MODELING_MORPH_TARGET_UTILS_CHANGE_PARAMETER,
                            morphUtilsC,
                            "changeParameter",
                            "(L" + morphTargetC + ";L" + pGuidC + ";Ljava/lang/Float;)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEY_VALUE,
                            morphTargetC,
                            "getKeyValue",
                            "()Ljava/lang/Float;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEYFORM_GUID,
                            morphTargetC,
                            "getKeyformGuid",
                            "()Ljava/lang/Object;",
                            PUB),
                    StaticSelector.field(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_INSTANCE,
                            morphUtilsC,
                            "INSTANCE",
                            "L" + morphUtilsC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST,
                            morphUtilsC,
                            "getActiveList",
                            "(L" + ctrlC + ";L" + paramSetC + ";)Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ADD_KEY,
                            morphUtilsC,
                            "addKey",
                            "(L" + modelC + ";L" + ctrlC + ";FL" + pGuidC + ";L" + groupC + ";)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET,
                            modelC,
                            "getParameterSet",
                            "()L" + paramSetC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_SET_DEEP_COPY,
                            paramSetC,
                            "deepCopy",
                            "(L" + paramSetC + ";)L" + paramSetC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES,
                            paramSetC,
                            "setDefaultValues",
                            "()V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUE,
                            paramSetC,
                            "setValue",
                            "(L" + pGuidC + ";F)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUES_BY_ID,
                            paramSetC,
                            "setValuesById",
                            "(L" + paramSetC + ";)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
                            formC,
                            "getMultiplyColor",
                            "()L" + floatColorC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR,
                            formC,
                            "getScreenColor",
                            "()L" + floatColorC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_OPACITY,
                            defFormC,
                            "getOpacity",
                            "()F",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DEFORMER_FORM_SET_OPACITY,
                            defFormC,
                            "setOpacity",
                            "(F)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR,
                            defFormC,
                            "getMultiplyColor",
                            "()L" + floatColorC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR,
                            defFormC,
                            "getScreenColor",
                            "()L" + floatColorC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_R, floatColorC, "getR", "()F", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_G, floatColorC, "getG", "()F", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_B, floatColorC, "getB", "()F", PUB),
                    StaticSelector.method(
                            AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_GET_A,
                            floatColorC,
                            "getA",
                            "()F",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_R, floatColorC, "setR", "(F)V", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_G, floatColorC, "setG", "(F)V", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_B, floatColorC, "setB", "(F)V", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_A, floatColorC, "setA", "(F)V", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_FLOAT_COLOR_CLAMP,
                            floatColorC,
                            "clamp",
                            "()L" + floatColorC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PART_FORM_GET_DRAW_ORDER,
                            partFormC,
                            "getDrawOrder",
                            "()I",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_PART_FORM_SET_DRAW_ORDER,
                            partFormC,
                            "setDrawOrder",
                            "(I)V",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT,
                            ctrlHandlerC,
                            "createUndo_forKeyformGridSourceEdit",
                            "(Ljava/lang/String;)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT,
                            ctrlHandlerC,
                            "createUndo_forKeyformMorphTargetSetEdit",
                            "(Ljava/lang/String;)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER,
                            ctrlHandlerC,
                            "changeTargetDeformer",
                            "(L" + modelC + ";L" + defGuidC + ";Z)L" + simpleUndoC + ";",
                            PUB),
                    StaticSelector.field(
                            MultiKeyCommandAliases.MODELING_DEFORMER_GUID_COMPANION,
                            defGuidC,
                            "Companion",
                            "L" + defGuidCompC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DEFORMER_GUID_ROOT,
                            defGuidCompC,
                            "getRoot",
                            "()L" + defGuidC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID,
                            drawableC,
                            "getDrawableTargetDeformerGuid",
                            "()L" + defGuidC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_INDICES, meshC, "getIndices", "()[I", PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MODEL_GET_ART_MESH,
                            modelC,
                            "getArtMesh",
                            "(Ljava/lang/String;)L" + artMeshInstC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MODEL_GET_ART_PATH,
                            modelC,
                            "getArtPath",
                            "(Ljava/lang/String;)L" + artPathInstC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_MESH_ALL_POINT_REF_EX,
                            artMeshInstC,
                            "getAllPointRefEx",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_MESH_POINT_REF_EX_POS,
                            meshPtExC,
                            "getPos",
                            "()L" + gvec2C + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_ALL_POINT_REF_EX,
                            artPathInstC,
                            "getAllPointRefEx",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_EX_POS,
                            artPathPtExC,
                            "getPos",
                            "()L" + gvec2C + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_SELECTION,
                            artPathC,
                            "getSelection",
                            "()L" + ctrlSelC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR,
                            ctrlSelC,
                            "getPointSelector",
                            "()L" + ptSelC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_POINT_SELECTOR_SELECTED_POINTS,
                            ptSelC,
                            "getSelectedPoints",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_FORM_ALL_POINT_REF,
                            formC,
                            "getAllPointRef",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_SOURCE_POINT,
                            artPathPtRefC,
                            "getSourcePoint",
                            "()L" + artPathPtC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_ART_PATH_POINT_CURVE_POSITION,
                            artPathPtC,
                            "getCurvePosition",
                            "()L" + splinePtC + ";",
                            PUB),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_SPLINE_CURVE_POINT_SET_POINT,
                            splinePtC,
                            "setPoint",
                            "(L" + gvec2C + ";)V",
                            PUB),
                    StaticSelector.method(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_X, gvec2C, "getX", "()F", PUB),
                    StaticSelector.method(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_Y, gvec2C, "getY", "()F", PUB),
                    StaticSelector.constructor(
                            MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_CTOR, projectorC, "([F[F[II)V", PUB),
                    StaticSelector.staticMethod(
                            MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_TRANSFORM_POINTS,
                            projectorC,
                            "transformPoints",
                            "(L" + projectorC + ";Ljava/util/List;Ljava/util/List;ILjava/lang/Object;)Ljava/util/List;",
                            PUB_STATIC),
                    StaticSelector.field(
                            MultiKeyCommandAliases.MODELING_VIEW_UPDATER_INSTANCE,
                            viewUpdaterC,
                            "INSTANCE",
                            "L" + viewUpdaterC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            MultiKeyCommandAliases.MODELING_VIEW_UPDATER_UPDATE_MODEL,
                            viewUpdaterC,
                            "updateModel",
                            "(L" + modelC + ";L" + modelUpdateCtxC
                                    + ";Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                            PUB),
                    StaticSelector.constructor(
                            MultiKeyCommandAliases.MODELING_MODEL_UPDATE_CONTEXT_CTOR,
                            modelUpdateCtxC,
                            "(Ljava/lang/Object;)V",
                            PUB)));

            if (is53) {
                selectors.add(StaticSelector.method(
                        MultiKeyCommandAliases.MODELING_PART_SOURCE_USE_OFFSCREEN,
                        partSrcC,
                        "getUseOffscreen",
                        "()Z",
                        PUB));
                selectors.add(StaticSelector.method(
                        MultiKeyCommandAliases.MODELING_PART_FORM_GET_OPACITY, partFormC, "getOpacity", "()F", PUB));
                selectors.add(StaticSelector.method(
                        MultiKeyCommandAliases.MODELING_PART_FORM_SET_OPACITY, partFormC, "setOpacity", "(F)V", PUB));
                selectors.add(StaticSelector.method(
                        MultiKeyCommandAliases.MODELING_PART_FORM_GET_MULTIPLY_COLOR,
                        partFormC,
                        "getMultiplyColor",
                        "()L" + floatColorC + ";",
                        PUB));
                selectors.add(StaticSelector.method(
                        MultiKeyCommandAliases.MODELING_PART_FORM_GET_SCREEN_COLOR,
                        partFormC,
                        "getScreenColor",
                        "()L" + floatColorC + ";",
                        PUB));
                selectors.add(StaticSelector.classSelector(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_SOURCE_CLASS, aliasSrcC));
                selectors.add(StaticSelector.classSelector(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_CLASS, aliasFormC));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_GET_OPACITY,
                        aliasFormC,
                        "getOpacity",
                        "()F",
                        PUB));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_SET_OPACITY,
                        aliasFormC,
                        "setOpacity",
                        "(F)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_GET_DRAW_ORDER,
                        aliasFormC,
                        "getDrawOrder",
                        "()I",
                        PUB));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_SET_DRAW_ORDER,
                        aliasFormC,
                        "setDrawOrder",
                        "(I)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_GET_MULTIPLY_COLOR,
                        aliasFormC,
                        "getMultiplyColor",
                        "()L" + floatColorC + ";",
                        PUB));
                selectors.add(StaticSelector.method(
                        AutoBlend4CornerPropertySupport.MODELING_ALIAS_FORM_GET_SCREEN_COLOR,
                        aliasFormC,
                        "getScreenColor",
                        "()L" + floatColorC + ";",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION,
                        refOptC,
                        "setReflectRotDeformerPosition",
                        "(Z)V",
                        PUB));
            }
            if (!is50 && !version.startsWith("5.1.")) {
                selectors.add(StaticSelector.field(
                        ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_INSTANCE,
                        hostC,
                        "KEYFORM_UTILS",
                        "L" + kuC + ";",
                        PUB_STATIC));
                selectors.add(StaticSelector.method(
                        ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_ADD_KEY,
                        kuC,
                        "addKey",
                        "(L" + ctrlC + ";L" + kuParamC + ";)V",
                        PUB));
                selectors.add(StaticSelector.constructor(
                        ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_KEY_PARAM_CTOR,
                        kuParamC,
                        "(L" + pGuidC + ";Ljava/util/List;)V",
                        PUB));
            }

            return selectors;
        }
    }

    public static final class FakeApp {
        FakeViewContext vc;

        FakeApp(final FakeViewContext vc) {
            this.vc = vc;
        }

        public static FakeApp instance() {
            return FakeModelingHost.CURRENT.app;
        }

        public FakeViewContext currentViewContext() {
            return vc;
        }

        public FakeUpdateManager updateManager() {
            return FakeModelingHost.CURRENT.updateManager;
        }

        public Object completePack() {
            return "pack";
        }
    }

    public static class FakeViewContext {
        private final FakeDocument doc;
        private final FakeModel model;

        FakeViewContext(final FakeDocument doc, final FakeModel model) {
            this.doc = doc;
            this.model = model;
        }

        public FakeDocument modelingDoc() {
            return doc;
        }

        public Object model() {
            return model;
        }
    }

    public static final class FakeFormAnimationViewContext extends FakeViewContext {
        FakeFormAnimationViewContext(final FakeDocument doc, final FakeModel model) {
            super(doc, model);
        }
    }

    public static class FakeControllableInstance {
        private final Object currentKeyform;

        FakeControllableInstance(final Object currentKeyform) {
            this.currentKeyform = currentKeyform;
        }

        public Object getCurrentKeyform() {
            return currentKeyform;
        }
    }

    public static final class FakeGRectF {
        final float x;
        final float y;
        final float width;
        final float height;

        public FakeGRectF(final float x, final float y, final float width, final float height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public FakeGVector2 getCenter() {
            return new FakeGVector2(x + width * 0.5f, y + height * 0.5f);
        }
    }

    public static final class FakeCAffine {
        double m00 = 1.0;
        double m01 = 0.0;
        double m02 = 0.0;
        double m10 = 0.0;
        double m11 = 1.0;
        double m12 = 0.0;

        public FakeCAffine() {}

        public void translate(final float tx, final float ty) {
            m02 += m00 * tx + m01 * ty;
            m12 += m10 * tx + m11 * ty;
        }

        public void scale(final float sx, final float sy) {
            m00 *= sx;
            m10 *= sx;
            m01 *= sy;
            m11 *= sy;
        }

        float applyX(final float x, final float y) {
            return (float) (m00 * x + m01 * y + m02);
        }

        float applyY(final float x, final float y) {
            return (float) (m10 * x + m11 * y + m12);
        }
    }

    public static final class FakeAffineTransform {
        final FakeCAffine affine;

        public FakeAffineTransform(final FakeCAffine affine) {
            this.affine = Objects.requireNonNull(affine, "affine");
        }
    }

    public static final class FakeFormTransform {
        public static Object transformDefault(
                final Object form,
                final FakeAffineTransform transform,
                final Object target,
                final int mask,
                final Object marker) {
            FakeCAffine a = transform.affine;
            if (form instanceof FakeForm f) {
                FakeForm copy = new FakeForm();
                copy.drawOrder = f.drawOrder;
                copy.opacity = f.opacity;
                copy.positions = new float[f.positions.length];
                for (int i = 0; i + 1 < f.positions.length; i += 2) {
                    copy.positions[i] = a.applyX(f.positions[i], f.positions[i + 1]);
                    copy.positions[i + 1] = a.applyY(f.positions[i], f.positions[i + 1]);
                }
                for (FakeArtPathPointRef ref : f.artPathPoints) {
                    FakeArtPathPoint src = ref.sourcePoint;
                    float nx = a.applyX(src.curvePosition.x, src.curvePosition.y);
                    float ny = a.applyY(src.curvePosition.x, src.curvePosition.y);
                    copy.artPathPoints.add(new FakeArtPathPointRef(new FakeArtPathPoint(src.index, nx, ny)));
                }
                return copy;
            }
            if (form instanceof FakeWarpDeformerForm wf) {
                FakeWarpDeformerForm copy = new FakeWarpDeformerForm();
                copy.opacity = wf.opacity;
                copy.controlPoints = new float[wf.controlPoints.length];
                for (int i = 0; i + 1 < wf.controlPoints.length; i += 2) {
                    copy.controlPoints[i] = a.applyX(wf.controlPoints[i], wf.controlPoints[i + 1]);
                    copy.controlPoints[i + 1] = a.applyY(wf.controlPoints[i], wf.controlPoints[i + 1]);
                }
                return copy;
            }
            throw new IllegalArgumentException("Unsupported form type: " + form);
        }

        public static void copyDefault(
                final Object dst, final Object src, final Object flag, final int mask, final Object marker) {
            if (FakeModelingHost.CURRENT.failOnSetPositions) {
                throw new IllegalStateException("simulated form copy failure");
            }
            if (dst instanceof FakeForm d && src instanceof FakeForm s) {
                d.positions = s.positions.clone();
                if (!d.artPathPoints.isEmpty() && d.artPathPoints.size() == s.artPathPoints.size()) {
                    for (int i = 0; i < d.artPathPoints.size(); i++) {
                        FakeSplineCurvePoint dp = d.artPathPoints.get(i).sourcePoint.curvePosition;
                        FakeSplineCurvePoint sp = s.artPathPoints.get(i).sourcePoint.curvePosition;
                        dp.x = sp.x;
                        dp.y = sp.y;
                    }
                }
                return;
            }
            if (dst instanceof FakeWarpDeformerForm d && src instanceof FakeWarpDeformerForm s) {
                d.controlPoints = s.controlPoints.clone();
                return;
            }
            throw new IllegalArgumentException("Unsupported copyDefault: " + dst + " <- " + src);
        }
    }

    public static final class FakeModel {
        private final FakeModelingHost host;
        final FakeParameterSet parameterSet = new FakeParameterSet();
        private final java.util.Map<FakeDeformerGuid, FakeRotationDeformer> rotationDeformers =
                new java.util.LinkedHashMap<>();
        private final java.util.Map<String, FakeControllable> registeredObjects = new java.util.LinkedHashMap<>();

        FakeModel(final FakeModelingHost host) {
            this.host = host;
        }

        void registerObject(final FakeControllable controllable) {
            registeredObjects.put(controllable.guid, controllable);
        }

        void registerRotationDeformer(final FakeDeformerGuid guid, final FakeRotationDeformer deformer) {
            rotationDeformers.put(guid, deformer);
        }

        public FakeControllableInstance getObject(final String guid) {
            FakeControllable found = registeredObjects.get(guid);
            if (found == null) {
                for (FakeArtMeshSource mesh : host.document.artMeshes) {
                    if (mesh.guid.equals(guid)) {
                        found = mesh;
                        break;
                    }
                }
            }
            if (found == null && host.artPath.guid.equals(guid)) {
                found = host.artPath;
            }
            if (found == null && host.rotationDeformerSource.guid.equals(guid)) {
                found = host.rotationDeformerSource;
            }
            if (found == null) {
                for (FakeWarpDeformer wd : host.document.deformers) {
                    if (wd.guid.equals(guid)) {
                        found = wd;
                        break;
                    }
                }
            }
            return found != null ? new FakeControllableInstance(found.currentKeyform) : null;
        }

        public FakeRotationDeformer getRotationDeformer(final FakeDeformerGuid guid) {
            return rotationDeformers.get(guid);
        }

        public FakeParameterSet getParameterSet() {
            return parameterSet;
        }

        public FakeArtMeshInstance getArtMesh(final String guid) {
            for (FakeArtMeshSource mesh : host.document.artMeshes) {
                if (mesh.guid.equals(guid)) {
                    return new FakeArtMeshInstance(host, mesh);
                }
            }
            return null;
        }

        public FakeArtPathInstance getArtPath(final String guid) {
            if (host.artPath.guid.equals(guid)) {
                return new FakeArtPathInstance(host.artPath);
            }
            for (FakeArtPathSource extra : host.extraArtPaths) {
                if (extra.guid.equals(guid)) {
                    return new FakeArtPathInstance(extra);
                }
            }
            return null;
        }
    }

    public interface FakePartSourceBase {
        List<Object> getChildren();

        boolean isSketch();

        boolean getEnableDrawOrderGroup();

        boolean getUseOffscreen();
    }

    public static final class FakePartSource implements FakePartSourceBase {
        final String id;
        private final boolean sketch;
        private final boolean enableDrawOrderGroup;
        private final List<Object> children;

        FakePartSource(final String id) {
            this(id, false, false, List.of());
        }

        FakePartSource(final boolean sketch, final boolean enableDrawOrderGroup, final List<?> children) {
            this("part", sketch, enableDrawOrderGroup, children);
        }

        FakePartSource(
                final String id, final boolean sketch, final boolean enableDrawOrderGroup, final List<?> children) {
            this.id = id;
            this.sketch = sketch;
            this.enableDrawOrderGroup = enableDrawOrderGroup;
            this.children = new ArrayList<>(children);
        }

        @Override
        public List<Object> getChildren() {
            return children;
        }

        @Override
        public boolean isSketch() {
            return sketch;
        }

        @Override
        public boolean getEnableDrawOrderGroup() {
            return enableDrawOrderGroup;
        }

        @Override
        public boolean getUseOffscreen() {
            return false;
        }
    }

    public static final class FakeDocument {
        FakeEditModeBase activeEditMode;
        final List<FakeParameter> parameters;
        final List<FakeArtMeshSource> artMeshes;
        FakePartSource rootPart;
        final List<FakeWarpDeformer> deformers = new ArrayList<>();
        final List<Object> extraObjects = new ArrayList<>();
        final FakeParameterSourceSet parameterSourceSet;
        final FakeParameterGroup rootParameterGroup;
        final FakeModelHandler modelHandler;
        int updateInstancesCalls;
        int dirtyCount;

        FakeDocument(
                final FakeEditMode editMode,
                final List<FakeParameter> parameters,
                final List<FakeArtMeshSource> artMeshes) {
            this.activeEditMode = editMode;
            this.parameters = new ArrayList<>(parameters);
            this.parameterSourceSet = new FakeParameterSourceSet(this.parameters);
            this.rootParameterGroup = new FakeParameterGroup(this.parameters);
            this.modelHandler = new FakeModelHandler(this);
            this.artMeshes = new ArrayList<>(artMeshes);
            this.rootPart = new FakePartSource(false, false, artMeshes);
        }

        public FakeParameterSourceSet getParameterSourceSet() {
            return parameterSourceSet;
        }

        public FakeParameterGroup getRootParameterGroup() {
            return rootParameterGroup;
        }

        public FakeModelHandler getHandler() {
            return modelHandler;
        }

        public void setup() {
            FakeModelingHost.CURRENT.setupCalls++;
            if (FakeModelingHost.CURRENT.failOnSetup) {
                throw new IllegalStateException("Injected setup failure");
            }
        }

        public FakePartSource getRootPart() {
            return rootPart;
        }

        public FakeEditModeBase editMode() {
            return activeEditMode;
        }

        public FakeDocument modelSource() {
            return this;
        }

        public Object canvas() {
            return "canvas";
        }

        public List<FakeParameter> getAllParameters() {
            return parameters;
        }

        public List<FakeArtMeshSource> getAllArtMeshes() {
            return artMeshes;
        }

        public List<Object> getAllObjects() {
            List<Object> all = new ArrayList<>(artMeshes);
            all.addAll(deformers);
            all.addAll(extraObjects);
            return all;
        }

        public void addParameterControllableSource(final FakeControllable controllable) {
            Objects.requireNonNull(controllable, "controllable");
            if (controllable instanceof FakeWarpDeformer deformer) {
                deformers.add(deformer);
            }
        }

        public List<FakeWarpDeformer> getAllDeformers() {
            return deformers;
        }

        public void updateModelInstances() {
            updateInstancesCalls++;
        }

        public void updateLastModifiedTime() {
            dirtyCount++;
        }
    }

    public static class FakeSimpleUndo {
        final String label;
        final Object target;
        private final int undoDrawOrder;
        private final float undoOpacity;
        private final float[] undoPositions;
        private final float[] undoArtPathCoords;
        private final float[] undoWarpControlPoints;
        private final float undoRotationScale;
        private final Map<FakeRotationDeformerForm, Float> undoControllableRotScales;
        private final float[] undoMulColor;
        private final float[] undoScrColor;
        private final List<Object> undoExtensions;
        private final List<int[]> undoExtensionSettings;
        private final int undoGeometryBlendGeneration;
        private final FakeDeformerGuid undoDrawableDeformerGuid;
        private final List<FakeKeyformOnGrid> undoGridKeyforms;
        private final Set<FakeParameterGuid> undoGridBoundParams;
        private final List<FakeParameterGuid> undoGridReversedParams;
        private final Map<FakeParameterGuid, List<FakeMorphTarget>> undoMorphTargets;
        private final Runnable customUndo;
        private final Runnable customRedo;
        private int redoDrawOrder;
        private float redoOpacity;
        private float[] redoPositions;
        private float[] redoArtPathCoords;
        private float[] redoWarpControlPoints;
        private float redoRotationScale;
        private Map<FakeRotationDeformerForm, Float> redoControllableRotScales;
        private float[] redoMulColor;
        private float[] redoScrColor;
        private List<Object> redoExtensions;
        private List<int[]> redoExtensionSettings;
        private int redoGeometryBlendGeneration;
        private FakeDeformerGuid redoDrawableDeformerGuid;
        private List<FakeKeyformOnGrid> redoGridKeyforms;
        private List<FakeParameterGuid> redoGridReversedParams;
        private Map<FakeParameterGuid, List<FakeMorphTarget>> redoMorphTargets;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this(label, target, null, null);
        }

        FakeSimpleUndo(final String label, final Object target, final Runnable customUndo, final Runnable customRedo) {
            this.label = Objects.requireNonNull(label, "label");
            this.target = Objects.requireNonNull(target, "target");
            this.customUndo = customUndo;
            this.customRedo = customRedo;
            this.undoGridReversedParams = target instanceof FakeGrid grid ? new ArrayList<>(grid.reversedParams) : null;
            this.undoGridBoundParams = target instanceof FakeControllable c && c.keyformGrid() != null
                    ? new HashSet<>(c.keyformGrid().boundParameters)
                    : null;
            if (target instanceof FakeForm form) {
                this.undoDrawOrder = form.drawOrder;
                this.undoOpacity = form.opacity;
                this.undoPositions = form.positions.clone();
                this.undoArtPathCoords = snapshotArtPathCoords(form.artPathPoints);
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = form.multiplyColor.snapshot();
                this.undoScrColor = form.screenColor.snapshot();
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
                this.undoDrawableDeformerGuid = null;
                this.undoGridKeyforms = null;
                this.undoMorphTargets = null;
            } else if (target instanceof FakeDeformerForm df) {
                this.undoDrawOrder = 0;
                this.undoOpacity = df.opacity;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = df instanceof FakeWarpDeformerForm wf ? wf.controlPoints.clone() : null;
                this.undoRotationScale = df instanceof FakeRotationDeformerForm rf ? rf.scale : 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = df.multiplyColor.snapshot();
                this.undoScrColor = df.screenColor.snapshot();
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
                this.undoDrawableDeformerGuid = null;
                this.undoGridKeyforms = null;
                this.undoMorphTargets = null;
            } else if (target instanceof FakePartForm pf) {
                this.undoDrawOrder = pf.drawOrder;
                this.undoOpacity = pf.opacity;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = pf.multiplyColor.snapshot();
                this.undoScrColor = pf.screenColor.snapshot();
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
                this.undoDrawableDeformerGuid = null;
                this.undoGridKeyforms = null;
                this.undoMorphTargets = null;
            } else if (target instanceof FakeAliasForm af) {
                this.undoDrawOrder = af.drawOrder;
                this.undoOpacity = af.opacity;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = af.multiplyColor.snapshot();
                this.undoScrColor = af.screenColor.snapshot();
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
                this.undoDrawableDeformerGuid = null;
                this.undoGridKeyforms = null;
                this.undoMorphTargets = null;
            } else if (target instanceof FakeArtMeshSource mesh) {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = null;
                this.undoScrColor = null;
                this.undoExtensions = new ArrayList<>(mesh.extensions);
                this.undoExtensionSettings = snapshotExtensionSettings(mesh.extensions);
                this.undoGeometryBlendGeneration = mesh.geometryBlendGeneration;
                this.undoDrawableDeformerGuid = mesh.drawableTargetDeformerGuid;
                this.undoGridKeyforms = new ArrayList<>(mesh.keyformGrid().keyformsOnGrid);
                this.undoMorphTargets = mesh.morphTargetSet.snapshot();
            } else if (target instanceof FakeControllable controllable) {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = snapshotRotationScales(controllable);
                this.undoMulColor = null;
                this.undoScrColor = null;
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = controllable.geometryBlendGeneration;
                this.undoDrawableDeformerGuid =
                        controllable instanceof FakeDrawableSource ds ? ds.drawableTargetDeformerGuid : null;
                this.undoGridKeyforms = controllable.keyformGrid() != null
                        ? new ArrayList<>(controllable.keyformGrid().keyformsOnGrid)
                        : null;
                this.undoMorphTargets = controllable.morphTargetSet.snapshot();
            } else {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoArtPathCoords = null;
                this.undoWarpControlPoints = null;
                this.undoRotationScale = 0f;
                this.undoControllableRotScales = null;
                this.undoMulColor = null;
                this.undoScrColor = null;
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
                this.undoDrawableDeformerGuid = null;
                this.undoGridKeyforms = null;
                this.undoMorphTargets = null;
            }
        }

        private static float[] snapshotArtPathCoords(final List<FakeArtPathPointRef> refs) {
            if (refs.isEmpty()) {
                return null;
            }
            float[] coords = new float[refs.size() * 2];
            for (int i = 0; i < refs.size(); i++) {
                FakeSplineCurvePoint pt = refs.get(i).sourcePoint.curvePosition;
                coords[i * 2] = pt.x;
                coords[i * 2 + 1] = pt.y;
            }
            return coords;
        }

        private static void restoreArtPathCoords(final List<FakeArtPathPointRef> refs, final float[] coords) {
            if (coords == null || refs.size() * 2 != coords.length) {
                return;
            }
            for (int i = 0; i < refs.size(); i++) {
                FakeSplineCurvePoint pt = refs.get(i).sourcePoint.curvePosition;
                pt.x = coords[i * 2];
                pt.y = coords[i * 2 + 1];
            }
        }

        private static Map<FakeRotationDeformerForm, Float> snapshotRotationScales(
                final FakeControllable controllable) {
            Map<FakeRotationDeformerForm, Float> map = new LinkedHashMap<>();
            for (Object kf : controllable.keyforms()) {
                if (kf instanceof FakeRotationDeformerForm rf) {
                    map.put(rf, rf.scale);
                }
            }
            return map.isEmpty() ? null : map;
        }

        private static List<int[]> snapshotExtensionSettings(final List<Object> extensions) {
            List<int[]> snapshots = new ArrayList<>(extensions.size());
            for (Object ext : extensions) {
                if (ext instanceof FakeMeshGeneratorExtension mg) {
                    snapshots.add(new int[] {
                        mg.setting.outerDensity,
                        mg.setting.innerDensity,
                        mg.setting.margin,
                        mg.setting.innerMargin,
                        mg.setting.minMargin,
                        Float.floatToRawIntBits(mg.setting.densityScale),
                        mg.setting.minBoundsPt,
                        mg.setting.thresholdAlpha
                    });
                } else {
                    snapshots.add(null);
                }
            }
            return snapshots;
        }

        private static void restoreExtensionSettings(final List<Object> extensions, final List<int[]> snapshots) {
            for (int i = 0; i < extensions.size() && i < snapshots.size(); i++) {
                if (extensions.get(i) instanceof FakeMeshGeneratorExtension mg && snapshots.get(i) != null) {
                    int[] s = snapshots.get(i);
                    mg.setting.outerDensity = s[0];
                    mg.setting.innerDensity = s[1];
                    mg.setting.margin = s[2];
                    mg.setting.innerMargin = s[3];
                    mg.setting.minMargin = s[4];
                    mg.setting.densityScale = Float.intBitsToFloat(s[5]);
                    mg.setting.minBoundsPt = s[6];
                    mg.setting.thresholdAlpha = s[7];
                }
            }
        }

        void undo() {
            if (customUndo != null) {
                customUndo.run();
                return;
            }
            if (target instanceof FakeForm form) {
                this.redoDrawOrder = form.drawOrder;
                this.redoOpacity = form.opacity;
                this.redoPositions = form.positions.clone();
                this.redoArtPathCoords = snapshotArtPathCoords(form.artPathPoints);
                this.redoMulColor = form.multiplyColor.snapshot();
                this.redoScrColor = form.screenColor.snapshot();
                form.drawOrder = undoDrawOrder;
                form.opacity = undoOpacity;
                form.positions = undoPositions.clone();
                restoreArtPathCoords(form.artPathPoints, undoArtPathCoords);
                form.multiplyColor.restore(undoMulColor);
                form.screenColor.restore(undoScrColor);
            } else if (target instanceof FakeDeformerForm df) {
                this.redoOpacity = df.opacity;
                this.redoMulColor = df.multiplyColor.snapshot();
                this.redoScrColor = df.screenColor.snapshot();
                df.opacity = undoOpacity;
                df.multiplyColor.restore(undoMulColor);
                df.screenColor.restore(undoScrColor);
                if (df instanceof FakeWarpDeformerForm wf && undoWarpControlPoints != null) {
                    this.redoWarpControlPoints = wf.controlPoints.clone();
                    wf.controlPoints = undoWarpControlPoints.clone();
                } else if (df instanceof FakeRotationDeformerForm rf) {
                    this.redoRotationScale = rf.scale;
                    rf.scale = undoRotationScale;
                }
            } else if (target instanceof FakePartForm pf) {
                this.redoDrawOrder = pf.drawOrder;
                this.redoOpacity = pf.opacity;
                this.redoMulColor = pf.multiplyColor.snapshot();
                this.redoScrColor = pf.screenColor.snapshot();
                pf.drawOrder = undoDrawOrder;
                pf.opacity = undoOpacity;
                pf.multiplyColor.restore(undoMulColor);
                pf.screenColor.restore(undoScrColor);
            } else if (target instanceof FakeAliasForm af) {
                this.redoDrawOrder = af.drawOrder;
                this.redoOpacity = af.opacity;
                this.redoMulColor = af.multiplyColor.snapshot();
                this.redoScrColor = af.screenColor.snapshot();
                af.drawOrder = undoDrawOrder;
                af.opacity = undoOpacity;
                af.multiplyColor.restore(undoMulColor);
                af.screenColor.restore(undoScrColor);
            } else if (target instanceof FakeArtMeshSource mesh) {
                this.redoExtensions = new ArrayList<>(mesh.extensions);
                this.redoExtensionSettings = snapshotExtensionSettings(mesh.extensions);
                this.redoGeometryBlendGeneration = mesh.geometryBlendGeneration;
                this.redoDrawableDeformerGuid = mesh.drawableTargetDeformerGuid;
                this.redoGridKeyforms = new ArrayList<>(mesh.keyformGrid().keyformsOnGrid);
                this.redoMorphTargets = mesh.morphTargetSet.snapshot();
                mesh.extensions.clear();
                mesh.extensions.addAll(undoExtensions);
                restoreExtensionSettings(mesh.extensions, undoExtensionSettings);
                mesh.geometryBlendGeneration = undoGeometryBlendGeneration;
                mesh.drawableTargetDeformerGuid = undoDrawableDeformerGuid;
                mesh.keyformGrid().keyformsOnGrid.clear();
                mesh.keyformGrid().keyformsOnGrid.addAll(undoGridKeyforms);
                mesh.morphTargetSet.restore(undoMorphTargets);
            } else if (target instanceof FakeControllable controllable) {
                this.redoGeometryBlendGeneration = controllable.geometryBlendGeneration;
                controllable.geometryBlendGeneration = undoGeometryBlendGeneration;
                if (controllable instanceof FakeDrawableSource ds) {
                    this.redoDrawableDeformerGuid = ds.drawableTargetDeformerGuid;
                    ds.drawableTargetDeformerGuid = undoDrawableDeformerGuid;
                }
                if (undoGridKeyforms != null && controllable.keyformGrid() != null) {
                    this.redoGridKeyforms = new ArrayList<>(controllable.keyformGrid().keyformsOnGrid);
                    controllable.keyformGrid().keyformsOnGrid.clear();
                    controllable.keyformGrid().keyformsOnGrid.addAll(undoGridKeyforms);
                }
                if (undoGridBoundParams != null && controllable.keyformGrid() != null) {
                    controllable.keyformGrid().boundParameters.clear();
                    controllable.keyformGrid().boundParameters.addAll(undoGridBoundParams);
                }
                if (undoMorphTargets != null) {
                    this.redoMorphTargets = controllable.morphTargetSet.snapshot();
                    controllable.morphTargetSet.restore(undoMorphTargets);
                }
                if (undoControllableRotScales != null) {
                    this.redoControllableRotScales = snapshotRotationScales(controllable);
                    for (var entry : undoControllableRotScales.entrySet()) {
                        entry.getKey().scale = entry.getValue();
                    }
                }
            } else if (target instanceof FakeGrid grid && undoGridReversedParams != null) {
                this.redoGridReversedParams = new ArrayList<>(grid.reversedParams);
                grid.reversedParams.clear();
                grid.reversedParams.addAll(undoGridReversedParams);
            }
        }

        void redo() {
            if (customRedo != null) {
                customRedo.run();
                return;
            }
            if (target instanceof FakeGrid grid && redoGridReversedParams != null) {
                grid.reversedParams.clear();
                grid.reversedParams.addAll(redoGridReversedParams);
                return;
            }
            if (target instanceof FakeForm form) {
                form.drawOrder = redoDrawOrder;
                form.opacity = redoOpacity;
                form.positions = redoPositions.clone();
                restoreArtPathCoords(form.artPathPoints, redoArtPathCoords);
                form.multiplyColor.restore(redoMulColor);
                form.screenColor.restore(redoScrColor);
            } else if (target instanceof FakeDeformerForm df) {
                df.opacity = redoOpacity;
                df.multiplyColor.restore(redoMulColor);
                df.screenColor.restore(redoScrColor);
                if (df instanceof FakeWarpDeformerForm wf && redoWarpControlPoints != null) {
                    wf.controlPoints = redoWarpControlPoints.clone();
                } else if (df instanceof FakeRotationDeformerForm rf) {
                    rf.scale = redoRotationScale;
                }
            } else if (target instanceof FakePartForm pf) {
                pf.drawOrder = redoDrawOrder;
                pf.opacity = redoOpacity;
                pf.multiplyColor.restore(redoMulColor);
                pf.screenColor.restore(redoScrColor);
            } else if (target instanceof FakeAliasForm af) {
                af.drawOrder = redoDrawOrder;
                af.opacity = redoOpacity;
                af.multiplyColor.restore(redoMulColor);
                af.screenColor.restore(redoScrColor);
            } else if (target instanceof FakeArtMeshSource mesh) {
                mesh.extensions.clear();
                mesh.extensions.addAll(redoExtensions);
                restoreExtensionSettings(mesh.extensions, redoExtensionSettings);
                mesh.geometryBlendGeneration = redoGeometryBlendGeneration;
                mesh.drawableTargetDeformerGuid = redoDrawableDeformerGuid;
                mesh.keyformGrid().keyformsOnGrid.clear();
                mesh.keyformGrid().keyformsOnGrid.addAll(redoGridKeyforms);
                mesh.morphTargetSet.restore(redoMorphTargets);
            } else if (target instanceof FakeControllable controllable) {
                controllable.geometryBlendGeneration = redoGeometryBlendGeneration;
                if (controllable instanceof FakeDrawableSource ds) {
                    ds.drawableTargetDeformerGuid = redoDrawableDeformerGuid;
                }
                if (redoGridKeyforms != null && controllable.keyformGrid() != null) {
                    controllable.keyformGrid().keyformsOnGrid.clear();
                    controllable.keyformGrid().keyformsOnGrid.addAll(redoGridKeyforms);
                }
                if (redoMorphTargets != null) {
                    controllable.morphTargetSet.restore(redoMorphTargets);
                }
                if (redoControllableRotScales != null) {
                    for (var entry : redoControllableRotScales.entrySet()) {
                        entry.getKey().scale = entry.getValue();
                    }
                }
            }
        }
    }

    public interface FakeUndoListener {
        void undoRedoExecuted(Object event);
    }

    public static final class FakeExtendedInterpolationExtension {
        final FakeControllable owner;
        final Map<FakeParameterGuid, String> normalSettings = new LinkedHashMap<>();
        final Map<FakeParameterGuid, String> morphSettings = new LinkedHashMap<>();
        int setupFormStructureCalls;
        boolean cacheConsistent = true;

        FakeExtendedInterpolationExtension(final FakeControllable owner) {
            this.owner = owner;
        }
    }

    public static final class FakeUndoAddOrRemoveExtension extends FakeSimpleUndo {
        public FakeUndoAddOrRemoveExtension(
                final FakeControllable source, final Object item, final int insertIndex, final boolean isAdd) {
            super(
                    isAdd ? "Add" : "Remove",
                    source,
                    () -> {
                        if (isAdd) {
                            source.extensions.remove(item);
                        } else {
                            int idx = Math.max(0, Math.min(insertIndex, source.extensions.size()));
                            source.extensions.add(idx, item);
                        }
                    },
                    () -> {
                        if (isAdd) {
                            int idx = Math.max(0, Math.min(insertIndex, source.extensions.size()));
                            source.extensions.add(idx, item);
                        } else {
                            source.extensions.remove(item);
                        }
                    });
            if (FakeModelingHost.CURRENT != null) {
                FakeModelingHost.CURRENT.addRemoveExtensionUndoCreatedCount++;
            }
        }
    }

    public static final class FakeGroupUndo {
        final String label;
        final List<FakeSimpleUndo> items = new ArrayList<>();
        final List<FakeUndoListener> listeners = new ArrayList<>();

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public void plusAssign(final FakeSimpleUndo undo) {
            items.add(Objects.requireNonNull(undo, "undo"));
        }

        public boolean addUndoRedoListener(final FakeUndoListener listener) {
            listeners.add(Objects.requireNonNull(listener, "listener"));
            return true;
        }

        void undo() {
            for (int i = items.size() - 1; i >= 0; i--) {
                items.get(i).undo();
            }
            for (FakeUndoListener listener : List.copyOf(listeners)) {
                listener.undoRedoExecuted(this);
            }
        }

        void redo() {
            for (FakeSimpleUndo item : items) {
                item.redo();
            }
            for (FakeUndoListener listener : List.copyOf(listeners)) {
                listener.undoRedoExecuted(this);
            }
        }
    }

    public static final class FakeUndoManager {
        final List<FakeGroupUndo> history = new ArrayList<>();
        int pos;
        int undoCount;

        void push(final FakeGroupUndo group) {
            while (history.size() > pos) {
                history.remove(history.size() - 1);
            }
            history.add(group);
            pos = history.size();
        }

        public int position() {
            return pos;
        }

        public void undo() {
            if (pos > 0) {
                pos--;
                history.get(pos).undo();
                undoCount++;
            }
        }

        public void redo() {
            if (pos < history.size()) {
                history.get(pos).redo();
                pos++;
            }
        }
    }

    public abstract static class FakeEditModeBase {
        final FakeUndoManager undoManager;
        boolean editing;
        int beginEditCalls;

        FakeEditModeBase(final FakeUndoManager undoManager) {
            this.undoManager = undoManager;
        }

        public boolean isEditing() {
            return editing;
        }

        public FakeGroupUndo beginEdit(final String label) {
            beginEditCalls++;
            editing = true;
            FakeGroupUndo group = new FakeGroupUndo(label);
            undoManager.push(group);
            return group;
        }

        public void endEdit(final boolean cancel, final List<?> changed) {
            editing = false;
        }

        public static boolean endEditDefault(
                final FakeEditModeBase editMode,
                final boolean commit,
                final Object selection,
                final int mode,
                final Object owner) {
            editMode.editing = false;
            return true;
        }

        public FakeUndoManager undoManager() {
            return undoManager;
        }
    }

    public static final class FakeEditMode extends FakeEditModeBase {
        FakeEditMode(final FakeUndoManager undoManager) {
            super(undoManager);
        }

        @Override
        public FakeGroupUndo beginEdit(final String label) {
            return super.beginEdit(label);
        }

        @Override
        public void endEdit(final boolean cancel, final List<?> changed) {
            super.endEdit(cancel, changed);
        }

        @Override
        public FakeUndoManager undoManager() {
            return super.undoManager();
        }

        public FakeSelector selector() {
            return FakeModelingHost.CURRENT.selector;
        }
    }

    public static final class FakeMeshEditData {
        private final FakeArtMeshSource artMesh;

        FakeMeshEditData(final FakeArtMeshSource artMesh) {
            this.artMesh = artMesh;
        }

        public FakeArtMeshSource artMesh() {
            return artMesh;
        }
    }

    public static final class FakeMeshEditorEditMode extends FakeEditModeBase {
        private final List<FakeMeshEditData> editDataList;

        FakeMeshEditorEditMode(final FakeUndoManager undoManager, final List<FakeMeshEditData> editDataList) {
            super(undoManager);
            this.editDataList = new ArrayList<>(editDataList);
        }

        @Override
        public FakeUndoManager undoManager() {
            return super.undoManager();
        }

        public List<FakeMeshEditData> getEditDataList() {
            return editDataList;
        }
    }

    public static final class FakeSelector {
        private List<?> items;

        FakeSelector(final List<?> items) {
            this.items = new ArrayList<>(items);
        }

        void setItems(final List<?> items) {
            this.items = new ArrayList<>(items);
        }

        public List<?> selected() {
            return items;
        }
    }

    public static final class FakeUpdateManager {
        public static void updateInspector(final FakeUpdateManager mgr, final int a, final int b, final Object c) {
            FakeModelingHost.CURRENT.inspectorUpdates++;
        }
    }

    public enum FakeUiEvent {
        START_ADJUSTING,
        ADJUSTING,
        END_ADJUSTING,
        UPDATED_DIRECTLY
    }

    public interface FakeFunction0 {
        Object invoke();
    }

    public static final class FakeMeshSetting {
        static final int DEFAULT_INNER_MARGIN = 11;
        static final int DEFAULT_MIN_MARGIN = 4;
        static final float DEFAULT_DENSITY_SCALE = 1.25f;
        static final int DEFAULT_MIN_BOUNDS_PT = 9;
        static final int DEFAULT_THRESHOLD_ALPHA = 32;

        int outerDensity;
        int innerDensity;
        int margin;
        int innerMargin = DEFAULT_INNER_MARGIN;
        int minMargin = DEFAULT_MIN_MARGIN;
        float densityScale = DEFAULT_DENSITY_SCALE;
        int minBoundsPt = DEFAULT_MIN_BOUNDS_PT;
        int thresholdAlpha = DEFAULT_THRESHOLD_ALPHA;

        public void setOuterDensity(final int v) {
            outerDensity = v;
        }

        public void setInnerDensity(final int v) {
            innerDensity = v;
        }

        public void setMargin(final int v) {
            margin = v;
        }

        public void setInnerMargin(final int v) {
            innerMargin = v;
        }

        public void setMinMargin(final int v) {
            minMargin = v;
        }

        public void setDensityScale(final float v) {
            densityScale = v;
        }

        public void setMinBoundsPt(final int v) {
            minBoundsPt = v;
        }

        public void setThresholdAlpha(final int v) {
            thresholdAlpha = v;
        }
    }

    public static final class FakeFloatColor {
        float r;
        float g;
        float b;
        float a;

        FakeFloatColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        void set(final float r, final float g, final float b) {
            this.r = r;
            this.g = g;
            this.b = b;
        }

        float[] snapshot() {
            return new float[] {r, g, b, a};
        }

        void restore(final float[] s) {
            if (s != null) {
                r = s[0];
                g = s[1];
                b = s[2];
                a = s[3];
            }
        }

        public float getR() {
            return r;
        }

        public float getG() {
            return g;
        }

        public float getB() {
            return b;
        }

        public float getA() {
            return a;
        }

        public void setR(final float v) {
            r = v;
        }

        public void setG(final float v) {
            g = v;
        }

        public void setB(final float v) {
            b = v;
        }

        public void setA(final float v) {
            a = v;
        }

        public FakeFloatColor clamp() {
            r = Math.max(0f, Math.min(1f, r));
            g = Math.max(0f, Math.min(1f, g));
            b = Math.max(0f, Math.min(1f, b));
            a = Math.max(0f, Math.min(1f, a));
            return this;
        }
    }

    public static final class FakeForm {
        int drawOrder = 500;
        float opacity = 1.0f;
        float[] positions = new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f};
        final FakeFloatColor multiplyColor = new FakeFloatColor(1f, 1f, 1f, 1f);
        final FakeFloatColor screenColor = new FakeFloatColor(0f, 0f, 0f, 1f);
        final List<FakeArtPathPointRef> artPathPoints = new ArrayList<>();
        boolean corruptOpacityReadback;

        public float[] getPositions() {
            return positions;
        }

        public void setPositions(final float[] next) {
            Objects.requireNonNull(next, "positions must not be null");
            if (FakeModelingHost.CURRENT.failOnSetPositions) {
                throw new IllegalStateException("simulated setPositions failure");
            }
            positions = next;
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int v) {
            FakeModelingHost.CURRENT.drawOrderSetCalls++;
            if (FakeModelingHost.CURRENT.failOnDrawOrderCallNumber > 0
                    && FakeModelingHost.CURRENT.drawOrderSetCalls
                            == FakeModelingHost.CURRENT.failOnDrawOrderCallNumber) {
                throw new IllegalStateException("simulated draw-order failure");
            }
            drawOrder = v;
        }

        public float getOpacity() {
            return corruptOpacityReadback ? opacity + 0.5f : opacity;
        }

        public void setOpacity(final float v) {
            opacity = v;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }

        public List<FakeArtPathPointRef> getAllPointRef() {
            return artPathPoints;
        }

        public FakeGRectF getBoundsRect() {
            if (!artPathPoints.isEmpty()) {
                float minX = Float.POSITIVE_INFINITY;
                float minY = Float.POSITIVE_INFINITY;
                float maxX = Float.NEGATIVE_INFINITY;
                float maxY = Float.NEGATIVE_INFINITY;
                for (FakeArtPathPointRef ref : artPathPoints) {
                    FakeSplineCurvePoint pt = ref.sourcePoint.curvePosition;
                    minX = Math.min(minX, pt.x);
                    minY = Math.min(minY, pt.y);
                    maxX = Math.max(maxX, pt.x);
                    maxY = Math.max(maxY, pt.y);
                }
                return new FakeGRectF(minX, minY, maxX - minX, maxY - minY);
            }
            if (positions == null || positions.length < 2) {
                return new FakeGRectF(0f, 0f, 0f, 0f);
            }
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i + 1 < positions.length; i += 2) {
                minX = Math.min(minX, positions[i]);
                minY = Math.min(minY, positions[i + 1]);
                maxX = Math.max(maxX, positions[i]);
                maxY = Math.max(maxY, positions[i + 1]);
            }
            return new FakeGRectF(minX, minY, maxX - minX, maxY - minY);
        }

        public String guid() {
            return "guid-1";
        }

        public String id() {
            return "ParamAngleX";
        }
    }

    public static class FakeDeformerForm {
        float opacity = 1.0f;
        final FakeFloatColor multiplyColor = new FakeFloatColor(1f, 1f, 1f, 1f);
        final FakeFloatColor screenColor = new FakeFloatColor(0f, 0f, 0f, 1f);

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float v) {
            opacity = v;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }
    }

    public static final class FakeWarpDeformerForm extends FakeDeformerForm {
        float[] controlPoints = new float[] {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
    }

    public static final class FakeRotationDeformerForm extends FakeDeformerForm {
        float scale;
        float angle;

        FakeRotationDeformerForm() {
            this(1.0f);
        }

        FakeRotationDeformerForm(final float scale) {
            this.scale = scale;
        }

        public float getScale() {
            return scale;
        }

        public void setScale(final float scale) {
            this.scale = scale;
        }

        public float getAngle() {
            return angle;
        }

        public void setAngle(final float angle) {
            if (FakeModelingHost.CURRENT != null && FakeModelingHost.CURRENT.failOnSetAngle) {
                throw new IllegalStateException("Injected setAngle failure");
            }
            this.angle = angle;
        }
    }

    public static final class FakePartForm {
        float opacity = 1.0f;
        int drawOrder = 500;
        final FakeFloatColor multiplyColor = new FakeFloatColor(1f, 1f, 1f, 1f);
        final FakeFloatColor screenColor = new FakeFloatColor(0f, 0f, 0f, 1f);

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float v) {
            opacity = v;
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int v) {
            drawOrder = v;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }
    }

    public static final class FakeAliasForm {
        float opacity = 1.0f;
        int drawOrder = 500;
        final FakeFloatColor multiplyColor = new FakeFloatColor(1f, 1f, 1f, 1f);
        final FakeFloatColor screenColor = new FakeFloatColor(0f, 0f, 0f, 1f);

        public float getOpacity() {
            return opacity;
        }

        public void setOpacity(final float v) {
            opacity = v;
        }

        public int getDrawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int v) {
            drawOrder = v;
        }

        public FakeFloatColor getMultiplyColor() {
            return multiplyColor;
        }

        public FakeFloatColor getScreenColor() {
            return screenColor;
        }
    }

    public static final class FakeDeformerGuid {
        static final FakeDeformerGuid ROOT = new FakeDeformerGuid("ROOT");
        public static final CompanionClass Companion = new CompanionClass();
        final String value;

        FakeDeformerGuid(final String value) {
            this.value = value;
        }

        public static final class CompanionClass {
            public FakeDeformerGuid getRoot() {
                return ROOT;
            }
        }
    }

    public static final class FakeRotationDeformer extends FakeControllableInstance {
        final String guid;
        final FakeRotationDeformerSource source;

        FakeRotationDeformer(final String guid, final FakeRotationDeformerSource source) {
            super(source.currentKeyform);
            this.guid = guid;
            this.source = source;
        }

        @Override
        public Object getCurrentKeyform() {
            return source.currentKeyform;
        }
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public static final class FakeParameterGuid {
        final String value;

        FakeParameterGuid(final String value) {
            this.value = value;
        }
    }

    public static final class FakeParameterType {
        public static final FakeParameterType NORMAL = new FakeParameterType("NORMAL");
        public static final FakeParameterType MORPH_TARGET = new FakeParameterType("MORPH_TARGET");
        final String name;

        private FakeParameterType(final String name) {
            this.name = name;
        }
    }

    public static final class FakeParameterSourceSet {
        private final List<FakeParameter> parameters;

        FakeParameterSourceSet(final List<FakeParameter> parameters) {
            this.parameters = parameters;
        }

        public FakeParameter get(final FakeId id) {
            if (id == null) {
                return null;
            }
            for (FakeParameter p : parameters) {
                if (id.getIdString().equals(p.getId().getIdString())) {
                    return p;
                }
            }
            return null;
        }
    }

    public static final class FakeParameterGroup {
        private final List<FakeParameter> children;

        FakeParameterGroup(final List<FakeParameter> children) {
            this.children = children;
        }

        public List<FakeParameter> getChildren() {
            return children;
        }
    }

    public static final class FakeModelHandler {
        private final FakeDocument document;

        FakeModelHandler(final FakeDocument document) {
            this.document = document;
        }

        public FakeSimpleUndo addParameter(
                final FakeParameterGroup group, final FakeParameter parameter, final int index) {
            group.getChildren().add(index, parameter);
            FakeModelingHost.CURRENT.lastAddedParameterIndex = index;
            FakeModelingHost.CURRENT.model.parameterSet.setDefault(parameter.getGuid(), parameter.getDefaultValue());
            return new FakeSimpleUndo(
                    "add-parameter",
                    parameter,
                    () -> {
                        group.getChildren().remove(parameter);
                        FakeModelingHost.CURRENT.model.parameterSet.defaults.remove(parameter.getGuid());
                        FakeModelingHost.CURRENT.model.parameterSet.values.remove(parameter.getGuid());
                    },
                    () -> {
                        int bounded = Math.min(index, group.getChildren().size());
                        group.getChildren().add(bounded, parameter);
                        FakeModelingHost.CURRENT.model.parameterSet.setDefault(
                                parameter.getGuid(), parameter.getDefaultValue());
                    });
        }
    }

    public static final class FakeParameter {
        final FakeId id;
        final String name;
        final FakeParameterGuid guid;
        final float minValue;
        final float maxValue;
        final float defaultValue;
        final String description;
        final FakeParameterType type;
        final boolean morphTarget;

        FakeParameter(
                final String id,
                final FakeParameterGuid guid,
                final float minValue,
                final float maxValue,
                final float defaultValue) {
            this(id, guid, minValue, maxValue, defaultValue, false);
        }

        FakeParameter(
                final String id,
                final FakeParameterGuid guid,
                final float minValue,
                final float maxValue,
                final float defaultValue,
                final boolean morphTarget) {
            this(
                    new FakeId(id),
                    id,
                    minValue,
                    maxValue,
                    defaultValue,
                    "",
                    guid,
                    morphTarget ? FakeParameterType.MORPH_TARGET : FakeParameterType.NORMAL);
        }

        public FakeParameter(
                final FakeId id,
                final String name,
                final float minValue,
                final float maxValue,
                final float defaultValue,
                final String description,
                final FakeParameterGuid guid,
                final FakeParameterType type) {
            this.id = Objects.requireNonNull(id, "id");
            this.name = Objects.requireNonNull(name, "name");
            this.guid = guid != null ? guid : new FakeParameterGuid("param-guid-" + id.getIdString());
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.defaultValue = defaultValue;
            this.description = description == null ? "" : description;
            this.type = type != null ? type : FakeParameterType.NORMAL;
            this.morphTarget = this.type == FakeParameterType.MORPH_TARGET;
        }

        public FakeId getId() {
            return id;
        }

        public FakeParameterGuid getGuid() {
            return guid;
        }

        public float getMinValue() {
            return minValue;
        }

        public float getMaxValue() {
            return maxValue;
        }

        public float getDefaultValue() {
            return defaultValue;
        }

        public boolean isNormal() {
            return !morphTarget;
        }

        public boolean isMorphTarget() {
            return morphTarget;
        }
    }

    public static final class FakeParameterSet {
        final Map<FakeParameterGuid, Float> values = new LinkedHashMap<>();
        final Map<FakeParameterGuid, Float> defaults = new LinkedHashMap<>();

        void setDefault(final FakeParameterGuid guid, final float val) {
            defaults.put(guid, val);
            values.putIfAbsent(guid, val);
        }

        float getValue(final FakeParameterGuid guid) {
            return values.getOrDefault(guid, defaults.getOrDefault(guid, 0f));
        }

        public FakeParameterSet deepCopy(final FakeParameterSet ignored) {
            FakeParameterSet copy = new FakeParameterSet();
            copy.defaults.putAll(defaults);
            copy.values.putAll(values);
            return copy;
        }

        public void setDefaultValues() {
            values.clear();
            values.putAll(defaults);
        }

        public void setValue(final FakeParameterGuid guid, final float val) {
            values.put(guid, val);
        }

        public void setValuesById(final FakeParameterSet other) {
            values.clear();
            values.putAll(other.values);
        }
    }

    public static final class FakeMorphTarget {
        float keyValue;
        final Object keyformGuid;

        FakeMorphTarget(final float keyValue, final Object keyformGuid) {
            this.keyValue = keyValue;
            this.keyformGuid = keyformGuid;
        }

        public Float getKeyValue() {
            return keyValue;
        }

        public Object getKeyformGuid() {
            return keyformGuid;
        }
    }

    public static final class FakeMorphTargetSet {
        final Map<FakeParameterGuid, List<FakeMorphTarget>> byParam = new LinkedHashMap<>();

        void add(final FakeParameterGuid guid, final FakeMorphTarget target) {
            byParam.computeIfAbsent(guid, ignored -> new ArrayList<>()).add(target);
        }

        public boolean contains(final FakeParameterGuid guid) {
            List<FakeMorphTarget> list = byParam.get(guid);
            return list != null && !list.isEmpty();
        }

        Map<FakeParameterGuid, List<FakeMorphTarget>> snapshot() {
            Map<FakeParameterGuid, List<FakeMorphTarget>> snap = new LinkedHashMap<>();
            for (var e : byParam.entrySet()) {
                snap.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
            return snap;
        }

        void restore(final Map<FakeParameterGuid, List<FakeMorphTarget>> snap) {
            byParam.clear();
            for (var e : snap.entrySet()) {
                byParam.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
        }

        public List<FakeMorphTarget> getMorphTargetListForParameter(final FakeParameterGuid guid) {
            return byParam.getOrDefault(guid, List.of());
        }
    }

    public static final class FakeMorphTargetUtils {
        public static final FakeMorphTargetUtils INSTANCE = new FakeMorphTargetUtils();

        public List<FakeMorphTarget> getActiveList(
                final FakeControllable controllable, final FakeParameterSet paramSet) {
            List<FakeMorphTarget> active = new ArrayList<>();
            for (var entry : controllable.morphTargetSet.byParam.entrySet()) {
                float cur = paramSet.getValue(entry.getKey());
                for (FakeMorphTarget mt : entry.getValue()) {
                    if (Math.abs(mt.keyValue - cur) <= 1e-4f) {
                        active.add(mt);
                    }
                }
            }
            return active;
        }

        public void addKey(
                final FakeModel model,
                final FakeControllable controllable,
                final float keyValue,
                final FakeParameterGuid paramGuid,
                final FakeGroupUndo groupUndo) {
            String kfGuid = "morph-kf-" + paramGuid.value + "-" + keyValue;
            FakeForm kf =
                    controllable instanceof FakeArtPathSource ap ? ap.createDefaultArtPathKeyform() : new FakeForm();
            controllable.keyformsByGuid.put(kfGuid, kf);
            controllable.morphTargetSet.add(paramGuid, new FakeMorphTarget(keyValue, kfGuid));
        }

        public FakeSimpleUndo changeParameter(
                final FakeMorphTarget target, final FakeParameterGuid paramGuid, final Float newKeyValue) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(paramGuid, "paramGuid");
            Objects.requireNonNull(newKeyValue, "newKeyValue");
            final float oldValue = target.keyValue;
            final float nextValue = newKeyValue;
            // Native ChangeMorphTargetParameterUndoRedo constructor immediately invokes redo().
            target.keyValue = nextValue;
            FakeModelingHost.CURRENT.morphTargetReverseCalls++;
            return new FakeSimpleUndo(
                    "ChangeMorphTargetParameter",
                    target,
                    () -> target.keyValue = oldValue,
                    () -> target.keyValue = nextValue);
        }
    }

    public static final class FakeOffscreenPartSource extends FakeControllable implements FakePartSourceBase {
        final boolean useOffscreen;
        final FakePartForm partForm = new FakePartForm();

        FakeOffscreenPartSource(final String id, final boolean useOffscreen) {
            super(id, id);
            this.useOffscreen = useOffscreen;
        }

        @Override
        public List<Object> getChildren() {
            return List.of();
        }

        @Override
        public boolean isSketch() {
            return false;
        }

        @Override
        public boolean getEnableDrawOrderGroup() {
            return false;
        }

        @Override
        public boolean getUseOffscreen() {
            return useOffscreen;
        }

        @Override
        public List<?> keyforms() {
            return List.of(partForm);
        }
    }

    public static final class FakeGlueSource extends FakeControllable {
        FakeGlueSource(final String guid) {
            super(guid);
        }
    }

    public static final class FakeAliasSource extends FakeControllable {
        FakeAliasSource(final String guid) {
            super(guid);
        }
    }

    public static final class FakeKeyOnParameter {
        private final FakeParameterGuid parameterGuid;
        private final float value;

        FakeKeyOnParameter(final FakeParameterGuid parameterGuid, final float value) {
            this.parameterGuid = parameterGuid;
            this.value = value;
        }

        public FakeParameterGuid getParameterGuid() {
            return parameterGuid;
        }

        public float getValue() {
            return value;
        }
    }

    public static final class FakeKeyformGridAccessKey {
        private final List<FakeKeyOnParameter> keys;

        FakeKeyformGridAccessKey(final List<FakeKeyOnParameter> keys) {
            this.keys = keys;
        }

        public List<FakeKeyOnParameter> getKeys() {
            return keys;
        }
    }

    public static final class FakeKeyformOnGrid {
        private final Object formGuid;
        private final FakeKeyformGridAccessKey accessKey;

        FakeKeyformOnGrid(final Object formGuid, final FakeKeyformGridAccessKey accessKey) {
            this.formGuid = formGuid;
            this.accessKey = accessKey;
        }

        public Object getFormGuid() {
            return formGuid;
        }

        public FakeKeyformGridAccessKey getAccessKey() {
            return accessKey;
        }
    }

    public static final class FakeControllableHandler {
        private final FakeControllable owner;

        FakeControllableHandler(final FakeControllable owner) {
            this.owner = owner;
        }

        public FakeSimpleUndo createUndo_forKeyformEdit(final String label) {
            return new FakeSimpleUndo(label, owner, null);
        }

        public FakeSimpleUndo createUndo_forKeyformGridSourceEdit(final String label) {
            if (FakeModelingHost.CURRENT != null) {
                FakeModelingHost.CURRENT.gridEditUndoCreatedCount++;
            }
            Map<FakeParameterGuid, String> before = new LinkedHashMap<>(owner.normalGridBindings);
            Map<FakeParameterGuid, String> after = new LinkedHashMap<>();
            FakeGrid grid = owner.keyformGrid();
            List<FakeKeyformOnGrid> beforeKeyforms = grid != null ? new ArrayList<>(grid.keyformsOnGrid) : null;
            List<FakeKeyformOnGrid> afterKeyforms = new ArrayList<>();
            Set<FakeParameterGuid> beforeBoundParams = grid != null ? new HashSet<>(grid.boundParameters) : null;
            Set<FakeParameterGuid> afterBoundParams = new HashSet<>();
            boolean[] capturedAfter = {false};
            return new FakeSimpleUndo(
                    label,
                    owner,
                    () -> {
                        if (!capturedAfter[0]) {
                            after.clear();
                            after.putAll(owner.normalGridBindings);
                            if (grid != null) {
                                afterKeyforms.clear();
                                afterKeyforms.addAll(grid.keyformsOnGrid);
                                afterBoundParams.clear();
                                afterBoundParams.addAll(grid.boundParameters);
                            }
                            capturedAfter[0] = true;
                        }
                        owner.normalGridBindings.clear();
                        owner.normalGridBindings.putAll(before);
                        if (grid != null) {
                            grid.keyformsOnGrid.clear();
                            grid.keyformsOnGrid.addAll(beforeKeyforms);
                            grid.boundParameters.clear();
                            grid.boundParameters.addAll(beforeBoundParams);
                        }
                    },
                    () -> {
                        owner.normalGridBindings.clear();
                        owner.normalGridBindings.putAll(after);
                        if (grid != null) {
                            grid.keyformsOnGrid.clear();
                            grid.keyformsOnGrid.addAll(afterKeyforms);
                            grid.boundParameters.clear();
                            grid.boundParameters.addAll(afterBoundParams);
                        }
                    });
        }

        public FakeSimpleUndo createUndo_forKeyformMorphTargetSetEdit(final String label) {
            return new FakeSimpleUndo(label, owner, null);
        }

        public FakeSimpleUndo changeTargetDeformer(
                final FakeModel model, final FakeDeformerGuid nextDeformer, final boolean keepForm) {
            if (owner instanceof FakeDrawableSource ds) {
                FakeDeformerGuid prev = ds.drawableTargetDeformerGuid;
                ds.drawableTargetDeformerGuid = nextDeformer;
                if (nextDeformer == FakeDeformerGuid.ROOT && owner instanceof FakeArtPathSource ap) {
                    ap.detachedToRootCount++;
                }
                return new FakeSimpleUndo(
                        "ChangeTargetDeformer",
                        owner,
                        () -> ds.drawableTargetDeformerGuid = prev,
                        () -> ds.drawableTargetDeformerGuid = nextDeformer);
            }
            return new FakeSimpleUndo("ChangeTargetDeformer", owner, null);
        }
    }

    public abstract static class FakeControllable {
        final String guid;
        final FakeId id;
        final Map<Object, FakeForm> keyformsByGuid = new LinkedHashMap<>();
        final Map<Object, Object> genericKeyformsByGuid = new LinkedHashMap<>();
        final List<Object> extensions = new ArrayList<>();
        final Map<FakeParameterGuid, String> normalGridBindings = new LinkedHashMap<>();
        final FakeControllableHandler handler = new FakeControllableHandler(this);
        final FakeMorphTargetSet morphTargetSet = new FakeMorphTargetSet();
        FakeGrid customGrid;
        Object currentKeyform;
        String localName = "";
        boolean visible = true;
        boolean locked = false;
        int geometryBlendGeneration = 0;
        String targetDeformerGuid;

        FakeControllable(final String guid) {
            this(guid, guid);
        }

        FakeControllable(final String guid, final String id) {
            this.guid = guid;
            this.id = new FakeId(id);
        }

        public FakeControllableHandler getHandler() {
            return handler;
        }

        public String getGuid() {
            return guid;
        }

        public FakeId getId() {
            return id;
        }

        public Object getKeyform(final Object formGuid) {
            Object form = keyformsByGuid.get(formGuid);
            return form != null ? form : genericKeyformsByGuid.get(formGuid);
        }

        public FakeGrid keyformGrid() {
            if (customGrid == null) {
                customGrid = new FakeGrid(Set.of());
                customGrid.owner = this;
            }
            return customGrid;
        }

        public FakeMorphTargetSet getMorphTargetSet() {
            return morphTargetSet;
        }

        public List<Object> getExtensions() {
            return extensions;
        }

        public void addExtension(final Object extension, final int index) {
            Objects.requireNonNull(extension, "extension must not be null");
            extensions.add(index, extension);
        }

        public void setLocalName(final String name) {
            this.localName = Objects.requireNonNull(name, "name");
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isVisible() {
            return visible;
        }

        public void setTargetDeformerGuid(final String guid) {
            this.targetDeformerGuid = guid;
        }

        public String getTargetDeformerGuid() {
            return targetDeformerGuid;
        }

        public List<?> keyforms() {
            return List.of();
        }
    }

    public abstract static class FakeDrawableSource extends FakeControllable {
        FakeDeformerGuid drawableTargetDeformerGuid = FakeDeformerGuid.ROOT;

        FakeDrawableSource(final String guid) {
            super(guid);
        }

        FakeDrawableSource(final String guid, final String id) {
            super(guid, id);
        }

        public FakeDeformerGuid getDrawableTargetDeformerGuid() {
            return drawableTargetDeformerGuid;
        }
    }

    public static final class FakeGVector2 {
        final float x;
        final float y;

        FakeGVector2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class FakeSplineCurvePoint {
        float x;
        float y;

        FakeSplineCurvePoint(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public void setPoint(final FakeGVector2 pt) {
            this.x = pt.x;
            this.y = pt.y;
        }
    }

    public static final class FakeArtPathPoint {
        final int index;
        final FakeSplineCurvePoint curvePosition;

        FakeArtPathPoint(final int index, final float x, final float y) {
            this.index = index;
            this.curvePosition = new FakeSplineCurvePoint(x, y);
        }

        public FakeSplineCurvePoint getCurvePosition() {
            return curvePosition;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeArtPathPoint other && other.index == index;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(index);
        }
    }

    public static final class FakeArtPathPointRef {
        final FakeArtPathPoint sourcePoint;

        FakeArtPathPointRef(final FakeArtPathPoint sourcePoint) {
            this.sourcePoint = sourcePoint;
        }

        public FakeArtPathPoint getSourcePoint() {
            return sourcePoint;
        }
    }

    public static final class FakeArtPathPointRefEx {
        final FakeGVector2 pos;

        FakeArtPathPointRefEx(final float x, final float y) {
            this.pos = new FakeGVector2(x, y);
        }

        public FakeGVector2 getPos() {
            return pos;
        }
    }

    public static final class FakeMeshPointRefEx {
        final FakeGVector2 pos;

        FakeMeshPointRefEx(final float x, final float y) {
            this.pos = new FakeGVector2(x, y);
        }

        public FakeGVector2 getPos() {
            return pos;
        }
    }

    public static final class FakePointSelector {
        final List<FakeArtPathPoint> selectedPoints = new ArrayList<>();

        public List<FakeArtPathPoint> getSelectedPoints() {
            return selectedPoints;
        }
    }

    public static final class FakeControllableSelection {
        final FakePointSelector pointSelector = new FakePointSelector();

        public FakePointSelector getPointSelector() {
            return pointSelector;
        }
    }

    public static final class FakeArtMeshInstance {
        private final FakeModelingHost host;
        private final FakeArtMeshSource source;

        FakeArtMeshInstance(final FakeModelingHost host, final FakeArtMeshSource source) {
            this.host = host;
            this.source = source;
        }

        public List<FakeMeshPointRefEx> getAllPointRefEx() {
            host.meshVertexCollectionCalls++;
            float dx = host.model.parameterSet.getValue(host.paramAngleX.guid);
            float dy = host.model.parameterSet.getValue(host.paramBlendA.guid) * 5.0f
                    + host.model.parameterSet.getValue(host.paramAngleY.guid) * 2.0f;
            return List.of(
                    new FakeMeshPointRefEx(0f + dx, 0f + dy),
                    new FakeMeshPointRefEx(10f + dx, 0f + dy),
                    new FakeMeshPointRefEx(10f + dx, 10f + dy));
        }
    }

    public static final class FakeArtPathInstance {
        private final FakeArtPathSource source;

        FakeArtPathInstance(final FakeArtPathSource source) {
            this.source = source;
        }

        public List<FakeArtPathPointRefEx> getAllPointRefEx() {
            List<FakeArtPathPointRefEx> result = new ArrayList<>();
            for (FakeArtPathPoint pt : source.sourcePoints) {
                result.add(new FakeArtPathPointRefEx(pt.curvePosition.x, pt.curvePosition.y));
            }
            return result;
        }
    }

    public static final class FakeMeshProjector {
        static final java.util.concurrent.atomic.AtomicInteger constructorCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        private final float dx;
        private final float dy;

        public FakeMeshProjector(
                final float[] baseVerts, final float[] targetVerts, final int[] indices, final int flag) {
            constructorCalls.incrementAndGet();
            this.dx = targetVerts[0] - baseVerts[0];
            this.dy = targetVerts[1] - baseVerts[1];
        }

        public static List<FakeGVector2> transformPoints(
                final FakeMeshProjector projector,
                final List<?> initialPoints,
                final List<?> ignored,
                final int flag,
                final Object defaultMarker) {
            List<FakeGVector2> result = new ArrayList<>(initialPoints.size());
            for (Object obj : initialPoints) {
                FakeGVector2 p = (FakeGVector2) obj;
                result.add(new FakeGVector2(p.x + projector.dx, p.y + projector.dy));
            }
            return result;
        }
    }

    public static final class FakeModelUpdateContext {
        public FakeModelUpdateContext(final Object unused) {}
    }

    public static final class FakeViewUpdater {
        public static final FakeViewUpdater INSTANCE = new FakeViewUpdater();
        final java.util.concurrent.atomic.AtomicInteger updateModelCalls =
                new java.util.concurrent.atomic.AtomicInteger();

        public void updateModel(
                final FakeModel model,
                final FakeModelUpdateContext ctx,
                final Object a,
                final Object b,
                final Object c) {
            updateModelCalls.incrementAndGet();
            // No-op in fake host; FakeArtMeshInstance computes positions directly from model.parameterSet.
        }
    }

    public static final class FakeArtPathSource extends FakeDrawableSource {
        private final List<FakeForm> forms;
        List<FakeForm> customForms;
        final List<FakeArtPathPoint> sourcePoints =
                List.of(new FakeArtPathPoint(0, 0f, 0f), new FakeArtPathPoint(1, 10f, 0f));
        final FakeControllableSelection selection = new FakeControllableSelection();
        int detachedToRootCount;

        FakeArtPathSource(final FakeModelingHost host, final String guid, final FakeForm defaultForm) {
            super(guid);
            this.forms = List.of(defaultForm);
            this.currentKeyform = defaultForm;
            for (FakeArtPathPoint pt : sourcePoints) {
                defaultForm.artPathPoints.add(new FakeArtPathPointRef(
                        new FakeArtPathPoint(pt.index, pt.curvePosition.x, pt.curvePosition.y)));
            }
            FakeGrid apGrid = new FakeGrid(Set.of(host.paramAngleX.guid));
            apGrid.owner = this;
            apGrid.keyformsOnGrid.add(new FakeKeyformOnGrid(
                    "ap-kf-default",
                    new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(host.paramAngleX.guid, 0f)))));
            this.keyformsByGuid.put("ap-kf-default", defaultForm);
            this.customGrid = apGrid;
        }

        FakeForm createDefaultArtPathKeyform() {
            FakeForm f = new FakeForm();
            for (FakeArtPathPoint pt : sourcePoints) {
                f.artPathPoints.add(new FakeArtPathPointRef(
                        new FakeArtPathPoint(pt.index, pt.curvePosition.x, pt.curvePosition.y)));
            }
            return f;
        }

        FakeForm findNormalKeyform(final FakeParameterGuid paramGuid, final float value) {
            for (FakeKeyformOnGrid kfog : keyformGrid().keyformsOnGrid) {
                for (FakeKeyOnParameter kop : kfog.getAccessKey().getKeys()) {
                    if (kop.getParameterGuid().equals(paramGuid) && Math.abs(kop.getValue() - value) <= 1e-4f) {
                        return (FakeForm) keyformsByGuid.get(kfog.getFormGuid());
                    }
                }
            }
            return null;
        }

        FakeForm findMorphKeyform(final FakeParameterGuid paramGuid, final float value) {
            for (FakeMorphTarget mt : morphTargetSet.getMorphTargetListForParameter(paramGuid)) {
                if (Math.abs(mt.keyValue - value) <= 1e-4f) {
                    return (FakeForm) keyformsByGuid.get(mt.keyformGuid);
                }
            }
            return null;
        }

        public FakeControllableSelection getSelection() {
            return selection;
        }

        @Override
        public List<FakeForm> keyforms() {
            return customForms != null ? customForms : forms;
        }
    }

    public abstract static class FakeDeformerSource extends FakeControllable {
        final FakeDeformerGuid deformerGuid;
        final FakeDeformerForm deformerForm;
        List<? extends FakeDeformerForm> customForms;

        FakeDeformerSource(final String guid) {
            this(guid, new FakeDeformerForm());
        }

        FakeDeformerSource(final String guid, final FakeDeformerForm deformerForm) {
            super(guid);
            this.deformerGuid = new FakeDeformerGuid(guid);
            this.deformerForm = deformerForm;
            this.currentKeyform = deformerForm;
        }

        public FakeDeformerGuid getDeformerGuid() {
            return deformerGuid;
        }

        @Override
        public List<?> keyforms() {
            return customForms != null ? customForms : List.of(deformerForm);
        }
    }

    public static final class FakeWarpDeformer extends FakeDeformerSource {
        public FakeWarpDeformer(final FakeDocument modelSource) {
            super(
                    "warp-deformer-"
                            + (Objects.requireNonNull(modelSource, "modelSource")
                                            .deformers
                                            .size()
                                    + 1),
                    new FakeWarpDeformerForm());
        }
    }

    public static final class FakeRotationDeformerSource extends FakeDeformerSource {
        FakeRotationDeformerSource(final String guid) {
            super(guid, new FakeRotationDeformerForm());
        }
    }

    public static final class FakeGrid {
        final Set<FakeParameterGuid> boundParameters;
        final List<FakeKeyformOnGrid> keyformsOnGrid = new ArrayList<>();
        final List<FakeParameterGuid> reversedParams = new ArrayList<>();
        FakeControllable owner;

        FakeGrid(final Set<FakeParameterGuid> boundParameters) {
            this.boundParameters = new HashSet<>(boundParameters);
        }

        public List<FakeKeyformOnGrid> getKeyformsOnGrid() {
            return keyformsOnGrid;
        }

        public FakeKeyformOnGrid findKeyform(final FakeParameterSet paramSet) {
            for (FakeKeyformOnGrid kfog : keyformsOnGrid) {
                boolean match = true;
                for (FakeKeyOnParameter kop : kfog.getAccessKey().getKeys()) {
                    if (Math.abs(paramSet.getValue(kop.getParameterGuid()) - kop.getValue()) > 1e-4f) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return kfog;
                }
            }
            return null;
        }

        public void addKey(final float keyValue, final FakeParameterGuid paramGuid) {
            boundParameters.add(paramGuid);
            if (FakeModelingHost.CURRENT != null) {
                FakeModelingHost.CURRENT.gridAddKeyCalls++;
            }
            String kfGuid = "grid-kf-" + paramGuid.value + "-" + keyValue;
            if (owner instanceof FakeRotationDeformerSource) {
                owner.genericKeyformsByGuid.put(kfGuid, new FakeRotationDeformerForm());
            } else {
                FakeForm kf = owner instanceof FakeArtPathSource ap ? ap.createDefaultArtPathKeyform() : new FakeForm();
                if (owner != null) {
                    owner.keyformsByGuid.put(kfGuid, kf);
                }
            }
            keyformsOnGrid.add(new FakeKeyformOnGrid(
                    kfGuid, new FakeKeyformGridAccessKey(List.of(new FakeKeyOnParameter(paramGuid, keyValue)))));
        }

        public void reverseOnParameter(final FakeParameterGuid param) {
            Objects.requireNonNull(param, "paramGuid must not be null");
            if (!boundParameters.contains(param)) {
                throw new IllegalArgumentException("Parameter not bound to keyform grid");
            }
            FakeModelingHost.CURRENT.lastReversedGuid = param;
            FakeModelingHost.CURRENT.reverseCalls++;
            reversedParams.add(param);
        }

        public boolean containsParameter(final FakeParameterGuid param) {
            Objects.requireNonNull(param, "paramGuid must not be null");
            return boundParameters.contains(param);
        }
    }

    /** Standalone test double for CArtMeshSource (does NOT inherit CMeshGeneratorExtension). */
    public static final class FakeArtMeshSource extends FakeDrawableSource {
        private final FakeModelingHost host;
        private final FakeForm form;
        List<FakeForm> customForms;

        FakeArtMeshSource(final FakeModelingHost host, final String guid, final FakeForm form) {
            this(host, guid, guid, form);
        }

        FakeArtMeshSource(final FakeModelingHost host, final String guid, final String id, final FakeForm form) {
            super(guid, id);
            this.host = host;
            this.form = form;
            this.currentKeyform = form;
        }

        public int[] getIndices() {
            return new int[] {0, 1, 2};
        }

        @Override
        public List<FakeForm> keyforms() {
            return customForms != null ? customForms : List.of(form);
        }

        @Override
        public FakeGrid keyformGrid() {
            return customGrid != null ? customGrid : host.grid;
        }
    }

    /** Standalone test double for CMeshGeneratorExtension (unrelated to CArtMeshSource). */
    public static final class FakeMeshGeneratorExtension {
        private final FakeArtMeshSource owner;
        final FakeMeshSetting setting = new FakeMeshSetting();

        public FakeMeshGeneratorExtension(final FakeArtMeshSource owner) {
            this.owner = Objects.requireNonNull(owner, "owner must not be null");
        }

        public FakeArtMeshSource owner() {
            return owner;
        }

        public FakeMeshSetting meshSetting() {
            return setting;
        }

        public void updateMesh2(final FakeUiEvent event, final FakeFunction0 callback) {
            Objects.requireNonNull(event, "event must not be null");
            Objects.requireNonNull(callback, "callback must not be null");
            FakeModelingHost.CURRENT.lastMeshUpdateEvent = event;
            FakeModelingHost.CURRENT.meshUpdate2ArgCalls++;
            callback.invoke();
            FakeModelingHost.CURRENT.meshCallbackInvocations++;
        }

        public void updateMesh3(final Object pack, final FakeUiEvent event, final FakeFunction0 callback) {
            Objects.requireNonNull(pack, "pack must not be null");
            Objects.requireNonNull(event, "event must not be null");
            Objects.requireNonNull(callback, "callback must not be null");
            FakeModelingHost.CURRENT.lastMeshUpdatePack = pack;
            FakeModelingHost.CURRENT.lastMeshUpdateEvent = event;
            FakeModelingHost.CURRENT.meshUpdate3ArgCalls++;
            callback.invoke();
            FakeModelingHost.CURRENT.meshCallbackInvocations++;
        }
    }

    public enum FakeTargetType {
        ALL_OBJECT,
        ALL_DRAWABLE,
        ALL_DEFORMER,
        SELECTED_OBJECT
    }

    public enum FakeBaseType {
        USE_DEFAULT_VALUE_OF_PARAM,
        USE_CENTER_OF_PARAM
    }

    public static final class FakeAutoBlendBaseGroup {
        FakeBaseType baseSelection = FakeBaseType.USE_DEFAULT_VALUE_OF_PARAM;

        public void setBaseSelection(final FakeBaseType baseType) {
            this.baseSelection = Objects.requireNonNull(baseType, "baseType");
        }
    }

    public static final class FakeAutoBlendParamSelection {
        FakeParameter selected;

        public void setSelectedParameter(final FakeParameter param) {
            this.selected = Objects.requireNonNull(param, "selectedParameter");
        }
    }

    public static final class FakeAutoBlendParamGroup {
        final FakeAutoBlendParamSelection param1 = new FakeAutoBlendParamSelection();
        final FakeAutoBlendParamSelection param2 = new FakeAutoBlendParamSelection();

        public FakeAutoBlendParamSelection getParameter1() {
            return param1;
        }

        public FakeAutoBlendParamSelection getParameter2() {
            return param2;
        }
    }

    public static final class FakeAutoBlendOptionGroup {
        FakeTargetType targetType;
        boolean ignoreLocked;
        boolean ignoreInvisible;

        public void setTargetType(final FakeTargetType type) {
            this.targetType = Objects.requireNonNull(type, "targetType");
        }

        public void setIgnoreLocked(final boolean ignoreLocked) {
            this.ignoreLocked = ignoreLocked;
        }

        public void setIgnoreInvisible(final boolean ignoreInvisible) {
            this.ignoreInvisible = ignoreInvisible;
        }
    }

    public static final class FakeAutoBlendTargetKeyGroup {
        boolean topLeft;
        boolean topRight;
        boolean bottomLeft;
        boolean bottomRight;

        public void setApplyTopLeft(final boolean v) {
            topLeft = v;
        }

        public void setApplyTopRight(final boolean v) {
            topRight = v;
        }

        public void setApplyBottomLeft(final boolean v) {
            bottomLeft = v;
        }

        public void setApplyBottomRight(final boolean v) {
            bottomRight = v;
        }
    }

    public static final class FakeAutoBlendSetting {
        final FakeAutoBlendParamGroup paramGroup = new FakeAutoBlendParamGroup();
        final FakeAutoBlendBaseGroup baseGroup = new FakeAutoBlendBaseGroup();
        final FakeAutoBlendOptionGroup optionGroup = new FakeAutoBlendOptionGroup();
        final FakeAutoBlendTargetKeyGroup targetKeyGroup = new FakeAutoBlendTargetKeyGroup();

        public FakeAutoBlendSetting(final FakeEditMode editMode, final List<?> availableParams) {
            Objects.requireNonNull(editMode, "editMode");
            Objects.requireNonNull(availableParams, "availableParams");
        }

        public FakeAutoBlendParamGroup getParamGroup() {
            return paramGroup;
        }

        public FakeAutoBlendBaseGroup getBaseGroup() {
            return baseGroup;
        }

        public FakeAutoBlendOptionGroup getOptionGroup() {
            return optionGroup;
        }

        public FakeAutoBlendTargetKeyGroup getTargetKeyGroup() {
            return targetKeyGroup;
        }
    }

    public static final class FakeAutoBlendEditData {
        final List<Object> targetObjects;

        FakeAutoBlendEditData(final List<Object> targetObjects) {
            this.targetObjects = targetObjects;
        }

        public List<Object> getTargetObjects() {
            return targetObjects;
        }
    }

    public static final class FakeAutoBlend {
        public FakeAutoBlendEditData setupEditData(
                final FakeAutoBlendSetting setting, final FakeEditMode editMode, final FakeAutoBlendEditData existing) {
            Objects.requireNonNull(setting, "setting must not be null");
            Objects.requireNonNull(editMode, "editMode must not be null");
            if (setting.paramGroup.param1.selected == null || setting.paramGroup.param2.selected == null) {
                return null;
            }
            FakeModelingHost host = FakeModelingHost.CURRENT;
            if (host.returnNullAutoBlendEditData) {
                return null;
            }
            List<Object> candidates = new ArrayList<>();
            FakeTargetType targetType = setting.optionGroup.targetType != null
                    ? setting.optionGroup.targetType
                    : FakeTargetType.SELECTED_OBJECT;
            switch (targetType) {
                case SELECTED_OBJECT -> candidates.addAll(host.selector.items);
                case ALL_OBJECT -> {
                    candidates.addAll(host.document.artMeshes);
                    candidates.add(host.rotationDeformerSource);
                }
                case ALL_DRAWABLE -> candidates.addAll(host.document.artMeshes);
                case ALL_DEFORMER -> candidates.add(host.rotationDeformerSource);
            }
            List<Object> filtered = new ArrayList<>();
            for (Object candidate : candidates) {
                if (candidate instanceof FakeControllable ctrl) {
                    if (setting.optionGroup.ignoreLocked && ctrl.locked) {
                        continue;
                    }
                    if (setting.optionGroup.ignoreInvisible && !ctrl.visible) {
                        continue;
                    }
                    filtered.add(ctrl);
                }
            }
            return new FakeAutoBlendEditData(filtered);
        }

        public void apply4Corner(
                final FakeAutoBlendSetting setting,
                final FakeEditMode editMode,
                final FakeAutoBlendEditData editData,
                final Object groupUndo) {
            Objects.requireNonNull(setting, "setting must not be null");
            Objects.requireNonNull(editMode, "editMode must not be null");
            Objects.requireNonNull(editData, "editData must not be null");
            Objects.requireNonNull(groupUndo, "groupUndo must not be null");
            FakeModelingHost host = FakeModelingHost.CURRENT;
            FakeGroupUndo group = (FakeGroupUndo) groupUndo;
            Set<Object> registeredTargets =
                    group.items.stream().map(u -> u.target).collect(java.util.stream.Collectors.toSet());
            host.lastKeyformUndoRegisteredBeforeApply =
                    !editData.targetObjects.isEmpty() && registeredTargets.containsAll(editData.targetObjects);
            for (Object target : editData.targetObjects) {
                if (target instanceof FakeControllable ctrl) {
                    ctrl.geometryBlendGeneration++;
                    if (host.simulateHostAttributeOverwrite) {
                        for (FakeForm form : ctrl.keyformsByGuid.values()) {
                            form.opacity = 0.123f;
                            form.drawOrder = 999;
                            form.multiplyColor.set(0.99f, 0.88f, 0.77f);
                            form.multiplyColor.a = 0.11f;
                            form.screenColor.set(0.66f, 0.55f, 0.44f);
                            form.screenColor.a = 0.22f;
                        }
                        for (Object genericForm : ctrl.genericKeyformsByGuid.values()) {
                            if (genericForm instanceof FakeDeformerForm df) {
                                df.opacity = 0.123f;
                                df.multiplyColor.set(0.99f, 0.88f, 0.77f);
                                df.multiplyColor.a = 0.11f;
                                df.screenColor.set(0.66f, 0.55f, 0.44f);
                                df.screenColor.a = 0.22f;
                            }
                        }
                    }
                }
            }
            if (host.failOnAutoBlend) {
                throw new IllegalStateException("simulated auto-blend failure");
            }
            host.lastAutoBlendTargetType = setting.optionGroup.targetType;
            host.lastAutoBlendBaseType = setting.baseGroup.baseSelection;
            host.lastAutoBlendIgnoreLocked = setting.optionGroup.ignoreLocked;
            host.lastAutoBlendIgnoreInvisible = setting.optionGroup.ignoreInvisible;
            host.lastAutoBlendTargets = List.copyOf(editData.targetObjects);
            host.lastAutoBlendParam1 = setting.paramGroup.param1.selected;
            host.lastAutoBlendParam2 = setting.paramGroup.param2.selected;
            host.lastAutoBlendTopLeft = setting.targetKeyGroup.topLeft;
            host.lastAutoBlendTopRight = setting.targetKeyGroup.topRight;
            host.lastAutoBlendBottomLeft = setting.targetKeyGroup.bottomLeft;
            host.lastAutoBlendBottomRight = setting.targetKeyGroup.bottomRight;
            host.autoBlendCalls++;
        }
    }

    public static final class FakeExtendedInterp {
        public static final Object LINEAR = "HOST_LINEAR";
        public static final Object ELLIPSE = "HOST_ELLIPSE";
        public static final Object SNS_CURVE = "HOST_SNS_CURVE";
        public static final Object NULL_TYPE = null;

        public void apply(
                final List<?> targets,
                final FakeParameterGuid param,
                final Object type,
                final Integer div,
                final Float radius) {
            Objects.requireNonNull(targets, "targets");
            Objects.requireNonNull(param, "paramGuid must not be null");
            Objects.requireNonNull(type, "type");
            for (Object target : targets) {
                if (!(target instanceof FakeControllable controllable)) {
                    throw new ClassCastException(target.getClass().getName() + " cannot be cast to FakeControllable");
                }
                if (controllable == FakeModelingHost.CURRENT.failExtendedInterpOnTarget) {
                    throw new RuntimeException("simulated extended interp mid-batch failure");
                }
                if (FakeModelingHost.CURRENT.unaffectedByExtendedInterp.contains(controllable)) {
                    continue;
                }
                String setting = type + ":" + div + ":" + radius;
                FakeExtendedInterpolationExtension ext = findExtension(controllable);
                if (FakeModelingHost.CURRENT.morphTargetParamGuids.contains(param)) {
                    if (ext == null) {
                        ext = new FakeExtendedInterpolationExtension(controllable);
                        controllable.extensions.add(ext);
                    }
                    ext.morphSettings.put(param, setting);
                    ext.setupFormStructureCalls++;
                    ext.cacheConsistent = true;
                } else {
                    controllable.normalGridBindings.put(param, setting);
                    if (ext == null && type != LINEAR) {
                        ext = new FakeExtendedInterpolationExtension(controllable);
                        controllable.extensions.add(ext);
                    }
                    if (ext != null) {
                        ext.normalSettings.put(param, setting);
                        ext.setupFormStructureCalls++;
                        ext.cacheConsistent = true;
                    }
                }
            }
            FakeModelingHost.CURRENT.lastExtendedInterpGuid = param;
            FakeModelingHost.CURRENT.lastExtendedInterpTargets = List.copyOf(targets);
            FakeModelingHost.CURRENT.lastExtendedInterpType = type;
            FakeModelingHost.CURRENT.lastExtendedInterpDivisionCount = div;
            FakeModelingHost.CURRENT.lastExtendedInterpRadius = radius;
            FakeModelingHost.CURRENT.extendedInterpCalls++;
        }

        private static FakeExtendedInterpolationExtension findExtension(final FakeControllable controllable) {
            for (Object ext : controllable.extensions) {
                if (ext instanceof FakeExtendedInterpolationExtension ei) {
                    return ei;
                }
            }
            return null;
        }

        public void addUndo(final Iterable<?> objects, final FakeGroupUndo groupUndo) {
            Objects.requireNonNull(objects, "objects");
            Objects.requireNonNull(groupUndo, "groupUndo");
            List<Object> list = new ArrayList<>();
            objects.forEach(list::add);
            FakeModelingHost.CURRENT.extendedInterpUndoCalls++;
            FakeModelingHost.CURRENT.lastExtendedInterpUndoTargets = List.copyOf(list);
            FakeModelingHost.CURRENT.extendedInterpUndoBeforeReverse = (FakeModelingHost.CURRENT.reverseCalls == 0
                    && FakeModelingHost.CURRENT.morphTargetReverseCalls == 0);
            for (Object obj : list) {
                if (obj instanceof FakeControllable controllable) {
                    FakeExtendedInterpolationExtension ext = findExtension(controllable);
                    if (ext != null) {
                        groupUndo.plusAssign(
                                controllable.getHandler().createUndo_forKeyformGridSourceEdit("ExtInterp"));
                        Map<FakeParameterGuid, String> beforeNormal = new LinkedHashMap<>(ext.normalSettings);
                        Map<FakeParameterGuid, String> beforeMorph = new LinkedHashMap<>(ext.morphSettings);
                        Map<FakeParameterGuid, String> afterNormal = new LinkedHashMap<>();
                        Map<FakeParameterGuid, String> afterMorph = new LinkedHashMap<>();
                        boolean[] captured = {false};
                        groupUndo.plusAssign(new FakeSimpleUndo(
                                "ExtInterpExtension",
                                ext,
                                () -> {
                                    if (!captured[0]) {
                                        afterNormal.putAll(ext.normalSettings);
                                        afterMorph.putAll(ext.morphSettings);
                                        captured[0] = true;
                                    }
                                    ext.normalSettings.clear();
                                    ext.normalSettings.putAll(beforeNormal);
                                    ext.morphSettings.clear();
                                    ext.morphSettings.putAll(beforeMorph);
                                    ext.cacheConsistent = false;
                                },
                                () -> {
                                    ext.normalSettings.clear();
                                    ext.normalSettings.putAll(afterNormal);
                                    ext.morphSettings.clear();
                                    ext.morphSettings.putAll(afterMorph);
                                    ext.cacheConsistent = false;
                                }));
                        groupUndo.addUndoRedoListener(event -> {
                            ext.setupFormStructureCalls++;
                            ext.cacheConsistent = true;
                        });
                    }
                }
            }
            groupUndo.plusAssign(new FakeSimpleUndo(
                    "ExtendedInterpUndo",
                    list,
                    () -> FakeModelingHost.CURRENT.extendedInterpUndoRevertedCount++,
                    () -> FakeModelingHost.CURRENT.extendedInterpUndoRedoneCount++));
        }

        public void syncObjects(final List<?> objects, final boolean recalculate) {
            Objects.requireNonNull(objects, "objects");
            for (Object obj : objects) {
                if (obj instanceof FakeControllable controllable) {
                    FakeExtendedInterpolationExtension ext = findExtension(controllable);
                    if (ext != null) {
                        ext.setupFormStructureCalls++;
                        ext.cacheConsistent = true;
                    }
                }
            }
            FakeModelingHost.CURRENT.extendedInterpSyncCalls++;
            FakeModelingHost.CURRENT.lastExtendedInterpSyncTargets = List.copyOf(objects);
            FakeModelingHost.CURRENT.lastExtendedInterpSyncFlag = recalculate;
        }
    }

    public static final class FakeReflectData {
        public FakeReflectData(final Object model) {
            Objects.requireNonNull(model, "model");
        }
    }

    public static final class FakeReflectParamSelector {
        final HashSet<Object> selectedParams = new HashSet<>();

        public HashSet<Object> getSelectedParams() {
            return selectedParams;
        }
    }

    public static final class FakeReflectionMainSetting {
        boolean reflectH;
        boolean reflectV;
        final FakeReflectParamSelector paramSelector = new FakeReflectParamSelector();

        public void setReflectH(final boolean v) {
            reflectH = v;
        }

        public void setReflectV(final boolean v) {
            reflectV = v;
        }

        public FakeReflectParamSelector getParametersToReflect() {
            return paramSelector;
        }
    }

    public static final class FakeReflectionOptionSetting {
        boolean skipSetupCulling;
        boolean reflectRotDeformerPosition = true;
        int reflectRotDeformerPositionSetCalls;

        public void setSkipSetupCulling(final boolean v) {
            skipSetupCulling = v;
        }

        public void setReflectRotDeformerPosition(final boolean v) {
            reflectRotDeformerPosition = v;
            reflectRotDeformerPositionSetCalls++;
        }
    }

    public static final class FakeReflectionSetting {
        final FakeReflectionMainSetting mainSetting = new FakeReflectionMainSetting();
        final FakeReflectionOptionSetting optionSetting = new FakeReflectionOptionSetting();

        public FakeReflectionSetting(final FakeEditMode editMode) {
            Objects.requireNonNull(editMode, "editMode");
        }

        public FakeReflectionMainSetting getMainSetting() {
            if (FakeModelingHost.CURRENT != null && FakeModelingHost.CURRENT.returnNullReflectionMainSetting) {
                return null;
            }
            return mainSetting;
        }

        public FakeReflectionOptionSetting getOptionSetting() {
            return optionSetting;
        }
    }

    public static final class FakeReflection {
        public void apply(
                final FakeReflectData data,
                final FakeReflectionSetting setting,
                final List<?> targetGuids,
                final Object groupUndo) {
            Objects.requireNonNull(data, "reflectData");
            Objects.requireNonNull(setting, "setting");
            Objects.requireNonNull(targetGuids, "targetGuids");
            Objects.requireNonNull(groupUndo, "groupUndo");
            FakeModelingHost.CURRENT.lastReflectH = setting.mainSetting.reflectH;
            FakeModelingHost.CURRENT.lastReflectV = setting.mainSetting.reflectV;
            FakeModelingHost.CURRENT.lastSkipSetupCulling = setting.optionSetting.skipSetupCulling;
            FakeModelingHost.CURRENT.lastReflectRotDeformerPosition = setting.optionSetting.reflectRotDeformerPosition;
            FakeModelingHost.CURRENT.lastReflectRotDeformerPositionSetCalls =
                    setting.optionSetting.reflectRotDeformerPositionSetCalls;
            FakeModelingHost.CURRENT.lastReflectedParams = Set.copyOf(setting.mainSetting.paramSelector.selectedParams);
            FakeModelingHost.CURRENT.lastReflectedTargetGuids = List.copyOf(targetGuids);
            FakeModelingHost.CURRENT.reflectionCalls++;
        }
    }

    public static final class FakeKeyformUtilsParam {
        final FakeParameterGuid paramGuid;
        final List<Float> keys;

        public FakeKeyformUtilsParam(final FakeParameterGuid paramGuid, final List<Float> keys) {
            this.paramGuid = Objects.requireNonNull(paramGuid, "paramGuid");
            this.keys = List.copyOf(Objects.requireNonNull(keys, "keys"));
        }
    }

    public static final class FakeKeyformUtils {
        public void addKey(final FakeControllable source, final FakeKeyformUtilsParam keyParam) {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(keyParam, "keyParam");
            FakeModelingHost.CURRENT.keyformUtilsAddKeyCalls++;
            for (Float keyValue : keyParam.keys) {
                source.keyformGrid().addKey(keyValue, keyParam.paramGuid);
            }
        }
    }

    // ---- Animation Test Doubles ----

    public static final class FakeAnimationHost {
        final FakeAnimUndoManager undoManager;
        final FakeSceneEditMode editMode;
        final FakeMovieInfo movieInfo;
        final FakeAudioTrack audioTrack;
        final FakeModelTrack modelTrackA;
        final FakeModelTrack modelTrackB;
        final FakeSceneSource sceneSource;
        final FakeSceneDoc sceneDoc;
        final FakeTargetScene targetScene1;
        final FakeTargetScene targetScene2;
        final FakeAnimationContent animationContent;
        final FakeSceneViewContext sceneView;
        final FakeAnimUpdateManager updateManager = new FakeAnimUpdateManager();
        final FakeAnimCompletePack completePack = new FakeAnimCompletePack(updateManager);
        final FakeAnimApp app;
        boolean failOnSetFadeOut;

        public static FakeAnimationHost CURRENT;

        FakeAnimationHost() {
            this.audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-1");
            this.modelTrackA = new FakeModelTrack("HeroModel", new FakeLipSync(), new File("/models/hero.cmo3"));
            this.modelTrackB =
                    new FakeModelTrack("SidekickModel", new FakeLipSync(), new File("/models/sidekick.cmo3"));
            this.undoManager = new FakeAnimUndoManager();
            this.editMode = new FakeSceneEditMode(undoManager);
            this.movieInfo = new FakeMovieInfo(() -> this.failOnSetFadeOut);
            this.sceneSource = new FakeSceneSource(
                    "Scene1", "scene-guid-1", movieInfo, List.of(audioTrack, modelTrackA, modelTrackB));
            this.targetScene1 = new FakeTargetScene("Scene2", "scene-guid-2", 10, 20);
            this.targetScene2 = new FakeTargetScene("Scene3", "scene-guid-3", 30, 40);
            this.animationContent = new FakeAnimationContent();
            this.sceneDoc = new FakeSceneDoc(editMode, sceneSource, animationContent);
            this.targetScene1.sceneDoc.animationContent = animationContent;
            this.targetScene2.sceneDoc.animationContent = animationContent;
            this.animationContent.sceneDocs.addAll(List.of(sceneDoc, targetScene1.sceneDoc, targetScene2.sceneDoc));
            this.sceneView = new FakeSceneViewContext(sceneDoc);
            this.app = new FakeAnimApp(sceneView, completePack);
        }

        FakeAnimationHost(final List<FakeTrackBase> tracks) {
            this.audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-1");
            this.modelTrackA = new FakeModelTrack("HeroModel", new FakeLipSync(), new File("/models/hero.cmo3"));
            this.modelTrackB =
                    new FakeModelTrack("SidekickModel", new FakeLipSync(), new File("/models/sidekick.cmo3"));
            this.undoManager = new FakeAnimUndoManager();
            this.editMode = new FakeSceneEditMode(undoManager);
            this.movieInfo = new FakeMovieInfo(() -> this.failOnSetFadeOut);
            this.sceneSource = new FakeSceneSource("Scene1", "scene-guid-1", movieInfo, tracks);
            this.targetScene1 = new FakeTargetScene("Scene2", "scene-guid-2", 10, 20);
            this.targetScene2 = new FakeTargetScene("Scene3", "scene-guid-3", 30, 40);
            this.animationContent = new FakeAnimationContent();
            this.sceneDoc = new FakeSceneDoc(editMode, sceneSource, animationContent);
            this.targetScene1.sceneDoc.animationContent = animationContent;
            this.targetScene2.sceneDoc.animationContent = animationContent;
            this.animationContent.sceneDocs.addAll(List.of(sceneDoc, targetScene1.sceneDoc, targetScene2.sceneDoc));
            this.sceneView = new FakeSceneViewContext(sceneDoc);
            this.app = new FakeAnimApp(sceneView, completePack);
        }

        VerifiedEditorCommandAdapter adapter(final String version) {
            CURRENT = this;
            VerifiedMemberResolver base = baseResolver(version);
            VerifiedMemberResolver anim = animationResolver(version);
            return new VerifiedEditorCommandAdapter(base, base, base, null, null, anim, null, null, null);
        }

        VerifiedMemberResolver baseResolver(final String version) {
            String appC = internalName(FakeAnimApp.class);
            String svC = internalName(FakeSceneViewContext.class);
            String docC = internalName(FakeSceneDoc.class);
            String editC = internalName(FakeSceneEditMode.class);
            String undoC = internalName(FakeAnimUndoManager.class);
            String packC = internalName(FakeAnimCompletePack.class);
            String updC = internalName(FakeAnimUpdateManager.class);
            List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            "cubism.ui-top-menu.app-controller.instance",
                            appC,
                            "instance",
                            "()L" + appC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                            appC,
                            "currentViewContext",
                            "()Ljava/lang/Object;",
                            PUB),
                    StaticSelector.method(Aliases.CANVAS_COMPLETE_PACK, appC, "completePack", "()L" + packC + ";", PUB),
                    StaticSelector.method(Aliases.GRID_UPDATE_MANAGER, packC, "updateManager", "()L" + updC + ";", PUB),
                    StaticSelector.staticMethod(
                            Aliases.GRID_REPAINT_DEFAULT,
                            updC,
                            "repaintDefault",
                            "(L" + updC + ";Ljava/lang/Object;ILjava/lang/Object;)V",
                            PUB_STATIC),
                    StaticSelector.classSelector(Aliases.CANVAS_SCENE_VIEW, svC),
                    StaticSelector.method(Aliases.CANVAS_SCENE_DOC, svC, "getDoc", "()L" + docC + ";", PUB),
                    StaticSelector.classSelector(Aliases.FILE_SCENE_DOCUMENT, docC),
                    StaticSelector.method(Aliases.CANVAS_IS_EDITING, editC, "isEditing", "()Z", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO_MANAGER, editC, "undoManager", "()L" + undoC + ";", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO_POS, undoC, "position", "()I", PUB),
                    StaticSelector.method(Aliases.CANVAS_UNDO, undoC, "undo", "()V", PUB),
                    StaticSelector.staticMethod(
                            Aliases.CANVAS_END_EDIT_DEFAULT,
                            editC,
                            "endEditDefaultStatic",
                            "(L" + editC + ";ZLjava/lang/Object;ILjava/lang/Object;)V",
                            PUB_STATIC));
            return TestVerifiedResolvers.create(
                    version,
                    TopMenuVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(TopMenuVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeAnimationHost.class.getClassLoader());
        }

        VerifiedMemberResolver animationResolver(final String version) {
            String docC = internalName(FakeSceneDoc.class);
            String srcC = internalName(FakeSceneSource.class);
            String editC = internalName(FakeSceneEditMode.class);
            String groupC = internalName(FakeAnimGroupUndo.class);
            String undoableC = internalName(FakeAnimUndoable.class);
            String uuUndoC = internalName(FakeUUUndo.class);
            String fn0C = internalName(FakeAnimFn0.class);
            String fn1C = internalName(FakeAnimFn1.class);
            String miC = internalName(FakeMovieInfo.class);
            String trkBaseC = internalName(FakeTrackBase.class);
            String trkGuidC = internalName(FakeTrackGuid.class);
            String sndC = internalName(FakeSoundTrackInterface.class);
            String javaSndC = internalName(FakeAudioTrack.class);
            String sceneTrkC = internalName(FakeSceneTrack.class);
            String sndEffC = internalName(FakeSoundEffect.class);
            String mslC = internalName(FakeMovieSoundLevel.class);
            String progC = internalName(FakeProgress.class);
            String seqC = internalName(FakeMutableSequence.class);
            String trkC = internalName(FakeMotionExportableTrack.class);
            String kpC = internalName(FakeKeyParamEffect.class);
            String attrC = internalName(FakeAttr.class);
            String idC = internalName(FakeAttrId.class);
            String listC = internalName(FakeCArrayList.class);
            String lsC = internalName(FakeLipSync.class);
            String lsCompC = internalName(FakeLipSyncCompanion.class);
            String contentC = internalName(FakeAnimationContent.class);
            String timelineC = internalName(FakeTimelineInfo.class);
            String selC = internalName(FakeTrackSelector.class);
            String l2dTrkC = internalName(FakeModelTrack.class);
            String effCompC = internalName(FakeEffectCompanion.class);
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_EDIT_MODE, docC, "editMode", "()L" + editC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_SCENE_SOURCE, docC, "sceneSource", "()L" + srcC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_MARK_DIRTY, docC, "updateLastModifiedTime", "()V", PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_DOC_ANIMATION_CONTENT,
                            docC,
                            "getAnimationContent",
                            "()L" + contentC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_CONTENT_SCENE_DOCS,
                            contentC,
                            "getSceneDocs",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_SOURCE_MOVIE_INFO, srcC, "movieInfo", "()L" + miC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS, srcC, "allTracks", "()Ljava/util/List;", PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_SCENE_NAME,
                            srcC,
                            "getSceneName",
                            "()Ljava/lang/String;",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GUID,
                            srcC,
                            "getGuid",
                            "()Ljava/lang/String;",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO,
                            srcC,
                            "getTimelineInfo",
                            "()L" + timelineC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE,
                            srcC,
                            "getTrackSource",
                            "(L" + trkGuidC + ";)L" + trkBaseC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR,
                            editC,
                            "getSelector",
                            "()L" + selC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS,
                            selC,
                            "getSelectedGuids",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.classSelector(VerifiedFadeCommandAliases.ANIMATION_TRACK_GUID_CLASS, trkGuidC),
                    StaticSelector.classSelector(
                            VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS, l2dTrkC),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE,
                            l2dTrkC,
                            "getModelSourceFile",
                            "()Ljava/io/File;",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK,
                            timelineC,
                            "q",
                            "()L" + trkBaseC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_SELECTED_ATTRS,
                            timelineC,
                            "d",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.field(
                            VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION,
                            kpC,
                            "Companion",
                            "L" + effCompC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN,
                            effCompC,
                            "c",
                            "()Ljava/lang/String;",
                            PUB),
                    StaticSelector.method(
                            VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT,
                            effCompC,
                            "d",
                            "()Ljava/lang/String;",
                            PUB),
                    StaticSelector.method(Aliases.ANIMATION_SCENE_EDIT_MODE_IS_EDITING, editC, "isEditing", "()Z", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT,
                            editC,
                            "beginEdit",
                            "(Ljava/lang/String;)Ljava/lang/Object;",
                            PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT, editC, "endEdit", "(ZLjava/util/List;)V", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_GROUP_UNDO_ADD_EDIT, groupC, "addEdit", "(L" + undoableC + ";Z)Z", PUB),
                    StaticSelector.field(
                            Aliases.ANIMATION_UNDO_FACTORY_INSTANCE,
                            uuUndoC,
                            "INSTANCE",
                            "L" + uuUndoC + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_UNDO_FACTORY_CREATE,
                            uuUndoC,
                            "createSimpleUndo",
                            "(Ljava/lang/String;ZL" + fn0C + ";L" + fn0C + ";L" + fn1C + ";)L" + undoableC + ";",
                            PUB),
                    StaticSelector.method(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN, miC, "getFadeIn", "()I", PUB),
                    StaticSelector.method(Aliases.ANIMATION_MOVIE_INFO_SET_FADE_IN, miC, "setFadeIn", "(I)V", PUB),
                    StaticSelector.method(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT, miC, "getFadeOut", "()I", PUB),
                    StaticSelector.method(Aliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT, miC, "setFadeOut", "(I)V", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_TRACK_GET_NAME, trkBaseC, "getName", "()Ljava/lang/String;", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_TRACK_GET_GUID, trkBaseC, "getGuid", "()L" + trkGuidC + ";", PUB),
                    StaticSelector.classSelector(Aliases.ANIMATION_SOUND_TRACK_CLASS, sndC),
                    StaticSelector.classSelector(Aliases.ANIMATION_MODEL_TRACK_CLASS, trkC),
                    StaticSelector.method(
                            Aliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM, trkC, "getKeyParam", "()L" + kpC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_EFFECT_GET_ATTR_LIST, kpC, "getAttrList", "()[L" + attrC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_EFFECT_GET_ATTR, lsC, "getAttr", "(L" + idC + ";)L" + attrC + ";", PUB),
                    StaticSelector.method(Aliases.ANIMATION_ATTR_GET_ID, attrC, "getId", "()L" + idC + ";", PUB),
                    StaticSelector.method(Aliases.ANIMATION_ATTR_IS_EDITABLE, attrC, "isEditable", "()Z", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_ATTR_GET_VALUE, attrC, "getValue", "(I)Ljava/lang/Object;", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_ATTR_SET_VALUE_AUTO,
                            attrC,
                            "setValueAuto",
                            "(ILjava/lang/Object;)V",
                            PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                            attrC,
                            "getOptionParam",
                            "(Ljava/lang/String;)Ljava/lang/Object;",
                            PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_ATTR_SET_OPTION_PARAM,
                            attrC,
                            "setOptionParam",
                            "(Ljava/lang/String;Ljava/lang/Object;)V",
                            PUB),
                    StaticSelector.field(
                            Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_IN_MSEC,
                            attrC,
                            "OPTION_KEY_FADE_IN_MSEC",
                            "Ljava/lang/String;",
                            StaticSelector.ACCESS_STATIC),
                    StaticSelector.field(
                            Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_OUT_MSEC,
                            attrC,
                            "OPTION_KEY_FADE_OUT_MSEC",
                            "Ljava/lang/String;",
                            StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(Aliases.ANIMATION_ID_VALUE, idC, "getIdString", "()Ljava/lang/String;", PUB),
                    StaticSelector.constructor(Aliases.ANIMATION_CARRAY_LIST_CREATE, listC, "()V", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_MODEL_TRACK_GET_LIPSYNC, trkC, "lipSync", "()L" + lsC + ";", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_IS_INVERT, lsC, "isInvert", "()Z", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_SET_INVERT, lsC, "setInvert", "(Z)V", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_IS_RELATIVE, lsC, "isRelative", "()Z", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_SET_RELATIVE, lsC, "setRelative", "(Z)V", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_LIPSYNC_GET_EFFECT_PARAMETER_ATTR_IDS,
                            lsC,
                            "getEffectParameterAttrIds",
                            "()L" + listC + ";",
                            PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_LIPSYNC_SET_EFFECT_PARAMETER_ATTR_IDS,
                            lsC,
                            "setEffectParameterAttrIds",
                            "(L" + listC + ";)V",
                            PUB),
                    new StaticSelector(
                            Aliases.ANIMATION_LIPSYNC_SYNC_TRACK_GUID,
                            Aliases.ANIMATION_LIPSYNC_SYNC_TRACK_GUID,
                            StaticSelector.Kind.FIELD,
                            lsC,
                            "syncTrackGuid",
                            "L" + trkGuidC + ";",
                            StaticSelector.ACCESS_PRIVATE,
                            StaticSelector.ACCESS_STATIC | 0x0010),
                    StaticSelector.field(
                            Aliases.ANIMATION_LIPSYNC_COMPANION, lsC, "Companion", "L" + lsCompC + ";", PUB_STATIC),
                    StaticSelector.method(
                            Aliases.ANIMATION_LIPSYNC_ATTR_EFFECT_LEVEL, lsCompC, "a", "()L" + idC + ";", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_ATTR_BASE, lsCompC, "b", "()L" + idC + ";", PUB),
                    StaticSelector.method(Aliases.ANIMATION_LIPSYNC_ATTR_SCALE, lsCompC, "c", "()L" + idC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL, lsCompC, "d", "()L" + idC + ";", PUB),
                    StaticSelector.classSelector(
                            VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_CLASS, javaSndC),
                    StaticSelector.classSelector(
                            VerifiedAnimationLipSyncAliases.ANIMATION_SCENE_TRACK_CLASS, sceneTrkC),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_GET_SOUND_LEVEL,
                            javaSndC,
                            "getSoundLevel",
                            "(L" + progC + ";)L" + mslC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_SCENE_TRACK_GET_SOUND_LEVEL,
                            sceneTrkC,
                            "getSoundLevel",
                            "(L" + progC + ";)L" + mslC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_TRACK_GET_START_FRAME,
                            sndC,
                            "getSoundStartFrame",
                            "()I",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_START,
                            trkBaseC,
                            "getStart",
                            "()I",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_END, trkBaseC, "getEnd", "()I", PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_MUTE, trkBaseC, "isMuted", "()Z", PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_SOUND_EFFECT,
                            trkBaseC,
                            "getSoundEffect",
                            "()L" + sndEffC + ";",
                            PUB),
                    StaticSelector.field(
                            VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_EFFECT_ATTR_VOLUME,
                            sndEffC,
                            "attrVolume",
                            "L" + attrC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_INFO_GET_FPS, miC, "getFps", "()D", PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_SOUND_LEVEL_GET_LEVEL01,
                            mslC,
                            "getLevel01",
                            "(D)F",
                            PUB),
                    StaticSelector.classSelector(VerifiedAnimationLipSyncAliases.ANIMATION_PROGRESS_CLASS, progC),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_VALUE_DATA,
                            attrC,
                            "getValueData",
                            "()L" + seqC + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_KEY_FRAMES,
                            attrC,
                            "getKeyFrames",
                            "()[I",
                            PUB),
                    StaticSelector.classSelector(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CLASS, seqC),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
                            seqC,
                            "removeDoubleValueAuto",
                            "(I)Z",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
                            seqC,
                            "setDoubleValueAuto",
                            "(ID)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_GET_DOUBLE_VALUE,
                            seqC,
                            "getDoubleValue",
                            "(I)D",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_FORCE_UPDATE,
                            seqC,
                            "forceUpdate",
                            "()V",
                            PUB),
                    StaticSelector.staticMethod(
                            VerifiedAnimationLipSyncAliases.ANIMATION_LIPSYNC_VOLUME_TYPE_TRACK_OUTPUT,
                            lsC,
                            "volumeTypeTrackOutput",
                            "()I",
                            PUB_STATIC),
                    StaticSelector.staticMethod(
                            VerifiedAnimationLipSyncAliases.ANIMATION_LIPSYNC_VOLUME_TYPE_SOUND_SOURCE,
                            lsC,
                            "volumeTypeSoundSource",
                            "()I",
                            PUB_STATIC),
                    StaticSelector.field(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_COMPANION,
                            seqC,
                            "Companion",
                            "L" + internalName(FakeMutableSequenceCompanion.class) + ";",
                            PUB_STATIC),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_OPTIMIZE_CURVE,
                            internalName(FakeMutableSequenceCompanion.class),
                            "optimizeCurve",
                            "(L" + seqC + ";L" + progC + ";)V",
                            PUB),
                    StaticSelector.constructor(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CREATE,
                            seqC,
                            "(Ljava/lang/Object;D)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CLEAR,
                            seqC,
                            "clear",
                            "()V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_POINTS,
                            seqC,
                            "points",
                            "()[L" + internalName(FakeBezierPt.class) + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_POINT,
                            seqC,
                            "getPoint",
                            "(I)L" + internalName(FakeBezierPt.class) + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CURVE_TYPE,
                            seqC,
                            "getCurveType",
                            "(I)L" + internalName(FakeCurveType.class) + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_SET_CURVE_TYPE,
                            seqC,
                            "setCurveType",
                            "(IL" + internalName(FakeCurveType.class) + ";)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_POINT_POS,
                            internalName(FakeBezierPt.class),
                            "getPos",
                            "()I",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_POINT_VALUE,
                            internalName(FakeBezierPt.class),
                            "getValue",
                            "()D",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_POINT_PREV,
                            internalName(FakeBezierPt.class),
                            "getPrev",
                            "()L" + internalName(FakeBezierCtrlPt.class) + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_POINT_NEXT,
                            internalName(FakeBezierPt.class),
                            "getNext",
                            "()L" + internalName(FakeBezierCtrlPt.class) + ";",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_POS,
                            internalName(FakeBezierCtrlPt.class),
                            "getPos",
                            "()F",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_VALUE,
                            internalName(FakeBezierCtrlPt.class),
                            "getValue",
                            "()D",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_CORNER,
                            internalName(FakeBezierCtrlPt.class),
                            "isCorner",
                            "()Z",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_SET_POS,
                            internalName(FakeBezierCtrlPt.class),
                            "setPos",
                            "(F)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_SET_VALUE,
                            internalName(FakeBezierCtrlPt.class),
                            "setValue",
                            "(D)V",
                            PUB),
                    StaticSelector.method(
                            VerifiedAnimationLipSyncAliases.ANIMATION_BEZIER_CTRL_POINT_SET_CORNER,
                            internalName(FakeBezierCtrlPt.class),
                            "setCorner",
                            "(Z)V",
                            PUB),
                    StaticSelector.constructor(
                            VerifiedAnimationLipSyncAliases.ANIMATION_SIMPLE_UNDO_CREATE,
                            internalName(FakeAnimSimpleUndo.class),
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            PUB));
            return TestVerifiedResolvers.create(
                    version,
                    EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
                    Set.of(EditorCommandAnimationVerificationManifest.CAPABILITY_ID),
                    selectors,
                    FakeAnimationHost.class.getClassLoader());
        }
    }

    @FunctionalInterface
    public interface FakeAnimFn0 {
        Object invoke();
    }

    @FunctionalInterface
    public interface FakeAnimFn1 {
        Object invoke(Object arg);
    }

    public static class FakeAnimUndoable {
        final String label;
        private final FakeAnimFn0 redoFn;
        private final FakeAnimFn0 undoFn;
        private final FakeAnimFn1 updatedFn;

        FakeAnimUndoable(
                final String label, final FakeAnimFn0 redoFn, final FakeAnimFn0 undoFn, final FakeAnimFn1 updatedFn) {
            this.label = label;
            this.redoFn = Objects.requireNonNull(redoFn, "redoFn");
            this.undoFn = Objects.requireNonNull(undoFn, "undoFn");
            this.updatedFn = updatedFn;
        }

        protected FakeAnimUndoable(final String label) {
            this.label = label;
            this.redoFn = null;
            this.undoFn = null;
            this.updatedFn = null;
        }

        void undo() {
            undoFn.invoke();
            if (updatedFn != null) {
                updatedFn.invoke(Boolean.TRUE);
            }
        }

        void redo() {
            redoFn.invoke();
            if (updatedFn != null) {
                updatedFn.invoke(Boolean.FALSE);
            }
        }
    }

    public static final class FakeAnimSimpleUndo extends FakeAnimUndoable {
        private final FakeLipSync target;
        private final FakeLipSync.Snapshot before;
        private FakeLipSync.Snapshot after;

        public FakeAnimSimpleUndo(final String label, final Object target, final Object extra) {
            super(label);
            if (!(target instanceof FakeLipSync lipSync)) {
                throw new IllegalArgumentException("Expected FakeLipSync target, got " + target);
            }
            this.target = lipSync;
            this.before = lipSync.snapshot();
        }

        @Override
        void undo() {
            if (after == null) {
                after = target.snapshot();
            }
            target.restore(before);
        }

        @Override
        void redo() {
            if (after != null) {
                target.restore(after);
            }
        }
    }

    public static final class FakeAnimGroupUndo {
        final String label;
        final List<FakeAnimUndoable> edits = new ArrayList<>();

        FakeAnimGroupUndo(final String label) {
            this.label = label;
        }

        public boolean addEdit(final FakeAnimUndoable edit, final boolean merge) {
            edits.add(Objects.requireNonNull(edit, "edit"));
            return true;
        }

        int getEditCount() {
            return edits.size();
        }

        void undo() {
            for (int i = edits.size() - 1; i >= 0; i--) {
                edits.get(i).undo();
            }
        }

        void redo() {
            for (FakeAnimUndoable edit : edits) {
                edit.redo();
            }
        }
    }

    public static final class FakeUUUndo {
        public static final FakeUUUndo INSTANCE = new FakeUUUndo();

        public FakeAnimUndoable createSimpleUndo(
                final String label,
                final boolean mergeable,
                final FakeAnimFn0 redo,
                final FakeAnimFn0 undo,
                final FakeAnimFn1 updated) {
            return new FakeAnimUndoable(label, redo, undo, updated);
        }
    }

    public static final class FakeAnimUndoManager {
        private final List<FakeAnimGroupUndo> history = new ArrayList<>();
        int pos;
        int undoCount;

        void push(final FakeAnimGroupUndo group) {
            while (history.size() > pos) {
                history.remove(history.size() - 1);
            }
            history.add(group);
            pos = history.size();
        }

        public int position() {
            return pos;
        }

        public void undo() {
            undoCount++;
            if (pos > 0) {
                pos--;
                history.get(pos).undo();
            }
        }

        public void redo() {
            if (pos < history.size()) {
                history.get(pos).redo();
                pos++;
            }
        }
    }

    public static final class FakeAnimCompletePack {
        private final FakeAnimUpdateManager updateManager;

        FakeAnimCompletePack(final FakeAnimUpdateManager updateManager) {
            this.updateManager = updateManager;
        }

        public FakeAnimUpdateManager updateManager() {
            return updateManager;
        }
    }

    public static final class FakeAnimUpdateManager {
        int repaintCount;

        public static void repaintDefault(
                final FakeAnimUpdateManager self, final Object arg, final int mask, final Object marker) {
            self.repaintCount++;
        }
    }

    public static final class FakeAnimApp {
        Object viewContext;
        private final FakeAnimCompletePack completePack;

        FakeAnimApp(final Object viewContext, final FakeAnimCompletePack completePack) {
            this.viewContext = viewContext;
            this.completePack = completePack;
        }

        public static FakeAnimApp instance() {
            return FakeAnimationHost.CURRENT.app;
        }

        public Object currentViewContext() {
            return viewContext;
        }

        public FakeAnimCompletePack completePack() {
            return completePack;
        }
    }

    public static final class FakeSceneViewContext {
        private final FakeSceneDoc doc;

        FakeSceneViewContext(final FakeSceneDoc doc) {
            this.doc = doc;
        }

        public FakeSceneDoc getDoc() {
            return doc;
        }
    }

    public static final class FakeTargetScene {
        final FakeAnimUndoManager undoManager = new FakeAnimUndoManager();
        final FakeSceneEditMode editMode = new FakeSceneEditMode(undoManager);
        final FakeModelTrack modelTrackA =
                new FakeModelTrack("HeroModel", new FakeLipSync(), new File("/models/hero.cmo3"));
        final FakeModelTrack modelTrackB =
                new FakeModelTrack("SidekickModel", new FakeLipSync(), new File("/models/sidekick.cmo3"));
        final FakeMovieInfo movieInfo;
        final FakeSceneSource sceneSource;
        final FakeSceneDoc sceneDoc;
        boolean failOnSetFadeOut;

        FakeTargetScene(final String name, final String guid, final int initialFadeIn, final int initialFadeOut) {
            this.movieInfo = new FakeMovieInfo(() -> this.failOnSetFadeOut);
            this.movieInfo.fadeIn = initialFadeIn;
            this.movieInfo.fadeOut = initialFadeOut;
            this.sceneSource = new FakeSceneSource(name, guid, movieInfo, List.of(modelTrackA, modelTrackB));
            this.sceneDoc = new FakeSceneDoc(editMode, sceneSource, null);
        }
    }

    public static final class FakeAnimationContent {
        final List<FakeSceneDoc> sceneDocs = new ArrayList<>();

        public List<FakeSceneDoc> getSceneDocs() {
            return sceneDocs;
        }
    }

    public static final class FakeTrackSelector {
        final List<Object> selectedGuids = new ArrayList<>();

        public List<Object> getSelectedGuids() {
            return selectedGuids;
        }
    }

    public static final class FakeTimelineInfo {
        FakeTrackBase activeTrack;
        final List<FakeAttr> selectedAttrs = new ArrayList<>();

        public FakeTrackBase q() {
            return activeTrack;
        }

        public List<FakeAttr> d() {
            return selectedAttrs;
        }
    }

    public static final class FakeEffectCompanion {
        static final String KEY_FADE_IN = "KEY_ATTR_FADE_IN";
        static final String KEY_FADE_OUT = "KEY_ATTR_FADE_OUT";

        public String c() {
            return KEY_FADE_IN;
        }

        public String d() {
            return KEY_FADE_OUT;
        }
    }

    public static final class FakeSceneDoc {
        private final FakeSceneEditMode editMode;
        private final FakeSceneSource sceneSource;
        FakeAnimationContent animationContent;
        int dirtyCount;

        FakeSceneDoc(
                final FakeSceneEditMode editMode,
                final FakeSceneSource sceneSource,
                final FakeAnimationContent animationContent) {
            this.editMode = editMode;
            this.sceneSource = sceneSource;
            this.animationContent = animationContent;
        }

        public FakeSceneEditMode editMode() {
            return editMode;
        }

        public FakeSceneSource sceneSource() {
            return sceneSource;
        }

        public FakeAnimationContent getAnimationContent() {
            return animationContent;
        }

        public void updateLastModifiedTime() {
            dirtyCount++;
        }
    }

    public static final class FakeSceneEditMode {
        private final FakeAnimUndoManager undoManager;
        final FakeTrackSelector selector = new FakeTrackSelector();
        private FakeAnimGroupUndo activeGroup;
        boolean editing;

        FakeSceneEditMode(final FakeAnimUndoManager undoManager) {
            this.undoManager = undoManager;
        }

        public FakeTrackSelector getSelector() {
            return selector;
        }

        public boolean isEditing() {
            return editing;
        }

        public Object beginEdit(final String label) {
            editing = true;
            activeGroup = new FakeAnimGroupUndo(label);
            return activeGroup;
        }

        public void endEdit(final boolean cancel, final List<?> changed) {
            editing = false;
            final FakeAnimGroupUndo group = activeGroup;
            activeGroup = null;
            if (!cancel && group != null && group.getEditCount() > 0) {
                undoManager.push(group);
            }
        }

        public static void endEditDefaultStatic(
                final FakeSceneEditMode self,
                final boolean cancel,
                final Object changed,
                final int mask,
                final Object marker) {
            final boolean effectiveCancel = (mask & 1) != 0 ? false : cancel;
            self.endEdit(effectiveCancel, null);
        }

        public FakeAnimUndoManager undoManager() {
            return undoManager;
        }
    }

    public static final class FakeSceneSource {
        private final String sceneName;
        private final String guid;
        private final FakeMovieInfo movieInfo;
        final List<FakeTrackBase> tracks;
        final FakeTimelineInfo timelineInfo = new FakeTimelineInfo();

        FakeSceneSource(
                final String sceneName,
                final String guid,
                final FakeMovieInfo movieInfo,
                final List<FakeTrackBase> tracks) {
            this.sceneName = sceneName;
            this.guid = guid;
            this.movieInfo = movieInfo;
            this.tracks = new ArrayList<>(tracks);
        }

        public String getSceneName() {
            return sceneName;
        }

        public String getGuid() {
            return guid;
        }

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }

        public List<FakeTrackBase> allTracks() {
            return tracks;
        }

        public FakeTimelineInfo getTimelineInfo() {
            return timelineInfo;
        }

        public FakeTrackBase getTrackSource(final FakeTrackGuid trackGuid) {
            for (FakeTrackBase track : tracks) {
                if (Objects.equals(track.getGuid(), trackGuid)) {
                    return track;
                }
            }
            return null;
        }
    }

    public static final class FakeMovieInfo {
        private final java.util.function.BooleanSupplier failOnSetFadeOut;
        int fadeIn;
        int fadeOut;

        FakeMovieInfo(final java.util.function.BooleanSupplier failOnSetFadeOut) {
            this.failOnSetFadeOut = failOnSetFadeOut;
        }

        public int getFadeIn() {
            return fadeIn;
        }

        public void setFadeIn(final int v) {
            fadeIn = v;
        }

        public int getFadeOut() {
            return fadeOut;
        }

        public void setFadeOut(final int v) {
            if (failOnSetFadeOut.getAsBoolean()) {
                throw new IllegalStateException("simulated fade-out failure");
            }
            fadeOut = v;
        }

        public double getFps() {
            return 30.0;
        }
    }

    public static final class FakeTrackGuid {
        final String value;

        FakeTrackGuid(final String value) {
            this.value = value;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeTrackGuid other && Objects.equals(value, other.value);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(value);
        }
    }

    public interface FakeProgress {
        boolean isCanceled();
    }

    public static final class FakeMovieSoundLevel {
        final java.util.function.DoubleUnaryOperator sampler;

        FakeMovieSoundLevel(final java.util.function.DoubleUnaryOperator sampler) {
            this.sampler = sampler;
        }

        public float getLevel01(final double timeSec) {
            return (float) sampler.applyAsDouble(timeSec);
        }
    }

    public static final class FakeSoundEffect {
        public final FakeAttr attrVolume = new FakeAttr("VOLUME", true, 0.0);
    }

    public interface FakeSoundTrackInterface {
        int getSoundStartFrame();
    }

    public abstract static class FakeTrackBase {
        private final String name;
        private final FakeTrackGuid guid;
        int startFrame = 0;
        int endFrame = 10;
        boolean muted = false;
        final FakeSoundEffect soundEffect = new FakeSoundEffect();

        FakeTrackBase(final String name, final String guidValue) {
            this.name = name;
            this.guid = new FakeTrackGuid(guidValue);
        }

        public String getName() {
            return name;
        }

        public FakeTrackGuid getGuid() {
            return guid;
        }

        public int getStart() {
            return startFrame;
        }

        public int getEnd() {
            return endFrame;
        }

        public boolean isMuted() {
            return muted;
        }

        public FakeSoundEffect getSoundEffect() {
            return soundEffect;
        }
    }

    public static final class FakeAudioTrack extends FakeTrackBase implements FakeSoundTrackInterface {
        int soundStartFrame = 0;
        FakeMovieSoundLevel soundLevel = new FakeMovieSoundLevel(t -> 0.8);

        FakeAudioTrack(final String name, final String guidValue) {
            super(name, guidValue);
        }

        @Override
        public int getSoundStartFrame() {
            return soundStartFrame;
        }

        public FakeMovieSoundLevel getSoundLevel(final FakeProgress progress) {
            return soundLevel;
        }
    }

    public static final class FakeSceneTrack extends FakeTrackBase implements FakeSoundTrackInterface {
        int soundStartFrame = 0;
        FakeMovieSoundLevel soundLevel = new FakeMovieSoundLevel(t -> 0.6);

        FakeSceneTrack(final String name, final String guidValue) {
            super(name, guidValue);
        }

        @Override
        public int getSoundStartFrame() {
            return soundStartFrame;
        }

        public FakeMovieSoundLevel getSoundLevel(final FakeProgress progress) {
            return soundLevel;
        }
    }

    public interface FakeMotionExportableTrack {
        FakeLipSync lipSync();

        FakeKeyParamEffect getKeyParam();
    }

    public static final class FakeModelTrack extends FakeTrackBase implements FakeMotionExportableTrack {
        final FakeLipSync lipSync;
        final File modelSourceFile;
        final FakeAttr mouthOpenAttr = new FakeAttr("live2dParam_ParamMouthOpenY", true);
        final FakeAttr mouthFormAttr = new FakeAttr("live2dParam_ParamMouthForm", true);
        final FakeAttr readOnlyAttr = new FakeAttr("live2dParam_ParamLocked", false);
        final FakeKeyParamEffect keyParam =
                new FakeKeyParamEffect(new FakeAttr[] {mouthOpenAttr, mouthFormAttr, readOnlyAttr});

        FakeModelTrack(final String name, final FakeLipSync lipSync) {
            this(name, lipSync, null);
        }

        FakeModelTrack(final String name, final FakeLipSync lipSync, final File modelSourceFile) {
            super(name, "model-guid-" + name);
            this.lipSync = lipSync;
            this.modelSourceFile = modelSourceFile;
        }

        public File getModelSourceFile() {
            return modelSourceFile;
        }

        @Override
        public FakeLipSync lipSync() {
            return lipSync;
        }

        @Override
        public FakeKeyParamEffect getKeyParam() {
            return keyParam;
        }
    }

    public static final class FakeMoc3Track extends FakeTrackBase implements FakeMotionExportableTrack {
        final FakeLipSync lipSync;
        final FakeAttr mouthOpenAttr = new FakeAttr("live2dParam_ParamMouthOpenY", true);
        final FakeKeyParamEffect keyParam = new FakeKeyParamEffect(new FakeAttr[] {mouthOpenAttr});

        FakeMoc3Track(final String name, final FakeLipSync lipSync) {
            super(name, "moc3-guid-" + name);
            this.lipSync = lipSync;
        }

        @Override
        public FakeLipSync lipSync() {
            return lipSync;
        }

        @Override
        public FakeKeyParamEffect getKeyParam() {
            return keyParam;
        }
    }

    public static final class FakeKeyParamEffect {
        public static final FakeEffectCompanion Companion = new FakeEffectCompanion();
        private final FakeAttr[] attrs;

        FakeKeyParamEffect(final FakeAttr[] attrs) {
            this.attrs = attrs;
        }

        public FakeAttr[] getAttrList() {
            return attrs;
        }
    }

    public enum FakeCurveType {
        LINEAR,
        BEZIER,
        SMOOTH
    }

    public static final class FakeBezierCtrlPt {
        float pos;
        double value;
        boolean corner;

        FakeBezierCtrlPt(final float pos, final double value, final boolean corner) {
            this.pos = pos;
            this.value = value;
            this.corner = corner;
        }

        public float getPos() {
            return pos;
        }

        public double getValue() {
            return value;
        }

        public boolean isCorner() {
            return corner;
        }

        public void setPos(final float pos) {
            this.pos = pos;
        }

        public void setValue(final double value) {
            this.value = value;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }

        FakeBezierCtrlPt copy() {
            return new FakeBezierCtrlPt(pos, value, corner);
        }
    }

    public static final class FakeBezierPt {
        int frame;
        double value;
        final FakeBezierCtrlPt prev;
        final FakeBezierCtrlPt next;

        FakeBezierPt(final int frame, final double value, final FakeBezierCtrlPt prev, final FakeBezierCtrlPt next) {
            this.frame = frame;
            this.value = value;
            this.prev = prev;
            this.next = next;
        }

        public int getPos() {
            return frame;
        }

        public double getValue() {
            return value;
        }

        public FakeBezierCtrlPt getPrev() {
            return prev;
        }

        public FakeBezierCtrlPt getNext() {
            return next;
        }

        FakeBezierPt copy() {
            return new FakeBezierPt(frame, value, prev.copy(), next.copy());
        }
    }

    public static final class FakeMutableSequenceCompanion {
        public void optimizeCurve(final FakeMutableSequence sequence, final FakeProgress progress) {
            sequence.optimizeCurveCount++;
            if (sequence.keyframes.size() <= 2) {
                return;
            }
            final List<Map.Entry<Integer, Double>> entries = new ArrayList<>(sequence.keyframes.entrySet());
            final Map<Integer, Double> fitted = new LinkedHashMap<>();
            fitted.put(entries.get(0).getKey(), entries.get(0).getValue());
            for (int i = 1; i < entries.size() - 1; i++) {
                final double prev = entries.get(i - 1).getValue();
                final double curr = entries.get(i).getValue();
                final double next = entries.get(i + 1).getValue();
                if (Math.abs(curr - 0.5 * (prev + next)) > 1e-4) {
                    fitted.put(entries.get(i).getKey(), curr);
                }
            }
            final Map.Entry<Integer, Double> last = entries.get(entries.size() - 1);
            fitted.put(last.getKey(), last.getValue());

            sequence.keyframes.clear();
            sequence.points.clear();
            sequence.curveTypes.clear();
            final List<Map.Entry<Integer, Double>> fittedList = new ArrayList<>(fitted.entrySet());
            for (int i = 0; i < fittedList.size(); i++) {
                final int frame = fittedList.get(i).getKey();
                final double val = fittedList.get(i).getValue();
                sequence.keyframes.put(frame, val);
                sequence.points.put(
                        frame,
                        new FakeBezierPt(
                                frame,
                                val,
                                new FakeBezierCtrlPt(frame - 1.5F, val - 0.05, false),
                                new FakeBezierCtrlPt(frame + 1.5F, val + 0.05, false)));
                if (i < fittedList.size() - 1) {
                    sequence.curveTypes.put(frame, FakeCurveType.BEZIER);
                }
            }
        }
    }

    public static final class FakeMutableSequence {
        public static final FakeMutableSequenceCompanion Companion = new FakeMutableSequenceCompanion();
        final java.util.TreeMap<Integer, Double> keyframes = new java.util.TreeMap<>();
        final java.util.TreeMap<Integer, FakeBezierPt> points = new java.util.TreeMap<>();
        final java.util.TreeMap<Integer, FakeCurveType> curveTypes = new java.util.TreeMap<>();
        int forceUpdateCount;
        int optimizeCurveCount;
        boolean failOnWrite;

        public FakeMutableSequence() {}

        public FakeMutableSequence(final Object attr, final double baseValue) {}

        public boolean removeDoubleValueAuto(final int frame) {
            points.remove(frame);
            curveTypes.remove(frame);
            return keyframes.remove(frame) != null;
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            if (failOnWrite) {
                failOnWrite = false;
                throw new IllegalStateException("simulated bake write failure");
            }
            keyframes.put(frame, value);
            final FakeBezierPt existing = points.get(frame);
            if (existing == null) {
                points.put(
                        frame,
                        new FakeBezierPt(
                                frame,
                                value,
                                new FakeBezierCtrlPt(frame - 1.0F, value, false),
                                new FakeBezierCtrlPt(frame + 1.0F, value, false)));
            } else {
                existing.frame = frame;
                existing.value = value;
            }
        }

        public double getDoubleValue(final int frame) {
            final Double exact = keyframes.get(frame);
            if (exact != null) {
                return exact;
            }
            final Map.Entry<Integer, Double> floor = keyframes.floorEntry(frame);
            final Map.Entry<Integer, Double> ceiling = keyframes.ceilingEntry(frame);
            if (floor != null && ceiling != null && !floor.getKey().equals(ceiling.getKey())) {
                final double t = (double) (frame - floor.getKey()) / (ceiling.getKey() - floor.getKey());
                return floor.getValue() + t * (ceiling.getValue() - floor.getValue());
            }
            return 0.0;
        }

        public void clear() {
            keyframes.clear();
            points.clear();
            curveTypes.clear();
        }

        public FakeBezierPt[] points() {
            return points.values().toArray(FakeBezierPt[]::new);
        }

        public FakeBezierPt getPoint(final int frame) {
            return points.get(frame);
        }

        public FakeCurveType getCurveType(final int frame) {
            return curveTypes.get(frame);
        }

        public void setCurveType(final int frame, final FakeCurveType type) {
            if (type == null) {
                curveTypes.remove(frame);
            } else {
                curveTypes.put(frame, type);
            }
        }

        public void forceUpdate() {
            forceUpdateCount++;
        }

        SequenceSnapshot snapshot() {
            final java.util.TreeMap<Integer, FakeBezierPt> ptsCopy = new java.util.TreeMap<>();
            points.forEach((k, v) -> ptsCopy.put(k, v.copy()));
            return new SequenceSnapshot(
                    new java.util.TreeMap<>(keyframes), ptsCopy, new java.util.TreeMap<>(curveTypes));
        }

        void restore(final SequenceSnapshot snap) {
            keyframes.clear();
            keyframes.putAll(snap.keyframes);
            points.clear();
            snap.points.forEach((k, v) -> points.put(k, v.copy()));
            curveTypes.clear();
            curveTypes.putAll(snap.curveTypes);
        }

        record SequenceSnapshot(
                java.util.TreeMap<Integer, Double> keyframes,
                java.util.TreeMap<Integer, FakeBezierPt> points,
                java.util.TreeMap<Integer, FakeCurveType> curveTypes) {}
    }

    public static final class FakeAttr {
        public static final String OPTION_KEY_FADE_IN_MSEC = "fadeInMSec";
        public static final String OPTION_KEY_FADE_OUT_MSEC = "fadeOutMSec";
        private final FakeAttrId id;
        private final boolean editable;
        final Map<String, Object> options = new java.util.HashMap<>();
        String failNextSetOptionKey;
        private final Object defaultValue;
        final java.util.TreeMap<Integer, Object> frameValues = new java.util.TreeMap<>();
        final FakeMutableSequence valueData = new FakeMutableSequence();

        FakeAttr(final String idString, final boolean editable) {
            this(idString, editable, 0.0);
        }

        FakeAttr(final String idString, final boolean editable, final Object initialValue) {
            this.id = new FakeAttrId(idString);
            this.editable = editable;
            this.defaultValue = initialValue;
        }

        public FakeAttrId getId() {
            return id;
        }

        public boolean isEditable() {
            return editable;
        }

        public Object getValue(final int frame) {
            return frameValues.getOrDefault(frame, defaultValue);
        }

        public void setValueAuto(final int frame, final Object newValue) {
            if (newValue == null) {
                frameValues.remove(frame);
            } else {
                frameValues.put(frame, newValue);
            }
        }

        public FakeMutableSequence getValueData() {
            return valueData;
        }

        public int[] getKeyFrames() {
            return valueData.keyframes.keySet().stream()
                    .mapToInt(Integer::intValue)
                    .toArray();
        }

        public Object getOptionParam(final String key) {
            return options.get(key);
        }

        public void setOptionParam(final String key, final Object value) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            if (key.equals(failNextSetOptionKey)) {
                failNextSetOptionKey = null;
                throw new IllegalStateException("Simulated setOptionParam failure for " + key);
            }
            options.put(key, value);
        }

        AttrSnapshot snapshot() {
            return new AttrSnapshot(
                    new java.util.HashMap<>(options), new java.util.TreeMap<>(frameValues), valueData.snapshot());
        }

        void restore(final AttrSnapshot snap) {
            options.clear();
            options.putAll(snap.options);
            frameValues.clear();
            frameValues.putAll(snap.frameValues);
            valueData.restore(snap.sequence);
        }

        record AttrSnapshot(
                Map<String, Object> options,
                java.util.TreeMap<Integer, Object> frameValues,
                FakeMutableSequence.SequenceSnapshot sequence) {}
    }

    public static final class FakeAttrId {
        private final String idString;

        FakeAttrId(final String idString) {
            this.idString = idString;
        }

        public String getIdString() {
            return idString;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeAttrId other && Objects.equals(idString, other.idString);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(idString);
        }
    }

    public static final class FakeCArrayList extends ArrayList<Object> {
        public FakeCArrayList() {}
    }

    public static final class FakeLipSyncCompanion {
        static final FakeAttrId ATTR_EFFECT_LEVEL = new FakeAttrId("lipSyncLevel");
        static final FakeAttrId ATTR_LIP_SYNC_BASE = new FakeAttrId("lipSyncBase");
        static final FakeAttrId ATTR_LIP_SYNC_SCALE = new FakeAttrId("lipSyncScale");
        static final FakeAttrId ATTR_SOUND_LEVEL = new FakeAttrId("soundLevel");

        public FakeAttrId a() {
            return ATTR_EFFECT_LEVEL;
        }

        public FakeAttrId b() {
            return ATTR_LIP_SYNC_BASE;
        }

        public FakeAttrId c() {
            return ATTR_LIP_SYNC_SCALE;
        }

        public FakeAttrId d() {
            return ATTR_SOUND_LEVEL;
        }
    }

    public static final class FakeLipSync {
        public static final FakeLipSyncCompanion Companion = new FakeLipSyncCompanion();
        boolean invert;
        boolean relative;
        private FakeTrackGuid syncTrackGuid;
        final FakeCArrayList effectParameterAttrIds = new FakeCArrayList();
        final FakeAttr effectLevelAttr = new FakeAttr("lipSyncLevel", true, 100.0);
        final FakeAttr lipSyncBaseAttr = new FakeAttr("lipSyncBase", true, 0.0);
        final FakeAttr lipSyncScaleAttr = new FakeAttr("lipSyncScale", true, 2.0);
        final FakeAttr soundLevelAttr = new FakeAttr("soundLevel", true, 0.0);
        private final Map<FakeAttrId, FakeAttr> attrs = Map.of(
                FakeLipSyncCompanion.ATTR_EFFECT_LEVEL, effectLevelAttr,
                FakeLipSyncCompanion.ATTR_LIP_SYNC_BASE, lipSyncBaseAttr,
                FakeLipSyncCompanion.ATTR_LIP_SYNC_SCALE, lipSyncScaleAttr,
                FakeLipSyncCompanion.ATTR_SOUND_LEVEL, soundLevelAttr);

        FakeTrackGuid syncTrackGuidValue() {
            return syncTrackGuid;
        }

        public FakeAttr getAttr(final FakeAttrId id) {
            return attrs.get(id);
        }

        public boolean isInvert() {
            return invert;
        }

        public void setInvert(final boolean v) {
            invert = v;
        }

        public boolean isRelative() {
            return relative;
        }

        public void setRelative(final boolean v) {
            relative = v;
        }

        public FakeCArrayList getEffectParameterAttrIds() {
            return effectParameterAttrIds;
        }

        public void setEffectParameterAttrIds(final FakeCArrayList list) {
            effectParameterAttrIds.clear();
            effectParameterAttrIds.addAll(list);
        }

        public static int volumeTypeTrackOutput() {
            return 0;
        }

        public static int volumeTypeSoundSource() {
            return 1;
        }

        Snapshot snapshot() {
            return new Snapshot(
                    invert,
                    relative,
                    syncTrackGuid,
                    new ArrayList<>(effectParameterAttrIds),
                    effectLevelAttr.snapshot(),
                    lipSyncBaseAttr.snapshot(),
                    lipSyncScaleAttr.snapshot(),
                    soundLevelAttr.snapshot());
        }

        void restore(final Snapshot snap) {
            invert = snap.invert;
            relative = snap.relative;
            syncTrackGuid = snap.syncTrackGuid;
            effectParameterAttrIds.clear();
            effectParameterAttrIds.addAll(snap.effectParameterAttrIds);
            effectLevelAttr.restore(snap.effectLevel);
            lipSyncBaseAttr.restore(snap.lipSyncBase);
            lipSyncScaleAttr.restore(snap.lipSyncScale);
            soundLevelAttr.restore(snap.soundLevel);
        }

        record Snapshot(
                boolean invert,
                boolean relative,
                FakeTrackGuid syncTrackGuid,
                List<Object> effectParameterAttrIds,
                FakeAttr.AttrSnapshot effectLevel,
                FakeAttr.AttrSnapshot lipSyncBase,
                FakeAttr.AttrSnapshot lipSyncScale,
                FakeAttr.AttrSnapshot soundLevel) {}
    }
}
