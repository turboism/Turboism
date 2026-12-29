package dev.turboism.ui.deformertree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.ui.customtree.NativeCustomTreeBridgeSupport;
import java.awt.Component;
import java.util.List;
import java.util.Optional;
import javax.swing.JComponent;

/**
 * Fail-closed static ingress connecting Deformer tree host hooks and renderers to the active
 * {@link DeformerTreeCustomObjectCoordinator}.
 */
public final class NativeDeformerTreeCustomObjectBridge {

    private static final NativeCustomTreeBridgeSupport<
                    DeformerTreeCustomObjectType, DeformerTreeCustomObject, DeformerTreeSyntheticEntry>
            SUPPORT = new NativeCustomTreeBridgeSupport<>(
                    DeformerTreeSyntheticEntry.class,
                    DeformerTreeCustomObjectCoordinator.DESCRIPTOR,
                    NativeCustomTreeBridgeSupport::extractFirstNonEmptyLabel);

    private NativeDeformerTreeCustomObjectBridge() {}

    /**
     * Installs the active session coordinator.
     *
     * @param coordinator session coordinator
     * @return handle restoring the bridge on close
     */
    public static AutoCloseable install(final DeformerTreeCustomObjectCoordinator coordinator) {
        return SUPPORT.install(coordinator);
    }

    /** Clears any bound coordinator. */
    public static void uninstall() {
        SUPPORT.uninstall();
    }

    /**
     * Returns the active mutation revision counter.
     *
     * @return active mutation revision counter, or {@code 0L} when unbound
     */
    public static long revision() {
        return SUPPORT.revision();
    }

    /**
     * Returns whether at least one synthetic custom object is registered.
     *
     * @return {@code true} when at least one synthetic custom object is registered
     */
    public static boolean hasAnyObjects() {
        return SUPPORT.hasAnyObjects();
    }

    /**
     * Returns all synthetic entries registered for {@code modelGuid}.
     *
     * @param modelGuid active model GUID
     * @return immutable list of entries
     */
    public static List<DeformerTreeSyntheticEntry> entriesForModel(final String modelGuid) {
        return SUPPORT.entriesForModel(modelGuid);
    }

    /**
     * Resolves the freshest snapshot of one synthetic custom object.
     *
     * @param pluginId plugin ID
     * @param modelGuid model GUID
     * @param objectId object ID
     * @return matching live entry
     */
    public static Optional<DeformerTreeSyntheticEntry> findEntry(
            final String pluginId, final String modelGuid, final String objectId) {
        return SUPPORT.findEntry(pluginId, modelGuid, objectId);
    }

    /**
     * Builds and renders the optional Inspector palette Swing panel for {@code entry}.
     *
     * @param entry selected entry
     * @param afterActionCallback post-action callback
     * @return scrollable panel or {@code null}
     */
    public static JComponent buildInspectorComponent(
            final DeformerTreeSyntheticEntry entry, final Runnable afterActionCallback) {
        return SUPPORT.buildInspectorComponent(entry, afterActionCallback);
    }

    /**
     * Safely dispatches an Inspector palette control event.
     *
     * @param entry entry
     * @param actionId action ID
     * @param event optional payload
     */
    public static void dispatchInspectorAction(
            final DeformerTreeSyntheticEntry entry, final String actionId, final Optional<UiActionEvent> event) {
        SUPPORT.dispatchInspectorAction(entry, actionId, event);
    }

    /**
     * Styles a Deformer tree cell renderer component for a synthetic entry.
     *
     * @param component rendered row component
     * @param userObject node payload
     * @return {@code true} if styled
     */
    public static boolean styleSyntheticRow(final Component component, final Object userObject) {
        return SUPPORT.styleSyntheticRow(component, userObject);
    }

    /**
     * Displays the declarative context menu for a synthetic custom object.
     *
     * @param invoker anchor component
     * @param x horizontal offset
     * @param y vertical offset
     * @param entry entry
     */
    public static void showContextMenu(
            final Component invoker, final int x, final int y, final DeformerTreeSyntheticEntry entry) {
        SUPPORT.showContextMenu(invoker, x, y, entry);
    }

    /**
     * Safely dispatches single-click selection.
     *
     * @param entry synthetic entry
     */
    public static void dispatchSelected(final DeformerTreeSyntheticEntry entry) {
        SUPPORT.dispatchSelected(entry);
    }

    /**
     * Safely dispatches double-click or Enter activation.
     *
     * @param entry synthetic entry
     */
    public static void dispatchActivated(final DeformerTreeSyntheticEntry entry) {
        SUPPORT.dispatchActivated(entry);
    }

    /**
     * Safely dispatches a context-menu action invocation.
     *
     * @param entry synthetic entry
     * @param actionId invoked action ID
     */
    public static void dispatchAction(final DeformerTreeSyntheticEntry entry, final String actionId) {
        SUPPORT.dispatchAction(entry, actionId);
    }

    /**
     * Safely dispatches keyboard Delete requests.
     *
     * @param entry synthetic entry
     */
    public static void dispatchDeleteRequested(final DeformerTreeSyntheticEntry entry) {
        SUPPORT.dispatchDeleteRequested(entry);
    }

    /**
     * Safely dispatches drag-and-drop reparent requests.
     *
     * @param entry synthetic entry
     * @param target requested parent target
     */
    public static void dispatchReparentRequested(
            final DeformerTreeSyntheticEntry entry, final DeformerTreeParentTarget target) {
        SUPPORT.dispatchReparentRequested(
                entry, target, (e, t) -> e.type().handler().onReparentRequested(e.object(), t));
    }

    /**
     * Safely dispatches drag-and-drop native child attachment requests.
     *
     * @param parentEntry destination synthetic entry
     * @param nativeObjectGuid native child GUID
     */
    public static void dispatchNativeChildAttachRequested(
            final DeformerTreeSyntheticEntry parentEntry, final String nativeObjectGuid) {
        SUPPORT.dispatchNonBlankTarget(
                parentEntry,
                nativeObjectGuid,
                (e, guid) -> e.type().handler().onNativeChildAttachRequested(e.object(), guid));
    }

    /**
     * Safely dispatches eye-column visibility toggles.
     *
     * @param entry synthetic entry
     * @param visible requested visibility state
     */
    public static void dispatchVisibilityToggled(final DeformerTreeSyntheticEntry entry, final boolean visible) {
        SUPPORT.dispatchVisibilityToggled(entry, visible);
    }

    /**
     * Safely dispatches lock-column toggles.
     *
     * @param entry synthetic entry
     * @param locked requested lock state
     */
    public static void dispatchLockToggled(final DeformerTreeSyntheticEntry entry, final boolean locked) {
        SUPPORT.dispatchLockToggled(entry, locked);
    }
}
