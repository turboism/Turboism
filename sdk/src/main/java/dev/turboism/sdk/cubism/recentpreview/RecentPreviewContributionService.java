package dev.turboism.sdk.cubism.recentpreview;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;

/**
 * Host-owned hover popup bridge for the Recent Files menu. The runtime installs the
 * menu listeners, tracks the hovered item, and renders contributed content next to it;
 * plugins only provide {@link RecentPreviewRenderer}s.
 */
@CubismEditor(from = "5.0.00")
public interface RecentPreviewContributionService {

    /**
     * Registers a renderer for the recent-file hover popup. Renderers are consulted in
     * contribution order; the first non-empty result wins. Closing the returned
     * {@link Registration} removes the renderer.
     *
     * @param renderer the renderer
     * @return the contribute
     */
    Registration contribute(RecentPreviewRenderer renderer);

    /**
     * Requests the runtime to re-render the currently active popup (used after an
     * asynchronous capture completes so the new image appears without re-hovering).
     * No-op when no popup is active.
     */
    default void refresh() {}

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Safe-mode instance: contribution is refused and refresh is a no-op.
     *
     * @return the unavailable
     */
    static RecentPreviewContributionService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements RecentPreviewContributionService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration contribute(final RecentPreviewRenderer renderer) {
            throw new UnsupportedOperationException("recent preview contribution service is not available");
        }

        @Override
        public void refresh() {}
    }
}
