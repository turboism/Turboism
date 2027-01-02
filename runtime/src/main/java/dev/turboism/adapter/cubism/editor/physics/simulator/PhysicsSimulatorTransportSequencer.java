package dev.turboism.adapter.cubism.editor.physics.simulator;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.function.BooleanSupplier;

/**
 * Sequences Physics Simulator playlist/scene-group selection against the playback transport and
 * rejects transport actions that no reviewed host can serve.
 *
 * <p>The selection and its panel refresh run before the transport action, so a start or advance
 * acts on the newly selected entry instead of the previous one. The transport request is validated
 * first, so an action this host cannot perform never leaves a selection, fade, interval, or panel
 * refresh behind.</p>
 */
public final class PhysicsSimulatorTransportSequencer {

    private static final String ERR_UNSUPPORTED_ACTION = "The host does not expose this physics window action.";

    private PhysicsSimulatorTransportSequencer() {}

    /**
     * Applies the requested selection and panel refresh, then the transport action.
     *
     * @param action requested transport action
     * @param selection applies fade, interval, and playlist/scene-group selection; returns whether a
     *     playlist or scene group was selected
     * @param refresh republishes the selection to the live playlist panel
     * @throws UnsupportedOperationException when a transport action is requested and the running host
     *     exposes no mapped transport entry
     */
    public static void applySelectionThenTransport(
            final PhysicsSimulatorService.PlaybackAction action,
            final BooleanSupplier selection,
            final Runnable refresh) {
        requireSupportedTransport(action);
        if (selection.getAsBoolean()) {
            refresh.run();
        }
    }

    /**
     * Rejects transport actions that no reviewed host can serve, before any window mutation.
     *
     * <p>The reviewed host table maps no playback transport entry for any Cubism 5.0.00-5.3.05
     * release, and the motion manager's shuffle flag is a random-playback preference rather than a
     * transport. Writing that flag for a transport request never started or stopped playback and
     * silently overwrote the user's preference, so transport requests fail here instead. Wiring a
     * real transport means adding a verified entry to the reviewed host table and applying it at the
     * end of {@link #applySelectionThenTransport}.</p>
     *
     * @param action requested transport action
     * @throws UnsupportedOperationException when a transport action is requested
     */
    public static void requireSupportedTransport(final PhysicsSimulatorService.PlaybackAction action) {
        if (action == null || action == PhysicsSimulatorService.PlaybackAction.NONE) {
            return;
        }
        throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
    }
}
