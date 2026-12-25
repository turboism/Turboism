package dev.turboism.adapter.cubism.optimization;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared active-state flag for the async GL readback pipeline, allowing UI deferral helpers to
 * query readback activity without importing the readback sub-package.
 */
public final class AsyncReadbackState {

    private static final AtomicBoolean ACTIVE = new AtomicBoolean();

    private AsyncReadbackState() {}

    /** Returns whether the async readback pipeline is currently active. */
    public static boolean isActive() {
        return ACTIVE.get();
    }

    /** Updates the async readback active flag. */
    public static void setActive(final boolean active) {
        ACTIVE.set(active);
    }

    /** Atomically updates the active flag when its current value matches {@code expected}. */
    public static boolean compareAndSet(final boolean expected, final boolean updated) {
        return ACTIVE.compareAndSet(expected, updated);
    }
}
