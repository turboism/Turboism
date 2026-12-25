package dev.turboism.adapter.cubism.optimization;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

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
    private static final AtomicReference<Function<Object, Object>> cameraMatrixCacheGetter = new AtomicReference<>();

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

    /**
     * Publishes or clears the active camera-matrix cache lookup callback on bridge lifecycle changes.
     *
     * @param getter active camera-matrix cache lookup callback, or {@code null} when uninstalled
     */
    public static void setCameraMatrixCacheGetter(final Function<Object, Object> getter) {
        cameraMatrixCacheGetter.set(getter);
    }

    /**
     * Clears the published camera-matrix cache lookup callback only when it still matches {@code expected}.
     *
     * @param expected callback instance being uninstalled
     */
    public static void clearCameraMatrixCacheGetter(final Function<Object, Object> expected) {
        cameraMatrixCacheGetter.compareAndSet(expected, null);
    }

    /**
     * Returns the currently published camera-matrix cache lookup callback, or {@code null}.
     *
     * @return active camera-matrix cache lookup callback, or {@code null}
     */
    public static Function<Object, Object> cameraMatrixCacheGetter() {
        return cameraMatrixCacheGetter.get();
    }
}
