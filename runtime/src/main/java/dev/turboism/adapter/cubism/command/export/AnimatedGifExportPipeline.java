package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.swing.SwingUtilities;

/**
 * Bounded, event-driven off-EDT animated GIF encoding pipeline for {@code EXPORT_ANIMATED_GIF}.
 *
 * <p>Coordinates parallel per-frame downsampling/quantization/dithering and strictly ordered GIF89a
 * LZW stream writing using {@link CompletableFuture} completion callbacks and a bounded
 * {@link Semaphore} backpressure permit budget (zero timers, zero polling loops). Writes to a
 * temporary sibling file and atomically moves it into place on successful completion.</p>
 */
public final class AnimatedGifExportPipeline {

    private static final int FILE_BUFFER_BYTES = 64 * 1024;
    private static final int MAX_WORKERS = 8;
    private static final int QUEUE_CAPACITY = 256;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final long DEFAULT_MAX_IN_FLIGHT_BYTES = 128L * 1024L * 1024L;
    private static final String WORKER_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-media-gif-encode";

    private static final int SHARED_WORKER_COUNT =
            Math.max(1, Math.min(MAX_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService SHARED_ENCODE_LANE = RuntimeThreads.boundedElasticLane(
            SHARED_WORKER_COUNT,
            QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));

    /** Pluggable frame preprocessor seam for deterministic testing. */
    @FunctionalInterface
    public interface FramePreprocessor {
        /**
         * Downsamples and quantizes one captured frame off the EDT.
         *
         * @param snapshot immutable captured frame pixels
         * @param targetWidth target GIF canvas width
         * @param targetHeight target GIF canvas height
         * @param options animated GIF export options
         * @return quantized immutable frame ready for GIF stream writing
         * @throws IOException if preprocessing fails
         */
        Gif89aCodec.PreparedFrame prepare(
                MediaFrameExportPipeline.FrameSnapshot snapshot,
                int targetWidth,
                int targetHeight,
                EditorAnimatedGifExportOptions options)
                throws IOException;
    }

    /** Factory creating an animated GIF pipeline for a given render/output configuration. */
    @FunctionalInterface
    public interface Factory {
        /**
         * Creates a bounded animated GIF pipeline for the given render dimensions and frame count.
         *
         * @param renderWidth rendered frame width in pixels (2x when supersampling)
         * @param renderHeight rendered frame height in pixels (2x when supersampling)
         * @param expectedFrameCount total output frames to encode
         * @return fresh pipeline instance
         */
        AnimatedGifExportPipeline create(int renderWidth, int renderHeight, int expectedFrameCount);
    }

    /** Callback capturing one rendered scene frame (bracketed on EDT by the caller). */
    @FunctionalInterface
    public interface FrameCapturer {
        /**
         * Renders {@code sceneFrame} and returns an immutable pixel snapshot.
         *
         * @param sceneFrame zero-based host scene frame index
         * @return immutable pixel snapshot
         */
        MediaFrameExportPipeline.FrameSnapshot capture(int sceneFrame);
    }

    /** Default production preprocessor delegating to {@link Gif89aCodec#prepareFrame}. */
    public static final FramePreprocessor DEFAULT_PREPROCESSOR =
            (snapshot, targetWidth, targetHeight, options) -> Gif89aCodec.prepareFrame(
                    snapshot,
                    targetWidth,
                    targetHeight,
                    options.colorCount(),
                    options.dither(),
                    options.transparentBackground());

    private final ExecutorService executor;
    private final FramePreprocessor preprocessor;
    private final int maxInFlightSlots;
    private final Semaphore inFlightPermits;
    private final List<CompletableFuture<?>> pendingTasks = new ArrayList<>();
    private final List<Future<?>> submittedPoolTasks = new ArrayList<>();
    private final AtomicBoolean aborted = new AtomicBoolean(false);
    private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
    private final WorkerDrain drain = new WorkerDrain();

    private AnimatedGifExportPipeline(
            final ExecutorService executor, final FramePreprocessor preprocessor, final int maxInFlightSlots) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.preprocessor = Objects.requireNonNull(preprocessor, "preprocessor");
        this.maxInFlightSlots = Math.max(1, maxInFlightSlots);
        this.inFlightPermits = new Semaphore(this.maxInFlightSlots);
    }

    /**
     * Creates a pipeline backed by the shared bounded daemon worker pool and byte budget.
     *
     * @param renderWidth rendered frame width in pixels
     * @param renderHeight rendered frame height in pixels
     * @param expectedFrameCount total output frames to encode
     * @return configured pipeline instance
     */
    public static AnimatedGifExportPipeline createDefault(
            final int renderWidth, final int renderHeight, final int expectedFrameCount) {
        final int slots = MediaFrameExportPipeline.computeMaxInFlightSlots(
                renderWidth, renderHeight, SHARED_WORKER_COUNT, DEFAULT_MAX_IN_FLIGHT_BYTES);
        return create(SHARED_ENCODE_LANE, DEFAULT_PREPROCESSOR, Math.min(slots, Math.max(1, expectedFrameCount)));
    }

    /**
     * Creates a pipeline with an explicit executor, preprocessor, and in-flight slot bound.
     *
     * @param executor worker executor service
     * @param preprocessor frame preprocessor callback
     * @param maxInFlightSlots maximum concurrent in-flight frame slots
     * @return configured pipeline instance
     */
    public static AnimatedGifExportPipeline create(
            final ExecutorService executor, final FramePreprocessor preprocessor, final int maxInFlightSlots) {
        return new AnimatedGifExportPipeline(executor, preprocessor, maxInFlightSlots);
    }

    /**
     * Returns the configured maximum concurrent in-flight frame slots.
     *
     * @return maximum concurrent in-flight frame slots
     */
    public int maxInFlightSlots() {
        return maxInFlightSlots;
    }

    /**
     * Returns {@code true} once the pipeline has aborted due to failure or cancellation.
     *
     * @return {@code true} if aborted
     */
    public boolean isAborted() {
        return aborted.get();
    }

    /**
     * Runs the complete off-EDT animated GIF encoding sequence: acquires a backpressure slot before
     * each unique scene frame, captures via {@code capturer} (short EDT call), preprocesses in
     * parallel off-EDT, streams frames in strict order through {@link Gif89aCodec.StreamWriter} to
     * a temporary sibling file, and atomically moves the completed GIF to {@code outputPath}.
     *
     * @param outputPath validated target {@code .gif} path
     * @param targetWidth target GIF canvas width in pixels
     * @param targetHeight target GIF canvas height in pixels
     * @param outputFps target GIF output FPS
     * @param outputFrameCount total number of output frames to produce
     * @param options animated GIF export options
     * @param sceneFrameMapper maps each output index to its host scene frame index
     * @param capturer captures one rendered frame (typically bracketed on EDT)
     * @throws IOException if rendering, preprocessing, encoding, or disk I/O fails
     */
    public void runSequence(
            final Path outputPath,
            final int targetWidth,
            final int targetHeight,
            final double outputFps,
            final int outputFrameCount,
            final EditorAnimatedGifExportOptions options,
            final MediaFrameExportPipeline.SceneFrameMapper sceneFrameMapper,
            final FrameCapturer capturer)
            throws IOException {
        Objects.requireNonNull(outputPath, "outputPath");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sceneFrameMapper, "sceneFrameMapper");
        Objects.requireNonNull(capturer, "capturer");
        if (outputFrameCount <= 0) {
            throw new IOException("Animated GIF export requires at least one output frame");
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null) {
            throw new IOException("Animated GIF output path has no parent directory: " + outputPath);
        }

        Path tempFile = null;
        Gif89aCodec.StreamWriter writer = null;
        boolean committed = false;
        try {
            tempFile = Files.createTempFile(parentDir, ".turboism-gif-", ".tmp");
            final OutputStream bufferedOut =
                    new BufferedOutputStream(Files.newOutputStream(tempFile), FILE_BUFFER_BYTES);
            writer = new Gif89aCodec.StreamWriter(
                    bufferedOut,
                    targetWidth,
                    targetHeight,
                    options.loop(),
                    options.transparentBackground(),
                    options.frameOptimization());
            final Gif89aCodec.StreamWriter streamWriter = writer;

            CompletableFuture<Void> writeChain = CompletableFuture.completedFuture(null);
            int lastSceneFrame = Integer.MIN_VALUE;
            CompletableFuture<Gif89aCodec.PreparedFrame> lastPreparedFuture = null;

            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                if (isAborted() || Thread.currentThread().isInterrupted()) {
                    if (Thread.currentThread().isInterrupted()) {
                        markAborted(new InterruptedIOException("Animated GIF export cancelled"));
                    }
                    break;
                }
                final int delayCs = Gif89aCodec.computeDelayCentiseconds(outputIndex, outputFps);
                final int sceneFrame = sceneFrameMapper.map(outputIndex);
                if (sceneFrame == lastSceneFrame && lastPreparedFuture != null) {
                    writeChain = chainWriteFrame(writeChain, lastPreparedFuture, streamWriter, delayCs, false);
                } else {
                    acquireSlot();
                    boolean slotTransferred = false;
                    try {
                        final MediaFrameExportPipeline.FrameSnapshot snapshot = capturer.capture(sceneFrame);
                        if (snapshot == null) {
                            throw new IllegalStateException("Rendered GIF frame snapshot is null");
                        }
                        lastPreparedFuture = submitPrepare(snapshot, targetWidth, targetHeight, options);
                        writeChain = chainWriteFrame(writeChain, lastPreparedFuture, streamWriter, delayCs, true);
                        slotTransferred = true;
                        lastSceneFrame = sceneFrame;
                    } finally {
                        if (!slotTransferred) {
                            releaseUnusedSlot();
                        }
                    }
                }
            }

            awaitChain(writeChain);
            streamWriter.finish();
            streamWriter.close();
            writer = null;
            moveAtomically(tempFile, outputPath);
            committed = true;
        } catch (IOException | RuntimeException failure) {
            markAborted(failure);
            throw failure;
        } finally {
            if (!committed) {
                abortAndAwaitQuiescence();
            }
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException ignored) {
                    // Best-effort stream close before temp cleanup.
                }
            }
            if (!committed && tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort temp file cleanup on abort/failure.
                }
            }
        }
    }

    /**
     * Blocks on the calling thread until an in-flight encoding slot is available, or throws
     * immediately if the pipeline has already aborted.
     *
     * @throws IOException if the pipeline was aborted or the thread was interrupted
     */
    public void acquireSlot() throws IOException {
        rethrowIfFailed();
        try {
            inFlightPermits.acquire();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            markAborted(new InterruptedIOException("Animated GIF export interrupted while waiting for encode slot"));
            rethrowIfFailed();
            return;
        }
        if (aborted.get()) {
            inFlightPermits.release();
            rethrowIfFailed();
        }
    }

    /** Releases a previously acquired slot when frame capture fails before submission. */
    public void releaseUnusedSlot() {
        inFlightPermits.release();
    }

    private CompletableFuture<Gif89aCodec.PreparedFrame> submitPrepare(
            final MediaFrameExportPipeline.FrameSnapshot snapshot,
            final int targetWidth,
            final int targetHeight,
            final EditorAnimatedGifExportOptions options) {
        final CompletableFuture<Gif89aCodec.PreparedFrame> completion = new CompletableFuture<>();
        synchronized (pendingTasks) {
            if (aborted.get()) {
                completion.cancel(true);
                return completion;
            }
            pendingTasks.add(completion);
        }
        final Runnable task = () -> {
            if (!drain.tryEnter()) {
                completion.cancel(true);
                Thread.interrupted();
                return;
            }
            try {
                if (aborted.get() || Thread.currentThread().isInterrupted()) {
                    completion.cancel(true);
                    return;
                }
                final Gif89aCodec.PreparedFrame prepared =
                        preprocessor.prepare(snapshot, targetWidth, targetHeight, options);
                completion.complete(prepared);
            } catch (final Throwable failure) {
                // @containment-exempt: record failure and cancel sibling tasks before rethrowing fatal
                recordFailureAndAbort(failure);
                completion.completeExceptionally(failure);
                FatalErrors.rethrowIfFatal(failure);
            } finally {
                Thread.interrupted();
                drain.exit();
            }
        };
        submitToExecutor(task, completion);
        return completion;
    }

    private CompletableFuture<Void> chainWriteFrame(
            final CompletableFuture<Void> previousWrite,
            final CompletableFuture<Gif89aCodec.PreparedFrame> preparedFuture,
            final Gif89aCodec.StreamWriter streamWriter,
            final int delayCentiseconds,
            final boolean ownsSlotPermit) {
        final CompletableFuture<Void> writeCompletion = new CompletableFuture<>();
        synchronized (pendingTasks) {
            if (aborted.get()) {
                if (ownsSlotPermit) {
                    inFlightPermits.release();
                }
                writeCompletion.cancel(true);
                return writeCompletion;
            }
            pendingTasks.add(writeCompletion);
        }
        final AtomicBoolean permitReleased = new AtomicBoolean(!ownsSlotPermit);
        final Runnable releasePermitOnce = () -> {
            if (permitReleased.compareAndSet(false, true)) {
                inFlightPermits.release();
            }
        };
        previousWrite.whenComplete((ignoredPrev, prevFailure) -> {
            if (prevFailure != null || aborted.get()) {
                releasePermitOnce.run();
                if (prevFailure != null) {
                    writeCompletion.completeExceptionally(prevFailure);
                } else {
                    writeCompletion.cancel(true);
                }
                return;
            }
            preparedFuture.whenComplete((prepared, prepFailure) -> {
                if (prepFailure != null || aborted.get()) {
                    releasePermitOnce.run();
                    if (prepFailure != null) {
                        writeCompletion.completeExceptionally(prepFailure);
                    } else {
                        writeCompletion.cancel(true);
                    }
                    return;
                }
                final Runnable writeTask = () -> {
                    if (!drain.tryEnter()) {
                        releasePermitOnce.run();
                        writeCompletion.cancel(true);
                        Thread.interrupted();
                        return;
                    }
                    try {
                        if (aborted.get() || Thread.currentThread().isInterrupted()) {
                            writeCompletion.cancel(true);
                            return;
                        }
                        streamWriter.writeFrame(prepared, delayCentiseconds);
                        writeCompletion.complete(null);
                    } catch (final Throwable failure) {
                        // @containment-exempt: record failure and abort siblings before rethrowing fatal
                        recordFailureAndAbort(failure);
                        writeCompletion.completeExceptionally(failure);
                        FatalErrors.rethrowIfFatal(failure);
                    } finally {
                        Thread.interrupted();
                        releasePermitOnce.run();
                        drain.exit();
                    }
                };
                submitToExecutor(writeTask, writeCompletion, releasePermitOnce);
            });
        });
        return writeCompletion;
    }

    private void submitToExecutor(final Runnable task, final CompletableFuture<?> completion) {
        submitToExecutor(task, completion, null);
    }

    private void submitToExecutor(final Runnable task, final CompletableFuture<?> completion, final Runnable onReject) {
        try {
            final Future<?> submitted = executor.submit(task);
            synchronized (submittedPoolTasks) {
                submittedPoolTasks.add(submitted);
            }
            if (aborted.get()) {
                submitted.cancel(true);
            }
        } catch (final RejectedExecutionException saturated) {
            if (SwingUtilities.isEventDispatchThread()) {
                if (onReject != null) {
                    onReject.run();
                }
                recordFailureAndAbort(saturated);
                completion.completeExceptionally(saturated);
                return;
            }
            task.run();
        }
    }

    private void awaitChain(final CompletableFuture<Void> writeChain) throws IOException {
        try {
            writeChain.join();
        } catch (CompletionException wrapped) {
            final Throwable root = firstFailure.get();
            throw unwrapFailure(root != null ? root : wrapped.getCause());
        } catch (CancellationException cancelled) {
            final Throwable root = firstFailure.get();
            throw unwrapFailure(root != null ? root : cancelled);
        }
        rethrowIfFailed();
    }

    /**
     * Aborts pending tasks and waits until every active worker has exited so open file handles are
     * guaranteed closed before temporary file cleanup.
     */
    public void abortAndAwaitQuiescence() {
        final boolean newlyAborted = aborted.compareAndSet(false, true);
        drain.markAborted();
        if (newlyAborted) {
            inFlightPermits.release(maxInFlightSlots);
        }
        cancelAllSubmitted();
        drain.awaitQuiescence();
    }

    /**
     * Records an external failure and aborts remaining pipeline work.
     *
     * @param cause external failure cause, or {@code null}
     */
    public void markAborted(final Throwable cause) {
        recordFailureAndAbort(cause);
    }

    private void recordFailureAndAbort(final Throwable failure) {
        if (failure != null) {
            firstFailure.compareAndSet(null, failure);
        }
        if (aborted.compareAndSet(false, true)) {
            drain.markAborted();
            inFlightPermits.release(maxInFlightSlots);
            cancelAllSubmitted();
        }
    }

    private void cancelAllSubmitted() {
        final List<CompletableFuture<?>> completions;
        synchronized (pendingTasks) {
            completions = List.copyOf(pendingTasks);
        }
        for (final CompletableFuture<?> future : completions) {
            future.cancel(true);
        }
        final List<Future<?>> poolTasks;
        synchronized (submittedPoolTasks) {
            poolTasks = List.copyOf(submittedPoolTasks);
        }
        for (final Future<?> future : poolTasks) {
            if (future != null) {
                future.cancel(true);
            }
        }
    }

    private void rethrowIfFailed() throws IOException {
        final Throwable failure = firstFailure.get();
        if (failure != null) {
            throw unwrapFailure(failure);
        }
        if (aborted.get()) {
            throw new IOException("Animated GIF export pipeline aborted");
        }
    }

    private static IOException unwrapFailure(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof IOException io) {
            return io;
        }
        if (failure instanceof UncheckedIOException unchecked && unchecked.getCause() != null) {
            return unchecked.getCause();
        }
        if (failure instanceof CompletionException completion && completion.getCause() != null) {
            return unwrapFailure(completion.getCause());
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException("Animated GIF export failed", failure);
    }

    private static void moveAtomically(final Path tempFile, final Path outputPath) throws IOException {
        try {
            Files.move(tempFile, outputPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(tempFile, outputPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Event-driven active-worker drain gate using lock/condition signaling (zero polling). */
    private static final class WorkerDrain {
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition drained = lock.newCondition();
        private int activeWorkers;
        private boolean aborted;

        boolean tryEnter() {
            lock.lock();
            try {
                if (aborted) {
                    return false;
                }
                activeWorkers++;
                return true;
            } finally {
                lock.unlock();
            }
        }

        void exit() {
            lock.lock();
            try {
                activeWorkers--;
                if (activeWorkers == 0 && aborted) {
                    drained.signalAll();
                }
            } finally {
                lock.unlock();
            }
        }

        void markAborted() {
            lock.lock();
            try {
                aborted = true;
                if (activeWorkers == 0) {
                    drained.signalAll();
                }
            } finally {
                lock.unlock();
            }
        }

        void awaitQuiescence() {
            boolean interrupted = false;
            lock.lock();
            try {
                aborted = true;
                while (activeWorkers > 0) {
                    try {
                        drained.await();
                    } catch (InterruptedException ex) {
                        interrupted = true;
                    }
                }
            } finally {
                lock.unlock();
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
