package dev.turboism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.performance.PerformanceSnapshot;
import dev.turboism.sdk.plugin.Registration;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class RuntimePerformanceEventPublisherTest {

    @Test
    void coalescesIntermediateSamplesAndPublishesTheLatestSnapshot() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-observer");
        final List<PerformanceSampleEvent> delivered = new CopyOnWriteArrayList<>();
        final CountDownLatch twoDelivered = new CountDownLatch(2);
        broker.subscribe(observer.key(), PerformanceSampleEvent.class, event -> {
            delivered.add(event);
            twoDelivered.countDown();
        });
        observer.activate();
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nanoClock = new AtomicLong(1_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe, broker, scheduler, Duration.ofMillis(5), Duration.ofMillis(30), nanoClock::get);

        // First sample in a fresh window publishes immediately.
        probe.publish(PerformanceSnapshot.of(1L, 1.0, 1L, 1L, 1.0, 1L));
        // Samples arriving inside the 30ms publication window are coalesced.
        nanoClock.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(2L, 2.0, 2L, 2L, 2.0, 2L));
        nanoClock.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(3L, 3.0, 3L, 3L, 3.0, 3L));
        // Once the window elapses, the next snapshot publishes with the coalesced count.
        nanoClock.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(4L, 4.0, 4L, 4L, 4.0, 4L));

        assertTrue(twoDelivered.await(1, TimeUnit.SECONDS));
        assertEquals(2, delivered.size());
        assertEquals(1L, delivered.get(0).snapshot().timestampEpochMs());
        assertEquals(0L, delivered.get(0).coalescedSamples());
        assertEquals(4L, delivered.get(1).snapshot().timestampEpochMs());
        assertEquals(2L, delivered.get(1).coalescedSamples());
        publisher.close();
        assertEquals(1, probe.closedRegistrations.get());
        scheduler.shutdown();
    }

    @Test
    void closeDropsPendingSampleAndRejectsLaterSourceCallbacks() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-close");
        final AtomicInteger deliveries = new AtomicInteger();
        final CountDownLatch firstDelivered = new CountDownLatch(1);
        broker.subscribe(observer.key(), PerformanceSampleEvent.class, ignored -> {
            deliveries.incrementAndGet();
            firstDelivered.countDown();
        });
        observer.activate();
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nanoClock = new AtomicLong(1_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe, broker, scheduler, Duration.ofMillis(5), Duration.ofMillis(40), nanoClock::get);

        probe.publish(PerformanceSnapshot.of(1L, 1.0, 1L, 1L, 1.0, 1L));
        assertTrue(firstDelivered.await(1, TimeUnit.SECONDS));
        nanoClock.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(2L, 2.0, 2L, 2L, 2.0, 2L));
        publisher.close();
        nanoClock.addAndGet(Duration.ofMillis(100).toNanos());
        probe.publish(PerformanceSnapshot.of(3L, 3.0, 3L, 3L, 3.0, 3L));
        Thread.sleep(50L);

        assertEquals(1, deliveries.get());
        assertEquals(1, probe.closedRegistrations.get());
        scheduler.shutdown();
    }

    @Test
    void zeroSubscribersNeverStartsSamplingAndDefaultSampleIntervalIsOneSecond() {
        assertEquals(Duration.ofSeconds(1), RuntimePerformanceEventPublisher.DEFAULT_SAMPLE_INTERVAL);
        assertEquals(Duration.ofSeconds(1), RuntimePerformanceEventPublisher.DEFAULT_PUBLICATION_INTERVAL);

        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(probe, broker, scheduler);

        assertEquals(0, probe.sampleCalls.get(), "zero-subscriber session must not start sampling");
        assertEquals(0, probe.closedRegistrations.get());
        publisher.close();
        assertEquals(0, probe.closedRegistrations.get());
        scheduler.shutdown();
    }

    @Test
    void startsOnFirstSubscriberAndStopsWhenLastRegistrationCloses() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nanoClock = new AtomicLong(1_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe, broker, scheduler, Duration.ofSeconds(1), Duration.ofSeconds(1), nanoClock::get);

        final RuntimeEventBroker.Owner first = broker.admit("plugin.perf-first");
        first.activate();
        final RuntimeEventBroker.Owner second = broker.admit("plugin.perf-second");
        second.activate();

        assertEquals(0, probe.sampleCalls.get());
        final CountDownLatch delivered = new CountDownLatch(1);
        final Registration reg1 =
                broker.subscribe(first.key(), PerformanceSampleEvent.class, ignored -> delivered.countDown());
        assertEquals(1, probe.sampleCalls.get());
        assertEquals(Duration.ofSeconds(1), probe.lastInterval.get());

        // Second subscriber reuses the active sampling registration.
        final Registration reg2 = broker.subscribe(second.key(), PerformanceSampleEvent.class, ignored -> {});
        assertEquals(1, probe.sampleCalls.get());
        assertEquals(0, probe.closedRegistrations.get());

        probe.publish(PerformanceSnapshot.of(10L, 1.0, 1L, 1L, 1.0, 1L));
        assertTrue(delivered.await(1, TimeUnit.SECONDS));

        // Closing one of two subscribers keeps sampling active.
        reg1.close();
        assertEquals(0, probe.closedRegistrations.get());

        // Closing the last subscriber immediately stops sampling and resets window state.
        reg2.close();
        assertEquals(1, probe.closedRegistrations.get());

        // A later subscriber restarts sampling and receives the first snapshot immediately.
        final AtomicReference<PerformanceSampleEvent> restarted = new AtomicReference<>();
        final CountDownLatch restartedLatch = new CountDownLatch(1);
        final Registration reg3 = broker.subscribe(first.key(), PerformanceSampleEvent.class, event -> {
            restarted.set(event);
            restartedLatch.countDown();
        });
        assertEquals(2, probe.sampleCalls.get());
        probe.publish(PerformanceSnapshot.of(20L, 2.0, 2L, 2L, 2.0, 2L));
        assertTrue(restartedLatch.await(1, TimeUnit.SECONDS));
        assertEquals(20L, restarted.get().snapshot().timestampEpochMs());
        assertEquals(0L, restarted.get().coalescedSamples());

        reg3.close();
        assertEquals(2, probe.closedRegistrations.get());
        publisher.close();
        scheduler.shutdown();
    }

    @Test
    void stopsSamplingWhenLastOwnerBeginsClosing() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(probe, broker, scheduler);

        final RuntimeEventBroker.Owner owner = broker.admit("plugin.perf-unload");
        owner.activate();
        broker.subscribe(owner.key(), PerformanceSampleEvent.class, ignored -> {});
        assertEquals(1, probe.sampleCalls.get());
        assertEquals(0, probe.closedRegistrations.get());

        owner.beginClosing();
        assertEquals(1, probe.closedRegistrations.get(), "owner beginClosing must release sampling registration");
        publisher.close();
        scheduler.shutdown();
    }

    @Test
    void supertypeSubscriptionActivatesAndDeactivatesSampling() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(probe, broker, scheduler);

        final RuntimeEventBroker.Owner owner = broker.admit("plugin.perf-root");
        owner.activate();
        final Registration registration = broker.subscribe(owner.key(), EventBus.TurboismEvent.class, ignored -> {});
        assertEquals(1, probe.sampleCalls.get(), "supertype subscription must activate performance sampling");

        registration.close();
        assertEquals(1, probe.closedRegistrations.get(), "closing supertype subscription must release sampling");
        publisher.close();
        scheduler.shutdown();
    }

    private static RuntimeScheduler scheduler() {
        final Clock clock = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 4, ignored -> {}, clock),
                ignored -> {});
    }

    private static final class RecordingProbe implements PerformanceProbeService {
        private final AtomicInteger sampleCalls = new AtomicInteger();
        private final AtomicInteger closedRegistrations = new AtomicInteger();
        private final AtomicReference<Duration> lastInterval = new AtomicReference<>();
        private Consumer<PerformanceSnapshot> consumer;

        @Override
        public PerformanceSnapshot snapshot() {
            return PerformanceSnapshot.unavailable(0L);
        }

        @Override
        public Registration sample(final Duration interval, final Consumer<PerformanceSnapshot> consumer) {
            sampleCalls.incrementAndGet();
            lastInterval.set(interval);
            this.consumer = consumer;
            return closedRegistrations::incrementAndGet;
        }

        void publish(final PerformanceSnapshot snapshot) {
            final Consumer<PerformanceSnapshot> current = consumer;
            if (current != null) {
                current.accept(snapshot);
            }
        }
    }
}
