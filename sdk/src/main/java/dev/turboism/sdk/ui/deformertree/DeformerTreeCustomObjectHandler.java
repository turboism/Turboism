package dev.turboism.sdk.ui.deformertree;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import java.util.Optional;

/**
 * Callback interface handling user interactions on a custom Deformer tree object.
 *
 * <p>All callbacks execute on the Swing event dispatch thread unless documented otherwise.
 * Default methods perform no action so plugins override only supported interactions.</p>
 */
public interface DeformerTreeCustomObjectHandler {

    /**
     * Handles single-click selection of a custom object row.
     *
     * @param object selected custom object snapshot
     */
    default void onSelected(final DeformerTreeCustomObject object) {}

    /**
     * Handles double-click or Enter activation of a custom object row.
     *
     * @param object activated custom object snapshot
     */
    default void onActivated(final DeformerTreeCustomObject object) {}

    /**
     * Handles invocation of a context-menu action declared by the object's type.
     *
     * @param object target custom object snapshot
     * @param actionId invoked {@link DeformerTreeCustomObjectAction#id()}
     */
    default void onAction(final DeformerTreeCustomObject object, final String actionId) {}

    /**
     * Handles keyboard delete requests when a custom object row is focused.
     *
     * @param object custom object requested for deletion
     */
    default void onDeleteRequested(final DeformerTreeCustomObject object) {}

    /**
     * Handles drag-and-drop reparenting onto a native deformer, another custom object, or the
     * top-level Deformer tree root.
     *
     * @param object dragged custom object snapshot
     * @param target destination parent target
     */
    default void onReparentRequested(final DeformerTreeCustomObject object, final DeformerTreeParentTarget target) {}

    /**
     * Handles drag-and-drop attachment of a native Cubism object (deformer, ArtMesh, ArtPath)
     * as a UI child beneath this custom object.
     *
     * @param parentObject destination custom object snapshot
     * @param nativeObjectGuid dragged native Cubism object GUID
     */
    default void onNativeChildAttachRequested(
            final DeformerTreeCustomObject parentObject, final String nativeObjectGuid) {}

    /**
     * Handles clicks on the Deformer tree eye-icon visibility column.
     *
     * @param object target custom object snapshot
     * @param visible requested new visibility state
     */
    default void onVisibilityToggled(final DeformerTreeCustomObject object, final boolean visible) {}

    /**
     * Handles clicks on the Deformer tree lock-icon column.
     *
     * @param object target custom object snapshot
     * @param locked requested new lock state
     */
    default void onLockToggled(final DeformerTreeCustomObject object, final boolean locked) {}

    /**
     * Builds an optional Inspector view displayed in Cubism's native Inspector palette when this
     * custom object is selected in the Deformer tree.
     *
     * @param object selected custom object snapshot
     * @return optional declarative panel view; empty leaves native Inspector display unchanged
     */
    default Optional<PanelView> buildInspectorView(final DeformerTreeCustomObject object) {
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
            final DeformerTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {}
}
