package dev.turboism.core.runtime.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.exec.RuntimeThreads;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class BoundedIoLaneTest {

    private static final long AWAIT_SECONDS = 2L;

    @Test
    void closeSettlesQueuedOperationAsCancelledWithoutRunningIt() throws Exception {
        final BoundedIoLane lane = newLane();
        final CountDownLatch workerBlocked = new CountDownLatch(1);
        final AtomicBoolean queuedRan = new AtomicBoolean(false);
        final AtomicReference<String> queuedResult = new AtomicReference<>();

        lane.submit(
                () -> {
                    workerBlocked.countDown();
                    awaitUninterruptibly();
                    return "blocking";
                },
                () -> "blocking-canceled",
                () -> "blocking-refused",
                value -> {},
                failure -> {});
        assertTrue(workerBlocked.await(AWAIT_SECONDS, TimeUnit.SECONDS));

        lane.submit(
                () -> {
                    queuedRan.set(true);
                    return "ran";
                },
                () -> "queued-canceled",
                () -> "queued-refused",
                queuedResult::set,
                failure -> {});

        lane.close();

        assertEquals("queued-canceled", queuedResult.get());
        assertFalse(queuedRan.get());
    }

    @Test
    void failedActionPublishesThroughTheFailurePublisher() throws Exception {
        final BoundedIoLane lane = newLane();
        final AtomicReference<Throwable> published = new AtomicReference<>();
        final CountDownLatch settled = new CountDownLatch(1);

        lane.submit(
                () -> {
                    throw new IllegalStateException("host path must never reach the plugin");
                },
                () -> "canceled",
                () -> "refused",
                value -> settled.countDown(),
                failure -> {
                    published.set(failure);
                    settled.countDown();
                });

        assertTrue(settled.await(AWAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(IllegalStateException.class, published.get());
        lane.close();
    }

    private static void awaitUninterruptibly() {
        try {
            new CountDownLatch(1).await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static BoundedIoLane newLane() {
        return new BoundedIoLane(
                RuntimeThreads.serialLane(
                        BoundedIoLane.QUEUED_OPERATION_BOUND, RuntimeThreads.daemonThreads("turboism-io-lane-test")),
                Runnable::run,
                () -> new IllegalStateException("lane did not quiesce"),
                interrupted -> new IllegalStateException("lane close interrupted", interrupted),
                5L);
    }
}
