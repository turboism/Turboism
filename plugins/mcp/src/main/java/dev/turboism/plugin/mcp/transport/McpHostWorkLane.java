package dev.turboism.plugin.mcp.transport;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Bounded admission for transport threads that wait on host execution.
 *
 * <p>A committed host write cannot be cancelled: once the host thread starts the operation
 * the serving thread keeps waiting for the definitive result. The lane therefore caps how
 * many transport threads may block on host work at once and leaves the remaining HTTP
 * threads for lifecycle, discovery, and session requests.</p>
 *
 * <p>Admission is non-blocking. A request beyond the bound is rejected explicitly instead
 * of queueing without a limit behind a stalled host.</p>
 */
final class McpHostWorkLane {

    private final int slots;
    private final Semaphore permits;

    McpHostWorkLane(final int slots) {
        if (slots < 1) {
            throw new IllegalArgumentException("slots must be positive");
        }
        this.slots = slots;
        this.permits = new Semaphore(slots);
    }

    /** @return {@code true} when the caller may wait on host execution; it must then {@link #exit()} */
    boolean tryEnter() {
        return permits.tryAcquire();
    }

    /**
     * Acquires a host-work slot, waiting up to {@code timeoutMillis} so short bursts do not
     * spuriously fail with HTTP 503 while still rejecting genuinely stalled hosts.
     */
    boolean tryEnter(final long timeoutMillis) {
        if (timeoutMillis <= 0L) {
            return permits.tryAcquire();
        }
        try {
            return permits.tryAcquire(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    void exit() {
        permits.release();
    }

    int bound() {
        return slots;
    }

    int inFlight() {
        return slots - permits.availablePermits();
    }
}
