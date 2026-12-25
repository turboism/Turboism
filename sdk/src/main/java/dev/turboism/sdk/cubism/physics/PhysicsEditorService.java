package dev.turboism.sdk.cubism.physics;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;

/**
 * Preview registration seam for bounded Physics Settings workflows.
 *
 * @deprecated use {@link dev.turboism.sdk.ui.table.HostTableSurfaceService} for Physics Settings
 *     group-list customization and {@link dev.turboism.sdk.ui.surface.HostPanelSurfaceService} for
 *     Physics Simulator panel slots. Retained for binary compatibility with existing third-party
 *     plugins.
 */
@Deprecated(since = "0.70.19")
@CubismEditor
@FunctionalInterface
public interface PhysicsEditorService {

    /**
     * Registers a Physics Settings contribution. Closing the returned {@link Registration}
     * withdraws the contribution.
     *
     * @param contribution the contribution
     * @return the contribute
     */
    Registration contribute(PhysicsEditorContribution contribution);

    /**
     * Recording commands for the focused native Physics Settings preview.
     *
     * @deprecated the recording state machine, its export settings and its output policy belong to
     *     the plugin that provides them; use
     *     {@link dev.turboism.sdk.cubism.preview.PreviewFrameService} to attach the plugin's own
     *     control strip and read frames. Dispatched commands are accepted and ignored, so an
     *     already released plugin keeps loading.
     */
    @Deprecated(since = "0.70.0", forRemoval = true)
    enum GifCommand {
        /** Starts recording, pauses it, or resumes a paused recording. */
        RECORD_PAUSE,
        /** Pauses an active recording. */
        PAUSE,
        /** Finishes the recording and opens export settings. */
        STOP,
        /** Discards the recording without exporting. */
        DISCARD
    }

    /**
     * Dispatches to the focused physics preview; does nothing when none is focused.
     *
     * @param command the command to dispatch
     * @deprecated the runtime no longer records GIFs on a plugin's behalf and ignores the command;
     *     drive the recording from the plugin through
     *     {@link dev.turboism.sdk.cubism.preview.PreviewFrameService}. Scheduled for removal in the
     *     next minor release.
     */
    @Deprecated(since = "0.70.0", forRemoval = true)
    default void gifCommand(final GifCommand command) {}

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
     * Safe-mode instance: every contribution is refused (fail closed).
     *
     * @return the unavailable
     */
    static PhysicsEditorService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements PhysicsEditorService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration contribute(final PhysicsEditorContribution contribution) {
            throw new UnsupportedOperationException("physics editor service is not available");
        }
    }
}
