package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Runs bounded parallel frame preparation while preserving input order, progress callbacks, and
 * cancellation semantics.
 */
final class ParallelFramePreparation {
    private static final int MAX_WORKERS = 6;
    private static final int HEAP_SHARES_PER_WORKER = 6;
    private static final int FIRST = 0;
    private static final int STEP = 1;

    @FunctionalInterface
    interface IndexedTask<T> {
        T prepare(int index) throws IOException;
    }

    @FunctionalInterface
    interface UncheckedIndexedTask<T> {
        T prepare(int index);
    }

    private ParallelFramePreparation() {}

    static int computeConcurrency(final int itemCount) {
        final Runtime runtime = Runtime.getRuntime();
        final long headroom = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        final int memoryLimit =
                (int) (headroom / AuthorizedImageContent.MAX_BOUNDED_RGBA_BYTES / HEAP_SHARES_PER_WORKER);
        final int cpuLimit = Math.min(MAX_WORKERS, runtime.availableProcessors() - STEP);
        return Math.max(STEP, Math.min(itemCount, Math.min(cpuLimit, memoryLimit)));
    }

    static <T> List<T> run(
            final int count,
            final String threadName,
            final BooleanSupplier cancelled,
            final IntConsumer progress,
            final IndexedTask<T> task)
            throws IOException {
        if (count <= 0) {
            return List.of();
        }
        final int concurrency = computeConcurrency(count);
        final var workers = Executors.newFixedThreadPool(concurrency, runnable -> {
            final Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
        try {
            final var tasks = new OrderedTasks<T>(workers);
            final var results = new ArrayList<T>(count);
            int next = FIRST;
            while (results.size() < count) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                while (next < count && tasks.size() < concurrency) {
                    final int index = next++;
                    tasks.submit(() -> {
                        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                            throw new CancellationException();
                        }
                        return task.prepare(index);
                    });
                }
                results.add(tasks.take());
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                progress.accept(results.size());
            }
            return List.copyOf(results);
        } finally {
            workers.shutdownNow();
        }
    }

    static <T> List<T> runUnchecked(
            final int count,
            final String threadName,
            final BooleanSupplier cancelled,
            final IntConsumer progress,
            final UncheckedIndexedTask<T> task) {
        try {
            return run(count, threadName, cancelled, progress, task::prepare);
        } catch (IOException unexpected) {
            throw new IllegalStateException("Unexpected I/O failure during frame preparation", unexpected);
        }
    }
}
