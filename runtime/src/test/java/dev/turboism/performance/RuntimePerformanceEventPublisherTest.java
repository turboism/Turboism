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
    void defaultSampleIntervalMatchesOneSecondPublicationInterval() {
        assertEquals(Duration.ofSeconds(1), RuntimePerformanceEventPublisher.DEFAULT_SAMPLE_INTERVAL);
        assertEquals(
                RuntimePerformanceEventPublisher.DEFAULT_PUBLICATION_INTERVAL,
                RuntimePerformanceEventPublisher.DEFAULT_SAMPLE_INTERVAL);
    }

    @Test
    void zeroSubscribersDoesNotStartUnderlyingSampling() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(probe, broker, scheduler);

        assertEquals(0, probe.sampleCalls.get(), "publisher must not start sampling without subscribers");
        publisher.close();
        assertEquals(0, probe.closedRegistrations.get());
        scheduler.shutdown();
    }

    @Test
    void startsAndStopsSamplingOnSubscriptionDemandAndResetsWindow() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe,
                broker,
                scheduler,
                RuntimePerformanceEventPublisher.DEFAULT_SAMPLE_INTERVAL,
                RuntimePerformanceEventPublisher.DEFAULT_PUBLICATION_INTERVAL,
                nowNanos::get);

        assertEquals(0, probe.sampleCalls.get());

        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-demand");
        final CountDownLatch firstDelivery = new CountDownLatch(1);
        final AtomicReference<PerformanceSampleEvent> lastEvent = new AtomicReference<>();
        final Registration firstRegistration = broker.subscribe(observer.key(), PerformanceSampleEvent.class, event -> {
            lastEvent.set(event);
            firstDelivery.countDown();
        });
        observer.activate();

        assertEquals(1, probe.sampleCalls.get());
        assertEquals(Duration.ofSeconds(1), probe.lastInterval.get());

        probe.publish(PerformanceSnapshot.of(10L, 1.0, 1L, 1L, 1.0, 1L));
        assertTrue(firstDelivery.await(1, TimeUnit.SECONDS));
        assertEquals(10L, lastEvent.get().snapshot().timestampEpochMs());
        assertEquals(0L, lastEvent.get().coalescedSamples());

        // Coalesce one sample within the window, then unsubscribe to verify state resets.
        nowNanos.addAndGet(Duration.ofMillis(200).toNanos());
        probe.publish(PerformanceSnapshot.of(11L, 1.0, 1L, 1L, 1.0, 1L));

        firstRegistration.close();
        assertEquals(1, probe.closedRegistrations.get(), "closing the last subscription must stop sampling");

        // Re-subscribing via supertype must restart sampling and publish immediately with a fresh window.
        final CountDownLatch secondDelivery = new CountDownLatch(1);
        final Registration supertypeRegistration =
                broker.subscribe(observer.key(), EventBus.TurboismEvent.class, event -> {
                    if (event instanceof PerformanceSampleEvent sampleEvent) {
                        lastEvent.set(sampleEvent);
                        secondDelivery.countDown();
                    }
                });
        assertEquals(2, probe.sampleCalls.get());
        probe.publish(PerformanceSnapshot.of(20L, 2.0, 2L, 2L, 2.0, 2L));
        assertTrue(secondDelivery.await(1, TimeUnit.SECONDS));
        assertEquals(20L, lastEvent.get().snapshot().timestampEpochMs());
        assertEquals(0L, lastEvent.get().coalescedSamples(), "restarted sampling session must reset coalesced count");

        supertypeRegistration.close();
        assertEquals(2, probe.closedRegistrations.get());
        publisher.close();
        scheduler.shutdown();
    }

    @Test
    void ownerBeginClosingReleasesSamplingDemand() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RecordingProbe probe = new RecordingProbe();
        final RuntimePerformanceEventPublisher publisher =
                new RuntimePerformanceEventPublisher(probe, broker, scheduler);

        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-owner-close");
        broker.subscribe(observer.key(), PerformanceSampleEvent.class, ignored -> {});
        observer.activate();

        assertEquals(1, probe.sampleCalls.get());
        assertEquals(0, probe.closedRegistrations.get());

        observer.beginClosing();
        assertEquals(
                1, probe.closedRegistrations.get(), "owner beginClosing must stop sampling when no observers remain");

        assertTrue(observer.awaitQuiescence(Duration.ofSeconds(1)));
        observer.close();
        publisher.close();
        scheduler.shutdown();
    }

    @Test
    void coalescesSamplesWithinPublicationWindowAndPublishesDirectlyWhenWindowElapses() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-observer");
        final List<PerformanceSampleEvent> delivered = new CopyOnWriteArrayList<>();
        final CountDownLatch twoEvents = new CountDownLatch(2);
        broker.subscribe(observer.key(), PerformanceSampleEvent.class, event -> {
            delivered.add(event);
            twoEvents.countDown();
        });
        observer.activate();
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nowNanos = new AtomicLong(10_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe, broker, scheduler, Duration.ofMillis(5), Duration.ofMillis(30), nowNanos::get);

        // First sample publishes immediately.
        probe.publish(PerformanceSnapshot.of(1L, 1.0, 1L, 1L, 1.0, 1L));
        // Next two samples arrive inside the 30ms window and are coalesced.
        nowNanos.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(2L, 2.0, 2L, 2L, 2.0, 2L));
        nowNanos.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(3L, 3.0, 3L, 3L, 3.0, 3L));
        // Fourth sample arrives at +30ms and publishes directly with coalescedSamples == 2.
        nowNanos.addAndGet(Duration.ofMillis(10).toNanos());
        probe.publish(PerformanceSnapshot.of(4L, 4.0, 4L, 4L, 4.0, 4L));

        assertTrue(twoEvents.await(1, TimeUnit.SECONDS));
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
    void closeStopsSamplingAndRejectsLaterSourceCallbacks() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.performance-close");
        final AtomicInteger deliveries = new AtomicInteger();
        broker.subscribe(observer.key(), PerformanceSampleEvent.class, ignored -> deliveries.incrementAndGet());
        observer.activate();
        final RecordingProbe probe = new RecordingProbe();
        final AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        final RuntimePerformanceEventPublisher publisher = new RuntimePerformanceEventPublisher(
                probe, broker, scheduler, Duration.ofMillis(5), Duration.ofMillis(40), nowNanos::get);

        publisher.close();
        assertEquals(1, probe.closedRegistrations.get());
        probe.publish(PerformanceSnapshot.of(1L, 1.0, 1L, 1L, 1.0, 1L));
        nowNanos.addAndGet(Duration.ofMillis(50).toNanos());
        probe.publish(PerformanceSnapshot.of(2L, 2.0, 2L, 2L, 2.0, 2L));
        Thread.sleep(50L);

        assertEquals(0, deliveries.get());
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
        private volatile Consumer<PerformanceSnapshot> consumer;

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
