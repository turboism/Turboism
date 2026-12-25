package dev.turboism.adapter.cubism.optimization;

import java.util.function.BooleanSupplier;

/**
 * Lightweight shared query for whether any active edit-drag bridge currently tracks an open canvas
 * drag session.
 */
public final class CanvasDragState {

    private static final BooleanSupplier INACTIVE = () -> false;
    private static volatile BooleanSupplier activeDragSupplier = INACTIVE;

    private CanvasDragState() {}

    /**
     * Registers the active drag-state supplier owned by the drag responsiveness bridge.
     *
     * @param supplier supplier reporting whether any canvas drag session is active, or {@code null}
     *     to reset to inactive
     */
    public static void registerSupplier(final BooleanSupplier supplier) {
        activeDragSupplier = supplier == null ? INACTIVE : supplier;
    }

    /**
     * Returns whether any active canvas drag session is currently open.
     *
     * @return {@code true} if any active canvas drag session is currently open
     */
    public static boolean isAnyCanvasDragging() {
        return activeDragSupplier.getAsBoolean();
    }
}
