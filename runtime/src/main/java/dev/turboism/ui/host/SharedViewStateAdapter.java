package dev.turboism.ui.host;

import java.util.function.Consumer;
import javax.swing.JComponent;

/**
 * Provides per-view presentation state for a shared component portal.
 *
 * <p>View state covers presentation-only controls such as palette filter keywords. The portal
 * captures each view's state when ownership moves and temporarily applies another view's state
 * while rendering its passive mirror, then restores the live owner's state.</p>
 */
public interface SharedViewStateAdapter {

    /**
     * Captures the target's current presentation state into an immutable snapshot.
     *
     * @param target shared live component
     * @return immutable view-state snapshot, or {@code null} when unavailable
     */
    Object captureViewState(JComponent target);

    /**
     * Applies a snapshot to the target as the live owner state.
     *
     * @param target shared live component
     * @param state view-state snapshot to apply
     */
    void applyViewState(JComponent target, Object state);

    /**
     * Applies a snapshot only for passive mirror rendering.
     *
     * @param target shared live component
     * @param state view-state snapshot to render transiently
     */
    default void applyTransientViewState(final JComponent target, final Object state) {
        applyViewState(target, state);
    }

    /**
     * Reports whether passive mirror painting can swap view state transiently without rebuilding
     * host widgets.
     *
     * @return {@code true} when transient mirror swaps avoid heavyweight host rebuilds
     */
    default boolean supportsTransientMirror() {
        return true;
    }

    /**
     * Reports whether the supplied view-state snapshot represents an actively filtered view.
     *
     * @param state view-state snapshot to inspect
     * @return {@code true} when the snapshot applies an active filter
     */
    default boolean isFilterActive(final Object state) {
        return false;
    }

    /**
     * Captures transient owner state that must survive a passive mirror render.
     *
     * @param target shared live component
     * @return opaque restoration token, or {@code null} when unneeded
     */
    default Object captureTransientState(final JComponent target) {
        return null;
    }

    /**
     * Restores transient owner state after a passive mirror render.
     *
     * @param target shared live component
     * @param token restoration token returned by {@link #captureTransientState(JComponent)}
     */
    default void restoreTransientState(final JComponent target, final Object token) {
        // No transient state by default.
    }

    /**
     * Captures palette-specific visual selection state outside standard Swing selection models.
     *
     * @param target shared live component
     * @return opaque selection-state snapshot, or {@code null} when unneeded
     */
    default Object captureSelectionState(final JComponent target) {
        return null;
    }

    /**
     * Applies palette-specific visual selection state captured by {@link #captureSelectionState}.
     *
     * @param target shared live component
     * @param selectionState opaque selection-state snapshot to apply
     */
    default void applySelectionState(final JComponent target, final Object selectionState) {
        // No extra selection state by default.
    }

    /**
     * Builds a view-local control strip representing the supplied view state.
     *
     * @param target shared live component
     * @param state initial view-state snapshot
     * @param onStateChanged callback receiving updated snapshots after user edits
     * @return view-local chrome component, or {@code null} when the adapter renders inline
     */
    default JComponent createViewChrome(
            final JComponent target, final Object state, final Consumer<Object> onStateChanged) {
        return null;
    }

    /**
     * Releases adapter resources when the shared portal restores its original hierarchy.
     *
     * @param target shared live component
     */
    default void closeViewStateAdapter(final JComponent target) {
        // No adapter resources by default.
    }
}
