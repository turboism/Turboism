package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.ActiveRelation;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import java.util.List;
import java.util.Optional;
import javax.swing.SwingUtilities;

/** Bridges mirror relation state to the Cubism Parts tree custom-object registry. */
public final class MirrorRelationPartsTreeBridge {

    public static final String NODE_ACTION_EDIT = "edit";
    public static final String NODE_ACTION_TOGGLE = "toggle-enabled";
    public static final String NODE_ACTION_SYNC_AB = "sync-a-to-b";
    public static final String NODE_ACTION_SYNC_BA = "sync-b-to-a";
    public static final String NODE_ACTION_SELECT_BOTH = "select-both";
    public static final String NODE_ACTION_UNBIND = "unbind";

    /** Callbacks invoked when the user interacts with a mirror relation Parts tree node. */
    public interface Callbacks {
        void openEditDialog(String modelGuid, String relationId);

        void handleNodeAction(String modelGuid, String relationId, String actionId);

        void confirmAndUnbind(String modelGuid, String relationId);

        void reparentRelation(String modelGuid, String relationId, Optional<PartId> targetPartId);

        void setRelationEnabled(String modelGuid, String relationId, boolean enabled);

        Optional<PanelView> buildRelationInspector(String modelGuid, String relationId);

        void handleInspectorAction(
                String modelGuid, String relationId, String actionId, Optional<UiActionEvent> event);
    }

    private MirrorRelationPartsTreeBridge() {}

    public static void registerType(
            final PluginContext context,
            final PartsTreeCustomObjectRegistry partsTreeRegistry,
            final PluginLocalization i18n,
            final String customTypeId,
            final Callbacks callbacks) {
        if (!partsTreeRegistry.isAvailable()) {
            return;
        }
        final List<PartsTreeCustomObjectAction> actions = List.of(
                PartsTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("partstree.action.edit")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_TOGGLE, i18n.text("partstree.action.toggleEnabled")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_SYNC_AB, i18n.text("partstree.action.syncAtoB")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_SYNC_BA, i18n.text("partstree.action.syncBtoA")),
                PartsTreeCustomObjectAction.separatedItem(
                        NODE_ACTION_SELECT_BOTH, i18n.text("partstree.action.selectBoth")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_UNBIND, i18n.text("partstree.action.unbind")));

        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                customTypeId,
                i18n.text("partstree.typeName"),
                Optional.of(MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ACTIVE)),
                actions,
                new PartsTreeCustomObjectHandler() {
                    @Override
                    public void onActivated(final PartsTreeCustomObject object) {
                        SwingUtilities.invokeLater(
                                () -> callbacks.openEditDialog(object.modelGuid(), object.objectId()));
                    }

                    @Override
                    public void onAction(final PartsTreeCustomObject object, final String actionId) {
                        callbacks.handleNodeAction(object.modelGuid(), object.objectId(), actionId);
                    }

                    @Override
                    public void onDeleteRequested(final PartsTreeCustomObject object) {
                        SwingUtilities.invokeLater(
                                () -> callbacks.confirmAndUnbind(object.modelGuid(), object.objectId()));
                    }

                    @Override
                    public void onReparentRequested(
                            final PartsTreeCustomObject object, final Optional<PartId> targetPartId) {
                        callbacks.reparentRelation(object.modelGuid(), object.objectId(), targetPartId);
                    }

                    @Override
                    public void onVisibilityToggled(final PartsTreeCustomObject object, final boolean visible) {
                        callbacks.setRelationEnabled(object.modelGuid(), object.objectId(), visible);
                    }

                    @Override
                    public Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
                        return callbacks.buildRelationInspector(object.modelGuid(), object.objectId());
                    }

                    @Override
                    public void onInspectorAction(
                            final PartsTreeCustomObject object,
                            final String actionId,
                            final Optional<UiActionEvent> event) {
                        callbacks.handleInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
                    }
                });
        context.disposableScope().register(partsTreeRegistry.registerType(type));
    }

    public static void upsertNode(
            final PartsTreeCustomObjectRegistry partsTreeRegistry,
            final PluginLocalization i18n,
            final String customTypeId,
            final ActiveRelation active) {
        if (!partsTreeRegistry.isAvailable()) {
            return;
        }
        final MirrorRelationDefinition def = active.definition;
        final PartsTreeCustomObjectStatus status =
                switch (active.health) {
                    case HEALTHY ->
                        def.enabled() ? PartsTreeCustomObjectStatus.ACTIVE : PartsTreeCustomObjectStatus.PAUSED;
                    case PAUSED -> PartsTreeCustomObjectStatus.PAUSED;
                    case TOPOLOGY_MISMATCH -> PartsTreeCustomObjectStatus.WARNING;
                    case MISSING_LEFT, MISSING_RIGHT -> PartsTreeCustomObjectStatus.ERROR;
                };
        final String badge =
                switch (status) {
                    case ACTIVE -> "";
                    case PAUSED -> i18n.text("badge.paused");
                    case WARNING -> i18n.text("badge.topologyBroken");
                    case ERROR -> i18n.text("badge.missing");
                };
        final String tooltip = active.healthMessage.isBlank()
                ? def.displayName() + " (" + def.leftId() + " <-> " + def.rightId() + ")"
                : def.displayName() + " - " + active.healthMessage;

        partsTreeRegistry.upsertObject(
                PartsTreeCustomObject.builder(def.modelGuid(), def.relationId(), customTypeId, def.displayName())
                        .parentPartId(def.parentPartId())
                        .status(status)
                        .statusBadge(badge)
                        .tooltip(tooltip)
                        .visible(def.enabled())
                        .locked(false)
                        .iconOverride(Optional.of(MirrorRelationIcons.forStatus(status)))
                        .linkedTargetGuids(List.of(def.leftGuid(), def.rightGuid()))
                        .build());
    }
}
