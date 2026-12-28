package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class CoalescedEdtActionTest {

    @Test
    void edtTriggerRunsInlineAndCancelsPendingQueuedRun() throws Exception {
        final AtomicInteger runs = new AtomicInteger();
        final AtomicBoolean ranOnEdt = new AtomicBoolean();
        final CoalescedEdtAction action = new CoalescedEdtAction(() -> {
            ranOnEdt.set(SwingUtilities.isEventDispatchThread());
            runs.incrementAndGet();
        });

        final CountDownLatch edtEntered = new CountDownLatch(1);
        final CountDownLatch offEdtTriggered = new CountDownLatch(1);
        final AtomicInteger inlineCount = new AtomicInteger();

        SwingUtilities.invokeLater(() -> {
            edtEntered.countDown();
            try {
                assertTrue(offEdtTriggered.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            action.trigger();
            inlineCount.set(runs.get());
        });

        assertTrue(edtEntered.await(5, TimeUnit.SECONDS));
        action.trigger();
        offEdtTriggered.countDown();

        SwingUtilities.invokeAndWait(() -> {});
        assertTrue(ranOnEdt.get());
        assertEquals(1, inlineCount.get());
        assertEquals(1, runs.get());
    }

    @Test
    void concurrentOffEdtTriggersCoalesceIntoSingleEdtExecution() throws Exception {
        final AtomicInteger runs = new AtomicInteger();
        final AtomicBoolean ranOnEdt = new AtomicBoolean();
        final CoalescedEdtAction action = new CoalescedEdtAction(() -> {
            ranOnEdt.set(SwingUtilities.isEventDispatchThread());
            runs.incrementAndGet();
        });

        final CountDownLatch edtEntered = new CountDownLatch(1);
        final CountDownLatch releaseEdt = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            edtEntered.countDown();
            try {
                assertTrue(releaseEdt.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtEntered.await(5, TimeUnit.SECONDS));

        final int threads = 4;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final Future<?>[] futures = new Future<?>[threads];
            for (int t = 0; t < threads; t++) {
                futures[t] = pool.submit(() -> {
                    try {
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    for (int i = 0; i < 25; i++) {
                        action.trigger();
                    }
                });
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            releaseEdt.countDown();
            pool.shutdownNow();
        }

        SwingUtilities.invokeAndWait(() -> {});
        assertTrue(ranOnEdt.get());
        assertEquals(1, runs.get());

        // A subsequent off-EDT trigger after the coalesced run completes executes again.
        action.trigger();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(2, runs.get());
    }

    @Test
    void clearPendingCancelsQueuedOffEdtRun() throws Exception {
        final AtomicInteger runs = new AtomicInteger();
        final CoalescedEdtAction action = new CoalescedEdtAction(runs::incrementAndGet);

        final CountDownLatch edtEntered = new CountDownLatch(1);
        final CountDownLatch releaseEdt = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            edtEntered.countDown();
            try {
                assertTrue(releaseEdt.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(edtEntered.await(5, TimeUnit.SECONDS));

        try {
            action.trigger();
            action.clearPending();
        } finally {
            releaseEdt.countDown();
        }

        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(0, runs.get());

        // Clearing pending does not permanently disable future triggers.
        action.trigger();
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals(1, runs.get());
    }
}
