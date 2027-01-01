package dev.turboism.update.download;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Bounded work-stealing queue runner that coordinates caller-owned executor helpers without
 * creating threads or global pools.
 */
public final class QueuedTransferRunner {
    /** Maximum concurrent transfers permitted per download session. */
    public static final int MAX_CONCURRENT_TRANSFERS = 4;

    /** Action executed for each queued transfer item. */
    @FunctionalInterface
    public interface TaskAction<T> {
        /**
         * Processes a single queued item.
         *
         * @param item queued work item
         * @throws IOException on transfer I/O error
         * @throws InterruptedException if interrupted
         */
        void run(T item) throws IOException, InterruptedException;
    }

    private record ChildHandle(Future<?> future, AtomicBoolean started, AtomicBoolean released, CountDownLatch done) {}

    private QueuedTransferRunner() {}

    /**
     * Derives the bounded transfer concurrency from a caller-owned executor.
     *
     * @param executor caller-owned I/O executor
     * @return transfer concurrency in {@code [1, MAX_CONCURRENT_TRANSFERS]}
     */
    public static int transferConcurrency(final ExecutorService executor) {
        if (executor instanceof ThreadPoolExecutor pool) {
            return Math.max(1, Math.min(MAX_CONCURRENT_TRANSFERS, pool.getMaximumPoolSize()));
        }
        return 1;
    }

    /**
     * Drains {@code queue} on the calling thread plus up to {@code maxHelpers} helper tasks from {@code io}.
     *
     * @param queue concurrent work queue
     * @param maxHelpers maximum helper tasks to borrow
     * @param helperSlots semaphore limiting concurrent helper tasks
     * @param io caller-owned executor
     * @param isCancelled supplier indicating whether the parent operation has been cancelled
     * @param activeCheck cancellation/shutdown check run before each item
     * @param registerChild registers a submitted helper future for cancellation propagation
     * @param unregisterChild unregisters a completed helper future
     * @param action per-item transfer action
     * @param <T> queue item type
     * @throws IOException if any task throws an {@link IOException}
     * @throws InterruptedException if any task throws an {@link InterruptedException}
     */
    public static <T> void runQueuedTasks(
            final ConcurrentLinkedQueue<T> queue,
            final int maxHelpers,
            final Semaphore helperSlots,
            final ExecutorService io,
            final BooleanSupplier isCancelled,
            final Runnable activeCheck,
            final Consumer<Future<?>> registerChild,
            final Consumer<Future<?>> unregisterChild,
            final TaskAction<T> action)
            throws IOException, InterruptedException {
        final AtomicBoolean failed = new AtomicBoolean();
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final List<ChildHandle> submitted = new ArrayList<>();
        final Runnable workerLoop = () -> {
            try {
                while (!failed.get()) {
                    activeCheck.run();
                    final T item = queue.poll();
                    if (item == null) {
                        return;
                    }
                    action.run(item);
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (firstFailure.compareAndSet(null, failure)) {
                    failed.set(true);
                }
            }
        };
        try {
            for (int i = 0; i < maxHelpers; i++) {
                if (!helperSlots.tryAcquire()) {
                    break;
                }
                final AtomicBoolean started = new AtomicBoolean();
                final AtomicBoolean released = new AtomicBoolean();
                final CountDownLatch done = new CountDownLatch(1);
                boolean handedOff = false;
                try {
                    final Future<?> child = io.submit(() -> {
                        if (!started.compareAndSet(false, true)) {
                            return;
                        }
                        try {
                            workerLoop.run();
                        } finally {
                            done.countDown();
                            if (released.compareAndSet(false, true)) {
                                helperSlots.release();
                            }
                        }
                    });
                    handedOff = true;
                    registerChild.accept(child);
                    submitted.add(new ChildHandle(child, started, released, done));
                } catch (RejectedExecutionException ignored) {
                    break;
                } finally {
                    if (!handedOff && released.compareAndSet(false, true)) {
                        helperSlots.release();
                    }
                }
            }
            workerLoop.run();
        } finally {
            final boolean aborting = failed.get() || isCancelled.getAsBoolean();
            for (final ChildHandle handle : submitted) {
                if (aborting) {
                    handle.future().cancel(true);
                } else if (queue.isEmpty()) {
                    handle.future().cancel(false);
                }
            }
            joinChildWorkers(submitted, helperSlots, unregisterChild);
        }
        final Throwable failure = firstFailure.get();
        if (failure != null) {
            rethrowTransferFailure(failure);
        }
    }

    private static void joinChildWorkers(
            final List<ChildHandle> handles,
            final Semaphore helperSlots,
            final Consumer<Future<?>> unregisterChild) {
        boolean interrupted = false;
        for (final ChildHandle handle : handles) {
            try {
                while (true) {
                    try {
                        handle.future().get();
                        break;
                    } catch (InterruptedException e) {
                        interrupted = true;
                    } catch (ExecutionException | CancellationException ignored) {
                        break;
                    }
                }
                if (!handle.started().compareAndSet(false, true)) {
                    while (true) {
                        try {
                            handle.done().await();
                            break;
                        } catch (InterruptedException e) {
                            interrupted = true;
                        }
                    }
                }
            } finally {
                if (handle.released().compareAndSet(false, true)) {
                    helperSlots.release();
                }
                unregisterChild.accept(handle.future());
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void rethrowTransferFailure(final Throwable failure) throws IOException, InterruptedException {
        if (failure instanceof IOException ioFailure) {
            throw ioFailure;
        }
        if (failure instanceof InterruptedException interruptedFailure) {
            throw interruptedFailure;
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error errorFailure) {
            throw errorFailure;
        }
        throw new IOException("Transfer failed", failure);
    }
}
