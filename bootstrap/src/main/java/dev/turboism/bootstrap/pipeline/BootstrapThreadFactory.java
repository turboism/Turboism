package dev.turboism.bootstrap.pipeline;

import dev.turboism.runtime.exec.RuntimeThreads;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Constructs bootstrap daemon threads and the phase-scoped adaptive worker pool shared across
 * concurrent hook pre-capture, binding, and read-only preparation.
 */
public final class BootstrapThreadFactory {

    /** Minimum adaptive concurrency when more than one work item is scheduled concurrently. */
    private static final int MIN_ADAPTIVE_PHASE_THREADS = 2;
    /** Upper bound on adaptive concurrency; each worker joins the shared archive session. */
    private static final int MAX_ADAPTIVE_PHASE_THREADS = 16;
    /** Upper bound on explicit system-property concurrency overrides. */
    private static final int MAX_OVERRIDE_PHASE_THREADS = 32;
    /** Thread-name prefix of the shared per-phase hook worker lane. */
    private static final String PHASE_THREAD_PREFIX = "turboism-hook-phase";

    private BootstrapThreadFactory() {}

    /**
     * Creates a daemon bootstrap thread seeded with the system class loader as its context loader.
     *
     * @param action runnable to execute on the bootstrap thread
     * @return the configured daemon thread
     */
    public static Thread create(final Runnable action) {
        final Thread thread = new Thread(Objects.requireNonNull(action, "action"), "turboism-bootstrap");
        thread.setDaemon(true);
        // The production agent is bootstrap-loaded through Boot-Class-Path, so its defining
        // loader is null. Publishing that value as this thread's context loader lets any first
        // Swing access seed the shared EDT with a null loader, preventing FlatLaf delegates from
        // resolving host classes. The system loader is Cubism's application/host loader.
        thread.setContextClassLoader(ClassLoader.getSystemClassLoader());
        return thread;
    }

    static int resolvePhaseThreadCount(
            final int workItems, final int availableProcessors, final String overrideProperty) {
        if (workItems <= 1) {
            return 1;
        }
        final int defaultBound = Math.max(
                MIN_ADAPTIVE_PHASE_THREADS, Math.min(Math.max(1, availableProcessors), MAX_ADAPTIVE_PHASE_THREADS));
        final int configured = parseThreadOverride(overrideProperty, defaultBound);
        return Math.min(Math.max(1, configured), workItems);
    }

    private static int parseThreadOverride(final String raw, final int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            final int parsed = Integer.parseInt(raw.trim());
            if (parsed <= 0) {
                return fallback;
            }
            return Math.min(parsed, MAX_OVERRIDE_PHASE_THREADS);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    enum WaitStatus {
        COMPLETED,
        TIMED_OUT,
        INTERRUPTED,
        FATAL
    }

    /**
     * Phase-scoped shared adaptive worker pool reused across concurrent pre-capture, concurrent
     * binding, and concurrent read-only preparation within a single hook install phase.
     */
    static final class PhaseExecutor {
        private final int maxWorkItems;
        private final long defaultQuiesceNanos;
        private ExecutorService pool;

        PhaseExecutor(final int maxWorkItems, final long defaultQuiesceNanos) {
            this.maxWorkItems = Math.max(1, maxWorkItems);
            this.defaultQuiesceNanos = defaultQuiesceNanos;
        }

        ExecutorService executor() {
            if (pool == null) {
                final int workers = HookInstallPipeline.resolvePhaseThreadCount(maxWorkItems);
                final int queueCapacity = Math.max(maxWorkItems * 2, 16);
                pool = RuntimeThreads.fixedLane(
                        workers,
                        queueCapacity,
                        RuntimeThreads.daemonThreads(
                                PHASE_THREAD_PREFIX, RuntimeThreads.contextClassLoader(HookInstallPipeline.class)));
            }
            return pool;
        }

        boolean shutdownAndAwaitQuiesce(final long quiesceNanos) {
            final ExecutorService active = pool;
            if (active == null) {
                return true;
            }
            active.shutdown();
            return awaitPoolQuiesce(active, quiesceNanos);
        }

        boolean shutdownNowAndAwaitQuiesce(final long quiesceNanos) {
            final ExecutorService active = pool;
            if (active == null) {
                return true;
            }
            active.shutdownNow();
            final boolean terminated = awaitPoolQuiesce(active, quiesceNanos);
            if (terminated) {
                pool = null;
            }
            return terminated;
        }

        void close() {
            final ExecutorService active = pool;
            if (active == null) {
                return;
            }
            if (!active.isShutdown()) {
                active.shutdown();
            }
            if (!awaitPoolQuiesce(active, defaultQuiesceNanos)) {
                active.shutdownNow();
                awaitPoolQuiesce(active, defaultQuiesceNanos);
            }
            pool = null;
        }
    }

    static <T> WaitStatus awaitFutures(
            final List<? extends Future<? extends T>> futures,
            final long timeoutNanos,
            final AtomicReference<Throwable> fatalFailure,
            final List<T> results,
            final T fallbackValue) {
        if (fatalFailure.get() != null) {
            cancelAll(futures);
            return WaitStatus.FATAL;
        }
        final long deadlineNanos = System.nanoTime() + timeoutNanos;
        for (final Future<? extends T> future : futures) {
            if (fatalFailure.get() != null) {
                return WaitStatus.FATAL;
            }
            final long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                return WaitStatus.TIMED_OUT;
            }
            try {
                final T value = future.get(remainingNanos, TimeUnit.NANOSECONDS);
                if (results != null) {
                    results.add(value);
                }
            } catch (TimeoutException timeout) {
                return WaitStatus.TIMED_OUT;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return WaitStatus.INTERRUPTED;
            } catch (CancellationException | ExecutionException ignored) {
                if (results != null) {
                    results.add(fallbackValue);
                }
            }
        }
        return fatalFailure.get() != null ? WaitStatus.FATAL : WaitStatus.COMPLETED;
    }

    static void cancelAll(final List<? extends Future<?>> futures) {
        for (final Future<?> future : futures) {
            future.cancel(true);
        }
    }

    static boolean awaitPoolQuiesce(final ExecutorService pool, final long quiesceNanos) {
        boolean wasInterrupted = Thread.interrupted();
        final long deadlineNanos = System.nanoTime() + Math.max(0L, quiesceNanos);
        try {
            while (true) {
                if (pool.isTerminated()) {
                    return true;
                }
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return pool.isTerminated();
                }
                try {
                    if (pool.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS)) {
                        return true;
                    }
                } catch (InterruptedException ie) {
                    wasInterrupted = true;
                }
            }
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
