package dev.turboism.sdk.cubism.warp;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Enables runtime policy that mirrors Warp Deformer control-point drags across a
 * grid axis selected through the plugin's mode button.
 *
 * <p>Participating activates the native drag-tick bridge when the reviewed host
 * hook is installed; without participation the bridge stays inert.</p>
 */
@CubismEditor(from = "5.0.00")
public interface WarpAltMirrorParticipation {

    /**
     * Phase of a runtime-managed fallback mirror gesture when the native drag-tick hook is
     * unavailable.
     */
    @CubismEditor(from = "5.0.00")
    enum FallbackGesturePhase {
        /** Primary button pressed with Alt held (axis determined by Shift modifier). */
        PRESSED,
        /** Primary button released after an armed fallback press. */
        RELEASED
    }

    /**
     * Event emitted off the Swing EDT by the runtime-managed fallback gesture channel when
     * {@link #nativeMirrorActive()} is {@code false}.
     *
     * @param phase gesture boundary phase
     * @param axis mirror axis (1 = vertical, 2 = horizontal; 0 on release)
     */
    @CubismEditor(from = "5.0.00")
    record FallbackGestureEvent(FallbackGesturePhase phase, int axis) {
        /**
         * Validates that {@code phase} is non-null and {@code axis} is within {@code [0, 2]}.
         *
         * @param phase gesture boundary phase
         * @param axis mirror axis (0, 1, or 2)
         */
        public FallbackGestureEvent {
            phase = Objects.requireNonNull(phase, "phase");
            if (axis < 0 || axis > 2) {
                throw new IllegalArgumentException("axis must be 0, 1, or 2");
            }
        }
    }

    /**
     * Joins the alt-mirror policy for this session.
     *
     * @return a registration whose close withdraws participation and disarms
     *     any axis this participant armed
     */
    Registration participate();

    /**
     * Arms or disarms the mirror axis: 0 = off, 1 = vertical grid axis,
     * 2 = horizontal grid axis. While armed, every committed Warp control-point
     * drag is mirrored across the armed axis.
     *
     * @param axis the axis
     */
    default void setArmedAxis(final int axis) {}

    /**
     * @return whether the reviewed native drag-tick hook is installed and bound in
     *     this session. Plugins use this to decide whether their own fallback
     *     mirroring (for example an AWT-level path) must stay active.
     */
    boolean nativeMirrorActive();

    /**
     * Subscribes to the runtime-managed off-EDT fallback gesture channel used only when
     * {@link #nativeMirrorActive()} is {@code false}.
     *
     * <p>When {@link #nativeMirrorActive()} is {@code true}, implementations incur zero AWT
     * listener overhead and return a no-op registration.</p>
     *
     * @param listener consumer receiving fallback gesture events off the Swing EDT
     * @return registration that unsubscribes the listener when closed
     */
    default Registration subscribeFallbackGestures(final Consumer<FallbackGestureEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }

    /**
     * @return how many mirrored selection-weight writes the bridge applied this
     *     session. Validation probes assert this increments after a weighted
     *     brush stroke while an axis is armed; default 0 for implementers that
     *     do not expose the counter.
     */
    default int weightMirrorAppliedCount() {
        return 0;
    }

    /** @return the source point index of the last mirrored weight write, or -1. */
    default int weightMirrorLastSourceIndex() {
        return -1;
    }

    /** @return the counterpart point index of the last mirrored weight write, or -1. */
    default int weightMirrorLastCounterpartIndex() {
        return -1;
    }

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
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static WarpAltMirrorParticipation unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements WarpAltMirrorParticipation {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration participate() {
            throw unavailableFailure();
        }

        @Override
        public void setArmedAxis(final int axis) {
            throw unavailableFailure();
        }

        @Override
        public boolean nativeMirrorActive() {
            throw unavailableFailure();
        }

        @Override
        public Registration subscribeFallbackGestures(final Consumer<FallbackGestureEvent> listener) {
            throw unavailableFailure();
        }

        private static UnsupportedOperationException unavailableFailure() {
            return new UnsupportedOperationException("warpAltMirrorParticipation service is not available");
        }
    }
}
