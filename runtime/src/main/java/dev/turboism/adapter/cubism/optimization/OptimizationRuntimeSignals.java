package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.cubism.weaving.WeakIdentityMap;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.UnaryOperator;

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
    private static final AtomicLong paletteModelEpoch = new AtomicLong(1L);
    private static final WeakIdentityMap<Object, AtomicLong> paletteDocumentEpochs = new WeakIdentityMap<>();
    private static final ThreadLocal<int[]> parameterRefreshDepth = ThreadLocal.withInitial(() -> new int[1]);
    private static final AtomicReference<Function<Object, Object>> cameraMatrixCacheGetter = new AtomicReference<>();

    private OptimizationRuntimeSignals() {}

    /**
     * Registers the supplier answering whether any active canvas drag session is open.
     *
     * @param supplier the supplier
     */
    public static void registerCanvasDraggingSupplier(final BooleanSupplier supplier) {
        canvasDraggingSupplier = supplier == null ? ALWAYS_FALSE : supplier;
    }

    /**
     * Returns whether any active canvas drag session is currently open.
     *
     * @return {@code true} if is any canvas dragging
     */
    public static boolean isAnyCanvasDragging() {
        return canvasDraggingSupplier.getAsBoolean();
    }

    /**
     * Updates whether the async GL readback pipeline is currently active.
     *
     * @param active whether active is enabled
     */
    public static void setAsyncReadbackActive(final boolean active) {
        asyncReadbackActive.set(active);
    }

    /**
     * Returns whether the async GL readback pipeline is currently active.
     *
     * @return {@code true} if is async readback active
     */
    public static boolean isAsyncReadbackActive() {
        return asyncReadbackActive.get();
    }

    /**
     * Returns the current global monotonic epoch for palette-visible model structure and attributes.
     *
     * @return current global palette model epoch
     */
    public static long currentPaletteModelEpoch() {
        return paletteModelEpoch.get();
    }

    /**
     * Advances the global monotonic epoch after a palette-visible model structure or attribute mutation.
     *
     * @return incremented global palette model epoch
     */
    public static long bumpPaletteModelEpoch() {
        return paletteModelEpoch.incrementAndGet();
    }

    /**
     * Returns the current per-document monotonic epoch for {@code document}, or {@code 0L} if unbumped.
     *
     * @param document modeling document instance (may be {@code null})
     * @return current per-document epoch, or {@code 0L}
     */
    public static long currentPaletteDocumentEpoch(final Object document) {
        if (document == null) {
            return 0L;
        }
        final AtomicLong counter = paletteDocumentEpochs.get(document);
        return counter == null ? 0L : counter.get();
    }

    /**
     * Advances the per-document monotonic epoch for {@code document}.
     *
     * @param document modeling document instance (if {@code null}, advances the global epoch)
     * @return incremented epoch value
     */
    public static long bumpPaletteDocumentEpoch(final Object document) {
        if (document == null) {
            return bumpPaletteModelEpoch();
        }
        AtomicLong counter = paletteDocumentEpochs.get(document);
        if (counter == null) {
            counter = new AtomicLong();
            paletteDocumentEpochs.put(document, counter);
        }
        return counter.incrementAndGet();
    }

    /** Increments the current thread's active parameter-refresh callback depth. */
    public static void enterParameterRefresh() {
        parameterRefreshDepth.get()[0]++;
    }

    /** Decrements the current thread's active parameter-refresh callback depth, clamped at zero. */
    public static void exitParameterRefresh() {
        final int[] depth = parameterRefreshDepth.get();
        if (depth[0] > 0) {
            depth[0]--;
        }
    }

    /**
     * Returns whether the current thread is synchronously inside a deferred parameter-refresh callback.
     *
     * @return {@code true} when parameter-refresh depth is greater than zero on the current thread
     */
    public static boolean isInParameterRefresh() {
        return parameterRefreshDepth.get()[0] > 0;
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

    /**
     * Shared bounded daemon worker-pool factory for {@code dev.turboism.adapter.cubism.optimization}
     * sub-packages.
     *
     * <p>Centralizes {@link RuntimeThreads} worker-count clamping, daemon thread naming, and
     * {@code contextClassLoader} resolution while allowing each optimization subsystem to keep its
     * own queue capacity, idle reclamation policy, and optional per-thread wrapper.</p>
     */
    public static final class WorkerPools {

        private WorkerPools() {}

        /**
         * Clamps available processor concurrency into {@code [minWorkers, maxWorkers]}.
         *
         * @param minWorkers minimum worker count (at least 1)
         * @param maxWorkers maximum worker count (at least {@code minWorkers})
         * @return bounded worker count
         */
        public static int clampWorkers(final int minWorkers, final int maxWorkers) {
            if (minWorkers < 1 || maxWorkers < minWorkers) {
                throw new IllegalArgumentException("Invalid worker bounds: min=" + minWorkers + ", max=" + maxWorkers);
            }
            return Math.max(
                    minWorkers, Math.min(maxWorkers, Runtime.getRuntime().availableProcessors()));
        }

        /**
         * Creates a bounded elastic daemon pool whose threads are reclaimed after {@code idleKeepAlive}.
         *
         * @param maxWorkers maximum concurrent workers
         * @param queueCapacity bounded array queue capacity
         * @param idleKeepAlive idle thread keep-alive duration
         * @param threadPrefix daemon thread name prefix
         * @param owner class whose loader supplies the worker {@code contextClassLoader}
         * @return bounded elastic executor service
         */
        public static ExecutorService boundedElastic(
                final int maxWorkers,
                final int queueCapacity,
                final Duration idleKeepAlive,
                final String threadPrefix,
                final Class<?> owner) {
            return RuntimeThreads.boundedElasticLane(
                    maxWorkers, queueCapacity, idleKeepAlive, daemonFactory(threadPrefix, owner));
        }

        /**
         * Creates a fixed-size daemon pool with a bounded array queue.
         *
         * @param workers exact worker count
         * @param queueCapacity bounded array queue capacity
         * @param threadPrefix daemon thread name prefix
         * @param owner class whose loader supplies the worker {@code contextClassLoader}
         * @return fixed-size bounded executor service
         */
        public static ExecutorService fixedBounded(
                final int workers, final int queueCapacity, final String threadPrefix, final Class<?> owner) {
            return RuntimeThreads.fixedLane(workers, queueCapacity, daemonFactory(threadPrefix, owner));
        }

        /**
         * Creates a fixed-size daemon pool backed by a caller-owned unbounded {@link LinkedBlockingQueue}.
         *
         * @param workers exact worker count
         * @param threadPrefix daemon thread name prefix
         * @param owner class whose loader supplies the worker {@code contextClassLoader}
         * @return fixed-size executor service
         */
        public static ExecutorService fixedUnbounded(
                final int workers, final String threadPrefix, final Class<?> owner) {
            return RuntimeThreads.fixedLane(workers, new LinkedBlockingQueue<>(), daemonFactory(threadPrefix, owner));
        }

        /**
         * Creates a fixed-size daemon pool backed by a bounded linked queue and optional per-worker
         * task wrapper (for example to maintain a thread-local worker marker).
         *
         * @param workers exact worker count
         * @param queueCapacity bounded linked queue capacity
         * @param threadPrefix daemon thread name prefix
         * @param owner class whose loader supplies the worker {@code contextClassLoader}
         * @param threadBodyWrapper optional wrapper applied around each worker thread's runnable
         * @return fixed-size bounded executor service
         */
        public static ExecutorService fixedLinked(
                final int workers,
                final int queueCapacity,
                final String threadPrefix,
                final Class<?> owner,
                final UnaryOperator<Runnable> threadBodyWrapper) {
            final ThreadFactory baseFactory = daemonFactory(threadPrefix, owner);
            final ThreadFactory effectiveFactory = threadBodyWrapper == null
                    ? baseFactory
                    : runnable -> baseFactory.newThread(threadBodyWrapper.apply(runnable));
            return RuntimeThreads.fixedLane(workers, RuntimeThreads.linkedQueue(queueCapacity), effectiveFactory);
        }

        private static ThreadFactory daemonFactory(final String threadPrefix, final Class<?> owner) {
            return RuntimeThreads.daemonThreads(
                    Objects.requireNonNull(threadPrefix, "threadPrefix"),
                    RuntimeThreads.contextClassLoader(Objects.requireNonNull(owner, "owner")));
        }
    }
}
