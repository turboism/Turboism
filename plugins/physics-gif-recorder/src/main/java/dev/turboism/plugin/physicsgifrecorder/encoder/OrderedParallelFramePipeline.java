package dev.turboism.plugin.physicsgifrecorder.encoder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared bounded, order-preserving parallel preprocessing pipeline for multi-frame export.
 *
 * <p>Executes per-frame decoding, resampling, compositing, or compression concurrently across a
 * bounded daemon worker pool while keeping at most a fixed sliding window of frames in flight, and
 * delivers every prepared result strictly in ascending frame-index order to the single-threaded
 * writer/consumer.</p>
 */
final class OrderedParallelFramePipeline {

    private static final int MAX_WORKERS = 8;
    private static final int MAX_WINDOW_SIZE = 12;
    private static final long SHUTDOWN_AWAIT_SECONDS = 5L;

    private OrderedParallelFramePipeline() {}

    @FunctionalInterface
    interface FrameTransform<T> {
        T apply(int index, Path framePath) throws IOException;
    }

    @FunctionalInterface
    interface FrameConsumer<T> {
        void accept(int index, T prepared) throws IOException, InterruptedException;
    }

    /**
     * Transforms every frame path in {@code frames} using a bounded sliding window and passes each
     * result to {@code consumer} strictly in ascending index order ({@code 0 .. frames.size() - 1}).
     *
     * @param frames ordered staged frame paths, never {@code null}
     * @param transform stateless per-frame worker function, never {@code null}
     * @param consumer single-threaded ordered sink invoked on the calling thread, never {@code null}
     * @param <T> prepared frame payload type
     * @throws IOException when any transform or consumer call fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    static <T> void processInOrder(
            final List<Path> frames, final FrameTransform<T> transform, final FrameConsumer<T> consumer)
            throws IOException, InterruptedException {
        Objects.requireNonNull(frames, "frames");
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(consumer, "consumer");
        final int frameCount = frames.size();
        if (frameCount == 0) {
            return;
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        final int workerCount = defaultWorkerCount(frameCount);
        if (workerCount <= 1) {
            for (int index = 0; index < frameCount; index++) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
                final T prepared = transform.apply(index, frames.get(index));
                consumer.accept(index, prepared);
            }
            return;
        }
        final int windowSize = defaultWindowSize(frameCount, workerCount);
        processInOrder(frames, transform, consumer, workerCount, windowSize);
    }

    static <T> void processInOrder(
            final List<Path> frames,
            final FrameTransform<T> transform,
            final FrameConsumer<T> consumer,
            final int workerCount,
            final int windowSize)
            throws IOException, InterruptedException {
        final int frameCount = frames.size();
        if (frameCount == 0) {
            return;
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        final int boundedWorkers = Math.max(1, Math.min(workerCount, frameCount));
        final int boundedWindow = Math.max(1, Math.min(windowSize, frameCount));
        final AtomicInteger threadNumber = new AtomicInteger();
        final ExecutorService executor = Executors.newFixedThreadPool(boundedWorkers, runnable -> {
            final Thread thread =
                    new Thread(runnable, "turboism-physics-export-worker-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        final Deque<Future<T>> inFlight = new ArrayDeque<>(boundedWindow);
        try {
            int nextSubmit = 0;
            while (nextSubmit < frameCount && inFlight.size() < boundedWindow) {
                final int frameIndex = nextSubmit++;
                final Path framePath = frames.get(frameIndex);
                inFlight.addLast(executor.submit(() -> transform.apply(frameIndex, framePath)));
            }
            int nextConsume = 0;
            while (!inFlight.isEmpty()) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
                final Future<T> head = inFlight.removeFirst();
                final T prepared = awaitResult(head);
                if (nextSubmit < frameCount) {
                    final int frameIndex = nextSubmit++;
                    final Path framePath = frames.get(frameIndex);
                    inFlight.addLast(executor.submit(() -> transform.apply(frameIndex, framePath)));
                }
                consumer.accept(nextConsume++, prepared);
            }
        } finally {
            for (Future<T> pending : inFlight) {
                pending.cancel(true);
            }
            executor.shutdownNow();
            awaitTerminationPreservingInterrupt(executor);
        }
    }

    static int defaultWorkerCount(final int frameCount) {
        return Math.max(
                1,
                Math.min(MAX_WORKERS, Math.min(frameCount, Runtime.getRuntime().availableProcessors())));
    }

    static int defaultWindowSize(final int frameCount, final int workerCount) {
        return Math.min(frameCount, Math.min(MAX_WINDOW_SIZE, Math.max(workerCount, workerCount * 2)));
    }

    private static <T> T awaitResult(final Future<T> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException execution) {
            final Throwable cause = execution.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException("Parallel frame preprocessing failed", cause);
        }
    }

    private static void awaitTerminationPreservingInterrupt(final ExecutorService executor) {
        final boolean wasInterrupted = Thread.interrupted();
        boolean interruptedDuringWait = false;
        try {
            if (!executor.awaitTermination(SHUTDOWN_AWAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            interruptedDuringWait = true;
            executor.shutdownNow();
            try {
                executor.awaitTermination(1L, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // Restore interrupt status below.
            }
        } finally {
            if (wasInterrupted || interruptedDuringWait) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
