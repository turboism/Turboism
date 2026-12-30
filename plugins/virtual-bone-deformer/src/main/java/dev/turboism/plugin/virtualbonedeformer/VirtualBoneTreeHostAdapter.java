package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.ui.VirtualBoneTreeCoordinator;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.util.Optional;
import java.util.function.BiConsumer;

/** Bridges package-private UI helpers and plugin entrypoint operations for {@link VirtualBoneTreeCoordinator}. */
final class VirtualBoneTreeHostAdapter implements VirtualBoneTreeCoordinator.HostCallbacks {

    private final VirtualBoneDeformerPlugin plugin;
    private final PluginLocalization i18n;
    private final BiConsumer<String, String> backingDeformerCreator;
    private final BiConsumer<String, String> statusNotifier;

    VirtualBoneTreeHostAdapter(
            final VirtualBoneDeformerPlugin plugin,
            final PluginLocalization i18n,
            final BiConsumer<String, String> backingDeformerCreator,
            final BiConsumer<String, String> statusNotifier) {
        this.plugin = plugin;
        this.i18n = i18n;
        this.backingDeformerCreator = backingDeformerCreator;
        this.statusNotifier = statusNotifier;
    }

    @Override
    public void upsertRig(final VirtualBoneRig rig) {
        plugin.upsertRig(rig);
    }

    @Override
    public void persistModelRigs(final String modelGuid) {
        plugin.persistModelRigs(modelGuid);
    }

    @Override
    public void bakeRigToWarpDeformers(final VirtualBoneRig rig) {
        plugin.bakeRigToWarpDeformers(rig);
    }

    @Override
    public void compileRigToNativeObjects(final VirtualBoneRig rig) {
        plugin.compileRigToNativeObjects(rig, plugin.resolveTargetArtMeshIds(rig));
    }

    @Override
    public void createBackingWarpDeformerIfSupported(final String displayName, final String backingDeformerId) {
        backingDeformerCreator.accept(displayName, backingDeformerId);
    }

    @Override
    public void notifyStatus(final String severity, final String message) {
        statusNotifier.accept(severity, message);
    }

    @Override
    public boolean confirmDialog(final String dialogId, final String title, final String body) {
        return plugin.confirmDialog(dialogId, title, body);
    }

    @Override
    public PanelView buildInspectorView(final VirtualBoneRig rig, final BoneDefinition bone) {
        return VirtualBoneInspectorView.build(rig, bone, i18n);
    }

    @Override
    public void bindSelectedTargetsToBone(final String modelGuid, final VirtualBoneRig rig, final BoneDefinition bone) {
        plugin.bindSelectedTargetsToBone(modelGuid, rig, bone);
    }

    @Override
    public void handleInspectorMutation(
            final VirtualBoneRig rig,
            final BoneDefinition bone,
            final String actionId,
            final Optional<UiActionEvent> event) {
        final VirtualBoneInspectorActions.ActionOutcome outcome =
                VirtualBoneInspectorActions.apply(rig, bone, actionId, event);
        outcome.updatedRig().ifPresent(plugin::upsertRig);
        outcome.warning().ifPresent(warning -> {
            statusNotifier.accept("WARNING", i18n.format(warning.messageKey(), i18n.text(warning.fieldKey())));
            plugin.syncTrees(rig.modelGuid());
        });
    }

    @Override
    public String inspectorActionDetachParent() {
        return VirtualBoneInspectorView.ACTION_DETACH_PARENT;
    }

    @Override
    public String inspectorActionClearNativeChildren() {
        return VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN;
    }

    @Override
    public String inspectorActionBake() {
        return VirtualBoneInspectorView.ACTION_BAKE;
    }

    @Override
    public String inspectorActionCompile() {
        return VirtualBoneInspectorView.ACTION_COMPILE;
    }

    @Override
    public String inspectorActionReset() {
        return VirtualBoneInspectorView.ACTION_RESET;
    }

    @Override
    public UiRasterImage partsIcon(final PartsTreeCustomObjectStatus status) {
        return VirtualBoneIcons.forStatus(status);
    }

    @Override
    public UiRasterImage deformerIcon(final DeformerTreeCustomObjectStatus status) {
        return VirtualBoneIcons.forStatus(status);
    }
}
