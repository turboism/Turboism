package dev.turboism.adapter.cubism.optimization;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Lightweight, zero-allocation runtime signals shared across isolated optimization sub-packages.
 *
 * <p>All updates are strictly event-driven from the owning bridges; no timers or polling loops
 * exist here.</p>
 */
public final class OptimizationRuntimeSignals {

    private static final BooleanSupplier ALWAYS_FALSE = () -> false;

    private static volatile BooleanSupplier canvasDraggingSupplier = ALWAYS_FALSE;
    private static final AtomicBoolean asyncReadbackActive = new AtomicBoolean();

    private OptimizationRuntimeSignals() {}

    /** Registers the supplier answering whether any active canvas drag session is open. */
    public static void registerCanvasDraggingSupplier(final BooleanSupplier supplier) {
        canvasDraggingSupplier = supplier == null ? ALWAYS_FALSE : supplier;
    }

    /** Returns whether any active canvas drag session is currently open. */
    public static boolean isAnyCanvasDragging() {
        return canvasDraggingSupplier.getAsBoolean();
    }

    /** Updates whether the async GL readback pipeline is currently active. */
    public static void setAsyncReadbackActive(final boolean active) {
        asyncReadbackActive.set(active);
    }

    /** Returns whether the async GL readback pipeline is currently active. */
    public static boolean isAsyncReadbackActive() {
        return asyncReadbackActive.get();
    }
}
