package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.event.failure.ExceptionAdvice;
import dev.turboism.core.event.failure.FailureContext;
import dev.turboism.core.event.failure.HandlesException;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class BridgedEventSubscriberDescriptorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void bridgedTypedDescriptorSupportsNullMethodExplicitBoundaryAndFailureAdvice() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, ignored -> {}, failures::add);
        final CountDownLatch advised = new CountDownLatch(1);
        final FailureAdvice advice = new FailureAdvice(advised);

        final Object proxy = new Object();
        final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridged(
                proxy,
                TestEvent.class,
                EventPriority.HIGH,
                0,
                0,
                "python:dev.example.py#on_test",
                "py.event.boundary",
                false,
                event -> {
                    throw new IllegalStateException("python failure");
                });

        assertNull(descriptor.method());
        assertFalse(descriptor.isCustomEvent());
        assertEquals("py.event.boundary", descriptor.failureBoundary());
        assertFalse(descriptor.noFailureInterception());

        broker.registerAnnotated(broker.pluginOwner("dev.example.py"), List.of(descriptor), List.of(proxy, advice));

        broker.publish(broker.pluginOwner("turboism.core"), new TestEvent("hello"));

        assertTrue(advised.await(1, TimeUnit.SECONDS));
        assertEquals("py.event.boundary", advice.context.operationId());
        assertEquals(TestEvent.class.getName(), advice.context.eventType());
        assertEquals(IllegalStateException.class.getName(), advice.context.exceptionType());
        Await.condition("subscriber failure recorded", () -> failures.size() == 1, Duration.ofSeconds(1));
        assertTrue(failures.get(0).advised());
        scheduler.shutdown();
    }

    @Test
    void bridgedTypedDescriptorHonorsExplicitNoFailureInterception() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, ignored -> {}, failures::add);
        final CountDownLatch adviceCalls = new CountDownLatch(1);
        final FailureAdvice advice = new FailureAdvice(adviceCalls);

        final Object proxy = new Object();
        final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridged(
                proxy,
                TestEvent.class,
                EventPriority.NORMAL,
                0,
                0,
                "python:dev.example.py#on_unintercepted",
                "py.unintercepted",
                true,
                event -> {
                    throw new IllegalStateException("unintercepted python failure");
                });

        assertTrue(descriptor.noFailureInterception());
        broker.registerAnnotated(broker.pluginOwner("dev.example.py"), List.of(descriptor), List.of(proxy, advice));

        broker.publish(broker.pluginOwner("turboism.core"), new TestEvent("hello"));

        Await.condition("subscriber failure recorded", () -> failures.size() == 1, Duration.ofSeconds(1));
        assertEquals(1L, adviceCalls.getCount());
        assertFalse(failures.get(0).advised());
        scheduler.shutdown();
    }

    @Test
    void bridgedCustomDescriptorDeliversThroughRegisterAnnotatedAndRecordsFailures() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, ignored -> {}, failures::add);

        final String providerId = "dev.example.provider";
        final String consumerId = "dev.example.consumer";
        final String topic = "demo.alert";
        final String envelopeType = PluginCustomEvent.class.getName();

        final PluginDescriptor providerDesc = descriptor(
                providerId,
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventExport(topic, "1.0.0", envelopeType)),
                List.of());
        final PluginDescriptor consumerDesc = descriptor(
                consumerId,
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        providerId, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        providerId, topic, "[1.0.0,2.0.0)", envelopeType, true)));

        broker.preflight(providerDesc);
        broker.preflight(consumerDesc);
        final RuntimeEventBroker.Owner providerOwner = broker.admit(providerDesc);
        final RuntimeEventBroker.Owner consumerOwner = broker.admit(consumerDesc);
        providerOwner.beginInitializing();
        providerOwner.beginEnabling();
        providerOwner.activate();
        consumerOwner.beginInitializing();
        consumerOwner.beginEnabling();
        consumerOwner.activate();

        final List<String> received = new CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(1);
        final Object proxy = new Object();

        final EventSubscriberDescriptor okCustom = EventSubscriberDescriptor.bridgedCustom(
                proxy,
                providerId,
                topic,
                EventPriority.HIGH,
                0,
                0,
                "python:" + consumerId + "#on_alert",
                "py.custom.ok",
                false,
                event -> {
                    received.add(event.providerId() + ":" + event.eventId() + ":"
                            + event.payload().get("msg"));
                    delivered.countDown();
                });
        final EventSubscriberDescriptor failingCustom = EventSubscriberDescriptor.bridgedCustom(
                proxy,
                providerId,
                topic,
                EventPriority.LOW,
                0,
                1,
                "python:" + consumerId + "#on_alert_fail",
                "py.custom.fail",
                false,
                event -> {
                    throw new IllegalStateException("custom subscriber failure");
                });

        assertTrue(okCustom.isCustomEvent());
        assertNull(okCustom.method());
        assertEquals(providerId, okCustom.customProviderId());
        assertEquals(topic, okCustom.customEventId());

        consumerOwner.registerAnnotated(List.of(okCustom, failingCustom), List.of(proxy));

        broker.publishCustom(providerOwner.key(), topic, Map.of("msg", "ping"));

        assertTrue(delivered.await(2, TimeUnit.SECONDS));
        assertEquals(List.of(providerId + ":" + topic + ":ping"), received);
        Await.condition("custom subscriber failure recorded", () -> failures.size() == 1, Duration.ofSeconds(2));
        assertEquals(PluginCustomEvent.class.getName(), failures.get(0).eventType());
        scheduler.shutdown();
    }

    @Test
    void registerAnnotatedRollsBackEarlierDescriptorsWhenLaterCustomTopicIsUnauthorized() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);

        final String pluginId = "dev.example.partial";
        final PluginDescriptor desc = descriptor(pluginId, List.of(), List.of(), List.of());
        broker.preflight(desc);
        final RuntimeEventBroker.Owner owner = broker.admit(desc);

        final AtomicInteger deliveries = new AtomicInteger();
        final Object proxy = new Object();
        final EventSubscriberDescriptor validTyped = EventSubscriberDescriptor.bridged(
                proxy,
                TestEvent.class,
                EventPriority.NORMAL,
                0,
                0,
                "python:" + pluginId + "#valid",
                null,
                false,
                event -> deliveries.incrementAndGet());
        final EventSubscriberDescriptor unauthorizedCustom = EventSubscriberDescriptor.bridgedCustom(
                proxy,
                "dev.example.undeclared-provider",
                "missing.topic",
                EventPriority.NORMAL,
                0,
                1,
                "python:" + pluginId + "#unauthorized",
                null,
                false,
                event -> deliveries.incrementAndGet());

        assertThrows(
                IllegalArgumentException.class,
                () -> owner.registerAnnotated(List.of(validTyped, unauthorizedCustom), List.of(proxy)));

        broker.publish(broker.pluginOwner("turboism.core"), new TestEvent("after-rollback"));
        scheduler.shutdown();
        assertEquals(0, deliveries.get(), "Earlier descriptor must not remain subscribed after atomic rollback");
    }

    private static PluginDescriptor descriptor(
            final String id,
            final List<PluginDescriptor.DependencyRef> dependencies,
            final List<PluginDescriptor.EventExport> exports,
            final List<PluginDescriptor.EventImport> imports) {
        return new CorePluginDescriptor(
                id,
                id,
                "1.0.0",
                "",
                List.of("dev.example.Plugin"),
                "[0.67.0,1.0.0)",
                List.of(new CorePluginDescriptor.CoreAuthor("Example", Optional.empty())),
                "",
                Optional.of("https://example.invalid"),
                List.of(),
                new CorePluginDescriptor.CoreI18n("example.messages", List.of()),
                dependencies,
                List.of(),
                List.of(),
                new CorePluginDescriptor.CoreEnvironment(false, "none"),
                Optional.of("development"),
                List.of(),
                exports,
                imports,
                List.of(),
                false);
    }

    @ExceptionAdvice
    public static final class FailureAdvice {
        private final CountDownLatch called;
        private volatile FailureContext context;

        FailureAdvice(final CountDownLatch called) {
            this.called = called;
        }

        @HandlesException(IllegalStateException.class)
        public void handle(final IllegalStateException failure, final FailureContext context) {
            this.context = context;
            called.countDown();
        }
    }

    public record TestEvent(String value) implements TurboismEvent {}
}
