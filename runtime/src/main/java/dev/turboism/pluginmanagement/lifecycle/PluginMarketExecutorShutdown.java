package dev.turboism.pluginmanagement.lifecycle;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Bounded, event-driven executor drain helper for plugin market service shutdown. */
public final class PluginMarketExecutorShutdown {

    private static final long CLOSE_GRACE_TIMEOUT_MILLIS = 2_000L;
    private static final long CLOSE_FORCE_TIMEOUT_MILLIS = 1_000L;

    private PluginMarketExecutorShutdown() {}

    /**
     * Initiates orderly shutdown on each executor and awaits termination within a bounded deadline
     * (2s graceful + 1s forced), falling back to {@link ExecutorService#shutdownNow()} and restoring
     * interrupt status if interrupted.
     *
     * <p><strong>Threading:</strong> May block up to ~3s awaiting termination; must be called off the Swing EDT.
     *
     * @param executors executors to shut down and drain
     */
    public static void shutdownAndAwait(final ExecutorService... executors) {
        for (final ExecutorService executor : executors) {
            executor.shutdown();
        }
        final long graceDeadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CLOSE_GRACE_TIMEOUT_MILLIS);
        boolean interrupted = false;
        try {
            for (final ExecutorService executor : executors) {
                if (executor.isTerminated()) {
                    continue;
                }
                final long remainingNanos = graceDeadlineNanos - System.nanoTime();
                if (remainingNanos > 0L) {
                    if (executor.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS)) {
                        continue;
                    }
                }
                executor.shutdownNow();
            }
            final long forceDeadlineNanos =
                    System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CLOSE_FORCE_TIMEOUT_MILLIS);
            for (final ExecutorService executor : executors) {
                if (executor.isTerminated()) {
                    continue;
                }
                final long remainingNanos = forceDeadlineNanos - System.nanoTime();
                if (remainingNanos > 0L) {
                    executor.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS);
                }
            }
        } catch (InterruptedException ex) {
            interrupted = true;
            for (final ExecutorService executor : executors) {
                if (!executor.isTerminated()) {
                    executor.shutdownNow();
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
