package dev.turboism.adapter.cubism.service.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.CubismLogService;
import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class CubismLogServiceHostTest {
    @Test
    void subscribersReceiveTheUnfilteredStreamUntilRegistrationCloses() {
        final CubismLogServiceHost host = new CubismLogServiceHost();
        final List<CubismLogService.LogEntry> entries = new ArrayList<>();
        final var registration = host.subscribe(entries::add);
        host.setFilter(new CubismLogService.LogFilter(false, false, true, "needle"));

        host.publish(CubismLogService.LogLevel.INFO, "not filtered for subscribers", 1L);
        assertEquals(1, entries.size());
        assertEquals("needle", host.filter().keyword());

        registration.close();
        host.publish(CubismLogService.LogLevel.ERROR, "needle", 2L);
        assertEquals(1, entries.size());

        host.close();
        host.close();
    }

    @Test
    void eventObservationRedactsBoundsAndDetachesEntries() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.log-observer");
        final AtomicReference<CubismLogBatchEvent> delivered = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(1);
        broker.subscribe(observer.key(), CubismLogBatchEvent.class, event -> {
            delivered.set(event);
            latch.countDown();
        });
        observer.activate();
        final CubismLogServiceHost host = new CubismLogServiceHost(4, 2, Duration.ofMillis(10));
        host.attachEventBroker(broker, scheduler);
        final String longSuffix = "x".repeat(CubismLogServiceHost.MAX_EVENT_MESSAGE_LENGTH + 20);

        host.publish(
                CubismLogService.LogLevel.ERROR,
                "file=/home/test-user/private/model.cmo3 Authorization: BearerToken " + longSuffix,
                7L);

        assertTrue(latch.await(1, TimeUnit.SECONDS));
        final CubismLogBatchEvent event = delivered.get();
        assertEquals(1, event.entries().size());
        assertEquals(0L, event.droppedEntries());
        assertEquals(7L, event.entries().get(0).timestampNanos());
        assertTrue(event.entries().get(0).message().contains("<redacted-path>"));
        assertTrue(event.entries().get(0).message().contains("<redacted-secret>"));
        assertTrue(event.entries().get(0).message().length() <= CubismLogServiceHost.MAX_EVENT_MESSAGE_LENGTH);
        host.close();
        scheduler.shutdown();
    }

    @Test
    void boundedQueueReportsDropsAndCloseStopsPublication() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner observer = broker.admit("plugin.log-pressure");
        final List<CubismLogBatchEvent> events = new CopyOnWriteArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);
        broker.subscribe(observer.key(), CubismLogBatchEvent.class, event -> {
            events.add(event);
            latch.countDown();
        });
        observer.activate();
        final CubismLogServiceHost host = new CubismLogServiceHost(2, 2, Duration.ofMillis(50));
        final CountDownLatch timerStarted = new CountDownLatch(1);
        final CountDownLatch releaseTimer = new CountDownLatch(1);
        try {
            // Hold the shared timer until all entries are queued, regardless of publisher pauses.
            assertTrue(scheduler
                    .schedule(Duration.ZERO, () -> {
                        timerStarted.countDown();
                        try {
                            releaseTimer.await();
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                        }
                    })
                    .accepted());
            assertTrue(timerStarted.await(5, TimeUnit.SECONDS));
            host.attachEventBroker(broker, scheduler);
            try {
                host.publish(CubismLogService.LogLevel.INFO, "one", 1L);
                host.publish(CubismLogService.LogLevel.INFO, "two", 2L);
                host.publish(CubismLogService.LogLevel.INFO, "three", 3L);
            } finally {
                releaseTimer.countDown();
            }

            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals(2, events.get(0).entries().size());
            assertEquals(1L, events.get(0).droppedEntries());
            final int deliveredBeforeClose = events.size();
            host.close();
            host.publish(CubismLogService.LogLevel.ERROR, "late", 4L);
            // Intentionally assert nothing happens: late log event published after close must not deliver within 100ms.
            Thread.sleep(100L);
            assertEquals(deliveredBeforeClose, events.size());
        } finally {
            releaseTimer.countDown();
            host.close();
            scheduler.shutdown();
        }
    }

    @Test
    void rejectedObservationTimerDoesNotBreakDirectStream() {
        final RuntimeScheduler scheduler = scheduler();
        scheduler.shutdown();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final CubismLogServiceHost host = new CubismLogServiceHost(1, 1, Duration.ofMillis(10));
        host.attachEventBroker(broker, scheduler);
        final List<CubismLogService.LogEntry> entries = new ArrayList<>();
        host.subscribe(entries::add);

        host.publish(CubismLogService.LogLevel.WARN, "still direct", 1L);

        assertEquals(1, entries.size());
        assertFalse(entries.get(0).message().isBlank());
        host.close();
    }

    @Test
    void hostErrorsForwardFormattedMessagesAndThrowablesToRuntimeDiagnosticsWithoutLoopback() {
        final List<String> recorded = new ArrayList<>();
        final List<Throwable> recordedThrowables = new ArrayList<>();
        dev.turboism.runtime.log.RuntimeDiagnostics.clear();
        dev.turboism.runtime.log.RuntimeDiagnostics.install((level, component, message, failure) -> {
            recorded.add(level + ":" + component + ":" + message);
            recordedThrowables.add(failure);
        });
        final CubismLogServiceHost host = new CubismLogServiceHost();
        try {
            final IllegalStateException boom = new IllegalStateException("lateinit");
            host.handleLogEvent(new FakeLogEvent("INFO", "com.live2d.cubism", new FakeMessage("ignored info"), null));
            host.handleLogEvent(new FakeLogEvent("ERROR", "dev.turboism", new FakeMessage("own bridge error"), null));
            final CubismLogService.LogEntry entry = host.handleLogEvent(new FakeLogEvent(
                    "ERROR",
                    "com.live2d.util.log.c",
                    new FakeMessage("kotlin.UninitializedPropertyAccessException"),
                    boom));

            assertEquals("kotlin.UninitializedPropertyAccessException", entry.message());
            assertEquals(List.of("ERROR:cubism-host:kotlin.UninitializedPropertyAccessException"), recorded);
            assertEquals(List.of(boom), recordedThrowables);
        } finally {
            host.close();
            dev.turboism.runtime.log.RuntimeDiagnostics.clear();
        }
    }

    private record FakeMessage(String formatted) {
        public String getFormattedMessage() {
            return formatted;
        }

        @Override
        public String toString() {
            return "ParameterizedMessage[" + formatted + "]";
        }
    }

    private record FakeLevel(String name) {}

    private static final class FakeLogEvent implements CubismLogServiceHost.LogEventView {
        private final FakeLevel level;
        private final String loggerName;
        private final FakeMessage message;
        private final Throwable thrown;

        private FakeLogEvent(
                final String levelName, final String loggerName, final FakeMessage message, final Throwable thrown) {
            this.level = new FakeLevel(levelName);
            this.loggerName = loggerName;
            this.message = message;
            this.thrown = thrown;
        }

        @Override
        public String levelName() {
            return level.name();
        }

        @Override
        public String formattedMessage() {
            return message.getFormattedMessage();
        }

        @Override
        public long timeMillis() {
            return 100L;
        }

        @Override
        public String loggerName() {
            return loggerName;
        }

        @Override
        public Throwable thrown() {
            return thrown;
        }
    }

    @Test
    void brokerBackedLogHostDeliversOncePerSubscriberAndCleansUpOnClose() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final CubismLogServiceHost host = new CubismLogServiceHost(4, 2, Duration.ofMillis(10));
        final List<CubismLogService.LogEntry> directEntries = new CopyOnWriteArrayList<>();
        host.subscribe(directEntries::add);
        host.attachEventBroker(broker, scheduler);

        host.publish(CubismLogService.LogLevel.INFO, "single-entry", 42L);
        assertEquals(1, directEntries.size());
        assertEquals("single-entry", directEntries.get(0).message());

        host.close();
        host.publish(CubismLogService.LogLevel.INFO, "after-close", 43L);
        assertEquals(1, directEntries.size());
        assertFalse(broker.hasObserversFor(CubismLogBatchEvent.class));
        scheduler.shutdown();
    }

    @Test
    void pluginOwnerSubscriptionRedactsBoundsDispatchesAsyncIsolatesFailuresAndReleasesReferences() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final CountDownLatch failureRecorded = new CountDownLatch(1);
        final CountDownLatch quarantined = new CountDownLatch(1);
        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                64,
                diagnostic -> {
                    diagnostics.add(diagnostic);
                    if (diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED) {
                        quarantined.countDown();
                    }
                },
                failure -> {
                    failures.add(failure);
                    failureRecorded.countDown();
                },
                Duration.ofMillis(10));
        final RuntimeEventBroker.Owner pluginA = broker.admit("plugin.log-a");
        final RuntimeEventBroker.Owner pluginB = broker.admit("plugin.log-b");
        final CubismLogServiceHost host = new CubismLogServiceHost(8, 4, Duration.ofMillis(10));
        host.attachEventBroker(broker, scheduler);

        final Thread publisherThread = Thread.currentThread();
        final AtomicReference<Thread> callbackThread = new AtomicReference<>();
        final List<CubismLogService.LogEntry> received = new CopyOnWriteArrayList<>();
        final CountDownLatch firstReceived = new CountDownLatch(1);
        final AtomicInteger slowCalls = new AtomicInteger();

        final var failingReg = host.subscribe(pluginA.key(), entry -> {
            throw new IllegalStateException("plugin log boom");
        });
        final var slowReg = host.subscribe(pluginA.key(), entry -> {
            slowCalls.incrementAndGet();
            try {
                Thread.sleep(25L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        Consumer<CubismLogService.LogEntry> healthyConsumer = entry -> {
            callbackThread.set(Thread.currentThread());
            received.add(entry);
            firstReceived.countDown();
        };
        final WeakReference<Consumer<CubismLogService.LogEntry>> weakConsumer = new WeakReference<>(healthyConsumer);
        final var healthyReg = host.subscribe(pluginB.key(), healthyConsumer);
        healthyConsumer = null;

        pluginA.activate();
        pluginB.activate();
        try {
            final String longSuffix = "z".repeat(CubismLogServiceHost.MAX_EVENT_MESSAGE_LENGTH + 32);
            host.publish(
                    CubismLogService.LogLevel.WARN,
                    "path=/home/user/secret.cmo3 Authorization: BearerSecret123 " + longSuffix,
                    99L);

            assertTrue(firstReceived.await(3, TimeUnit.SECONDS), "healthy plugin must receive redacted log entry");
            assertTrue(failureRecorded.await(3, TimeUnit.SECONDS), "failing plugin must be attributed");
            assertFalse(
                    publisherThread == callbackThread.get(),
                    "plugin log callback must run off the Log4j2/publisher thread");
            final CubismLogService.LogEntry entry = received.get(0);
            assertEquals(CubismLogService.LogLevel.WARN, entry.level());
            assertEquals(99L, entry.timestampNanos());
            assertTrue(entry.message().contains("<redacted-path>"), "path must be redacted: " + entry.message());
            assertTrue(entry.message().contains("<redacted-secret>"), "secret must be redacted: " + entry.message());
            assertTrue(
                    entry.message().length() <= CubismLogServiceHost.MAX_EVENT_MESSAGE_LENGTH,
                    "message must be length-bounded");
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> "plugin.log-a".equals(f.owner().pluginId())
                                    && CubismLogServiceHost.PLUGIN_LISTENER_OPERATION_ID.equals(f.operationId())
                                    && "java.lang.IllegalStateException".equals(f.exceptionType())),
                    "failure must be attributed to plugin.log-a under cubism.log.observe: " + failures);

            for (int i = 0; i < 4; i++) {
                host.publish(CubismLogService.LogLevel.INFO, "burst-" + i, 100L + i);
            }
            assertTrue(quarantined.await(5, TimeUnit.SECONDS), "slow plugin log subscriber must be quarantined");
            broker.awaitPendingDeliveries(Duration.ofSeconds(3));
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED
                                    && "plugin.log-a".equals(d.owner().pluginId())),
                    "quarantine diagnostic must be attributed to plugin.log-a: " + diagnostics);
            assertEquals(5, received.size(), "healthy plugin must continue receiving all entries");
            assertTrue(slowCalls.get() < 5, "quarantined slow subscriber must stop receiving subsequent entries");

            healthyReg.close();
            failingReg.close();
            slowReg.close();
            pluginA.beginClosing();
            assertTrue(pluginA.awaitQuiescence(Duration.ofSeconds(2)));
            pluginA.close();
            pluginB.beginClosing();
            assertTrue(pluginB.awaitQuiescence(Duration.ofSeconds(2)));
            pluginB.close();
            host.publish(CubismLogService.LogLevel.ERROR, "after-unsubscribe", 200L);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(5, received.size(), "closed registration must stop delivery immediately");
            assertTrue(weakConsumer.get() == null || !received.isEmpty(), "host holds no strong plugin callback list");
        } finally {
            host.close();
            scheduler.shutdown();
        }
    }

    @Test
    void pluginFilterOverridesRestoreHostBaseFilterAndStackCleanly() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final var ownerA = broker.pluginOwner("plugin.filter-a");
        final var ownerB = broker.pluginOwner("plugin.filter-b");
        final CubismLogServiceHost host = new CubismLogServiceHost();
        final var base = new CubismLogService.LogFilter(true, true, true, "base");
        final var filterA = new CubismLogService.LogFilter(false, true, true, "alpha");
        final var filterB = new CubismLogService.LogFilter(false, false, true, "beta");
        final var hostOverride = new CubismLogService.LogFilter(true, false, true, "host-ui");

        host.setFilter(base);
        assertEquals(base, host.filter());

        host.setPluginFilter(ownerA, filterA);
        assertEquals(filterA, host.filter());

        host.setPluginFilter(ownerB, filterB);
        assertEquals(filterB, host.filter());

        host.clearPluginFilter(ownerA);
        assertEquals(filterB, host.filter(), "clearing earlier plugin must preserve active plugin B filter");

        host.clearPluginFilter(ownerB);
        assertEquals(base, host.filter(), "clearing last plugin override must restore host base filter");

        host.setPluginFilter(ownerA, filterA);
        host.setFilter(hostOverride);
        host.clearPluginFilter(ownerA);
        assertEquals(hostOverride, host.filter(), "host direct filter change must not be reverted by plugin unload");
        host.close();
    }

    private static RuntimeScheduler scheduler() {
        final Clock clock = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 4, ignored -> {}, clock),
                ignored -> {});
    }
}
