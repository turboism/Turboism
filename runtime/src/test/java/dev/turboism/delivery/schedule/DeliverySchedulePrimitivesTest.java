package dev.turboism.delivery.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class DeliverySchedulePrimitivesTest {

    @Test
    void periodicUpdateDefaultsMatchProductContract() {
        assertEquals(Duration.ofSeconds(15), PeriodicUpdateDefaults.STARTUP_DELAY);
        assertEquals(Duration.ofHours(24), PeriodicUpdateDefaults.AUTOMATIC_INTERVAL);
    }

    @Test
    void snapshotEventBroadcasterPublishesMigratesBrokerAndUnsubscribes() {
        final AtomicLong generation = new AtomicLong(1L);
        final List<String> received = new CopyOnWriteArrayList<>();
        final SnapshotEventBroadcaster<String> broadcaster = new SnapshotEventBroadcaster<>(
                "test-broadcaster", String.class, (snapshot, gen) -> gen == generation.get(), true, null);

        final var registration = broadcaster.subscribe(received::add);
        broadcaster.publish("first", 1L);
        broadcaster.publish("stale", 0L);
        assertEquals(List.of("first"), received);

        broadcaster.attachEventBroker(RuntimeEventBroker.synchronousOnly());
        generation.set(2L);
        broadcaster.publish("after-migrate", 2L);
        assertEquals(List.of("first", "after-migrate"), received);

        registration.close();
        generation.set(3L);
        broadcaster.publish("after-unsubscribe", 3L);
        assertEquals(List.of("first", "after-migrate"), received);
        broadcaster.close();
    }

    @Test
    void periodicCheckSchedulerArmsFiresAndCancelsSingleShotTimer() throws Exception {
        final RuntimeScheduler runtimeScheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        try {
            final AtomicInteger invocations = new AtomicInteger();
            final CountDownLatch fired = new CountDownLatch(1);
            final List<String> diagnostics = new ArrayList<>();

            final PeriodicCheckScheduler scheduler =
                    new PeriodicCheckScheduler(runtimeScheduler, "test.timer.rejected", diagnostics::add);
            scheduler.scheduleIfEligible(Duration.ofMillis(10), () -> false, invocations::incrementAndGet);
            assertFalse(scheduler.hasPendingTimer());
            assertEquals(0, invocations.get());

            scheduler.scheduleIfEligible(Duration.ofMillis(10), () -> true, () -> {
                invocations.incrementAndGet();
                fired.countDown();
            });
            assertTrue(scheduler.hasPendingTimer());
            assertTrue(fired.await(2, TimeUnit.SECONDS));
            assertEquals(1, invocations.get());
            assertTrue(diagnostics.isEmpty());

            scheduler.cancel();
            assertFalse(scheduler.hasPendingTimer());
        } finally {
            runtimeScheduler.shutdown();
        }
    }
}
