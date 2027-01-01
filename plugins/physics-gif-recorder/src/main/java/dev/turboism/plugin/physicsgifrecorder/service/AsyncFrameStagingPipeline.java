package dev.turboism.plugin.physicsgifrecorder.service;

import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bounded asynchronous raw-frame staging pipeline.
 *
 * <p>Decouples the recording loop from lossless PNG encoding and disk I/O: the recording thread
 * validates dimensions and assigns sequential frame paths via {@link
 * FrameStagingDirectory#reserveFrameSlot(int, int)}, then hands each {@link PreviewRawFrame} to a
 * fixed-capacity {@link BlockingQueue}. A bounded pool of daemon workers encodes each raw frame
 * losslessly via {@link LosslessPngEncoder}, atomically enforces {@code maxStagingBytes}, and
 * writes the numbered PNG file to disk.</p>
 *
 * <p>Backpressure is enforced purely through blocking queue capacity (no timers or sleep-polling).
 * Calling {@link #drain()} deterministically flushes all queued frames and surfaces any background
 * worker failure before export begins. Calling {@link #close()} aborts pending work, interrupts all
 * workers, and awaits worker termination so the staging directory can be deleted safely without
 * racing against active writers.</p>
 */
final class AsyncFrameStagingPipeline implements AutoCloseable {

    private static final int MAX_WORKERS = 8;
    private static final int MIN_QUEUE_CAPACITY = 4;
    private static final int MAX_QUEUE_CAPACITY = 8;
    private static final long ABORT_AWAIT_SECONDS = 5L;
    private static final Object POISON = new Object();

    private final FrameStagingDirectory staging;
    private final int workerCount;
    private final BlockingQueue<Object> queue;
    private final ExecutorService executor;
    private final List<Future<?>> workerFutures;
    private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
    private final AtomicBoolean failed = new AtomicBoolean();
    private final AtomicBoolean aborted = new AtomicBoolean();
    private final AtomicBoolean drained = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    AsyncFrameStagingPipeline(final FrameStagingDirectory staging) {
        this(staging, defaultWorkerCount(), defaultQueueCapacity(defaultWorkerCount()));
    }

    AsyncFrameStagingPipeline(final FrameStagingDirectory staging, final int workerCount, final int queueCapacity) {
        this.staging = Objects.requireNonNull(staging, "staging");
        if (workerCount < 1) {
            throw new IllegalArgumentException("workerCount must be positive");
        }
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be positive");
        }
        this.workerCount = workerCount;
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        final AtomicInteger threadNumber = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(workerCount, runnable -> {
            final Thread thread =
                    new Thread(runnable, "turboism-physics-frame-stager-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        this.workerFutures = new ArrayList<>(workerCount);
        for (int index = 0; index < workerCount; index++) {
            workerFutures.add(executor.submit(this::runWorker));
        }
    }

    static int defaultWorkerCount() {
        return Math.max(1, Math.min(MAX_WORKERS, Runtime.getRuntime().availableProcessors()));
    }

    static int defaultQueueCapacity(final int workers) {
        return Math.max(MIN_QUEUE_CAPACITY, Math.min(MAX_QUEUE_CAPACITY, workers * 2));
    }

    /**
     * Validates frame dimensions, reserves the next ordered frame slot, and submits the raw frame
     * to the bounded staging queue.
     *
     * @param frame captured uncompressed raw frame, never {@code null}
     * @throws IOException when a background worker failed with an I/O or staging-limit error
     * @throws InterruptedException when the calling thread is interrupted while awaiting queue space
     */
    void enqueue(final PreviewRawFrame frame) throws IOException, InterruptedException {
        Objects.requireNonNull(frame, "frame");
        rethrowIfFailed();
        if (aborted.get() || closed.get()) {
            throw new InterruptedException("Frame staging pipeline is closed");
        }
        final Path framePath = staging.reserveFrameSlot(frame.width(), frame.height());
        queue.put(new PendingFrame(framePath, frame));
        rethrowIfFailed();
    }

    /**
     * Deterministically drains all queued frames, waits for every background worker to finish, and
     * propagates any failure recorded by a worker.
     *
     * @throws IOException when a background worker failed with an I/O or staging-limit error
     * @throws InterruptedException when interrupted while waiting for workers to drain
     */
    void drain() throws IOException, InterruptedException {
        if (!drained.compareAndSet(false, true)) {
            rethrowIfFailed();
            return;
        }
        rethrowIfFailed();
        for (int index = 0; index < workerCount; index++) {
            if (failed.get() || aborted.get()) {
                break;
            }
            queue.put(POISON);
        }
        for (Future<?> future : workerFutures) {
            try {
                future.get();
            } catch (CancellationException cancelled) {
                // Expected when a sibling worker failed or abort() interrupted the pool.
            } catch (ExecutionException execution) {
                recordFailure(execution.getCause() != null ? execution.getCause() : execution);
            }
        }
        executor.shutdown();
        rethrowIfFailed();
    }

    /**
     * Immediately cancels any pending work, interrupts background staging workers, and awaits pool
     * termination so the caller can safely delete the staging directory.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        aborted.set(true);
        queue.clear();
        executor.shutdownNow();
        boolean interrupted = false;
        try {
            if (!executor.awaitTermination(ABORT_AWAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException waitInterrupted) {
            interrupted = true;
            executor.shutdownNow();
            try {
                executor.awaitTermination(1L, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // Preserve interrupt status below.
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void runWorker() {
        try {
            while (!failed.get() && !aborted.get() && !Thread.currentThread().isInterrupted()) {
                final Object item = queue.take();
                if (item == POISON) {
                    return;
                }
                if (failed.get() || aborted.get() || Thread.currentThread().isInterrupted()) {
                    return;
                }
                final PendingFrame pending = (PendingFrame) item;
                encodeAndWrite(pending);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            if (!aborted.get() && !staging.isClosed()) {
                recordFailure(failure);
            }
            if (failure instanceof Error fatal) {
                throw fatal;
            }
        }
    }

    private void encodeAndWrite(final PendingFrame pending) throws IOException {
        final byte[] png = encodeRawFrameToPng(pending.frame());
        if (failed.get() || aborted.get() || Thread.currentThread().isInterrupted() || staging.isClosed()) {
            return;
        }
        staging.reserveBytes(png.length);
        if (failed.get() || aborted.get() || Thread.currentThread().isInterrupted() || staging.isClosed()) {
            return;
        }
        Files.write(pending.framePath(), png);
    }

    static byte[] encodeRawFrameToPng(final PreviewRawFrame frame) throws IOException {
        final int width = frame.width();
        final int height = frame.height();
        final int pixelCount = width * height;
        final byte[] pixels = frame.pixels();
        if (frame.format() == PreviewRawFrame.PixelFormat.RGBA) {
            final int[] argb = new int[pixelCount];
            int src = 0;
            for (int dst = 0; dst < pixelCount; dst++) {
                final int r = pixels[src++] & 0xFF;
                final int g = pixels[src++] & 0xFF;
                final int b = pixels[src++] & 0xFF;
                final int a = pixels[src++] & 0xFF;
                argb[dst] = (a << 24) | (r << 16) | (g << 8) | b;
            }
            return LosslessPngEncoder.encodeArgb(argb, width, height);
        }
        final int[] rgb = new int[pixelCount];
        int src = 0;
        for (int dst = 0; dst < pixelCount; dst++) {
            final int r = pixels[src++] & 0xFF;
            final int g = pixels[src++] & 0xFF;
            final int b = pixels[src++] & 0xFF;
            rgb[dst] = (r << 16) | (g << 8) | b;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(4096, pixelCount / 2));
        LosslessPngEncoder.writeRgb(rgb, width, height, out);
        return out.toByteArray();
    }

    private void recordFailure(final Throwable failure) {
        if (failure == null) {
            return;
        }
        firstFailure.compareAndSet(null, failure);
        failed.set(true);
        // Unblock any producer waiting in queue.put(...) and interrupt sibling workers waiting in queue.take().
        queue.clear();
        executor.shutdownNow();
    }

    private void rethrowIfFailed() throws IOException {
        final Throwable failure = firstFailure.get();
        if (failure == null) {
            return;
        }
        if (failure instanceof IOException io) {
            throw io;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IOException("Async frame staging failed", failure);
    }

    private record PendingFrame(Path framePath, PreviewRawFrame frame) {}
}
