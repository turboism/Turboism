package dev.turboism.exportsettings;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.imageio.ImageIO;

/**
 * Bounded event-driven parallel PNG encoder for dirty {@link ProtectedExportTexturePage} buffers.
 *
 * <p>Encodes each dirty page directly from its packed {@code int[]} ARGB array via
 * {@link FastPngEncoder} (with a safe fallback to {@link #IMAGE_IO_WRITER}) and reuses a shared
 * bounded daemon {@link ExecutorService} for multi-page batches. Single-page writes run on the
 * caller thread so large atlases leverage {@link FastPngEncoder}'s internal strip lane, while
 * multi-page batches encode each page without nested strip fan-out to keep total concurrency
 * bounded. Any single page failure cancels remaining tasks in the current batch and propagates an
 * {@link IOException} so the orchestrator triggers its standard session rollback and staging
 * cleanup.</p>
 */
final class ProtectedExportTextureEncoder {

    private static final String PNG_FORMAT = "PNG";
    private static final String WORKER_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-protected-export-png";
    private static final int FILE_BUFFER_BYTES = 64 * 1024;
    private static final int MAX_SHARED_WORKERS = 8;
    private static final int SHARED_QUEUE_CAPACITY = 256;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final long MIN_BUDGET_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_BUDGET_BYTES = 192L * 1024L * 1024L;
    private static final long FALLBACK_MAX_HEAP_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int BUDGET_HEAP_DIVISOR = 16;
    private static final long ENCODE_BYTES_PER_PIXEL = 2L;
    private static final long EXCLUSIVE_BUDGET_DIVISOR = 2L;
    private static final int SHARED_WORKER_COUNT =
            Math.max(1, Math.min(MAX_SHARED_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService SHARED_ENCODE_LANE = RuntimeThreads.boundedElasticLane(
            SHARED_WORKER_COUNT,
            SHARED_QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));
    private static final EncodeByteBudget DEFAULT_BUDGET = EncodeByteBudget.createDefault();

    /** Pluggable single-page PNG writer seam for deterministic unit testing. */
    @FunctionalInterface
    interface PngWriter {
        void write(Path path, int width, int height, int[] argb) throws IOException;
    }

    static final PngWriter IMAGE_IO_WRITER = (path, width, height, argb) -> {
        ensureParentDirectory(path);
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        if (!ImageIO.write(image, PNG_FORMAT, path.toFile())) {
            throw new IOException("Failed to encode PNG texture: " + path);
        }
    };

    /**
     * Default zero-copy fast PNG writer backed by {@link FastPngEncoder#encodeArgbToStream} with
     * an automatic fallback to {@link #IMAGE_IO_WRITER} on unexpected non-fatal failures.
     */
    static final PngWriter FAST_PNG_WRITER = (path, width, height, argb) -> writeFastPngWithFallback(
            path, width, height, argb, ProtectedExportTextureEncoder::encodeFastStream, IMAGE_IO_WRITER);

    /**
     * Non-nested fast PNG writer used for multi-page parallel batches so outer worker threads never
     * oversubscribe {@link FastPngEncoder}'s internal strip lane and respond cooperatively to
     * batch cancellation.
     */
    private static final PngWriter FAST_PNG_SEQUENTIAL_WRITER = (path, width, height, argb) -> writeFastPngWithFallback(
            path, width, height, argb, ProtectedExportTextureEncoder::encodeFastSequential, IMAGE_IO_WRITER);

    private ProtectedExportTextureEncoder() {}

    /** Returns true when {@code writer} is one of the built-in lossless PNG writers. */
    static boolean isBuiltInLosslessWriter(final PngWriter writer) {
        return writer == FAST_PNG_WRITER || writer == IMAGE_IO_WRITER;
    }

    /** Encodes every dirty loaded texture page to disk using {@link #FAST_PNG_WRITER}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages) throws IOException {
        writeDirtyPages(pages, FAST_PNG_WRITER);
    }

    /** Encodes every dirty loaded texture page to disk in parallel using {@code writer}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages, final PngWriter writer)
            throws IOException {
        writeDirtyPages(pages, writer, false, DEFAULT_BUDGET);
    }

    /**
     * Encodes every dirty loaded texture page to disk and drops references from {@code mutablePages}
     * as each page finishes so completed pixel arrays become GC-eligible mid-batch.
     */
    static void writeAndReleaseDirtyPages(final List<ProtectedExportTexturePage> mutablePages) throws IOException {
        writeAndReleaseDirtyPages(mutablePages, FAST_PNG_WRITER);
    }

    /**
     * Encodes every dirty loaded texture page using {@code writer} and drops references from
     * {@code mutablePages} as each page finishes.
     */
    static void writeAndReleaseDirtyPages(final List<ProtectedExportTexturePage> mutablePages, final PngWriter writer)
            throws IOException {
        writeDirtyPages(mutablePages, writer, true, DEFAULT_BUDGET);
    }

    static void writeDirtyPages(
            final List<ProtectedExportTexturePage> pages,
            final PngWriter writer,
            final boolean releasePages,
            final EncodeByteBudget budget)
            throws IOException {
        Objects.requireNonNull(pages, "pages");
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(budget, "budget");
        final List<ProtectedExportTexturePage> collected = new ArrayList<>(pages.size());
        for (ProtectedExportTexturePage page : pages) {
            if (page != null && page.isDirty() && page.isLoaded()) {
                collected.add(page);
            }
        }
        if (releasePages) {
            pages.clear();
        }
        if (collected.isEmpty()) {
            return;
        }
        final ProtectedExportTexturePage[] dirtyPages = collected.toArray(new ProtectedExportTexturePage[0]);
        collected.clear();
        if (dirtyPages.length == 1 || SHARED_WORKER_COUNT == 1) {
            for (int i = 0; i < dirtyPages.length; i++) {
                final ProtectedExportTexturePage page = dirtyPages[i];
                if (releasePages) {
                    dirtyPages[i] = null;
                }
                writeOne(page, writer);
            }
            return;
        }

        final boolean fastDefaultWriter = writer == FAST_PNG_WRITER;
        final int pageCount = dirtyPages.length;
        final List<CompletableFuture<Void>> futures = new ArrayList<>(pageCount);
        final Future<?>[] submittedTasks = new Future<?>[pageCount];
        final AtomicBoolean batchFailed = new AtomicBoolean(false);
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final BatchDrain drain = new BatchDrain();

        for (int i = 0; i < pageCount; i++) {
            futures.add(new CompletableFuture<>());
        }

        boolean succeeded = false;
        try {
            for (int i = 0; i < pageCount; i++) {
                if (batchFailed.get()) {
                    futures.get(i).cancel(true);
                    if (releasePages) {
                        dirtyPages[i] = null;
                    }
                    continue;
                }
                final int index = i;
                final CompletableFuture<Void> completion = futures.get(index);
                final Runnable task = () -> {
                    if (!drain.tryEnter()) {
                        completion.cancel(true);
                        Thread.interrupted();
                        return;
                    }
                    try {
                        if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                            completion.cancel(true);
                            return;
                        }
                        final ProtectedExportTexturePage page = dirtyPages[index];
                        if (releasePages) {
                            dirtyPages[index] = null;
                        }
                        if (page == null) {
                            completion.complete(null);
                            return;
                        }
                        writeOneBudgeted(page, writer, fastDefaultWriter, budget);
                        completion.complete(null);
                    } catch (final Throwable failure) {
                        // @containment-exempt: cancel sibling tasks and unblock awaiting future before rethrowing fatal
                        if (firstFailure.compareAndSet(null, failure)) {
                            batchFailed.set(true);
                            drain.markAborted();
                            cancelAll(futures, submittedTasks);
                        }
                        completion.completeExceptionally(failure);
                        FatalErrors.rethrowIfFatal(failure);
                    } finally {
                        // Clear any batch-cancellation interrupt before returning this daemon thread to the pool.
                        Thread.interrupted();
                        drain.exit();
                    }
                };
                try {
                    submittedTasks[index] = SHARED_ENCODE_LANE.submit(task);
                    if (batchFailed.get()) {
                        drain.markAborted();
                        cancelAll(futures, submittedTasks);
                    }
                } catch (final RejectedExecutionException saturated) {
                    // Bounded queue saturated: execute this page inline on the caller thread.
                    final ProtectedExportTexturePage page = dirtyPages[index];
                    if (releasePages) {
                        dirtyPages[index] = null;
                    }
                    try {
                        if (page != null) {
                            writeOneBudgeted(page, writer, fastDefaultWriter, budget);
                        }
                        completion.complete(null);
                    } catch (final Throwable failure) {
                        // @containment-exempt: cancel sibling tasks and complete batch future before rethrowing fatal
                        if (firstFailure.compareAndSet(null, failure)) {
                            batchFailed.set(true);
                            drain.markAborted();
                            cancelAll(futures, submittedTasks);
                        }
                        completion.completeExceptionally(failure);
                        FatalErrors.rethrowIfFatal(failure);
                    }
                }
            }

            for (CompletableFuture<Void> future : futures) {
                try {
                    future.join();
                } catch (CompletionException wrapped) {
                    final Throwable root = firstFailure.get();
                    throw unwrapFailure(root != null ? root : wrapped.getCause());
                } catch (CancellationException cancelled) {
                    final Throwable root = firstFailure.get();
                    throw unwrapFailure(root != null ? root : cancelled);
                }
            }
            succeeded = true;
        } finally {
            if (!succeeded) {
                // Drain in-flight workers before returning so sibling file handles close before rollback cleanup.
                drain.markAborted();
                cancelAll(futures, submittedTasks);
                drain.awaitQuiescence();
            }
        }
    }

    private static void writeOneBudgeted(
            final ProtectedExportTexturePage page,
            final PngWriter requestedWriter,
            final boolean fastDefaultWriter,
            final EncodeByteBudget budget)
            throws IOException {
        final long estimatedBytes = EncodeByteBudget.estimatePageBytes(page.width(), page.height());
        final EncodeByteBudget.Permit permit;
        try {
            permit = budget.acquireInterruptibly(estimatedBytes);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("PNG texture encoding interrupted: " + page.path());
        }
        try {
            // Use strip parallelism only when the budget grants exclusive admission to this page.
            final PngWriter effectiveWriter = fastDefaultWriter
                    ? (permit.isExclusive() ? FAST_PNG_WRITER : FAST_PNG_SEQUENTIAL_WRITER)
                    : requestedWriter;
            writeOne(page, effectiveWriter);
        } finally {
            permit.release();
        }
    }

    /** Test seam exercising the fast-writer fallback path with an injectable fast encoder and fallback. */
    static void writeFastPngWithFallback(
            final Path path,
            final int width,
            final int height,
            final int[] argb,
            final PngWriter fastWriter,
            final PngWriter fallbackWriter)
            throws IOException {
        ensureParentDirectory(path);
        try {
            fastWriter.write(path, width, height, argb);
            return;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (Thread.currentThread().isInterrupted() || failure instanceof InterruptedIOException) {
                if (failure instanceof IOException io) {
                    throw io;
                }
                throw new InterruptedIOException("PNG texture encoding interrupted: " + path);
            }
        }
        fallbackWriter.write(path, width, height, argb);
    }

    private static void encodeFastStream(final Path path, final int width, final int height, final int[] argb)
            throws IOException {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), FILE_BUFFER_BYTES)) {
            FastPngEncoder.encodeArgbToStream(argb, width, height, out);
            out.flush();
        }
    }

    private static void encodeFastSequential(final Path path, final int width, final int height, final int[] argb)
            throws IOException {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), FILE_BUFFER_BYTES)) {
            if (!FastPngEncoder.encodeArgbToStreamSequential(argb, width, height, out, true)) {
                throw new InterruptedIOException("PNG texture encoding cancelled: " + path);
            }
            out.flush();
        }
    }

    private static void ensureParentDirectory(final Path path) throws IOException {
        final Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    private static void writeOne(final ProtectedExportTexturePage page, final PngWriter writer) throws IOException {
        writer.write(page.path(), page.width(), page.height(), page.argb());
        page.markClean();
    }

    private static void cancelAll(final List<CompletableFuture<Void>> futures, final Future<?>[] submittedTasks) {
        for (CompletableFuture<Void> future : futures) {
            future.cancel(true);
        }
        for (Future<?> submitted : submittedTasks) {
            if (submitted != null) {
                submitted.cancel(true);
            }
        }
    }

    private static IOException unwrapFailure(final Throwable cause) {
        if (cause == null) {
            return new IOException("PNG texture encoding failed");
        }
        FatalErrors.rethrowIfFatal(cause);
        if (cause instanceof IOException io) {
            return io;
        }
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException("PNG texture encoding failed: " + cause.getMessage(), cause);
    }

    /**
     * Event-driven quiescence gate ensuring started batch workers exit and close file handles
     * before a failed batch unwinds to rollback cleanup.
     */
    private static final class BatchDrain {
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
     * Event-driven byte-budget admission controller bounding concurrent PNG deflate working sets
     * across multi-page protected exports.
     */
    static final class EncodeByteBudget {
        private final ReentrantLock lock = new ReentrantLock(true);
        private final Condition budgetChanged = lock.newCondition();
        private final long limitBytes;
        private long inFlightBytes;
        private long peakInFlightBytes;
        private int exclusiveWaiters;
        private int exclusiveInFlight;

        EncodeByteBudget(final long limitBytes) {
            if (limitBytes <= 0L) {
                throw new IllegalArgumentException("limitBytes must be positive: " + limitBytes);
            }
            this.limitBytes = limitBytes;
        }

        static EncodeByteBudget createDefault() {
            final long maxHeap = Runtime.getRuntime().maxMemory();
            final long effectiveHeap = (maxHeap <= 0L || maxHeap == Long.MAX_VALUE) ? FALLBACK_MAX_HEAP_BYTES : maxHeap;
            final long limit =
                    Math.max(MIN_BUDGET_BYTES, Math.min(MAX_BUDGET_BYTES, effectiveHeap / BUDGET_HEAP_DIVISOR));
            return new EncodeByteBudget(limit);
        }

        static long estimatePageBytes(final int width, final int height) {
            final long pixels = (long) width * height;
            return pixels <= 0L ? 0L : pixels * ENCODE_BYTES_PER_PIXEL;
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
                final boolean exclusive = exclusiveInFlight == 0 && bytes > (limitBytes / EXCLUSIVE_BUDGET_DIVISOR);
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

            private final EncodeByteBudget owner;
            private final long bytes;
            private final boolean exclusive;
            private boolean released;

            private Permit(final EncodeByteBudget owner, final long bytes, final boolean exclusive) {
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
}
