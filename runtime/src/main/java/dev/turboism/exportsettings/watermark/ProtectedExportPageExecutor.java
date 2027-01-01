package dev.turboism.exportsettings.watermark;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * Shared event-driven bounded parallel page executor and heap-proportional byte-budget gate for
 * CPU-intensive protected-export texture stages (atlas scrambling, visible watermarking, and
 * invisible forensic watermarking).
 *
 * <p>Single-page batches execute directly on the calling thread to avoid unnecessary thread
 * switching. Multi-page batches schedule pages concurrently on a shared bounded daemon worker lane
 * while enforcing the caller's {@code maxWorkers} bound, bounding concurrent working-set memory
 * via {@link PageByteBudget}, and pooling per-worker scratch workspaces strictly within the
 * lifetime of each batch. Any page failure or caller interruption cancels remaining sibling tasks
 * and awaits worker quiescence before unwinding so the caller can perform clean rollback. Note
 * that in-place pixel mutations already written to page buffers by workers before an abort may
 * remain partially applied in memory; on-disk output is still cleanly rolled back via staging
 * because encoding only runs after all processing stages succeed.</p>
 */
final class ProtectedExportPageExecutor {

    private static final String WORKER_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-protected-export-page";
    private static final int MAX_SHARED_WORKERS = 8;
    private static final int SHARED_QUEUE_CAPACITY = 256;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final String PAGE_FAILURE_PREFIX = "Protected export page processing failed";
    private static final long MIN_BUDGET_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_BUDGET_BYTES = 192L * 1024L * 1024L;
    private static final long FALLBACK_MAX_HEAP_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int BUDGET_HEAP_DIVISOR = 16;
    private static final int SHARED_WORKER_COUNT =
            Math.max(1, Math.min(MAX_SHARED_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService SHARED_PAGE_LANE = RuntimeThreads.boundedElasticLane(
            SHARED_WORKER_COUNT,
            SHARED_QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));
    private static final PageByteBudget DEFAULT_BUDGET = PageByteBudget.createDefault();

    private ProtectedExportPageExecutor() {}

    /** Unit of work executed for one texture page with an optional reusable scratch workspace. */
    @FunctionalInterface
    interface PageTask<W, R> {
        R run(int pageIndex, W workspace) throws IOException;
    }

    static int defaultWorkerCount() {
        return SHARED_WORKER_COUNT;
    }

    static PageByteBudget defaultBudget() {
        return DEFAULT_BUDGET;
    }

    /**
     * Executes {@code pageCount} independent page tasks using the shared bounded worker lane and
     * default heap-proportional memory budget, returning results in deterministic page index order.
     */
    static <W, R> List<R> executePages(
            final int pageCount,
            final ToLongFunction<Integer> byteEstimator,
            final Supplier<W> workspaceFactory,
            final PageTask<W, R> task)
            throws IOException {
        return executePages(pageCount, byteEstimator, workspaceFactory, task, DEFAULT_BUDGET, SHARED_WORKER_COUNT);
    }

    /**
     * Executes {@code pageCount} independent page tasks with an explicit {@code budget} and
     * {@code maxWorkers} limit, returning results in deterministic page index order.
     */
    static <W, R> List<R> executePages(
            final int pageCount,
            final ToLongFunction<Integer> byteEstimator,
            final Supplier<W> workspaceFactory,
            final PageTask<W, R> task,
            final PageByteBudget budget,
            final int maxWorkers)
            throws IOException {
        Objects.requireNonNull(byteEstimator, "byteEstimator");
        Objects.requireNonNull(workspaceFactory, "workspaceFactory");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(budget, "budget");
        if (pageCount < 0) {
            throw new IllegalArgumentException("pageCount must be non-negative: " + pageCount);
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Protected export page processing interrupted");
        }
        if (pageCount == 0) {
            return List.of();
        }

        if (pageCount == 1 || maxWorkers <= 1 || SHARED_WORKER_COUNT <= 1) {
            final List<R> results = new ArrayList<>(pageCount);
            final W workspace = workspaceFactory.get();
            for (int page = 0; page < pageCount; page++) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("Protected export page processing interrupted at page " + page);
                }
                final long estimatedBytes = Math.max(0L, byteEstimator.applyAsLong(page));
                final PageByteBudget.Permit permit = acquirePermit(budget, estimatedBytes, page);
                try {
                    results.add(task.run(page, workspace));
                } finally {
                    permit.release();
                }
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Protected export page processing interrupted");
            }
            return results;
        }

        final int effectiveMaxWorkers = Math.max(1, Math.min(maxWorkers, SHARED_WORKER_COUNT));
        final Semaphore workerPermits = new Semaphore(effectiveMaxWorkers, true);
        final List<CompletableFuture<R>> futures = new ArrayList<>(pageCount);
        final Future<?>[] submittedTasks = new Future<?>[pageCount];
        final AtomicBoolean batchFailed = new AtomicBoolean(false);
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final BatchDrain drain = new BatchDrain();
        final ConcurrentLinkedQueue<W> workspacePool = new ConcurrentLinkedQueue<>();

        for (int i = 0; i < pageCount; i++) {
            futures.add(new CompletableFuture<>());
        }

        boolean succeeded = false;
        try {
            for (int i = 0; i < pageCount; i++) {
                if (Thread.currentThread().isInterrupted()) {
                    abortOnCallerInterrupt(batchFailed, firstFailure, drain, futures, submittedTasks, null);
                    throw unwrapFailure(firstFailure.get());
                }
                if (batchFailed.get()) {
                    futures.get(i).cancel(true);
                    continue;
                }
                final int pageIndex = i;
                final CompletableFuture<R> completion = futures.get(pageIndex);
                final Runnable workerTask = () -> {
                    if (!drain.tryEnter()) {
                        completion.cancel(true);
                        Thread.interrupted();
                        return;
                    }
                    boolean workerPermitAcquired = false;
                    try {
                        if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                            completion.cancel(true);
                            return;
                        }
                        try {
                            workerPermits.acquire();
                            workerPermitAcquired = true;
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            final InterruptedIOException cancelled = new InterruptedIOException(
                                    "Protected export page worker wait interrupted: page " + pageIndex);
                            cancelled.initCause(interrupted);
                            recordFirstFailureAndCancel(
                                    firstFailure, batchFailed, drain, futures, submittedTasks, cancelled);
                            completion.completeExceptionally(cancelled);
                            return;
                        }
                        if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                            completion.cancel(true);
                            return;
                        }
                        final R result = runOneBudgeted(
                                pageIndex, byteEstimator, workspaceFactory, workspacePool, task, budget, batchFailed);
                        completion.complete(result);
                    } catch (final Throwable failure) {
                        // @containment-exempt: cancel sibling tasks and unblock awaiting future before rethrowing fatal
                        recordFirstFailureAndCancel(firstFailure, batchFailed, drain, futures, submittedTasks, failure);
                        completion.completeExceptionally(failure);
                        FatalErrors.rethrowIfFatal(failure);
                    } finally {
                        if (workerPermitAcquired) {
                            workerPermits.release();
                        }
                        // Clear any batch-cancellation interrupt before returning this daemon thread to the pool.
                        Thread.interrupted();
                        drain.exit();
                    }
                };
                try {
                    submittedTasks[pageIndex] = SHARED_PAGE_LANE.submit(workerTask);
                    if (batchFailed.get()) {
                        drain.markAborted();
                        cancelAll(futures, submittedTasks);
                    }
                } catch (final RejectedExecutionException saturated) {
                    // Bounded queue saturated: execute this page inline on the caller thread.
                    boolean inlinePermitAcquired = false;
                    try {
                        try {
                            workerPermits.acquire();
                            inlinePermitAcquired = true;
                        } catch (final InterruptedException interrupted) {
                            abortOnCallerInterrupt(
                                    batchFailed, firstFailure, drain, futures, submittedTasks, interrupted);
                            completion.completeExceptionally(firstFailure.get());
                            continue;
                        }
                        final R result = runOneBudgeted(
                                pageIndex, byteEstimator, workspaceFactory, workspacePool, task, budget, batchFailed);
                        completion.complete(result);
                    } catch (final Throwable failure) {
                        // @containment-exempt: cancel sibling tasks and complete batch future before rethrowing fatal
                        recordFirstFailureAndCancel(firstFailure, batchFailed, drain, futures, submittedTasks, failure);
                        completion.completeExceptionally(failure);
                        FatalErrors.rethrowIfFatal(failure);
                    } finally {
                        if (inlinePermitAcquired) {
                            workerPermits.release();
                        }
                    }
                }
            }

            final List<R> results = new ArrayList<>(pageCount);
            for (CompletableFuture<R> future : futures) {
                if (Thread.currentThread().isInterrupted()) {
                    abortOnCallerInterrupt(batchFailed, firstFailure, drain, futures, submittedTasks, null);
                    throw unwrapFailure(firstFailure.get());
                }
                try {
                    results.add(future.get());
                } catch (InterruptedException interrupted) {
                    abortOnCallerInterrupt(batchFailed, firstFailure, drain, futures, submittedTasks, interrupted);
                    throw unwrapFailure(firstFailure.get());
                } catch (ExecutionException wrapped) {
                    final Throwable root = firstFailure.get();
                    throw unwrapFailure(root != null ? root : wrapped.getCause());
                } catch (CancellationException cancelled) {
                    final Throwable root = firstFailure.get();
                    throw unwrapFailure(root != null ? root : cancelled);
                }
            }
            if (Thread.currentThread().isInterrupted()) {
                abortOnCallerInterrupt(batchFailed, firstFailure, drain, futures, submittedTasks, null);
                throw unwrapFailure(firstFailure.get());
            }
            succeeded = true;
            return results;
        } finally {
            if (!succeeded) {
                drain.markAborted();
                cancelAll(futures, submittedTasks);
                drain.awaitQuiescence();
            }
            workspacePool.clear();
        }
    }

    private static <R> void abortOnCallerInterrupt(
            final AtomicBoolean batchFailed,
            final AtomicReference<Throwable> firstFailure,
            final BatchDrain drain,
            final List<CompletableFuture<R>> futures,
            final Future<?>[] submittedTasks,
            final InterruptedException cause) {
        final InterruptedIOException cancelled =
                new InterruptedIOException("Protected export page processing interrupted");
        if (cause != null) {
            cancelled.initCause(cause);
        }
        recordFirstFailureAndCancel(firstFailure, batchFailed, drain, futures, submittedTasks, cancelled);
        Thread.currentThread().interrupt();
    }

    private static <W, R> R runOneBudgeted(
            final int pageIndex,
            final ToLongFunction<Integer> byteEstimator,
            final Supplier<W> workspaceFactory,
            final ConcurrentLinkedQueue<W> workspacePool,
            final PageTask<W, R> task,
            final PageByteBudget budget,
            final AtomicBoolean batchFailed)
            throws IOException {
        final long estimatedBytes = Math.max(0L, byteEstimator.applyAsLong(pageIndex));
        final PageByteBudget.Permit permit = acquirePermit(budget, estimatedBytes, pageIndex);
        W workspace = null;
        try {
            if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Protected export page task cancelled: page " + pageIndex);
            }
            workspace = workspacePool.poll();
            if (workspace == null) {
                workspace = workspaceFactory.get();
            }
            return task.run(pageIndex, workspace);
        } finally {
            if (workspace != null) {
                workspacePool.offer(workspace);
            }
            permit.release();
        }
    }

    private static PageByteBudget.Permit acquirePermit(
            final PageByteBudget budget, final long estimatedBytes, final int pageIndex) throws IOException {
        try {
            return budget.acquireInterruptibly(estimatedBytes);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            final InterruptedIOException io =
                    new InterruptedIOException("Protected export page budget wait interrupted: page " + pageIndex);
            io.initCause(interrupted);
            throw io;
        }
    }

    static <R> boolean recordFirstFailureAndCancel(
            final AtomicReference<Throwable> firstFailure,
            final AtomicBoolean batchFailed,
            final BatchDrain drain,
            final List<CompletableFuture<R>> futures,
            final Future<?>[] submittedTasks,
            final Throwable failure) {
        if (firstFailure.compareAndSet(null, failure)) {
            batchFailed.set(true);
            drain.markAborted();
            cancelAll(futures, submittedTasks);
            return true;
        }
        return false;
    }

    static <R> void cancelAll(final List<CompletableFuture<R>> futures, final Future<?>[] submittedTasks) {
        for (CompletableFuture<R> future : futures) {
            future.cancel(true);
        }
        for (Future<?> submitted : submittedTasks) {
            if (submitted != null) {
                submitted.cancel(true);
            }
        }
    }

    private static IOException unwrapFailure(final Throwable cause) {
        return unwrapFailure(cause, PAGE_FAILURE_PREFIX);
    }

    static IOException unwrapFailure(final Throwable cause, final String defaultMessagePrefix) {
        if (cause == null) {
            return new IOException(defaultMessagePrefix);
        }
        FatalErrors.rethrowIfFatal(cause);
        if (cause instanceof IOException io) {
            return io;
        }
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException(defaultMessagePrefix + ": " + cause.getMessage(), cause);
    }

    /**
     * Event-driven quiescence gate ensuring started batch workers exit before a failed or
     * cancelled batch unwinds to rollback cleanup.
     */
    static final class BatchDrain {
        private final Object lock = new Object();
        private boolean aborted;
        private int activeWorkers;

        boolean tryEnter() {
            synchronized (lock) {
                if (aborted) {
                    return false;
                }
                activeWorkers++;
                return true;
            }
        }

        void exit() {
            synchronized (lock) {
                activeWorkers--;
                if (activeWorkers == 0) {
                    lock.notifyAll();
                }
            }
        }

        void markAborted() {
            synchronized (lock) {
                aborted = true;
            }
        }

        void awaitQuiescence() {
            boolean interrupted = Thread.interrupted();
            synchronized (lock) {
                aborted = true;
                while (activeWorkers > 0) {
                    try {
                        lock.wait();
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Shared fair-lock byte-budget admission core with heap-proportional default sizing,
     * oversized-page starvation prevention, and optional exclusive-admission tracking.
     */
    static final class ByteBudgetCore {
        private final ReentrantLock lock = new ReentrantLock(true);
        private final Condition budgetChanged = lock.newCondition();
        private final long limitBytes;
        private final long exclusiveBudgetDivisor;
        private long inFlightBytes;
        private long peakInFlightBytes;
        private int exclusiveWaiters;
        private int exclusiveInFlight;

        ByteBudgetCore(final long limitBytes, final long exclusiveBudgetDivisor) {
            if (limitBytes <= 0L) {
                throw new IllegalArgumentException("limitBytes must be positive: " + limitBytes);
            }
            if (exclusiveBudgetDivisor < 0L) {
                throw new IllegalArgumentException(
                        "exclusiveBudgetDivisor must be non-negative: " + exclusiveBudgetDivisor);
            }
            this.limitBytes = limitBytes;
            this.exclusiveBudgetDivisor = exclusiveBudgetDivisor;
        }

        static long defaultLimitBytes() {
            final long maxHeap = Runtime.getRuntime().maxMemory();
            final long effectiveHeap = (maxHeap <= 0L || maxHeap == Long.MAX_VALUE) ? FALLBACK_MAX_HEAP_BYTES : maxHeap;
            return Math.max(MIN_BUDGET_BYTES, Math.min(MAX_BUDGET_BYTES, effectiveHeap / BUDGET_HEAP_DIVISOR));
        }

        long limitBytes() {
            return limitBytes;
        }

        Permit acquireInterruptibly(final long bytes) throws InterruptedException {
            if (bytes <= 0L) {
                return Permit.NOOP;
            }
            lock.lockInterruptibly();
            boolean countedExclusive = false;
            boolean acquired = false;
            try {
                if (bytes > limitBytes) {
                    exclusiveWaiters++;
                    countedExclusive = true;
                }
                while (!canAdmitLocked(bytes, countedExclusive)) {
                    budgetChanged.await();
                }
                final boolean exclusive = exclusiveBudgetDivisor > 0L
                        && exclusiveInFlight == 0
                        && bytes > (limitBytes / exclusiveBudgetDivisor);
                if (exclusive) {
                    exclusiveInFlight++;
                }
                inFlightBytes += bytes;
                if (inFlightBytes > peakInFlightBytes) {
                    peakInFlightBytes = inFlightBytes;
                }
                acquired = true;
                return new Permit(this, bytes, exclusive);
            } finally {
                if (countedExclusive) {
                    exclusiveWaiters--;
                    if (!acquired) {
                        budgetChanged.signalAll();
                    }
                }
                lock.unlock();
            }
        }

        long inFlightBytes() {
            lock.lock();
            try {
                return inFlightBytes;
            } finally {
                lock.unlock();
            }
        }

        long peakInFlightBytes() {
            lock.lock();
            try {
                return peakInFlightBytes;
            } finally {
                lock.unlock();
            }
        }

        private boolean canAdmitLocked(final long bytes, final boolean isOversized) {
            if (bytes > limitBytes) {
                return inFlightBytes == 0L;
            }
            if (!isOversized && exclusiveWaiters > 0) {
                return false;
            }
            return inFlightBytes + bytes <= limitBytes;
        }

        private void release(final long bytes, final boolean exclusive) {
            lock.lock();
            try {
                if (exclusive) {
                    exclusiveInFlight = Math.max(0, exclusiveInFlight - 1);
                }
                inFlightBytes = Math.max(0L, inFlightBytes - bytes);
                budgetChanged.signalAll();
            } finally {
                lock.unlock();
            }
        }

        static final class Permit {
            static final Permit NOOP = new Permit(null, 0L, false);

            private final ByteBudgetCore owner;
            private final long bytes;
            private final boolean exclusive;
            private boolean released;

            private Permit(final ByteBudgetCore owner, final long bytes, final boolean exclusive) {
                this.owner = owner;
                this.bytes = bytes;
                this.exclusive = exclusive;
            }

            boolean isExclusive() {
                return exclusive;
            }

            void release() {
                if (released || owner == null || bytes <= 0L) {
                    return;
                }
                released = true;
                owner.release(bytes, exclusive);
            }
        }
    }

    /**
     * Event-driven byte-budget admission controller bounding concurrent per-page working sets
     * across multi-page protected exports.
     */
    static final class PageByteBudget {
        private final ByteBudgetCore core;

        PageByteBudget(final long limitBytes) {
            this.core = new ByteBudgetCore(limitBytes, 0L);
        }

        static PageByteBudget createDefault() {
            return new PageByteBudget(ByteBudgetCore.defaultLimitBytes());
        }

        long limitBytes() {
            return core.limitBytes();
        }

        Permit acquireInterruptibly(final long bytes) throws InterruptedException {
            final ByteBudgetCore.Permit permit = core.acquireInterruptibly(bytes);
            return permit == ByteBudgetCore.Permit.NOOP ? Permit.NOOP : new Permit(permit);
        }

        long inFlightBytes() {
            return core.inFlightBytes();
        }

        long peakInFlightBytes() {
            return core.peakInFlightBytes();
        }

        static final class Permit {
            static final Permit NOOP = new Permit(ByteBudgetCore.Permit.NOOP);

            private final ByteBudgetCore.Permit delegate;

            private Permit(final ByteBudgetCore.Permit delegate) {
                this.delegate = delegate;
            }

            void release() {
                delegate.release();
            }
        }
    }
}
