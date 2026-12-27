package dev.turboism.plugin.clipmaskviewer.ui;

import dev.turboism.plugin.clipmaskviewer.domain.ClipMaskViewerState;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;

/**
 * The plugin-facing surface of the clip-mask viewer window, implemented by
 * {@link ClipMaskViewerWindow}.
 */
public interface WindowView {
    /** Makes the window visible and brings it to the front. */
    void showAndFront();

    /** Shows the loading state until a snapshot or the unavailable state replaces it. */
    void showLoading();

    /**
     * Applies a completed analysis snapshot and refreshes every view of the window.
     *
     * @param snapshot the immutable analysis result; must not be null
     */
    void showSnapshot(ClipMaskViewerState.Snapshot snapshot);

    /** Clears the current state and reports that snapshot data is unavailable. */
    void showUnavailable();

    /**
     * Highlights the objects named by a detached host selection.
     *
     * @param summary the current Cubism selection; must not be null
     */
    void applySelection(SelectionSummary summary);

    /**
     * Releases the window and its registrations, then runs the plugin's close callback;
     * repeated calls are safe.
     */
    void dispose();
}
