package dev.turboism.sdk.ui.partstree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.ui.PanelView;
import java.util.Optional;

/**
 * Callback interface handling user interactions on a custom Parts tree object.
 *
 * <p>All callbacks execute on the Swing event dispatch thread unless documented otherwise.
 * Default methods perform no action so plugins override only supported interactions.</p>
 */
public interface PartsTreeCustomObjectHandler {

    /**
     * Handles single-click selection of a custom object row.
     *
     * @param object selected custom object snapshot
     */
    default void onSelected(final PartsTreeCustomObject object) {}

    /**
     * Handles double-click or Enter activation of a custom object row.
     *
     * @param object activated custom object snapshot
     */
    default void onActivated(final PartsTreeCustomObject object) {}

    /**
     * Handles invocation of a context-menu action declared by the object's type.
     *
     * @param object target custom object snapshot
     * @param actionId invoked {@link PartsTreeCustomObjectAction#id()}
     */
    default void onAction(final PartsTreeCustomObject object, final String actionId) {}

    /**
     * Handles keyboard delete requests when a custom object row is focused.
     *
     * @param object custom object requested for deletion
     */
    default void onDeleteRequested(final PartsTreeCustomObject object) {}

    /**
     * Handles drag-and-drop reparenting onto a native Part row or root Part.
     *
     * @param object dragged custom object snapshot
     * @param targetPartId destination Part identifier, or empty for root placement
     */
    default void onReparentRequested(final PartsTreeCustomObject object, final Optional<PartId> targetPartId) {}

    /**
     * Handles clicks on the Parts tree eye-icon visibility column.
     *
     * @param object target custom object snapshot
     * @param visible requested new visibility state
     */
    default void onVisibilityToggled(final PartsTreeCustomObject object, final boolean visible) {}

    /**
     * Handles clicks on the Parts tree lock-icon column.
     *
     * @param object target custom object snapshot
     * @param locked requested new lock state
     */
    default void onLockToggled(final PartsTreeCustomObject object, final boolean locked) {}

    /**
     * Builds an optional Inspector view displayed in Cubism's native Inspector palette when this
     * custom object is selected in the Parts tree.
     *
     * @param object selected custom object snapshot
     * @return optional declarative panel view; empty leaves native Inspector display unchanged
     */
    default Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
        return Optional.empty();
    }

    /**
     * Handles interactive control events dispatched from this custom object's Inspector palette view.
     *
     * @param object currently inspected custom object snapshot
     * @param actionId control action identifier declared in {@link PanelView}
     * @param event optional typed value payload carried by inputs, selectors, or toggles
     */
    default void onInspectorAction(
            final PartsTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {}
}
