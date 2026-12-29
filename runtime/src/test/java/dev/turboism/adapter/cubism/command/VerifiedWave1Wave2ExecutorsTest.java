package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.TopMenuVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

        // Non-ArtMesh selection fails closed with INVALID_STATE without leaving an Undo entry.
        int posBeforeNonArtMesh = host.undoManager.pos;
        host.selector.setItems(List.of(new FakeWarpDeformer(host.document)));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorResizeArtMeshWithScaleRequest(1.5, 1.5))
                        .status());
        assertEquals(posBeforeNonArtMesh, host.undoManager.pos, "no empty undo entry may remain");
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
        assertEquals(1, host.meshUpdate2ArgCalls);
        assertEquals(1, host.meshCallbackInvocations);
        assertEquals(FakeUiEvent.UPDATED_DIRECTLY, host.lastMeshUpdateEvent);

        // GENERATE_MESH_IN_MESH_EDITOR_MODE fails closed when in modeling mode.
        int posBeforeWrongMode = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorGenerateMeshInMeshEditorModeRequest(30, 10, 2))
                        .status());
        assertEquals(posBeforeWrongMode, host.undoManager.pos);

        // Switch to mesh-editor mode: modeling-mode command fails closed, mesh-editor command succeeds.
        host.document.activeEditMode = host.meshEditorEditMode;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorGenerateMeshInModelingModeRequest(18, 12, 4))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorGenerateMeshInMeshEditorModeRequest(30, 10, 2))
                        .status());
        assertEquals(2, host.meshUpdate2ArgCalls);
        assertEquals(2, host.meshCallbackInvocations);
        assertEquals(30, attachedExt.meshSetting().outerDensity);
        assertEquals(10, attachedExt.meshSetting().innerDensity);
        assertEquals(2, attachedExt.meshSetting().margin);

        // Undo/Redo in mesh-editor mode restores prior settings.
        host.meshEditorUndoManager.undo();
        assertEquals(20, attachedExt.meshSetting().outerDensity);
        assertEquals(15, attachedExt.meshSetting().innerDensity);
        assertEquals(5, attachedExt.meshSetting().margin);
        host.meshEditorUndoManager.redo();
        assertEquals(30, attachedExt.meshSetting().outerDensity);
        host.document.activeEditMode = host.editMode;

        // Cubism 5.0.06 uses 3-arg updateMesh(CECompletePack, z, Function0) with all non-null args.
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.06");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter50
                        .execute(new EditorGenerateMeshInModelingModeRequest(12, 8, 3))
                        .status());
        assertEquals(1, host.meshUpdate3ArgCalls);
        assertEquals(3, host.meshCallbackInvocations);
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

        host.selector.setItems(List.of(host.artPath));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(Optional.of(0.5f), Optional.empty()))
                        .status());
        assertEquals(0.5f, host.artPathForm.opacity, 1e-4f);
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

        // ADD_PARAMETER_FOR_ROTATION_DEFORMER: 7-arg on 5.3.05, 6-arg on 5.2.03.
        host.selector.setItems(List.of(host.rotationDeformerSource));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 30.0f, 2))
                        .status());
        assertEquals(1, host.addParam7ArgCalls);
        assertEquals(List.of(host.rotationDeformerInstance), host.lastAddParamDeformers);

        VerifiedEditorCommandAdapter adapter5203 = host.adapter("5.2.03");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter5203
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 30.0f, 0))
                        .status());
        assertEquals(1, host.addParam6ArgCalls);
        assertEquals(List.of(host.rotationDeformerInstance), host.lastAddParamDeformers);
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

        // Mixed selection with CPartSource + ArtMesh filters out CPartSource and admits SimpleUndo per controllable.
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
        assertTrue(
                host.lastAdmittedUndoTargets().contains(host.selectable),
                "EDIT_EXTENSION_INTERPOLATION must admit native SimpleUndo for each target");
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

        // Mixed selection filters out non-rotation objects and passes CRotationDeformer instances.
        host.selector.setItems(List.of(host.selectable, warpDeformer, host.rotationDeformerSource, host.artPath));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorAddParameterForRotationDeformerRequest("ArmRot", "ParamArmRot", 45.0f, 1))
                        .status());
        assertEquals(1, host.addParam7ArgCalls);
        assertEquals(List.of(host.rotationDeformerInstance), host.lastAddParamDeformers);
        assertEquals(beginCallsBefore + 1, host.editMode.beginEditCalls);
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);
    }

    @Test
    void editMultiKeyAndArtPathFilterTargetsRecordSimpleUndoSupportUndoRedoAndRollBackOnMidBatchFailure() {
        FakeModelingHost host = new FakeModelingHost();
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");
        FakeWarpDeformer warpDeformer = new FakeWarpDeformer(host.document);

        // EDIT_MULTIKEY with only deformers selected returns INVALID_STATE without opening a transaction.
        host.selector.setItems(List.of(warpDeformer, host.rotationDeformerSource));
        int beginCallsBefore = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.4f), Optional.of(300)))
                        .status());
        assertEquals(beginCallsBefore, host.editMode.beginEditCalls, "deformer-only selection must not beginEdit");

        // EDIT_MULTIKEY with mixed ArtMesh + ArtPath + WarpDeformer + RotationDeformer skips deformers.
        host.form.opacity = 1.0f;
        host.form.drawOrder = 500;
        host.artPathForm.opacity = 0.9f;
        host.artPathForm.drawOrder = 510;
        host.selector.setItems(List.of(host.selectable, warpDeformer, host.artPath, host.rotationDeformerSource));
        int dirtyBefore = host.document.dirtyCount;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyRequest(Optional.of(0.6f), Optional.of(410)))
                        .status());
        assertEquals(0.6f, host.form.opacity, 1e-4f);
        assertEquals(410, host.form.drawOrder);
        assertEquals(0.6f, host.artPathForm.opacity, 1e-4f);
        assertEquals(410, host.artPathForm.drawOrder);
        assertEquals(dirtyBefore + 1, host.document.dirtyCount);

        // Undo/Redo round-trip on EDIT_MULTIKEY.
        host.undoManager.undo();
        assertEquals(1.0f, host.form.opacity, 1e-4f);
        assertEquals(500, host.form.drawOrder);
        assertEquals(0.9f, host.artPathForm.opacity, 1e-4f);
        assertEquals(510, host.artPathForm.drawOrder);
        host.undoManager.redo();
        assertEquals(0.6f, host.form.opacity, 1e-4f);
        assertEquals(410, host.form.drawOrder);
        assertEquals(0.6f, host.artPathForm.opacity, 1e-4f);
        assertEquals(410, host.artPathForm.drawOrder);

        // EDIT_MULTIKEY_FOR_ARTPATH with ArtMesh-only returns INVALID_STATE without opening a transaction.
        host.selector.setItems(List.of(host.selectable));
        int beginBeforeArtPathEmpty = host.editMode.beginEditCalls;
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(Optional.of(0.3f), Optional.of(220)))
                        .status());
        assertEquals(
                beginBeforeArtPathEmpty, host.editMode.beginEditCalls, "ArtMesh-only selection must not beginEdit");

        // EDIT_MULTIKEY_FOR_ARTPATH with mixed ArtMesh + ArtPath modifies ONLY ArtPath.
        host.selector.setItems(List.of(host.selectable, host.artPath));
        int dirtyBeforeArtPath = host.document.dirtyCount;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53
                        .execute(new EditorEditMultiKeyForArtPathRequest(Optional.of(0.25f), Optional.of(330)))
                        .status());
        assertEquals(0.6f, host.form.opacity, 1e-4f, "ArtMesh opacity must remain untouched");
        assertEquals(410, host.form.drawOrder, "ArtMesh drawOrder must remain untouched");
        assertEquals(0.25f, host.artPathForm.opacity, 1e-4f);
        assertEquals(330, host.artPathForm.drawOrder);
        assertEquals(dirtyBeforeArtPath + 1, host.document.dirtyCount);

        // Undo/Redo round-trip on EDIT_MULTIKEY_FOR_ARTPATH.
        host.undoManager.undo();
        assertEquals(0.6f, host.artPathForm.opacity, 1e-4f);
        assertEquals(410, host.artPathForm.drawOrder);
        host.undoManager.redo();
        assertEquals(0.25f, host.artPathForm.opacity, 1e-4f);
        assertEquals(330, host.artPathForm.drawOrder);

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
    void animationEffectCommandsExecuteVersionGateGuardActiveEditAndRollBack() {
        FakeAnimationHost host = new FakeAnimationHost();
        VerifiedEditorCommandAdapter adapter50 = host.adapter("5.0.00");
        VerifiedEditorCommandAdapter adapter52 = host.adapter("5.2.03");
        VerifiedEditorCommandAdapter adapter53 = host.adapter("5.3.05");

        // FADE_SETTING & REFLECT_FADE execute across all reviewed versions 5.0.00-5.3.05.
        final int dirtyBeforeFade50 = host.sceneDoc.dirtyCount;
        final int repaintBeforeFade50 = host.updateManager.repaintCount;
        final int undoPosBeforeFade50 = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter50.execute(new EditorFadeSettingRequest(150, 300)).status());
        assertEquals(150, host.movieInfo.fadeIn);
        assertEquals(300, host.movieInfo.fadeOut);
        assertEquals(dirtyBeforeFade50 + 1, host.sceneDoc.dirtyCount, "fadeSetting must mark scene dirty");
        assertEquals(repaintBeforeFade50 + 1, host.updateManager.repaintCount, "fadeSetting must repaint timeline");
        assertEquals(undoPosBeforeFade50 + 1, host.undoManager.pos, "fadeSetting must register native undo");

        // Undo/Redo round-trip on FADE_SETTING (backed by native GroupUndo + ACUndoable).
        host.undoManager.undo();
        assertEquals(0, host.movieInfo.fadeIn);
        assertEquals(0, host.movieInfo.fadeOut);
        host.undoManager.redo();
        assertEquals(150, host.movieInfo.fadeIn);
        assertEquals(300, host.movieInfo.fadeOut);

        // FADE_SETTING & REFLECT_FADE also execute on 5.2.03 and 5.3.05.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter52.execute(new EditorFadeSettingRequest(200, 400)).status());
        assertEquals(200, host.movieInfo.fadeIn);
        assertEquals(400, host.movieInfo.fadeOut);
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter52.execute(new EditorReflectFadeRequest(true, false)).status());
        assertEquals(200, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        host.undoManager.undo();
        assertEquals(null, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));

        final int dirtyBeforeFadeSetting = host.sceneDoc.dirtyCount;
        final int repaintBeforeFadeSetting = host.updateManager.repaintCount;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(new EditorFadeSettingRequest(250, 500)).status());
        assertEquals(250, host.movieInfo.fadeIn);
        assertEquals(500, host.movieInfo.fadeOut);
        assertEquals(dirtyBeforeFadeSetting + 1, host.sceneDoc.dirtyCount);
        assertEquals(repaintBeforeFadeSetting + 1, host.updateManager.repaintCount);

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

        final int dirtyBeforeReflect = host.sceneDoc.dirtyCount;
        final int repaintBeforeReflect = host.updateManager.repaintCount;
        final int undoPosBeforeReflect = host.undoManager.pos;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(new EditorReflectFadeRequest(true, true)).status());
        assertEquals(250, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(500, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));
        assertEquals(250, host.modelTrackB.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(500, host.modelTrackB.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));
        assertEquals(null, host.modelTrackA.readOnlyAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(dirtyBeforeReflect + 1, host.sceneDoc.dirtyCount);
        assertEquals(repaintBeforeReflect + 1, host.updateManager.repaintCount);
        assertEquals(undoPosBeforeReflect + 1, host.undoManager.pos);

        // Undo/Redo round-trip on REFLECT_FADE.
        host.undoManager.undo();
        assertEquals(null, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(null, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));
        host.undoManager.redo();
        assertEquals(250, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(500, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));

        // Partial reflectFade (fade-in only) leaves fade-out unchanged.
        host.movieInfo.fadeIn = 120;
        host.movieInfo.fadeOut = 999;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter53.execute(new EditorReflectFadeRequest(true, false)).status());
        assertEquals(120, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(500, host.modelTrackA.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));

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

        // MOC3 track implementing IMotion3Exportable supports LIPSYNC (with parameters) and REFLECT_FADE.
        final FakeMoc3Track moc3Track = new FakeMoc3Track("Moc3Avatar", new FakeLipSync());
        final FakeAnimationHost moc3Host =
                new FakeAnimationHost(List.of(new FakeAudioTrack("voice.wav", "audio-guid-moc3"), moc3Track));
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
        moc3Host.movieInfo.fadeIn = 250;
        moc3Host.movieInfo.fadeOut = 500;
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                moc3Adapter.execute(new EditorReflectFadeRequest(true, true)).status());
        assertEquals(250, moc3Track.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_IN_MSEC));
        assertEquals(500, moc3Track.mouthOpenAttr.getOptionParam(FakeAttr.OPTION_KEY_FADE_OUT_MSEC));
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
        final FakeForm form = new FakeForm();
        final FakeForm unselectedForm = new FakeForm();
        final FakeForm artPathForm = new FakeForm();
        final FakeGrid grid = new FakeGrid(Set.of(paramAngleX.guid));
        final FakeArtMeshSource selectable = new FakeArtMeshSource(this, "sel-guid-1", "ArtMesh_0", form);
        final FakeArtMeshSource unselectedMesh =
                new FakeArtMeshSource(this, "unsel-guid-2", "ArtMesh_1", unselectedForm);
        final FakeArtPathSource artPath = new FakeArtPathSource("artpath-guid-1", List.of(artPathForm));
        final FakeRotationDeformerSource rotationDeformerSource = new FakeRotationDeformerSource("rot-deformer-1");
        final FakeRotationDeformer rotationDeformerInstance = new FakeRotationDeformer("rot-deformer-1");
        final FakeMeshEditorEditMode meshEditorEditMode =
                new FakeMeshEditorEditMode(meshEditorUndoManager, List.of(new FakeMeshEditData(selectable)));
        final FakeDocument document =
                new FakeDocument(editMode, List.of(paramAngleX, paramAngleY), List.of(selectable, unselectedMesh));
        final FakeModel model = new FakeModel();
        final FakeViewContext viewContext = new FakeViewContext(document, model);
        final FakeApp app = new FakeApp(viewContext);
        final FakeSelector selector = new FakeSelector(List.of(selectable));
        final FakeUpdateManager updateManager = new FakeUpdateManager();

        {
            model.registerRotationDeformer(rotationDeformerSource.deformerGuid, rotationDeformerInstance);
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
        int addParam6ArgCalls;
        int addParam7ArgCalls;
        int drawOrderSetCalls;
        int failOnDrawOrderCallNumber;
        boolean failOnSetPositions;
        List<?> lastAddParamDeformers = List.of();
        boolean failOnAutoBlend;
        boolean returnNullAutoBlendEditData;

        public static FakeModelingHost CURRENT;
        public static final FakeAutoBlend AUTO_BLEND = new FakeAutoBlend();
        public static final FakeExtendedInterp EXTENDED_INTERP = new FakeExtendedInterp();
        public static final FakeParamUtils PARAM_UTILS = new FakeParamUtils();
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
            String puC = internalName(FakeParamUtils.class);
            String pC = internalName(FakeParameter.class);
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
                            FakePartSource.class.getName().replace('.', '/')),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_CHILDREN,
                            FakePartSource.class.getName().replace('.', '/'),
                            "getChildren",
                            "()Ljava/util/List;",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_IS_SKETCH,
                            FakePartSource.class.getName().replace('.', '/'),
                            "isSketch",
                            "()Z",
                            PUB),
                    StaticSelector.method(
                            VerifiedModelingMeshCommandExecutor.MODELING_PART_SOURCE_ENABLE_DRAW_ORDER_GROUP,
                            FakePartSource.class.getName().replace('.', '/'),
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
                            Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, meshC, "keyformGrid", "()L" + gridC + ";", PUB),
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
                            "(Ljava/lang/Object;)L" + formC + ";",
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
                    StaticSelector.field(
                            Aliases.MODELING_PARAM_UTILS_INSTANCE, hostC, "PARAM_UTILS", "L" + puC + ";", PUB_STATIC),
                    StaticSelector.method(
                            Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                            docC,
                            "getAllParameters",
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

            if (is53) {
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION,
                        refOptC,
                        "setReflectRotDeformerPosition",
                        "(Z)V",
                        PUB));
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                        puC,
                        "add7",
                        "(Ljava/lang/Object;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;FLjava/lang/Object;I)V",
                        PUB));
            } else {
                selectors.add(StaticSelector.method(
                        Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                        puC,
                        "add6",
                        "(Ljava/lang/Object;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;FLjava/lang/Object;)V",
                        PUB));
            }

            return selectors;
        }
    }

    public static final class FakeApp {
        private final FakeViewContext vc;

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

    public static final class FakeViewContext {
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

    public static final class FakeModel {
        private final java.util.Map<FakeDeformerGuid, FakeRotationDeformer> rotationDeformers =
                new java.util.LinkedHashMap<>();

        void registerRotationDeformer(final FakeDeformerGuid guid, final FakeRotationDeformer deformer) {
            rotationDeformers.put(guid, deformer);
        }

        public FakeRotationDeformer getRotationDeformer(final FakeDeformerGuid guid) {
            return rotationDeformers.get(guid);
        }
    }

    public static final class FakePartSource {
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

        public List<Object> getChildren() {
            return children;
        }

        public boolean isSketch() {
            return sketch;
        }

        public boolean getEnableDrawOrderGroup() {
            return enableDrawOrderGroup;
        }
    }

    public static final class FakeDocument {
        FakeEditModeBase activeEditMode;
        final List<FakeParameter> parameters;
        final List<FakeArtMeshSource> artMeshes;
        FakePartSource rootPart;
        final List<FakeWarpDeformer> deformers = new ArrayList<>();
        int updateInstancesCalls;
        int dirtyCount;

        FakeDocument(
                final FakeEditMode editMode,
                final List<FakeParameter> parameters,
                final List<FakeArtMeshSource> artMeshes) {
            this.activeEditMode = editMode;
            this.parameters = new ArrayList<>(parameters);
            this.artMeshes = new ArrayList<>(artMeshes);
            this.rootPart = new FakePartSource(false, false, artMeshes);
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

    public static final class FakeSimpleUndo {
        final String label;
        final Object target;
        private final int undoDrawOrder;
        private final float undoOpacity;
        private final float[] undoPositions;
        private final List<Object> undoExtensions;
        private final List<int[]> undoExtensionSettings;
        private final int undoGeometryBlendGeneration;
        private int redoDrawOrder;
        private float redoOpacity;
        private float[] redoPositions;
        private List<Object> redoExtensions;
        private List<int[]> redoExtensionSettings;
        private int redoGeometryBlendGeneration;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.label = Objects.requireNonNull(label, "label");
            this.target = Objects.requireNonNull(target, "target");
            if (target instanceof FakeForm form) {
                this.undoDrawOrder = form.drawOrder;
                this.undoOpacity = form.opacity;
                this.undoPositions = form.positions.clone();
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
            } else if (target instanceof FakeArtMeshSource mesh) {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoExtensions = new ArrayList<>(mesh.extensions);
                this.undoExtensionSettings = snapshotExtensionSettings(mesh.extensions);
                this.undoGeometryBlendGeneration = mesh.geometryBlendGeneration;
            } else if (target instanceof FakeControllable controllable) {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = controllable.geometryBlendGeneration;
            } else {
                this.undoDrawOrder = 0;
                this.undoOpacity = 0f;
                this.undoPositions = null;
                this.undoExtensions = null;
                this.undoExtensionSettings = null;
                this.undoGeometryBlendGeneration = 0;
            }
        }

        private static List<int[]> snapshotExtensionSettings(final List<Object> extensions) {
            List<int[]> snapshots = new ArrayList<>(extensions.size());
            for (Object ext : extensions) {
                if (ext instanceof FakeMeshGeneratorExtension mg) {
                    snapshots.add(new int[] {mg.setting.outerDensity, mg.setting.innerDensity, mg.setting.margin});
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
                }
            }
        }

        void undo() {
            if (target instanceof FakeForm form) {
                this.redoDrawOrder = form.drawOrder;
                this.redoOpacity = form.opacity;
                this.redoPositions = form.positions.clone();
                form.drawOrder = undoDrawOrder;
                form.opacity = undoOpacity;
                form.positions = undoPositions.clone();
            } else if (target instanceof FakeArtMeshSource mesh) {
                this.redoExtensions = new ArrayList<>(mesh.extensions);
                this.redoExtensionSettings = snapshotExtensionSettings(mesh.extensions);
                this.redoGeometryBlendGeneration = mesh.geometryBlendGeneration;
                mesh.extensions.clear();
                mesh.extensions.addAll(undoExtensions);
                restoreExtensionSettings(mesh.extensions, undoExtensionSettings);
                mesh.geometryBlendGeneration = undoGeometryBlendGeneration;
            } else if (target instanceof FakeControllable controllable) {
                this.redoGeometryBlendGeneration = controllable.geometryBlendGeneration;
                controllable.geometryBlendGeneration = undoGeometryBlendGeneration;
            }
        }

        void redo() {
            if (target instanceof FakeForm form) {
                form.drawOrder = redoDrawOrder;
                form.opacity = redoOpacity;
                form.positions = redoPositions.clone();
            } else if (target instanceof FakeArtMeshSource mesh) {
                mesh.extensions.clear();
                mesh.extensions.addAll(redoExtensions);
                restoreExtensionSettings(mesh.extensions, redoExtensionSettings);
                mesh.geometryBlendGeneration = redoGeometryBlendGeneration;
            } else if (target instanceof FakeControllable controllable) {
                controllable.geometryBlendGeneration = redoGeometryBlendGeneration;
            }
        }
    }

    public static final class FakeGroupUndo {
        final String label;
        final List<FakeSimpleUndo> items = new ArrayList<>();

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public void plusAssign(final FakeSimpleUndo undo) {
            items.add(Objects.requireNonNull(undo, "undo"));
        }

        void undo() {
            for (int i = items.size() - 1; i >= 0; i--) {
                items.get(i).undo();
            }
        }

        void redo() {
            for (FakeSimpleUndo item : items) {
                item.redo();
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
        int outerDensity;
        int innerDensity;
        int margin;

        public void setOuterDensity(final int v) {
            outerDensity = v;
        }

        public void setInnerDensity(final int v) {
            innerDensity = v;
        }

        public void setMargin(final int v) {
            margin = v;
        }
    }

    public static final class FakeForm {
        int drawOrder = 500;
        float opacity = 1.0f;
        float[] positions = new float[] {0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f};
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

        public String guid() {
            return "guid-1";
        }

        public String id() {
            return "ParamAngleX";
        }
    }

    public static final class FakeDeformerForm {}

    public static final class FakeDeformerGuid {
        final String value;

        FakeDeformerGuid(final String value) {
            this.value = value;
        }
    }

    public static final class FakeRotationDeformer {
        final String guid;

        FakeRotationDeformer(final String guid) {
            this.guid = guid;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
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

    public static final class FakeParameter {
        final FakeId id;
        final FakeParameterGuid guid;
        final float minValue;
        final float maxValue;
        final float defaultValue;

        FakeParameter(
                final String id,
                final FakeParameterGuid guid,
                final float minValue,
                final float maxValue,
                final float defaultValue) {
            this.id = new FakeId(id);
            this.guid = guid;
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.defaultValue = defaultValue;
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
    }

    public abstract static class FakeControllable {
        final String guid;
        final FakeId id;
        final Map<Object, FakeForm> keyformsByGuid = new LinkedHashMap<>();
        final List<Object> extensions = new ArrayList<>();
        final FakeControllableHandler handler = new FakeControllableHandler(this);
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

        public FakeForm getKeyform(final Object formGuid) {
            return keyformsByGuid.get(formGuid);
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
        FakeDrawableSource(final String guid) {
            super(guid);
        }

        FakeDrawableSource(final String guid, final String id) {
            super(guid, id);
        }
    }

    public static final class FakeArtPathSource extends FakeDrawableSource {
        private final List<FakeForm> forms;

        FakeArtPathSource(final String guid, final List<FakeForm> forms) {
            super(guid);
            this.forms = forms;
        }

        @Override
        public List<FakeForm> keyforms() {
            return forms;
        }
    }

    public abstract static class FakeDeformerSource extends FakeControllable {
        final FakeDeformerGuid deformerGuid;

        FakeDeformerSource(final String guid) {
            super(guid);
            this.deformerGuid = new FakeDeformerGuid(guid);
        }

        public FakeDeformerGuid getDeformerGuid() {
            return deformerGuid;
        }

        @Override
        public List<?> keyforms() {
            return List.of(new FakeDeformerForm());
        }
    }

    public static final class FakeWarpDeformer extends FakeDeformerSource {
        public FakeWarpDeformer(final FakeDocument modelSource) {
            super("warp-deformer-"
                    + (Objects.requireNonNull(modelSource, "modelSource")
                                    .deformers
                                    .size()
                            + 1));
        }
    }

    public static final class FakeRotationDeformerSource extends FakeDeformerSource {
        FakeRotationDeformerSource(final String guid) {
            super(guid);
        }
    }

    public static final class FakeGrid {
        final Set<FakeParameterGuid> boundParameters;
        final List<FakeKeyformOnGrid> keyformsOnGrid = new ArrayList<>();

        FakeGrid(final Set<FakeParameterGuid> boundParameters) {
            this.boundParameters = new HashSet<>(boundParameters);
        }

        public List<FakeKeyformOnGrid> getKeyformsOnGrid() {
            return keyformsOnGrid;
        }

        public void reverseOnParameter(final FakeParameterGuid param) {
            Objects.requireNonNull(param, "paramGuid must not be null");
            if (!boundParameters.contains(param)) {
                throw new IllegalArgumentException("Parameter not bound to keyform grid");
            }
            FakeModelingHost.CURRENT.lastReversedGuid = param;
            FakeModelingHost.CURRENT.reverseCalls++;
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
        FakeGrid customGrid;

        FakeArtMeshSource(final FakeModelingHost host, final String guid, final FakeForm form) {
            this(host, guid, guid, form);
        }

        FakeArtMeshSource(final FakeModelingHost host, final String guid, final String id, final FakeForm form) {
            super(guid, id);
            this.host = host;
            this.form = form;
        }

        @Override
        public List<FakeForm> keyforms() {
            return customForms != null ? customForms : List.of(form);
        }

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
                if (!(target instanceof FakeControllable)) {
                    throw new ClassCastException(target.getClass().getName() + " cannot be cast to FakeControllable");
                }
            }
            FakeModelingHost.CURRENT.lastExtendedInterpGuid = param;
            FakeModelingHost.CURRENT.lastExtendedInterpTargets = List.copyOf(targets);
            FakeModelingHost.CURRENT.lastExtendedInterpType = type;
            FakeModelingHost.CURRENT.lastExtendedInterpDivisionCount = div;
            FakeModelingHost.CURRENT.lastExtendedInterpRadius = radius;
            FakeModelingHost.CURRENT.extendedInterpCalls++;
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

    public static final class FakeParamUtils {
        public void add6(
                final Object model,
                final List<?> deformers,
                final String name,
                final String id,
                final float range,
                final Object undo) {
            validateRotationDeformers(deformers);
            FakeModelingHost.CURRENT.lastAddParamDeformers = List.copyOf(deformers);
            FakeModelingHost.CURRENT.addParam6ArgCalls++;
        }

        public void add7(
                final Object model,
                final List<?> deformers,
                final String name,
                final String id,
                final float range,
                final Object undo,
                final int index) {
            validateRotationDeformers(deformers);
            FakeModelingHost.CURRENT.lastAddParamDeformers = List.copyOf(deformers);
            FakeModelingHost.CURRENT.addParam7ArgCalls++;
        }

        private static void validateRotationDeformers(final List<?> deformers) {
            Objects.requireNonNull(deformers, "deformers");
            for (Object item : deformers) {
                if (!(item instanceof FakeRotationDeformer)) {
                    throw new ClassCastException("Expected FakeRotationDeformer, got "
                            + (item == null ? "null" : item.getClass().getName()));
                }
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
        final FakeSceneViewContext sceneView;
        final FakeAnimUpdateManager updateManager = new FakeAnimUpdateManager();
        final FakeAnimCompletePack completePack = new FakeAnimCompletePack(updateManager);
        final FakeAnimApp app;
        boolean failOnSetFadeOut;

        public static FakeAnimationHost CURRENT;

        FakeAnimationHost() {
            this.audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-1");
            this.modelTrackA = new FakeModelTrack("HeroModel", new FakeLipSync());
            this.modelTrackB = new FakeModelTrack("SidekickModel", new FakeLipSync());
            this.undoManager = new FakeAnimUndoManager();
            this.editMode = new FakeSceneEditMode(undoManager);
            this.movieInfo = new FakeMovieInfo(this);
            this.sceneSource = new FakeSceneSource(movieInfo, List.of(audioTrack, modelTrackA, modelTrackB));
            this.sceneDoc = new FakeSceneDoc(editMode, sceneSource);
            this.sceneView = new FakeSceneViewContext(sceneDoc);
            this.app = new FakeAnimApp(sceneView, completePack);
        }

        FakeAnimationHost(final List<FakeTrackBase> tracks) {
            this.audioTrack = new FakeAudioTrack("voice.wav", "audio-guid-1");
            this.modelTrackA = new FakeModelTrack("HeroModel", new FakeLipSync());
            this.modelTrackB = new FakeModelTrack("SidekickModel", new FakeLipSync());
            this.undoManager = new FakeAnimUndoManager();
            this.editMode = new FakeSceneEditMode(undoManager);
            this.movieInfo = new FakeMovieInfo(this);
            this.sceneSource = new FakeSceneSource(movieInfo, tracks);
            this.sceneDoc = new FakeSceneDoc(editMode, sceneSource);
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
            String sndC = internalName(FakeAudioTrack.class);
            String trkC = internalName(FakeMotionExportableTrack.class);
            String kpC = internalName(FakeKeyParamEffect.class);
            String attrC = internalName(FakeAttr.class);
            String idC = internalName(FakeAttrId.class);
            String listC = internalName(FakeCArrayList.class);
            String lsC = internalName(FakeLipSync.class);
            String lsCompC = internalName(FakeLipSyncCompanion.class);
            List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_EDIT_MODE, docC, "editMode", "()L" + editC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_SCENE_SOURCE, docC, "sceneSource", "()L" + srcC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_DOC_MARK_DIRTY, docC, "updateLastModifiedTime", "()V", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_SOURCE_MOVIE_INFO, srcC, "movieInfo", "()L" + miC + ";", PUB),
                    StaticSelector.method(
                            Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS, srcC, "allTracks", "()Ljava/util/List;", PUB),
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
                            Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL, lsCompC, "d", "()L" + idC + ";", PUB));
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

    public static final class FakeAnimUndoable {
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

    public static final class FakeSceneDoc {
        private final FakeSceneEditMode editMode;
        private final FakeSceneSource sceneSource;
        int dirtyCount;

        FakeSceneDoc(final FakeSceneEditMode editMode, final FakeSceneSource sceneSource) {
            this.editMode = editMode;
            this.sceneSource = sceneSource;
        }

        public FakeSceneEditMode editMode() {
            return editMode;
        }

        public FakeSceneSource sceneSource() {
            return sceneSource;
        }

        public void updateLastModifiedTime() {
            dirtyCount++;
        }
    }

    public static final class FakeSceneEditMode {
        private final FakeAnimUndoManager undoManager;
        private FakeAnimGroupUndo activeGroup;
        boolean editing;

        FakeSceneEditMode(final FakeAnimUndoManager undoManager) {
            this.undoManager = undoManager;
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
        private final FakeMovieInfo movieInfo;
        final List<FakeTrackBase> tracks;

        FakeSceneSource(final FakeMovieInfo movieInfo, final List<FakeTrackBase> tracks) {
            this.movieInfo = movieInfo;
            this.tracks = new ArrayList<>(tracks);
        }

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }

        public List<FakeTrackBase> allTracks() {
            return tracks;
        }
    }

    public static final class FakeMovieInfo {
        private final FakeAnimationHost host;
        int fadeIn;
        int fadeOut;

        FakeMovieInfo(final FakeAnimationHost host) {
            this.host = host;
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
            if (host.failOnSetFadeOut) {
                throw new IllegalStateException("simulated fade-out failure");
            }
            fadeOut = v;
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

    public abstract static class FakeTrackBase {
        private final String name;
        private final FakeTrackGuid guid;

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
    }

    public static final class FakeAudioTrack extends FakeTrackBase {
        FakeAudioTrack(final String name, final String guidValue) {
            super(name, guidValue);
        }
    }

    public interface FakeMotionExportableTrack {
        FakeLipSync lipSync();

        FakeKeyParamEffect getKeyParam();
    }

    public static final class FakeModelTrack extends FakeTrackBase implements FakeMotionExportableTrack {
        final FakeLipSync lipSync;
        final FakeAttr mouthOpenAttr = new FakeAttr("live2dParam_ParamMouthOpenY", true);
        final FakeAttr mouthFormAttr = new FakeAttr("live2dParam_ParamMouthForm", true);
        final FakeAttr readOnlyAttr = new FakeAttr("live2dParam_ParamLocked", false);
        final FakeKeyParamEffect keyParam =
                new FakeKeyParamEffect(new FakeAttr[] {mouthOpenAttr, mouthFormAttr, readOnlyAttr});

        FakeModelTrack(final String name, final FakeLipSync lipSync) {
            super(name, "model-guid-" + name);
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
        private final FakeAttr[] attrs;

        FakeKeyParamEffect(final FakeAttr[] attrs) {
            this.attrs = attrs;
        }

        public FakeAttr[] getAttrList() {
            return attrs;
        }
    }

    public static final class FakeAttr {
        public static final String OPTION_KEY_FADE_IN_MSEC = "fadeInMSec";
        public static final String OPTION_KEY_FADE_OUT_MSEC = "fadeOutMSec";
        private final FakeAttrId id;
        private final boolean editable;
        final Map<String, Object> options = new java.util.HashMap<>();
        private Object value;

        FakeAttr(final String idString, final boolean editable) {
            this(idString, editable, 0.0);
        }

        FakeAttr(final String idString, final boolean editable, final Object initialValue) {
            this.id = new FakeAttrId(idString);
            this.editable = editable;
            this.value = initialValue;
        }

        public FakeAttrId getId() {
            return id;
        }

        public boolean isEditable() {
            return editable;
        }

        public Object getValue(final int frame) {
            return value;
        }

        public void setValueAuto(final int frame, final Object newValue) {
            this.value = newValue;
        }

        public Object getOptionParam(final String key) {
            return options.get(key);
        }

        public void setOptionParam(final String key, final Object value) {
            options.put(key, value);
        }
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
    }
}
