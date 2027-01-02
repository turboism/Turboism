package dev.turboism.bootstrap.weave;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Lifecycle holder SPI for runtime-dependent premain mirror hooks so the agent and runtime launcher
 * can snapshot and close active premain handles without depending on
 * {@code dev.turboism.bootstrap.installer}.
 */
public final class PremainMirrorHookSlots {

    /** Active premain mesh-mirror hook handle. */
    public static final AtomicReference<AutoCloseable> MESH_MIRROR = new AtomicReference<>();

    /** Active premain warp-alt-mirror hook handle. */
    public static final AtomicReference<AutoCloseable> WARP_ALT_MIRROR = new AtomicReference<>();

    private PremainMirrorHookSlots() {}

    /**
     * Closes {@code candidate} if it is still the active handle in {@code slot}.
     *
     * @param slot the lifecycle holder slot
     * @param candidate the snapshotted handle to close when still current
     * @throws Exception if closing the handle fails
     */
    public static void closeCurrent(final AtomicReference<AutoCloseable> slot, final AutoCloseable candidate)
            throws Exception {
        if (candidate == null || !slot.compareAndSet(candidate, null)) {
            return;
        }
        candidate.close();
    }
}
