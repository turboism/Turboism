package dev.turboism.adapter.host.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import java.util.List;
import java.util.function.Consumer;

/**
 * Owns the session-scoped lifecycle event publishers and attaches/detaches them as a unit when the
 * host session binds or tears down its {@link RuntimeEventBroker}.
 */
public final class HostSessionLifecycleEventPublishers {

    private final dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents =
            new dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents();
    private final dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents =
            new dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents();
    private final dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents editSessionLifecycleEvents =
            new dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents();
    private final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents =
            new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents
            authoringTransactionLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents
            physicsSettingsLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents modelTemplateLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents();
    private final dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents =
            new dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents();
    private final dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents =
            new dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents();
    private final dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents =
            new dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents();
    private final dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents =
            new dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents();
    private final dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents =
            new dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents();
    private final dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents =
                    new dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents
            psdTextureReplaceLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents
            animationResourceLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents
            animationParameterGroupLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents();
    private final dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents
            shapeCopyPasteLifecycleEvents =
                    new dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents
            parameterBindingLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents
            parameterStructureLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents();
    private final dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents
            parameterControllerLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents();

    private final List<Binding> bindings = List.of(
            new Binding(editSessionLifecycleEvents::attachEventBroker, editSessionLifecycleEvents::detachEventBroker),
            new Binding(modelObjectLifecycleEvents::attachEventBroker, modelObjectLifecycleEvents::detachEventBroker),
            new Binding(
                    authoringTransactionLifecycleEvents::attachEventBroker,
                    authoringTransactionLifecycleEvents::detachEventBroker),
            new Binding(
                    physicsSettingsLifecycleEvents::attachEventBroker,
                    physicsSettingsLifecycleEvents::detachEventBroker),
            new Binding(physicsBakeLifecycleEvents::attachEventBroker, physicsBakeLifecycleEvents::detachEventBroker),
            new Binding(
                    modelTemplateLifecycleEvents::attachEventBroker, modelTemplateLifecycleEvents::detachEventBroker),
            new Binding(meshEditLifecycleEvents::attachEventBroker, meshEditLifecycleEvents::detachEventBroker),
            new Binding(
                    mirrorRelationLifecycleEvents::attachEventBroker, mirrorRelationLifecycleEvents::detachEventBroker),
            new Binding(deformBrushLifecycleEvents::attachEventBroker, deformBrushLifecycleEvents::detachEventBroker),
            new Binding(
                    modelingGuideLifecycleEvents::attachEventBroker, modelingGuideLifecycleEvents::detachEventBroker),
            new Binding(
                    artMeshMirrorLifecycleEvents::attachEventBroker, artMeshMirrorLifecycleEvents::detachEventBroker),
            new Binding(
                    modelingTempSnapshotLifecycleEvents::attachEventBroker,
                    modelingTempSnapshotLifecycleEvents::detachEventBroker),
            new Binding(modelingSoloLifecycleEvents::attachEventBroker, modelingSoloLifecycleEvents::detachEventBroker),
            new Binding(
                    modelingCommandLifecycleEvents::attachEventBroker,
                    modelingCommandLifecycleEvents::detachEventBroker),
            new Binding(
                    psdTextureReplaceLifecycleEvents::attachEventBroker,
                    psdTextureReplaceLifecycleEvents::detachEventBroker),
            new Binding(
                    animationResourceLifecycleEvents::attachEventBroker,
                    animationResourceLifecycleEvents::detachEventBroker),
            new Binding(
                    animationParameterBookmarkLifecycleEvents::attachEventBroker,
                    animationParameterBookmarkLifecycleEvents::detachEventBroker),
            new Binding(
                    animationParameterGroupLifecycleEvents::attachEventBroker,
                    animationParameterGroupLifecycleEvents::detachEventBroker),
            new Binding(
                    shapeCopyPasteLifecycleEvents::attachEventBroker, shapeCopyPasteLifecycleEvents::detachEventBroker),
            new Binding(
                    parameterBindingLifecycleEvents::attachEventBroker,
                    parameterBindingLifecycleEvents::detachEventBroker),
            new Binding(
                    parameterStructureLifecycleEvents::attachEventBroker,
                    parameterStructureLifecycleEvents::detachEventBroker),
            new Binding(
                    parameterControllerLifecycleEvents::attachEventBroker,
                    parameterControllerLifecycleEvents::detachEventBroker));

    public void attachEventBroker(final RuntimeEventBroker target) {
        for (Binding binding : bindings) {
            binding.attach().accept(target);
        }
    }

    public void detachEventBroker() {
        for (Binding binding : bindings) {
            binding.detach().run();
        }
    }

    public dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents editSessionLifecycleEvents() {
        return editSessionLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents() {
        return modelObjectLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents
            authoringTransactionLifecycleEvents() {
        return authoringTransactionLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents() {
        return physicsSettingsLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents() {
        return physicsBakeLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents modelTemplateLifecycleEvents() {
        return modelTemplateLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents() {
        return meshEditLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents() {
        return mirrorRelationLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents() {
        return deformBrushLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents() {
        return modelingGuideLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents() {
        return artMeshMirrorLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents() {
        return modelingTempSnapshotLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return modelingSoloLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents() {
        return modelingCommandLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents
            psdTextureReplaceLifecycleEvents() {
        return psdTextureReplaceLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents
            animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents() {
        return animationParameterBookmarkLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents
            animationParameterGroupLifecycleEvents() {
        return animationParameterGroupLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents shapeCopyPasteLifecycleEvents() {
        return shapeCopyPasteLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents
            parameterBindingLifecycleEvents() {
        return parameterBindingLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents
            parameterStructureLifecycleEvents() {
        return parameterStructureLifecycleEvents;
    }

    public dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents
            parameterControllerLifecycleEvents() {
        return parameterControllerLifecycleEvents;
    }

    private record Binding(Consumer<RuntimeEventBroker> attach, Runnable detach) {}
}
