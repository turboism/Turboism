package dev.turboism.adapter.cubism.optimization.atlas.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class AtlasPageSchedulerTest {

    @Test
    void serialRunsEveryPageInListOrder() {
        final List<String> order = new ArrayList<>();
        final List<Runnable> pages = List.of(() -> order.add("a"), () -> order.add("b"), () -> order.add("c"));
        AtlasPageScheduler.serial().runPages(pages);
        assertEquals(List.of("a", "b", "c"), order);
    }

    @Test
    void serialPropagatesFailureAndStops() {
        final List<String> order = new ArrayList<>();
        final IllegalStateException boom = new IllegalStateException("page failed");
        final List<Runnable> pages = List.of(
                () -> order.add("a"),
                () -> {
                    throw boom;
                },
                () -> order.add("c"));
        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> AtlasPageScheduler.serial().runPages(pages));
        assertEquals(boom, thrown);
        assertEquals(List.of("a"), order);
    }

    @Test
    void forPolicySelectsExpectedScheduler() {
        assertInstanceOf(
                SerialAtlasPageScheduler.class, AtlasPageScheduler.forPolicy(AtlasPageScheduler.Policy.SERIAL));
        assertInstanceOf(
                ParallelAtlasPageScheduler.class,
                AtlasPageScheduler.forPolicy(AtlasPageScheduler.Policy.PARALLEL_UNIFORM));
    }

    @Test
    void parallelRunsAllPagesConcurrentlyAndHandlesDegenerateInputs() {
        AtlasPageScheduler.parallel().runPages(null);
        AtlasPageScheduler.parallel().runPages(List.of());

        final Thread caller = Thread.currentThread();
        final Thread[] singleThread = new Thread[1];
        AtlasPageScheduler.parallel().runPages(List.of(() -> singleThread[0] = Thread.currentThread()));
        assertEquals(caller, singleThread[0]);

        final int pageCount = 4;
        final CountDownLatch entered = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger completed = new AtomicInteger();
        final ExecutorService pool = Executors.newFixedThreadPool(pageCount);
        try {
            final ParallelAtlasPageScheduler scheduler = new ParallelAtlasPageScheduler(pool);
            final List<Runnable> pages = new ArrayList<>(pageCount);
            for (int i = 0; i < pageCount; i++) {
                pages.add(() -> {
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    completed.incrementAndGet();
                });
            }
            final Thread coordinator = new Thread(() -> scheduler.runPages(pages));
            coordinator.start();
            assertTrue(awaitLatch(entered, 5, TimeUnit.SECONDS), "At least two page tasks should run concurrently");
            release.countDown();
            coordinator.join(TimeUnit.SECONDS.toMillis(5));
            assertEquals(pageCount, completed.get());
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelPropagatesFirstFailure() {
        final IllegalStateException boom = new IllegalStateException("worker boom");
        final List<Integer> ok = Collections.synchronizedList(new ArrayList<>());
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final ParallelAtlasPageScheduler scheduler = new ParallelAtlasPageScheduler(pool);
            final List<Runnable> pages = List.of(
                    () -> ok.add(0),
                    () -> {
                        throw boom;
                    },
                    () -> ok.add(2));
            final IllegalStateException thrown =
                    assertThrows(IllegalStateException.class, () -> scheduler.runPages(pages));
            assertEquals(boom, thrown);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cancelledSiblingDoesNotMaskFirstFailure() {
        final IllegalStateException boom = new IllegalStateException("worker boom");
        final CompletableFuture<Void> failed = new CompletableFuture<>();
        failed.completeExceptionally(boom);
        final CompletableFuture<Void> cancelled = new CompletableFuture<>();
        cancelled.cancel(false);
        final ParallelAtlasPageScheduler scheduler =
                new ParallelAtlasPageScheduler(new ReplayExecutor(failed, cancelled));
        final IllegalStateException thrown =
                assertThrows(IllegalStateException.class, () -> scheduler.runPages(List.of(() -> {}, () -> {})));
        assertEquals(boom, thrown);
    }

    /** Replays prepared futures so a cancelled sibling is reachable without thread timing. */
    private static final class ReplayExecutor extends AbstractExecutorService {

        private final Deque<Future<?>> futures;

        ReplayExecutor(final Future<?>... futures) {
            this.futures = new ArrayDeque<>(List.of(futures));
        }

        @Override
        public Future<?> submit(final Runnable task) {
            return futures.remove();
        }

        @Override
        public void execute(final Runnable command) {
            throw new UnsupportedOperationException("ReplayExecutor only supports submit");
        }

        @Override
        public void shutdown() {}

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) {
            return true;
        }
    }

    private static boolean awaitLatch(final CountDownLatch latch, final long timeout, final TimeUnit unit) {
        try {
            return latch.await(timeout, unit);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Test
    void uniformHeuristicAdmitsEvenlySizedTiles() {
        assertTrue(AtlasPageScheduler.uniformTileAreas(new long[] {100, 110, 95, 105}, 4.0));
    }

    @Test
    void uniformHeuristicRejectsSingleDominatingTile() {
        // mean≈3417, tolerance 4 → bound 13667; the 20000px tile dominates and is rejected.
        assertFalse(AtlasPageScheduler.uniformTileAreas(new long[] {100, 100, 100, 100, 100, 20_000}, 4.0));
    }

    @Test
    void uniformHeuristicRejectsDegenerateInput() {
        assertFalse(AtlasPageScheduler.uniformTileAreas(new long[0], 4.0));
        assertFalse(AtlasPageScheduler.uniformTileAreas(null, 4.0));
        assertFalse(AtlasPageScheduler.uniformTileAreas(new long[] {0, 0}, 4.0));
    }

    @Test
    void parallelBatchSessionStreamsSubmissionsBeforeAwaitAndPropagatesFirstFailure() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final ParallelAtlasPageScheduler scheduler = new ParallelAtlasPageScheduler(pool);
            final AtlasPageScheduler.BatchSession batch = scheduler.openBatch();
            final CountDownLatch firstStarted = new CountDownLatch(1);
            final CountDownLatch allowFirstFinish = new CountDownLatch(1);
            final AtomicInteger completed = new AtomicInteger();

            batch.submit(() -> {
                firstStarted.countDown();
                assertTrue(awaitLatch(allowFirstFinish, 5, TimeUnit.SECONDS));
                completed.incrementAndGet();
            });
            assertTrue(
                    awaitLatch(firstStarted, 5, TimeUnit.SECONDS),
                    "First submitted task must start on worker before subsequent tasks are submitted");
            batch.submit(completed::incrementAndGet);
            allowFirstFinish.countDown();
            batch.awaitAll();
            assertEquals(2, completed.get());

            // Failure propagation and cancellation of queued siblings.
            final IllegalStateException boom = new IllegalStateException("batch boom");
            final AtlasPageScheduler.BatchSession failingBatch = scheduler.openBatch();
            failingBatch.submit(() -> {
                throw boom;
            });
            failingBatch.submit(() -> {});
            final IllegalStateException thrown = assertThrows(IllegalStateException.class, failingBatch::awaitAll);
            assertEquals(boom, thrown);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void parallelBatchSessionCancelAllCancelsQueuedTasksAndSerialBatchRunsInline() throws Exception {
        final ExecutorService singleWorker = Executors.newFixedThreadPool(1);
        try {
            final ParallelAtlasPageScheduler scheduler = new ParallelAtlasPageScheduler(singleWorker);
            final AtlasPageScheduler.BatchSession batch = scheduler.openBatch();
            final CountDownLatch blockingStarted = new CountDownLatch(1);
            final CountDownLatch releaseBlocking = new CountDownLatch(1);
            final AtomicInteger secondRan = new AtomicInteger();

            batch.submit(() -> {
                blockingStarted.countDown();
                awaitLatch(releaseBlocking, 5, TimeUnit.SECONDS);
            });
            assertTrue(awaitLatch(blockingStarted, 5, TimeUnit.SECONDS));
            batch.submit(secondRan::incrementAndGet);
            batch.cancelAll();
            releaseBlocking.countDown();
            singleWorker.shutdown();
            assertTrue(singleWorker.awaitTermination(5, TimeUnit.SECONDS));
            assertEquals(0, secondRan.get(), "cancelAll must prevent queued tasks from starting");
        } finally {
            singleWorker.shutdownNow();
        }

        final List<String> serialOrder = new ArrayList<>();
        final AtlasPageScheduler.BatchSession serialBatch =
                AtlasPageScheduler.serial().openBatch();
        serialBatch.submit(() -> serialOrder.add("p0"));
        serialBatch.submit(() -> serialOrder.add("p1"));
        serialBatch.awaitAll();
        serialBatch.cancelAll();
        assertEquals(List.of("p0", "p1"), serialOrder);
    }
}
