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
    private final dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents
            physicsSimulatorLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents();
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
            new Binding(
                    physicsSimulatorLifecycleEvents::attachEventBroker,
                    physicsSimulatorLifecycleEvents::detachEventBroker),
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

    /**
     * Attaches the given event broker to every managed session-scoped lifecycle event publisher.
     *
     * @param target the runtime event broker to bind
     */
    public void attachEventBroker(final RuntimeEventBroker target) {
        for (Binding binding : bindings) {
            binding.attach().accept(target);
        }
    }

    /** Detaches the bound event broker from every managed session-scoped lifecycle event publisher. */
    public void detachEventBroker() {
        for (Binding binding : bindings) {
            binding.detach().run();
        }
    }

    /**
     * Returns the edit-session lifecycle event publisher.
     *
     * @return the edit-session lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents editSessionLifecycleEvents() {
        return editSessionLifecycleEvents;
    }

    /**
     * Returns the model-object lifecycle event publisher.
     *
     * @return the model-object lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents() {
        return modelObjectLifecycleEvents;
    }

    /**
     * Returns the authoring-transaction lifecycle event publisher.
     *
     * @return the authoring-transaction lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents
            authoringTransactionLifecycleEvents() {
        return authoringTransactionLifecycleEvents;
    }

    /**
     * Returns the physics-settings lifecycle event publisher.
     *
     * @return the physics-settings lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents() {
        return physicsSettingsLifecycleEvents;
    }

    /**
     * Returns the physics-simulator lifecycle event publisher.
     *
     * @return the physics-simulator lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents
            physicsSimulatorLifecycleEvents() {
        return physicsSimulatorLifecycleEvents;
    }

    /**
     * Returns the physics-bake lifecycle event publisher.
     *
     * @return the physics-bake lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents() {
        return physicsBakeLifecycleEvents;
    }

    /**
     * Returns the model-template lifecycle event publisher.
     *
     * @return the model-template lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents modelTemplateLifecycleEvents() {
        return modelTemplateLifecycleEvents;
    }

    /**
     * Returns the mesh-edit lifecycle event publisher.
     *
     * @return the mesh-edit lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents meshEditLifecycleEvents() {
        return meshEditLifecycleEvents;
    }

    /**
     * Returns the mirror-relation lifecycle event publisher.
     *
     * @return the mirror-relation lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents mirrorRelationLifecycleEvents() {
        return mirrorRelationLifecycleEvents;
    }

    /**
     * Returns the deform-brush lifecycle event publisher.
     *
     * @return the deform-brush lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents deformBrushLifecycleEvents() {
        return deformBrushLifecycleEvents;
    }

    /**
     * Returns the modeling-guide lifecycle event publisher.
     *
     * @return the modeling-guide lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents modelingGuideLifecycleEvents() {
        return modelingGuideLifecycleEvents;
    }

    /**
     * Returns the art-mesh-mirror lifecycle event publisher.
     *
     * @return the art-mesh-mirror lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents artMeshMirrorLifecycleEvents() {
        return artMeshMirrorLifecycleEvents;
    }

    /**
     * Returns the modeling-temp-snapshot lifecycle event publisher.
     *
     * @return the modeling-temp-snapshot lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents
            modelingTempSnapshotLifecycleEvents() {
        return modelingTempSnapshotLifecycleEvents;
    }

    /**
     * Returns the modeling-solo lifecycle event publisher.
     *
     * @return the modeling-solo lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents modelingSoloLifecycleEvents() {
        return modelingSoloLifecycleEvents;
    }

    /**
     * Returns the modeling-command lifecycle event publisher.
     *
     * @return the modeling-command lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents modelingCommandLifecycleEvents() {
        return modelingCommandLifecycleEvents;
    }

    /**
     * Returns the PSD-texture-replace lifecycle event publisher.
     *
     * @return the PSD-texture-replace lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents
            psdTextureReplaceLifecycleEvents() {
        return psdTextureReplaceLifecycleEvents;
    }

    /**
     * Returns the animation-resource lifecycle event publisher.
     *
     * @return the animation-resource lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents
            animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    /**
     * Returns the animation-parameter-bookmark lifecycle event publisher.
     *
     * @return the animation-parameter-bookmark lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents() {
        return animationParameterBookmarkLifecycleEvents;
    }

    /**
     * Returns the animation-parameter-group lifecycle event publisher.
     *
     * @return the animation-parameter-group lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents
            animationParameterGroupLifecycleEvents() {
        return animationParameterGroupLifecycleEvents;
    }

    /**
     * Returns the shape-copy-paste lifecycle event publisher.
     *
     * @return the shape-copy-paste lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents shapeCopyPasteLifecycleEvents() {
        return shapeCopyPasteLifecycleEvents;
    }

    /**
     * Returns the parameter-binding lifecycle event publisher.
     *
     * @return the parameter-binding lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents
            parameterBindingLifecycleEvents() {
        return parameterBindingLifecycleEvents;
    }

    /**
     * Returns the parameter-structure lifecycle event publisher.
     *
     * @return the parameter-structure lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents
            parameterStructureLifecycleEvents() {
        return parameterStructureLifecycleEvents;
    }

    /**
     * Returns the parameter-controller lifecycle event publisher.
     *
     * @return the parameter-controller lifecycle event publisher
     */
    public dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents
            parameterControllerLifecycleEvents() {
        return parameterControllerLifecycleEvents;
    }

    private record Binding(Consumer<RuntimeEventBroker> attach, Runnable detach) {}
}
