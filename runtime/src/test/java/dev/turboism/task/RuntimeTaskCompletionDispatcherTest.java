package dev.turboism.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginExecutorSet;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class RuntimeTaskCompletionDispatcherTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-08T00:00:00Z"), ZoneOffset.UTC);
    private static final String PLUGIN_ID = "dev.turboism.plugin.completion.test";

    @Test
    void backpressureDrainsWaitersInFifoOrderOnSlotReleaseWithoutStarvationOrDeadlock() throws Exception {
        final RuntimeScheduler runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(), new PluginWorkExecutorRegistry(500L, 1, 1, event -> {}, CLOCK), e -> {});
        final RuntimeTaskCompletionDispatcher dispatcher =
                new RuntimeTaskCompletionDispatcher(PLUGIN_ID, runtimeScheduler, new CleanupEvidenceCollector());
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final List<Integer> executedOrder = new CopyOnWriteArrayList<>();
        final int totalAfterFirst = 24;

        try {
            // Saturate the single-worker, 1-slot completion lane (1 running + 1 queued) and spill
            // additional completions into the dispatcher's event-driven wait queue.
            dispatcher.dispatchTaskHandleSettlement(() -> {
                firstStarted.countDown();
                await(releaseFirst);
                executedOrder.add(0);
            });
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));

            for (int index = 1; index <= totalAfterFirst; index++) {
                final int id = index;
                dispatcher.dispatchPluginContinuation(() -> executedOrder.add(id));
            }

            releaseFirst.countDown();
            dispatcher.closeAndAwaitQuiescence();

            assertEquals(0, dispatcher.pendingCount());
            assertEquals(totalAfterFirst + 1, executedOrder.size());
            for (int index = 0; index <= totalAfterFirst; index++) {
                assertEquals(index, executedOrder.get(index), "FIFO order broken: " + executedOrder);
            }
        } finally {
            releaseFirst.countDown();
            runtimeScheduler.shutdown();
        }
    }

    @Test
    void closingCompletionLaneFailsQueuedWaitersImmediatelyAndWakesQuiescenceMonitor() throws Exception {
        final RuntimeScheduler runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(), new PluginWorkExecutorRegistry(500L, 1, 1, event -> {}, CLOCK), e -> {});
        final PluginExecutorSet executorSet = runtimeScheduler.claimPluginExecutors(PLUGIN_ID);
        final RuntimeTaskCompletionDispatcher dispatcher =
                new RuntimeTaskCompletionDispatcher(PLUGIN_ID, runtimeScheduler, new CleanupEvidenceCollector());
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);

        try {
            dispatcher.dispatchTaskHandleSettlement(() -> {
                firstStarted.countDown();
                await(releaseFirst);
            });
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));

            // Fill the 1-slot completion queue and spill a third item into the wait queue.
            dispatcher.dispatchPluginContinuation(() -> {});
            dispatcher.dispatchPluginContinuation(() -> {});

            final CountDownLatch quiesceEntered = new CountDownLatch(1);
            final CountDownLatch quiesceFailed = new CountDownLatch(1);
            final Thread waiter = new Thread(
                    () -> {
                        quiesceEntered.countDown();
                        assertThrows(
                                IllegalStateException.class, () -> dispatcher.awaitQuiescence(Duration.ofSeconds(5)));
                        quiesceFailed.countDown();
                    },
                    "quiescence-waiter");
            waiter.start();
            assertTrue(quiesceEntered.await(2, TimeUnit.SECONDS));

            // Discard the plugin executor set while waiters are queued; quiescence must fail
            // immediately via the closure event rather than timing out after 5 seconds.
            runtimeScheduler.discardPluginExecutors(PLUGIN_ID, executorSet);
            assertTrue(quiesceFailed.await(2, TimeUnit.SECONDS));
        } finally {
            releaseFirst.countDown();
            runtimeScheduler.shutdown();
        }
    }

    @Test
    void boundedWaitQueueOverflowFailsDispatchImmediately() throws Exception {
        final RuntimeScheduler runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(), new PluginWorkExecutorRegistry(500L, 1, 1, event -> {}, CLOCK), e -> {});
        final RuntimeTaskCompletionDispatcher dispatcher =
                new RuntimeTaskCompletionDispatcher(PLUGIN_ID, runtimeScheduler, new CleanupEvidenceCollector(), 2);
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final AtomicInteger ran = new AtomicInteger();

        try {
            dispatcher.dispatchTaskHandleSettlement(() -> {
                firstStarted.countDown();
                await(releaseFirst);
                ran.incrementAndGet();
            });
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));

            // 1 queued in completionPool, 2 in bounded waitQueue, 3rd waiter overflows.
            dispatcher.dispatchPluginContinuation(ran::incrementAndGet);
            dispatcher.dispatchPluginContinuation(ran::incrementAndGet);
            dispatcher.dispatchPluginContinuation(ran::incrementAndGet);
            dispatcher.dispatchPluginContinuation(ran::incrementAndGet);

            assertThrows(IllegalStateException.class, () -> dispatcher.awaitQuiescence(Duration.ofSeconds(2)));
        } finally {
            releaseFirst.countDown();
            runtimeScheduler.shutdown();
        }
    }

    private static void await(final CountDownLatch latch) {
        try {
            assertTrue(latch.await(2, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }
}
