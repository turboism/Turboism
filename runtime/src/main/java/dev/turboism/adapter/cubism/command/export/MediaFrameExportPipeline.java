package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.io.png.FastPngEncoder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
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
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.SwingUtilities;

/**
 * Bounded, event-driven off-EDT parallel PNG frame encoding pipeline for {@code EXPORT_PNG_SEQUENCE}
 * and {@code EXPORT_VIDEO}.
 *
 * <p>Coordinates frame encoding and duplicate frame copying strictly via {@link CompletableFuture}
 * completion callbacks and a bounded {@link Semaphore} backpressure permit budget (zero timers,
 * zero polling loops). Uses {@link FastPngEncoder} ({@code Deflater.BEST_SPEED}, lossless) for
 * supported pixel layouts at default compression quality, and falls back to a thread-local
 * {@link ImageWriter} on off-EDT worker threads for explicit non-default compression levels or
 * unsupported pixel layouts.</p>
 */
public final class MediaFrameExportPipeline {

    /** Default PNG compression quality hint that routes to {@link FastPngEncoder}. */
    public static final int DEFAULT_PNG_QUALITY = 100;

    private static final int PNG_QUALITY_MIN = 1;
    private static final int PNG_QUALITY_MAX = 100;
    private static final float IMAGEIO_MIN_COMPRESSION_QUALITY = 0.0f;
    private static final float IMAGEIO_MAX_COMPRESSION_QUALITY = 1.0f;
    private static final String PNG_FORMAT_NAME = "png";
    private static final int FILE_BUFFER_BYTES = 64 * 1024;
    private static final int MAX_WORKERS = 8;
    private static final int QUEUE_CAPACITY = 256;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final long DEFAULT_MAX_IN_FLIGHT_BYTES = 128L * 1024L * 1024L;
    private static final int BYTES_PER_ARGB_PIXEL = 4;
    private static final int[] ARGB_BAND_MASKS = {0x00FF0000, 0x0000FF00, 0x000000FF, 0xFF000000};
    private static final String WORKER_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-media-png-encode";

    private static final int SHARED_WORKER_COUNT =
            Math.max(1, Math.min(MAX_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final ExecutorService SHARED_ENCODE_LANE = RuntimeThreads.boundedElasticLane(
            SHARED_WORKER_COUNT,
            QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));

    private static final ThreadLocal<ImageWriter> THREAD_LOCAL_PNG_WRITER = new ThreadLocal<>();

    /** Immutable pixel snapshot captured on the EDT and owned exclusively by the off-EDT pipeline. */
    public sealed interface FrameSnapshot permits IntArgbSnapshot, BufferedImageSnapshot {
        /**
         * Returns snapshot width in pixels.
         *
         * @return width in pixels
         */
        int width();

        /**
         * Returns snapshot height in pixels.
         *
         * @return height in pixels
         */
        int height();

        /**
         * Returns estimated heap footprint in bytes.
         *
         * @return estimated byte size
         */
        long estimatedBytes();
    }

    /** Independent packed {@code TYPE_INT_ARGB} pixel array snapshot. */
    public record IntArgbSnapshot(int width, int height, int[] pixels) implements FrameSnapshot {
        @Override
        public long estimatedBytes() {
            return (long) pixels.length * Integer.BYTES;
        }

        BufferedImage asBufferedImage() {
            final DataBufferInt buffer = new DataBufferInt(pixels, pixels.length);
            final WritableRaster raster =
                    Raster.createPackedRaster(buffer, width, height, width, ARGB_BAND_MASKS, null);
            return new BufferedImage(ColorModel.getRGBdefault(), raster, false, null);
        }
    }

    /** Deep-copied {@link BufferedImage} snapshot for non-ARGB or custom pixel layouts. */
    public record BufferedImageSnapshot(BufferedImage image, boolean fastLosslessSupported) implements FrameSnapshot {
        @Override
        public int width() {
            return image.getWidth();
        }

        @Override
        public int height() {
            return image.getHeight();
        }

        @Override
        public long estimatedBytes() {
            return Math.max(1L, (long) image.getWidth() * image.getHeight() * BYTES_PER_ARGB_PIXEL);
        }
    }

    /** Pluggable frame encoder seam for deterministic testing. */
    @FunctionalInterface
    public interface FrameEncoder {
        /**
         * Encodes {@code snapshot} to {@code targetFile}.
         *
         * @param snapshot immutable captured frame pixels
         * @param targetFile destination PNG file
         * @param quality compression quality hint in {@code [1, 100]}
         * @param useFastDefault {@code true} to prefer {@link FastPngEncoder}
         * @param singleFrame {@code true} when exporting a single frame
         * @throws IOException if encoding or disk writing fails
         */
        void encode(FrameSnapshot snapshot, Path targetFile, int quality, boolean useFastDefault, boolean singleFrame)
                throws IOException;
    }

    /** Factory creating a pipeline instance for an export dimensions/frame-count pair. */
    @FunctionalInterface
    public interface Factory {
        /**
         * Creates a bounded pipeline for the given frame dimensions and output frame count.
         *
         * @param width frame width in pixels
         * @param height frame height in pixels
         * @param expectedFrameCount total output frames to stage
         * @return a fresh pipeline instance
         */
        MediaFrameExportPipeline create(int width, int height, int expectedFrameCount);
    }

    /** Callback capturing one rendered scene frame (bracketed on EDT by the caller). */
    @FunctionalInterface
    public interface FrameCapturer {
        /**
         * Renders {@code sceneFrame} and returns an immutable snapshot, or {@code null} when a
         * non-{@link BufferedImage} fallback wrote {@code fallbackFile} directly.
         *
         * @param sceneFrame zero-based host scene frame index
         * @param fallbackFile target path if non-{@link BufferedImage} fallback is needed
         * @return independent snapshot, or {@code null} if already written
         */
        FrameSnapshot capture(int sceneFrame, Path fallbackFile);
    }

    /** Maps an output frame index to its host scene frame index. */
    @FunctionalInterface
    public interface SceneFrameMapper {
        /**
         * Returns the host scene frame index corresponding to {@code outputIndex}.
         *
         * @param outputIndex zero-based output frame index
         * @return host scene frame index
         */
        int map(int outputIndex);
    }

    /** Resolves the output PNG file path for an output frame index. */
    @FunctionalInterface
    public interface OutputPathResolver {
        /**
         * Returns the target PNG file path for {@code outputIndex}.
         *
         * @param outputIndex zero-based output frame index
         * @return target PNG file path
         */
        Path resolve(int outputIndex);
    }

    /** Production encoder routing supported default-quality frames to {@link FastPngEncoder}. */
    public static final FrameEncoder DEFAULT_ENCODER = MediaFrameExportPipeline::encodeSnapshotToFile;

    private final ExecutorService executor;
    private final FrameEncoder encoder;
    private final int maxInFlightSlots;
    private final boolean singleFrameBatch;
    private final Semaphore inFlightPermits;
    private final List<CompletableFuture<Void>> pendingTasks = new ArrayList<>();
    private final List<Future<?>> submittedPoolTasks = new ArrayList<>();
    private final AtomicBoolean aborted = new AtomicBoolean(false);
    private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
    private final WorkerDrain drain = new WorkerDrain();

    private MediaFrameExportPipeline(
            final ExecutorService executor,
            final FrameEncoder encoder,
            final int maxInFlightSlots,
            final boolean singleFrameBatch) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.maxInFlightSlots = Math.max(1, maxInFlightSlots);
        this.singleFrameBatch = singleFrameBatch;
        this.inFlightPermits = new Semaphore(this.maxInFlightSlots);
    }

    /**
     * Creates a pipeline backed by the shared bounded daemon worker pool and byte budget.
     *
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @param expectedFrameCount total output frames to encode
     * @return a configured pipeline instance
     */
    public static MediaFrameExportPipeline createDefault(
            final int width, final int height, final int expectedFrameCount) {
        return create(
                SHARED_ENCODE_LANE,
                DEFAULT_ENCODER,
                computeMaxInFlightSlots(width, height, SHARED_WORKER_COUNT, DEFAULT_MAX_IN_FLIGHT_BYTES),
                expectedFrameCount <= 1);
    }

    /**
     * Creates a pipeline with an explicit executor, encoder, slot bound, and batch mode.
     *
     * @param executor worker executor service
     * @param encoder frame encoder callback
     * @param maxInFlightSlots maximum concurrent in-flight frame slots
     * @param singleFrameBatch {@code true} when exporting a single frame
     * @return a configured pipeline instance
     */
    public static MediaFrameExportPipeline create(
            final ExecutorService executor,
            final FrameEncoder encoder,
            final int maxInFlightSlots,
            final boolean singleFrameBatch) {
        return new MediaFrameExportPipeline(executor, encoder, maxInFlightSlots, singleFrameBatch);
    }

    /**
     * Computes bounded in-flight frame slots from frame dimensions, worker count, and byte budget.
     *
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @param workerCount worker pool concurrency
     * @param maxInFlightBytes maximum pixel snapshot byte budget
     * @return bounded in-flight permit count (at least {@code 1})
     */
    public static int computeMaxInFlightSlots(
            final int width, final int height, final int workerCount, final long maxInFlightBytes) {
        final long frameBytes = Math.max(1L, (long) Math.max(1, width) * Math.max(1, height) * BYTES_PER_ARGB_PIXEL);
        final int slotCap = Math.max(2, Math.max(1, workerCount) * 2);
        final long bytesLimited = Math.max(1L, maxInFlightBytes / frameBytes);
        return (int) Math.min(slotCap, bytesLimited);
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
     * Captures an independent pixel snapshot of {@code image} so the host can safely reuse or mutate
     * its render buffer on subsequent frames.
     *
     * @param image rendered and unpremultiplied host image
     * @return immutable snapshot decoupled from {@code image}
     */
    public static FrameSnapshot captureSnapshot(final BufferedImage image) {
        Objects.requireNonNull(image, "image");
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (image.getType() == BufferedImage.TYPE_INT_ARGB && width > 0 && height > 0) {
            final int[] src = FastPngEncoder.extractIntArgbData(image);
            if (src != null) {
                final int pixelCount = Math.multiplyExact(width, height);
                return new IntArgbSnapshot(width, height, Arrays.copyOf(src, pixelCount));
            }
        }
        final ColorModel colorModel = image.getColorModel();
        final WritableRaster copiedRaster = image.copyData(null);
        final BufferedImage copy = new BufferedImage(colorModel, copiedRaster, colorModel.isAlphaPremultiplied(), null);
        return new BufferedImageSnapshot(copy, FastPngEncoder.isLosslessSupported(copy));
    }

    /**
     * Creates a pipeline via {@code factory}, runs a frame sequence, and guarantees
     * {@link #markAborted(Throwable)} and {@link #abortAndAwaitQuiescence()} on any failure.
     *
     * @param factory pipeline factory
     * @param width frame width in pixels
     * @param height frame height in pixels
     * @param outputFrameCount total number of output frames to produce
     * @param sceneFrameMapper maps each output index to its scene frame
     * @param outputPathResolver resolves each output index to its destination PNG path
     * @param capturer captures one rendered frame
     * @param quality PNG compression quality hint in {@code [1, 100]}
     * @param useFastDefault {@code true} to prefer {@link FastPngEncoder}
     * @return the path of the first written frame, or {@code null} if {@code outputFrameCount <= 0}
     * @throws IOException if frame capture, encoding, or duplicate copying fails
     */
    public static Path runManagedSequence(
            final Factory factory,
            final int width,
            final int height,
            final int outputFrameCount,
            final SceneFrameMapper sceneFrameMapper,
            final OutputPathResolver outputPathResolver,
            final FrameCapturer capturer,
            final int quality,
            final boolean useFastDefault)
            throws IOException {
        final MediaFrameExportPipeline pipeline = factory.create(width, height, outputFrameCount);
        boolean succeeded = false;
        try {
            final Path firstFrame = pipeline.runSequence(
                    outputFrameCount, sceneFrameMapper, outputPathResolver, capturer, quality, useFastDefault);
            succeeded = true;
            return firstFrame;
        } catch (IOException | RuntimeException failure) {
            pipeline.markAborted(failure);
            throw failure;
        } finally {
            if (!succeeded) {
                pipeline.abortAndAwaitQuiescence();
            }
        }
    }

    /**
     * Runs the complete off-EDT frame staging loop: acquires a backpressure slot before each unique
     * scene frame, captures via {@code capturer}, submits encoding or duplicate copy tasks, and
     * awaits all completions.
     *
     * @param outputFrameCount total number of output frames to produce
     * @param sceneFrameMapper maps each output index to its scene frame
     * @param outputPathResolver resolves each output index to its destination PNG path
     * @param capturer captures one rendered frame (typically bracketed on EDT)
     * @param quality PNG compression quality hint in {@code [1, 100]}
     * @param useFastDefault {@code true} to prefer {@link FastPngEncoder}
     * @return the path of the first written frame, or {@code null} if {@code outputFrameCount <= 0}
     * @throws IOException if frame encoding or duplicate copying fails
     */
    public Path runSequence(
            final int outputFrameCount,
            final SceneFrameMapper sceneFrameMapper,
            final OutputPathResolver outputPathResolver,
            final FrameCapturer capturer,
            final int quality,
            final boolean useFastDefault)
            throws IOException {
        Path firstFrame = null;
        int lastSceneFrame = Integer.MIN_VALUE;
        Path lastFrameFile = null;
        CompletableFuture<Void> lastFrameFuture = null;
        for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
            if (isAborted()) {
                break;
            }
            final int sceneFrame = sceneFrameMapper.map(outputIndex);
            final Path frameFile = outputPathResolver.resolve(outputIndex);
            if (sceneFrame == lastSceneFrame && lastFrameFile != null && lastFrameFuture != null) {
                submitDuplicateCopy(lastFrameFuture, lastFrameFile, frameFile);
            } else {
                acquireSlot();
                boolean slotTransferred = false;
                try {
                    final FrameSnapshot snapshot = capturer.capture(sceneFrame, frameFile);
                    if (snapshot != null) {
                        lastFrameFuture = submitFrame(snapshot, frameFile, quality, useFastDefault);
                        slotTransferred = true;
                    } else {
                        lastFrameFuture = CompletableFuture.completedFuture(null);
                    }
                    lastSceneFrame = sceneFrame;
                    lastFrameFile = frameFile;
                } finally {
                    if (!slotTransferred) {
                        releaseUnusedSlot();
                    }
                }
            }
            if (firstFrame == null) {
                firstFrame = frameFile;
            }
        }
        awaitAll();
        return firstFrame;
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
            markAborted(new InterruptedIOException("Media frame export interrupted while waiting for encode slot"));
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

    /**
     * Submits a captured frame snapshot for off-EDT PNG encoding and disk writing, transferring
     * ownership of the caller's acquired slot permit to the submitted task.
     *
     * @param snapshot immutable captured frame snapshot
     * @param targetFile destination PNG file
     * @param quality compression quality hint in {@code [1, 100]}
     * @param useFastDefault {@code true} to prefer {@link FastPngEncoder}
     * @return completion future for this frame write
     */
    public CompletableFuture<Void> submitFrame(
            final FrameSnapshot snapshot, final Path targetFile, final int quality, final boolean useFastDefault) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(targetFile, "targetFile");
        final CompletableFuture<Void> completion = new CompletableFuture<>();
        synchronized (pendingTasks) {
            if (aborted.get()) {
                inFlightPermits.release();
                completion.cancel(true);
                return completion;
            }
            pendingTasks.add(completion);
        }
        final Runnable task = () -> {
            if (!drain.tryEnter()) {
                inFlightPermits.release();
                completion.cancel(true);
                Thread.interrupted();
                return;
            }
            try {
                if (aborted.get() || Thread.currentThread().isInterrupted()) {
                    completion.cancel(true);
                    return;
                }
                encoder.encode(snapshot, targetFile, quality, useFastDefault, singleFrameBatch);
                completion.complete(null);
            } catch (final Throwable failure) {
                // @containment-exempt: record failure and cancel sibling tasks before rethrowing fatal
                recordFailureAndAbort(failure);
                completion.completeExceptionally(failure);
                FatalErrors.rethrowIfFatal(failure);
            } finally {
                Thread.interrupted();
                inFlightPermits.release();
                drain.exit();
            }
        };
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
                inFlightPermits.release();
                recordFailureAndAbort(saturated);
                completion.completeExceptionally(saturated);
                return completion;
            }
            task.run();
        }
        return completion;
    }

    /**
     * Schedules an event-driven off-EDT copy from {@code sourceFile} to {@code targetFile} once
     * {@code sourceFuture} completes normally.
     *
     * @param sourceFuture completion future of the source frame write
     * @param sourceFile path of the source PNG frame
     * @param targetFile destination path for the duplicate frame
     * @return completion future for the duplicate copy
     */
    public CompletableFuture<Void> submitDuplicateCopy(
            final CompletableFuture<Void> sourceFuture, final Path sourceFile, final Path targetFile) {
        Objects.requireNonNull(sourceFuture, "sourceFuture");
        Objects.requireNonNull(sourceFile, "sourceFile");
        Objects.requireNonNull(targetFile, "targetFile");
        if (aborted.get()) {
            final CompletableFuture<Void> cancelled = new CompletableFuture<>();
            cancelled.cancel(true);
            return cancelled;
        }
        final Runnable copyAction = () -> {
            if (!drain.tryEnter()) {
                Thread.interrupted();
                throw new CancellationException("Duplicate frame copy cancelled after pipeline abort");
            }
            try {
                if (aborted.get() || Thread.currentThread().isInterrupted()) {
                    throw new CancellationException("Duplicate frame copy cancelled");
                }
                Files.copy(sourceFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                recordFailureAndAbort(ex);
                throw new UncheckedIOException(ex);
            } catch (final Throwable failure) {
                // @containment-exempt: record failure and abort siblings before rethrowing fatal
                if (!(failure instanceof CancellationException)) {
                    recordFailureAndAbort(failure);
                }
                FatalErrors.rethrowIfFatal(failure);
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new CompletionException(failure);
            } finally {
                Thread.interrupted();
                drain.exit();
            }
        };
        final CompletableFuture<Void> copyFuture = sourceFuture.thenRunAsync(copyAction, runnable -> {
            try {
                final Future<?> submitted = executor.submit(runnable);
                synchronized (submittedPoolTasks) {
                    submittedPoolTasks.add(submitted);
                }
                if (aborted.get()) {
                    submitted.cancel(true);
                }
            } catch (final RejectedExecutionException saturated) {
                if (SwingUtilities.isEventDispatchThread()) {
                    throw saturated;
                }
                runnable.run();
            }
        });
        synchronized (pendingTasks) {
            if (aborted.get()) {
                copyFuture.cancel(true);
                return copyFuture;
            }
            pendingTasks.add(copyFuture);
        }
        return copyFuture;
    }

    /**
     * Waits (event-driven via {@link CompletableFuture#join()}) for all submitted frame encodes and
     * duplicate frame copies to finish, propagating the first failure if any task failed.
     *
     * @throws IOException if any submitted encode or copy task failed
     */
    public void awaitAll() throws IOException {
        final List<CompletableFuture<Void>> tasks;
        synchronized (pendingTasks) {
            tasks = List.copyOf(pendingTasks);
        }
        for (final CompletableFuture<Void> task : tasks) {
            try {
                task.join();
            } catch (CompletionException wrapped) {
                final Throwable root = firstFailure.get();
                throw unwrapFailure(root != null ? root : wrapped.getCause());
            } catch (CancellationException cancelled) {
                final Throwable root = firstFailure.get();
                throw unwrapFailure(root != null ? root : cancelled);
            }
        }
        rethrowIfFailed();
    }

    /**
     * Aborts pending tasks and waits until every active worker has exited so open file handles are
     * guaranteed closed before temporary directory cleanup.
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
            // Unblock any producer waiting in acquireSlot() when queued tasks are cancelled before running.
            inFlightPermits.release(maxInFlightSlots);
            cancelAllSubmitted();
        }
    }

    private void cancelAllSubmitted() {
        final List<CompletableFuture<Void>> completions;
        synchronized (pendingTasks) {
            completions = List.copyOf(pendingTasks);
        }
        for (final CompletableFuture<Void> future : completions) {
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
            throw new IOException("Media frame export pipeline aborted");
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
        return new IOException("Media frame export failed", failure);
    }

    /**
     * Encodes {@code snapshot} to {@code targetFile} off the EDT using {@link FastPngEncoder} for
     * supported default-quality layouts and a thread-local {@link ImageWriter} otherwise.
     *
     * @param snapshot immutable captured frame snapshot
     * @param targetFile destination PNG file
     * @param quality compression quality hint in {@code [1, 100]}
     * @param useFastDefault {@code true} to prefer {@link FastPngEncoder}
     * @param singleFrame {@code true} when exporting a single frame
     * @throws IOException if encoding or disk writing fails
     */
    public static void encodeSnapshotToFile(
            final FrameSnapshot snapshot,
            final Path targetFile,
            final int quality,
            final boolean useFastDefault,
            final boolean singleFrame)
            throws IOException {
        if (snapshot instanceof IntArgbSnapshot argb) {
            if (useFastDefault) {
                try (OutputStream out =
                        new BufferedOutputStream(Files.newOutputStream(targetFile), FILE_BUFFER_BYTES)) {
                    if (singleFrame) {
                        FastPngEncoder.encodeArgbToStream(argb.pixels(), argb.width(), argb.height(), out);
                    } else if (!FastPngEncoder.encodeArgbToStreamSequential(
                            argb.pixels(), argb.width(), argb.height(), out, true)) {
                        throw new InterruptedIOException("PNG frame encoding cancelled: " + targetFile);
                    }
                    out.flush();
                }
                return;
            }
            writePngWithThreadLocalWriter(argb.asBufferedImage(), targetFile, quality);
            return;
        }
        if (snapshot instanceof BufferedImageSnapshot buffered) {
            if (useFastDefault && buffered.fastLosslessSupported()) {
                if (singleFrame) {
                    try (OutputStream out =
                            new BufferedOutputStream(Files.newOutputStream(targetFile), FILE_BUFFER_BYTES)) {
                        if (FastPngEncoder.writeLosslessIfSupported(buffered.image(), out)) {
                            out.flush();
                            return;
                        }
                    }
                } else {
                    final byte[] encoded = FastPngEncoder.encodeLosslessSequentialIfSupported(buffered.image());
                    if (encoded != null) {
                        Files.write(targetFile, encoded);
                        return;
                    }
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("PNG frame encoding cancelled: " + targetFile);
                    }
                }
            }
            writePngWithThreadLocalWriter(buffered.image(), targetFile, quality);
        }
    }

    /**
     * Writes {@code image} as lossless PNG using a worker-thread-local {@link ImageWriter} with the
     * requested {@code quality} in {@code [1, 100]}.
     *
     * @param image source buffered image
     * @param frameFile destination PNG path
     * @param quality compression quality in {@code [1, 100]}
     * @throws IOException if writing fails
     */
    public static void writePngWithThreadLocalWriter(final BufferedImage image, final Path frameFile, final int quality)
            throws IOException {
        ImageWriter writer = THREAD_LOCAL_PNG_WRITER.get();
        if (writer == null) {
            final Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(PNG_FORMAT_NAME);
            if (!writers.hasNext()) {
                throw new IllegalStateException("No PNG ImageWriter available");
            }
            writer = writers.next();
            THREAD_LOCAL_PNG_WRITER.set(writer);
        }
        boolean broken = false;
        try {
            final ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                final float compressionQuality = Math.max(
                        IMAGEIO_MIN_COMPRESSION_QUALITY,
                        Math.min(
                                IMAGEIO_MAX_COMPRESSION_QUALITY,
                                (PNG_QUALITY_MAX - quality) / (float) (PNG_QUALITY_MAX - PNG_QUALITY_MIN)));
                param.setCompressionQuality(compressionQuality);
            }
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(frameFile.toFile())) {
                if (ios == null) {
                    throw new IOException("Could not open PNG output stream for " + frameFile);
                }
                writer.setOutput(ios);
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.setOutput(null);
            }
        } catch (IOException | RuntimeException failure) {
            broken = true;
            throw failure;
        } finally {
            if (broken) {
                THREAD_LOCAL_PNG_WRITER.remove();
                try {
                    writer.dispose();
                } catch (RuntimeException ignored) {
                    // best-effort writer cleanup on error
                }
            }
        }
    }

    /**
     * Best-effort anchor copy from {@code firstFrame} to {@code target} after all PNG sequence
     * frames have been flushed off the EDT.
     *
     * @param firstFrame first written sequence frame path, or {@code null}
     * @param target requested anchor file path
     */
    public static void copyAnchorFrameQuietly(final Path firstFrame, final Path target) {
        if (!Files.isDirectory(target)
                && firstFrame != null
                && Files.exists(firstFrame)
                && !firstFrame.equals(target)) {
            try {
                Files.copy(firstFrame, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // Sequence files were written to the target directory; best-effort anchor copy.
            }
        }
    }

    /**
     * Best-effort recursive deletion of a temporary staging directory.
     *
     * @param directory directory to delete
     */
    public static void deleteDirectoryQuietly(final Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // best-effort temp cleanup
        }
    }

    /** Event-driven quiescence barrier (lock + condition, zero polling) for active worker tasks. */
    private static final class WorkerDrain {
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition quiescent = lock.newCondition();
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
                if (activeWorkers == 0) {
                    quiescent.signalAll();
                }
            } finally {
                lock.unlock();
            }
        }

        void markAborted() {
            lock.lock();
            try {
                aborted = true;
            } finally {
                lock.unlock();
            }
        }

        void awaitQuiescence() {
            boolean interrupted = false;
            lock.lock();
            try {
                while (activeWorkers > 0) {
                    try {
                        quiescent.await();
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
