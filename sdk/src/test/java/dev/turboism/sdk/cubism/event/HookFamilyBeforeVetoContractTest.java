package dev.turboism.sdk.cubism.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.event.CancellableEvent;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Locks the synchronous veto contract of the history, clipboard and texture-atlas hook families.
 *
 * <p>Each family publishes one {@code BeforeVeto} state that is a {@link CancellableEvent}: the
 * first non-blank reason wins, later calls are ignored, and any cancellation attempted outside the
 * Runtime-owned callback scope — after it closed or from another thread — fails loudly instead of
 * silently mutating a retained event.</p>
 */
final class HookFamilyBeforeVetoContractTest {

    @Test
    void historyBeforeVetoKeepsTheFirstReasonAndExposesItsKind() {
        try (HistoryLifecycleEvent.BeforeVeto.Callback callback =
                HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.MOVE_TO, Optional.of(2))) {
            final HistoryLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(HistoryLifecycleEvent.Kind.MOVE_TO, event.kind());
            assertEquals(Optional.of(2), event.targetPosition());
            assertFalse(event.isCancelled());

            event.cancel("first");
            event.cancel("second");

            assertTrue(event.isCancelled());
            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void clipboardBeforeVetoKeepsTheFirstReasonAndExposesItsOperation() {
        try (EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.PASTE)) {
            final EditorClipboardLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(EditorClipboardLifecycleEvent.Operation.PASTE, event.operation());

            event.cancel("first");
            event.cancel("second");

            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void textureAtlasBeforeVetoKeepsTheFirstReasonAndExposesItsAlgorithm() {
        try (TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                        TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.of("polygon"))) {
            final TextureAtlasLifecycleEvent.BeforeVeto event = callback.event();
            assertTrue(event instanceof CancellableEvent);
            assertEquals(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, event.operation());
            assertEquals(Optional.of("polygon"), event.algorithmId());

            event.cancel("first");

            assertEquals(Optional.of("first"), event.cancellationReason());
        }
    }

    @Test
    void cancellationOutsideTheCallbackScopeFailsLoudly() {
        final HistoryLifecycleEvent.BeforeVeto.Callback history =
                HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.UNDO, Optional.empty());
        final HistoryLifecycleEvent.BeforeVeto historyEvent = history.event();
        history.close();

        assertThrows(IllegalStateException.class, () -> historyEvent.cancel("too late"));
        assertThrows(IllegalStateException.class, history::event);

        final EditorClipboardLifecycleEvent.BeforeVeto.Callback clipboard =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.CUT);
        final EditorClipboardLifecycleEvent.BeforeVeto clipboardEvent = clipboard.event();
        clipboard.close();
        assertThrows(IllegalStateException.class, () -> clipboardEvent.cancel("too late"));

        final TextureAtlasLifecycleEvent.BeforeVeto.Callback atlas = TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty());
        final TextureAtlasLifecycleEvent.BeforeVeto atlasEvent = atlas.event();
        atlas.close();
        assertThrows(IllegalStateException.class, () -> atlasEvent.cancel("too late"));
    }

    @Test
    void cancellationFromAnotherThreadFailsLoudly() {
        try (EditorClipboardLifecycleEvent.BeforeVeto.Callback callback =
                EditorClipboardLifecycleEvent.BeforeVeto.openCallback(EditorClipboardLifecycleEvent.Operation.COPY)) {
            final EditorClipboardLifecycleEvent.BeforeVeto event = callback.event();
            final IllegalStateException[] failure = new IllegalStateException[1];
            final Thread other = new Thread(() -> {
                try {
                    event.cancel("cross-thread");
                } catch (final IllegalStateException expected) {
                    failure[0] = expected;
                }
            });
            other.start();
            try {
                other.join();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }

            assertTrue(failure[0] != null, "a cross-thread cancel must be rejected");
            assertFalse(event.isCancelled());
        }
    }

    @Test
    void aBlankReasonIsRejectedWithoutRetainingACancellation() {
        try (TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                        TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty())) {
            final TextureAtlasLifecycleEvent.BeforeVeto event = callback.event();

            assertThrows(IllegalArgumentException.class, () -> event.cancel("   "));
            assertThrows(NullPointerException.class, () -> event.cancel(null));
            assertFalse(event.isCancelled());

            event.cancel("locked");
            assertTrue(event.isCancelled());
        }
    }

    @Test
    void editSessionBeforeVetoKeepsTheFirstReasonAndEnforcesCallbackScope() {
        final DocumentId document = new DocumentId("doc-edit");
        final EditSessionLifecycleEvent.BeforeVeto escaped;
        try (EditSessionLifecycleEvent.BeforeVeto.Callback callback = EditSessionLifecycleEvent.BeforeVeto.openCallback(
                EditSessionLifecycleEvent.Kind.CANCEL,
                document,
                "dev.example.edit",
                Optional.of(CancelSource.PLUGIN))) {
            final EditSessionLifecycleEvent.BeforeVeto event = callback.event();
            escaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(EditSessionLifecycleEvent.Kind.CANCEL, event.kind());
            assertEquals(document, event.document());
            assertEquals("dev.example.edit", event.pluginId());
            assertEquals(Optional.of(CancelSource.PLUGIN), event.cancelSource());
            assertFalse(event.isCancelled());
            assertThrows(IllegalArgumentException.class, () -> event.cancel("   "));
            assertThrows(NullPointerException.class, () -> event.cancel(null));

            event.cancel("first");
            event.cancel("second");

            assertTrue(event.isCancelled());
            assertEquals(Optional.of("first"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> escaped.cancel("after-close"));
    }

    @Test
    void temporaryDeformBeforeVetoKeepsTheFirstReasonAndEnforcesCallbackScope() {
        final TemporaryDeformLifecycleEvent.BeforeVeto escaped;
        try (TemporaryDeformLifecycleEvent.BeforeVeto.Callback callback =
                TemporaryDeformLifecycleEvent.BeforeVeto.openCallback(
                        TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                        "dev.example.deform",
                        "brush",
                        "dev.example.deform#1:brush")) {
            final TemporaryDeformLifecycleEvent.BeforeVeto event = callback.event();
            escaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(TemporaryDeformLifecycleEvent.Kind.ACTIVATE, event.kind());
            assertEquals("dev.example.deform", event.pluginId());
            assertEquals("brush", event.toolId());
            assertEquals("dev.example.deform#1:brush", event.qualifiedId());
            assertFalse(event.isCancelled());
            assertThrows(IllegalArgumentException.class, () -> event.cancel(" "));
            assertThrows(NullPointerException.class, () -> event.cancel(null));

            event.cancel("first");
            event.cancel("second");

            assertTrue(event.isCancelled());
            assertEquals(Optional.of("first"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> escaped.cancel("after-close"));
    }

    @Test
    void domainLifecycleBeforeVetoFamiliesKeepFirstReasonAndEnforceCallbackScope() {
        final ModelObjectReference ref = new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh1");
        final ModelObjectLifecycleEvent.BeforeVeto modelObjectEscaped;
        try (ModelObjectLifecycleEvent.BeforeVeto.Callback callback = ModelObjectLifecycleEvent.BeforeVeto.openCallback(
                ModelObjectLifecycleEvent.Operation.DELETE,
                ModelObjectKind.ART_MESH,
                Optional.of(ref),
                Optional.empty(),
                Optional.of(ModelObjectDeletePolicy.REJECT_REFERENCED),
                Optional.empty())) {
            final ModelObjectLifecycleEvent.BeforeVeto event = callback.event();
            modelObjectEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(ModelObjectLifecycleEvent.Operation.DELETE, event.operation());
            assertEquals(ModelObjectKind.ART_MESH, event.kind());
            assertEquals(Optional.of(ref), event.target());
            event.cancel("protected");
            event.cancel("ignored");
            assertEquals(Optional.of("protected"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> modelObjectEscaped.cancel("late"));

        final AuthoringTransactionLifecycleEvent.BeforeVeto txEscaped;
        try (AuthoringTransactionLifecycleEvent.BeforeVeto.Callback callback =
                AuthoringTransactionLifecycleEvent.BeforeVeto.openCallback(
                        AuthoringTransactionLifecycleEvent.Kind.EXECUTE, "dev.example.tx", "Batch Edit")) {
            final AuthoringTransactionLifecycleEvent.BeforeVeto event = callback.event();
            txEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(AuthoringTransactionLifecycleEvent.Kind.EXECUTE, event.kind());
            assertEquals("dev.example.tx", event.pluginId());
            assertEquals("Batch Edit", event.label());
            event.cancel("frozen");
            assertEquals(Optional.of("frozen"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> txEscaped.cancel("late"));

        final PhysicsSettingsLifecycleEvent.BeforeVeto physicsEscaped;
        try (PhysicsSettingsLifecycleEvent.BeforeVeto.Callback callback =
                PhysicsSettingsLifecycleEvent.BeforeVeto.openCallback(
                        PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 2, 30)) {
            final PhysicsSettingsLifecycleEvent.BeforeVeto event = callback.event();
            physicsEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(2, event.groupCount());
            assertEquals(30, event.settingFps());
            event.cancel("locked");
            assertEquals(Optional.of("locked"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> physicsEscaped.cancel("late"));

        final PhysicsSimulatorLifecycleEvent.BeforeVeto physicsSimEscaped;
        try (PhysicsSimulatorLifecycleEvent.BeforeVeto.Callback callback =
                PhysicsSimulatorLifecycleEvent.BeforeVeto.openCallback(
                        PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET, Optional.of("PresetA"))) {
            final PhysicsSimulatorLifecycleEvent.BeforeVeto event = callback.event();
            physicsSimEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET, event.operation());
            assertEquals(Optional.of("PresetA"), event.subjectId());
            event.cancel("locked-sim");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-sim"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> physicsSimEscaped.cancel("late"));

        final PhysicsBakeLifecycleEvent.BeforeVeto bakeEscaped;
        try (PhysicsBakeLifecycleEvent.BeforeVeto.Callback callback = PhysicsBakeLifecycleEvent.BeforeVeto.openCallback(
                PhysicsBakeLifecycleEvent.Mode.ASYNC, "model-1", Optional.of("Scene1"))) {
            final PhysicsBakeLifecycleEvent.BeforeVeto event = callback.event();
            bakeEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(PhysicsBakeLifecycleEvent.Mode.ASYNC, event.mode());
            assertEquals(Optional.of("Scene1"), event.targetScene());
            event.cancel("no-bake");
            assertEquals(Optional.of("no-bake"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> bakeEscaped.cancel("late"));

        final ModelTemplateLifecycleEvent.BeforeVeto templateEscaped;
        try (ModelTemplateLifecycleEvent.BeforeVeto.Callback callback =
                ModelTemplateLifecycleEvent.BeforeVeto.openCallback(
                        ModelTemplateLifecycleEvent.Operation.APPLY, "local:hero")) {
            final ModelTemplateLifecycleEvent.BeforeVeto event = callback.event();
            templateEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals("local:hero", event.templateId());
            event.cancel("policy");
            assertEquals(Optional.of("policy"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> templateEscaped.cancel("late"));

        final MeshEditLifecycleEvent.BeforeVeto meshEscaped;
        try (MeshEditLifecycleEvent.BeforeVeto.Callback callback =
                MeshEditLifecycleEvent.BeforeVeto.openCallback(MeshEditLifecycleEvent.Operation.ADD_POINTS, 4)) {
            final MeshEditLifecycleEvent.BeforeVeto event = callback.event();
            meshEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(4, event.requestedCount());
            event.cancel("read-only-mesh");
            assertEquals(Optional.of("read-only-mesh"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> meshEscaped.cancel("late"));

        final PsdTextureReplaceLifecycleEvent.BeforeVeto psdEscaped;
        try (PsdTextureReplaceLifecycleEvent.BeforeVeto.Callback callback =
                PsdTextureReplaceLifecycleEvent.BeforeVeto.openCallback(
                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                        "model-1",
                        new RawImageId("raw-1"),
                        "character.psd")) {
            final PsdTextureReplaceLifecycleEvent.BeforeVeto event = callback.event();
            psdEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals("character.psd", event.sourceFileName());
            event.cancel("unverified-psd");
            assertEquals(Optional.of("unverified-psd"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> psdEscaped.cancel("late"));

        final ModelImageLifecycleEvent.BeforeVeto modelImageEscaped;
        try (ModelImageLifecycleEvent.BeforeVeto.Callback callback = ModelImageLifecycleEvent.BeforeVeto.openCallback(
                ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP,
                "model-1",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of("Head"),
                Optional.empty(),
                Optional.empty())) {
            final ModelImageLifecycleEvent.BeforeVeto event = callback.event();
            modelImageEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(Optional.of("Head"), event.groupName());
            event.cancel("locked-image-library");
            assertEquals(Optional.of("locked-image-library"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> modelImageEscaped.cancel("late"));

        final AnimationResourceLifecycleEvent.BeforeVeto animResourceEscaped;
        try (AnimationResourceLifecycleEvent.BeforeVeto.Callback callback =
                AnimationResourceLifecycleEvent.BeforeVeto.openCallback(
                        AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE,
                        Optional.of("res-guid-1"),
                        Optional.empty(),
                        Optional.of("Hero.cmo3"))) {
            final AnimationResourceLifecycleEvent.BeforeVeto event = callback.event();
            animResourceEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE, event.operation());
            assertEquals(Optional.of("res-guid-1"), event.entryGuid());
            assertEquals(Optional.of("Hero.cmo3"), event.targetName());
            event.cancel("locked-resource");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-resource"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> animResourceEscaped.cancel("late"));

        final ParameterStructureLifecycleEvent.BeforeVeto paramStructEscaped;
        try (ParameterStructureLifecycleEvent.BeforeVeto.Callback callback =
                ParameterStructureLifecycleEvent.BeforeVeto.openCallback(
                        ParameterStructureLifecycleEvent.Operation.MOVE_PARAMETER,
                        "model-1",
                        java.util.List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                        Optional.of(new dev.turboism.sdk.cubism.id.ParameterGroupId("GroupHead")),
                        Optional.empty())) {
            final ParameterStructureLifecycleEvent.BeforeVeto event = callback.event();
            paramStructEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(ParameterStructureLifecycleEvent.Operation.MOVE_PARAMETER, event.operation());
            assertEquals("model-1", event.modelIdentity());
            assertEquals(1, event.parameterIds().size());
            event.cancel("locked-params");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-params"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> paramStructEscaped.cancel("late"));

        final OwViewerLifecycleEvent.BeforeVeto owViewerEscaped;
        try (OwViewerLifecycleEvent.BeforeVeto.Callback callback = OwViewerLifecycleEvent.BeforeVeto.openCallback(
                OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, Optional.of("model.model3.json"))) {
            final OwViewerLifecycleEvent.BeforeVeto event = callback.event();
            owViewerEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, event.operation());
            assertEquals(Optional.of("model.model3.json"), event.subjectId());
            event.cancel("locked-ow");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-ow"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> owViewerEscaped.cancel("late"));

        final ParameterControllerLifecycleEvent.BeforeVeto paramControllerEscaped;
        try (ParameterControllerLifecycleEvent.BeforeVeto.Callback callback =
                ParameterControllerLifecycleEvent.BeforeVeto.openCallback(
                        ParameterControllerLifecycleEvent.Operation.SET_CALCULATION_ORDER,
                        "model-1",
                        ParameterControllerLifecycleEvent.ScopeKind.ANIMATION_SCENE,
                        "scene-guid-1",
                        java.util.List.of("ctrl-1", "ctrl-2"),
                        Optional.empty(),
                        Optional.of(2))) {
            final ParameterControllerLifecycleEvent.BeforeVeto event = callback.event();
            paramControllerEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(ParameterControllerLifecycleEvent.Operation.SET_CALCULATION_ORDER, event.operation());
            assertEquals("model-1", event.modelIdentity());
            assertEquals(ParameterControllerLifecycleEvent.ScopeKind.ANIMATION_SCENE, event.scopeKind());
            assertEquals("scene-guid-1", event.subjectId());
            assertEquals(java.util.List.of("ctrl-1", "ctrl-2"), event.controllerGuids());
            assertEquals(Optional.of(2), event.calculationOrderCount());
            event.cancel("locked-controllers");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-controllers"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> paramControllerEscaped.cancel("late"));

        final DeformPathLifecycleEvent.BeforeVeto deformPathEscaped;
        try (DeformPathLifecycleEvent.BeforeVeto.Callback callback = DeformPathLifecycleEvent.BeforeVeto.openCallback(
                DeformPathLifecycleEvent.Operation.UPDATE_TARGET_POINTS,
                dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.WARP_DEFORMER,
                "D_FACE",
                Optional.of("curve-1"),
                4,
                true,
                Optional.of("propagate"))) {
            final DeformPathLifecycleEvent.BeforeVeto event = callback.event();
            deformPathEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(DeformPathLifecycleEvent.Operation.UPDATE_TARGET_POINTS, event.operation());
            assertEquals(
                    dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.WARP_DEFORMER, event.targetType());
            assertEquals("D_FACE", event.targetId());
            assertEquals(Optional.of("curve-1"), event.curveId());
            assertEquals(4, event.pointCount());
            assertTrue(event.propagateDeformation());
            event.cancel("locked-deform-path");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-deform-path"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> deformPathEscaped.cancel("late"));

        final ModelExtensionLifecycleEvent.BeforeVeto modelExtensionEscaped;
        try (ModelExtensionLifecycleEvent.BeforeVeto.Callback callback =
                ModelExtensionLifecycleEvent.BeforeVeto.openCallback(
                        ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING,
                        "model-1",
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                        Optional.of("D_HAIR:ParamHairFront"),
                        Optional.of("apply"))) {
            final ModelExtensionLifecycleEvent.BeforeVeto event = callback.event();
            modelExtensionEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING, event.operation());
            assertEquals("model-1", event.modelIdentity());
            assertEquals(ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE, event.extensionKind());
            assertEquals(Optional.of("D_HAIR:ParamHairFront"), event.targetId());
            event.cancel("locked-extension");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-extension"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> modelExtensionEscaped.cancel("late"));

        final BlendShapeLifecycleEvent.BeforeVeto blendShapeEscaped;
        final dev.turboism.sdk.cubism.model.ParameterBindingTarget target =
                dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                        new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace"));
        final dev.turboism.sdk.cubism.id.ParameterId paramId =
                new dev.turboism.sdk.cubism.id.ParameterId("ParamEyeSmile");
        try (BlendShapeLifecycleEvent.BeforeVeto.Callback callback = BlendShapeLifecycleEvent.BeforeVeto.openCallback(
                BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY, "model-1", target, paramId, Optional.of(1.0F))) {
            final BlendShapeLifecycleEvent.BeforeVeto event = callback.event();
            blendShapeEscaped = event;
            assertTrue(event instanceof CancellableEvent);
            assertEquals(BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY, event.operation());
            assertEquals("model-1", event.modelIdentity());
            assertEquals(target, event.target());
            assertEquals(paramId, event.parameterId());
            assertEquals(Optional.of(1.0F), event.key());
            event.cancel("locked-blend-shape");
            event.cancel("ignored-second");
            assertEquals(Optional.of("locked-blend-shape"), event.cancellationReason());
        }
        assertThrows(IllegalStateException.class, () -> blendShapeEscaped.cancel("late"));
    }
}
