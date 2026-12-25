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
    private static final int SHARED_WORKER_COUNT =
            Math.max(1, Math.min(MAX_SHARED_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService SHARED_ENCODE_LANE = RuntimeThreads.fixedLane(
            SHARED_WORKER_COUNT, SHARED_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));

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

    /** Encodes every dirty loaded texture page to disk using {@link #FAST_PNG_WRITER}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages) throws IOException {
        writeDirtyPages(pages, FAST_PNG_WRITER);
    }

    /** Encodes every dirty loaded texture page to disk in parallel using {@code writer}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages, final PngWriter writer)
            throws IOException {
        Objects.requireNonNull(pages, "pages");
        Objects.requireNonNull(writer, "writer");
        final List<ProtectedExportTexturePage> dirtyPages = new ArrayList<>(pages.size());
        for (ProtectedExportTexturePage page : pages) {
            if (page != null && page.isDirty() && page.isLoaded()) {
                dirtyPages.add(page);
            }
        }
        if (dirtyPages.isEmpty()) {
            return;
        }
        if (dirtyPages.size() == 1 || SHARED_WORKER_COUNT == 1) {
            for (ProtectedExportTexturePage page : dirtyPages) {
                writeOne(page, writer);
            }
            return;
        }

        // Avoid nested strip-lane fan-out when multiple pages already run concurrently on the shared lane.
        final PngWriter batchWriter = writer == FAST_PNG_WRITER ? FAST_PNG_SEQUENTIAL_WRITER : writer;
        final int pageCount = dirtyPages.size();
        final List<CompletableFuture<Void>> futures = new ArrayList<>(pageCount);
        final Future<?>[] submittedTasks = new Future<?>[pageCount];
        final AtomicBoolean batchFailed = new AtomicBoolean(false);
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();

        for (int i = 0; i < pageCount; i++) {
            futures.add(new CompletableFuture<>());
        }

        for (int i = 0; i < pageCount; i++) {
            if (batchFailed.get()) {
                futures.get(i).cancel(true);
                continue;
            }
            final ProtectedExportTexturePage page = dirtyPages.get(i);
            final CompletableFuture<Void> completion = futures.get(i);
            final Runnable task = () -> {
                if (batchFailed.get() || Thread.currentThread().isInterrupted()) {
                    completion.cancel(true);
                    Thread.interrupted();
                    return;
                }
                try {
                    writeOne(page, batchWriter);
                    completion.complete(null);
                } catch (final Throwable failure) {
                    // @containment-exempt: cancel sibling tasks and unblock awaiting future before rethrowing fatal
                    if (firstFailure.compareAndSet(null, failure)) {
                        batchFailed.set(true);
                        cancelAll(futures, submittedTasks);
                    }
                    completion.completeExceptionally(failure);
                    FatalErrors.rethrowIfFatal(failure);
                } finally {
                    // Clear any batch-cancellation interrupt before returning this daemon thread to the shared pool.
                    Thread.interrupted();
                }
            };
            try {
                submittedTasks[i] = SHARED_ENCODE_LANE.submit(task);
                if (batchFailed.get()) {
                    cancelAll(futures, submittedTasks);
                }
            } catch (final RejectedExecutionException saturated) {
                // Bounded queue saturated: execute this page inline on the caller thread.
                try {
                    writeOne(page, batchWriter);
                    completion.complete(null);
                } catch (final Throwable failure) {
                    // @containment-exempt: cancel sibling tasks and complete batch future before rethrowing fatal
                    if (firstFailure.compareAndSet(null, failure)) {
                        batchFailed.set(true);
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
                cancelAll(futures, submittedTasks);
                final Throwable root = firstFailure.get();
                throw unwrapFailure(root != null ? root : wrapped.getCause());
            } catch (CancellationException cancelled) {
                cancelAll(futures, submittedTasks);
                final Throwable root = firstFailure.get();
                throw unwrapFailure(root != null ? root : cancelled);
            }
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
        final byte[] encoded = FastPngEncoder.encodeArgbToBytes(argb, width, height, false, true);
        if (encoded == null) {
            throw new InterruptedIOException("PNG texture encoding cancelled: " + path);
        }
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), FILE_BUFFER_BYTES)) {
            out.write(encoded);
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
}
