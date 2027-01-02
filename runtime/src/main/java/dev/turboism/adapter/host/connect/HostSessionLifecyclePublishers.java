package dev.turboism.adapter.host.connect;

import dev.turboism.adapter.cubism.deformbrush.DeformBrushLifecycleEvents;
import dev.turboism.adapter.cubism.edit.EditSessionLifecycleEvents;
import dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents;
import dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterBindingLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents;
import dev.turboism.adapter.cubism.guide.ModelingGuideLifecycleEvents;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.mirror.MirrorRelationLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingSoloLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents;
import dev.turboism.adapter.cubism.warpalt.ArtMeshMirrorLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import java.util.List;
import java.util.function.Consumer;

/**
 * Owns the session-scoped domain lifecycle event publishers and attaches/detaches them in lockstep
 * against the active {@link RuntimeEventBroker}.
 */
public final class HostSessionLifecyclePublishers {

    private final ModelingSoloLifecycleEvents modelingSolo = new ModelingSoloLifecycleEvents();
    private final ModelingCommandLifecycleEvents modelingCommand = new ModelingCommandLifecycleEvents();
    private final EditSessionLifecycleEvents editSession = new EditSessionLifecycleEvents();
    private final ModelObjectLifecycleEvents modelObject = new ModelObjectLifecycleEvents();
    private final AuthoringTransactionLifecycleEvents authoringTransaction = new AuthoringTransactionLifecycleEvents();
    private final PhysicsSettingsLifecycleEvents physicsSettings = new PhysicsSettingsLifecycleEvents();
    private final PhysicsSimulatorLifecycleEvents physicsSimulator = new PhysicsSimulatorLifecycleEvents();
    private final PhysicsBakeLifecycleEvents physicsBake = new PhysicsBakeLifecycleEvents();
    private final ModelTemplateLifecycleEvents modelTemplate = new ModelTemplateLifecycleEvents();
    private final MeshEditLifecycleEvents meshEdit = new MeshEditLifecycleEvents();
    private final MirrorRelationLifecycleEvents mirrorRelation = new MirrorRelationLifecycleEvents();
    private final DeformBrushLifecycleEvents deformBrush = new DeformBrushLifecycleEvents();
    private final ModelingGuideLifecycleEvents modelingGuide = new ModelingGuideLifecycleEvents();
    private final ArtMeshMirrorLifecycleEvents artMeshMirror = new ArtMeshMirrorLifecycleEvents();
    private final ModelingTempSnapshotLifecycleEvents modelingTempSnapshot = new ModelingTempSnapshotLifecycleEvents();
    private final PsdTextureReplaceLifecycleEvents psdTextureReplace = new PsdTextureReplaceLifecycleEvents();
    private final AnimationResourceLifecycleEvents animationResource = new AnimationResourceLifecycleEvents();
    private final AnimationParameterBookmarkLifecycleEvents animationParameterBookmark =
            new AnimationParameterBookmarkLifecycleEvents();
    private final AnimationParameterGroupLifecycleEvents animationParameterGroup =
            new AnimationParameterGroupLifecycleEvents();
    private final ShapeCopyPasteLifecycleEvents shapeCopyPaste = new ShapeCopyPasteLifecycleEvents();
    private final ParameterStructureLifecycleEvents parameterStructure = new ParameterStructureLifecycleEvents();
    private final ParameterBindingLifecycleEvents parameterBinding = new ParameterBindingLifecycleEvents();
    private final ParameterControllerLifecycleEvents parameterController = new ParameterControllerLifecycleEvents();

    private final List<Binding> bindings = List.of(
            binding(editSession::attachEventBroker, editSession::detachEventBroker),
            binding(modelObject::attachEventBroker, modelObject::detachEventBroker),
            binding(authoringTransaction::attachEventBroker, authoringTransaction::detachEventBroker),
            binding(physicsSettings::attachEventBroker, physicsSettings::detachEventBroker),
            binding(physicsSimulator::attachEventBroker, physicsSimulator::detachEventBroker),
            binding(physicsBake::attachEventBroker, physicsBake::detachEventBroker),
            binding(modelTemplate::attachEventBroker, modelTemplate::detachEventBroker),
            binding(meshEdit::attachEventBroker, meshEdit::detachEventBroker),
            binding(mirrorRelation::attachEventBroker, mirrorRelation::detachEventBroker),
            binding(deformBrush::attachEventBroker, deformBrush::detachEventBroker),
            binding(modelingGuide::attachEventBroker, modelingGuide::detachEventBroker),
            binding(artMeshMirror::attachEventBroker, artMeshMirror::detachEventBroker),
            binding(modelingTempSnapshot::attachEventBroker, modelingTempSnapshot::detachEventBroker),
            binding(modelingSolo::attachEventBroker, modelingSolo::detachEventBroker),
            binding(modelingCommand::attachEventBroker, modelingCommand::detachEventBroker),
            binding(psdTextureReplace::attachEventBroker, psdTextureReplace::detachEventBroker),
            binding(animationResource::attachEventBroker, animationResource::detachEventBroker),
            binding(animationParameterBookmark::attachEventBroker, animationParameterBookmark::detachEventBroker),
            binding(animationParameterGroup::attachEventBroker, animationParameterGroup::detachEventBroker),
            binding(shapeCopyPaste::attachEventBroker, shapeCopyPaste::detachEventBroker),
            binding(parameterStructure::attachEventBroker, parameterStructure::detachEventBroker),
            binding(parameterBinding::attachEventBroker, parameterBinding::detachEventBroker),
            binding(parameterController::attachEventBroker, parameterController::detachEventBroker));

    /** Creates the session-scoped lifecycle event publisher bundle. */
    public HostSessionLifecyclePublishers() {}

    /**
     * Attaches every lifecycle publisher to the given event broker.
     *
     * @param broker event broker to attach to
     */
    public void attachAll(final RuntimeEventBroker broker) {
        for (Binding binding : bindings) {
            binding.attach().accept(broker);
        }
    }

    /** Detaches every lifecycle publisher from its event broker. */
    public void detachAll() {
        for (Binding binding : bindings) {
            binding.detach().run();
        }
    }

    /** @return edit-session lifecycle event publisher */
    public EditSessionLifecycleEvents editSession() {
        return editSession;
    }

    /** @return model-object lifecycle event publisher */
    public ModelObjectLifecycleEvents modelObject() {
        return modelObject;
    }

    /** @return authoring-transaction lifecycle event publisher */
    public AuthoringTransactionLifecycleEvents authoringTransaction() {
        return authoringTransaction;
    }

    /** @return physics-settings lifecycle event publisher */
    public PhysicsSettingsLifecycleEvents physicsSettings() {
        return physicsSettings;
    }

    /** @return physics-simulator lifecycle event publisher */
    public PhysicsSimulatorLifecycleEvents physicsSimulator() {
        return physicsSimulator;
    }

    /** @return physics-bake lifecycle event publisher */
    public PhysicsBakeLifecycleEvents physicsBake() {
        return physicsBake;
    }

    /** @return model-template lifecycle event publisher */
    public ModelTemplateLifecycleEvents modelTemplate() {
        return modelTemplate;
    }

    /** @return mesh-edit lifecycle event publisher */
    public MeshEditLifecycleEvents meshEdit() {
        return meshEdit;
    }

    /** @return mirror-relation lifecycle event publisher */
    public MirrorRelationLifecycleEvents mirrorRelation() {
        return mirrorRelation;
    }

    /** @return deform-brush lifecycle event publisher */
    public DeformBrushLifecycleEvents deformBrush() {
        return deformBrush;
    }

    /** @return modeling-guide lifecycle event publisher */
    public ModelingGuideLifecycleEvents modelingGuide() {
        return modelingGuide;
    }

    /** @return art-mesh-mirror lifecycle event publisher */
    public ArtMeshMirrorLifecycleEvents artMeshMirror() {
        return artMeshMirror;
    }

    /** @return modeling-temp-snapshot lifecycle event publisher */
    public ModelingTempSnapshotLifecycleEvents modelingTempSnapshot() {
        return modelingTempSnapshot;
    }

    /** @return modeling-solo lifecycle event publisher */
    public ModelingSoloLifecycleEvents modelingSolo() {
        return modelingSolo;
    }

    /** @return modeling-command lifecycle event publisher */
    public ModelingCommandLifecycleEvents modelingCommand() {
        return modelingCommand;
    }

    /** @return PSD-texture-replace lifecycle event publisher */
    public PsdTextureReplaceLifecycleEvents psdTextureReplace() {
        return psdTextureReplace;
    }

    /** @return animation-resource lifecycle event publisher */
    public AnimationResourceLifecycleEvents animationResource() {
        return animationResource;
    }

    /** @return animation-parameter-bookmark lifecycle event publisher */
    public AnimationParameterBookmarkLifecycleEvents animationParameterBookmark() {
        return animationParameterBookmark;
    }

    /** @return animation-parameter-group lifecycle event publisher */
    public AnimationParameterGroupLifecycleEvents animationParameterGroup() {
        return animationParameterGroup;
    }

    /** @return shape-copy-paste lifecycle event publisher */
    public ShapeCopyPasteLifecycleEvents shapeCopyPaste() {
        return shapeCopyPaste;
    }

    /** @return parameter-structure lifecycle event publisher */
    public ParameterStructureLifecycleEvents parameterStructure() {
        return parameterStructure;
    }

    /** @return parameter-binding lifecycle event publisher */
    public ParameterBindingLifecycleEvents parameterBinding() {
        return parameterBinding;
    }

    /** @return parameter-controller lifecycle event publisher */
    public ParameterControllerLifecycleEvents parameterController() {
        return parameterController;
    }

    private static Binding binding(final Consumer<RuntimeEventBroker> attach, final Runnable detach) {
        return new Binding(attach, detach);
    }

    private record Binding(Consumer<RuntimeEventBroker> attach, Runnable detach) {}
}
