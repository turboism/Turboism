package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.event.failure.ExceptionAdvice;
import dev.turboism.core.event.failure.FailureContext;
import dev.turboism.core.event.failure.HandlesException;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.CubismLogService;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EventBusLanesAffinityResilienceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void criticalLifecycleEventsDeliverFirstAndNeverDropWhenNormalLaneSaturates() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, diagnostics::add);
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.stress");
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final CountDownLatch criticalDelivered = new CountDownLatch(2);
        final List<String> deliveryOrder = new CopyOnWriteArrayList<>();

        broker.subscribe(subscriber.key(), CubismLogBatchEvent.class, event -> {
            final String msg = event.entries().get(0).message();
            if ("blocker".equals(msg)) {
                blockerEntered.countDown();
                await(releaseBlocker);
            }
            deliveryOrder.add("log:" + msg);
        });
        broker.subscribe(subscriber.key(), EditorStartupEvent.After.class, event -> {
            deliveryOrder.add("critical:editor-startup");
            criticalDelivered.countDown();
        });
        broker.subscribe(subscriber.key(), PluginLifecycleEvent.After.class, event -> {
            deliveryOrder.add("critical:plugin-lifecycle");
            criticalDelivered.countDown();
        });
        subscriber.activate();

        // Occupy the drain worker with the first normal log batch.
        broker.publishRuntime(logBatch("blocker", 0L));
        assertTrue(blockerEntered.await(2, TimeUnit.SECONDS));

        // Publish >64 normal log events to saturate the normal lane.
        for (int i = 1; i <= 80; i++) {
            broker.publishRuntime(logBatch("burst-" + i, i));
        }

        // Publish critical lifecycle events while the normal lane is saturated.
        broker.publishRuntime(editorStartupAfter());
        broker.publishRuntime(pluginLifecycleAfter());

        releaseBlocker.countDown();
        assertTrue(criticalDelivered.await(2, TimeUnit.SECONDS), "both critical lifecycle events must deliver");

        // Normal lane overflow should have triggered saturation diagnostics only for CubismLogBatchEvent.
        assertTrue(
                diagnostics.stream()
                        .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.MAILBOX_SATURATED
                                && d.eventType().equals(CubismLogBatchEvent.class.getName())),
                "normal burst should saturate the normal lane");
        assertTrue(
                diagnostics.stream()
                        .noneMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.MAILBOX_SATURATED
                                && (d.eventType().equals(EditorStartupEvent.After.class.getName())
                                        || d.eventType().equals(PluginLifecycleEvent.After.class.getName()))),
                "critical lifecycle events must never be dropped by normal lane saturation");

        // Critical events must dequeue immediately after the running blocker, ahead of the queued normal burst.
        final int projectIndex = deliveryOrder.indexOf("critical:editor-startup");
        final int exitIndex = deliveryOrder.indexOf("critical:plugin-lifecycle");
        final int firstQueuedNormalIndex = deliveryOrder.indexOf("log:burst-1");
        assertTrue(projectIndex > 0 && exitIndex > projectIndex, "order: " + deliveryOrder);
        assertTrue(
                firstQueuedNormalIndex < 0 || exitIndex < firstQueuedNormalIndex,
                "critical events must dequeue before queued normal backlog: " + deliveryOrder);
        scheduler.shutdown();
    }

    @Test
    void coalescedHighFrequencyEventsKeepOnlyLatestSnapshotWithoutMailboxSaturation() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, diagnostics::add);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.coalesce");
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final CountDownLatch selectionDelivered = new CountDownLatch(1);
        final List<String> observedSelections = new CopyOnWriteArrayList<>();

        broker.subscribe(subscriber.key(), TestEvent.class, event -> {
            blockerEntered.countDown();
            await(releaseBlocker);
        });
        broker.subscribe(subscriber.key(), SelectionChangedEvent.class, event -> {
            observedSelections.add(
                    event.currentSelection().selectedParameterIds().get(0).value());
            selectionDelivered.countDown();
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("block"));
        assertTrue(blockerEntered.await(2, TimeUnit.SECONDS));

        // Publish 100 selection updates while the mailbox drain is occupied (> mailbox capacity 8).
        for (int i = 1; i <= 100; i++) {
            broker.publishRuntime(selectionChanged("Param_" + i));
        }

        releaseBlocker.countDown();
        assertTrue(selectionDelivered.await(2, TimeUnit.SECONDS));
        subscriber.beginClosing();
        assertTrue(subscriber.awaitQuiescence(Duration.ofSeconds(2)));

        assertEquals(
                List.of("Param_100"), observedSelections, "only the latest coalesced snapshot should be delivered");
        assertEquals(0L, subscriber.droppedDeliveries());
        assertTrue(
                diagnostics.stream()
                        .noneMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.MAILBOX_SATURATED),
                "coalesced updates must never emit MAILBOX_SATURATED: " + diagnostics);
        scheduler.shutdown();
    }

    @Test
    void publicEventBusInterfaceSupportsPriorityAndThreadAffinityOverloadsWithBackwardCompatibility() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("dev.example.public-bus");
        final EventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final List<String> order = new CopyOnWriteArrayList<>();
        final CountDownLatch delivered = new CountDownLatch(3);

        eventBus.subscribe(TestEvent.class, EventPriority.LOWEST, event -> {
            order.add("lowest");
            delivered.countDown();
        });
        eventBus.subscribe(TestEvent.class, event -> {
            order.add("default-normal");
            delivered.countDown();
        });
        eventBus.subscribe(TestEvent.class, EventPriority.HIGHEST, event -> {
            order.add("highest");
            delivered.countDown();
        });
        owner.activate();

        eventBus.publish(new TestEvent("ordered"));
        assertTrue(delivered.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("highest", "default-normal", "lowest"), order);

        // Minimal legacy EventBus implementation still works through default overloads.
        final AtomicInteger legacyRegistrations = new AtomicInteger();
        final EventBus minimalBus = new EventBus() {
            @Override
            public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
                legacyRegistrations.incrementAndGet();
                return () -> {};
            }

            @Override
            public <T extends TurboismEvent> void publish(final T event) {}
        };
        minimalBus.subscribe(TestEvent.class, EventPriority.HIGH, ignored -> {});
        minimalBus.subscribe(TestEvent.class, EventThreadAffinity.ASYNC, ignored -> {});
        assertEquals(2, legacyRegistrations.get());
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimalBus.subscribe(TestEvent.class, EventThreadAffinity.UI, ignored -> {}));
        scheduler.shutdown();
    }

    @Test
    void threadAffinityRoutesUiToEdtAndAsyncToWorkerWithDoublePermissionCheckAndQuiescence() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, diagnostics::add);
        final RuntimeEventBroker.Owner owner = broker.admit("dev.example.affinity");
        final AtomicBoolean logPermissionGranted = new AtomicBoolean(true);
        final PermissionChecker dynamicChecker = (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE.equals(permissionId) && !logPermissionGranted.get()) {
                throw new CubismPermissionException("revoked " + permissionId);
            }
        };
        final EventBus eventBus = new PluginEventBus(broker, owner.key(), dynamicChecker);

        final CountDownLatch uiDelivered = new CountDownLatch(1);
        final CountDownLatch asyncDelivered = new CountDownLatch(1);
        final CountDownLatch annotatedUiDelivered = new CountDownLatch(1);
        final AtomicBoolean uiRanOnEdt = new AtomicBoolean();
        final AtomicBoolean asyncRanOnEdt = new AtomicBoolean(true);
        final AtomicBoolean annotatedUiRanOnEdt = new AtomicBoolean();

        eventBus.subscribe(TestEvent.class, EventThreadAffinity.UI, event -> {
            uiRanOnEdt.set(SwingUtilities.isEventDispatchThread());
            uiDelivered.countDown();
        });
        eventBus.subscribe(TestEvent.class, EventThreadAffinity.ASYNC, event -> {
            asyncRanOnEdt.set(SwingUtilities.isEventDispatchThread());
            asyncDelivered.countDown();
        });
        final UiAnnotatedSubscriber annotated = new UiAnnotatedSubscriber(annotatedUiRanOnEdt, annotatedUiDelivered);
        owner.registerAnnotated(new EntrypointSubscriberCatalog().inspect(List.of(annotated)), List.of(annotated));

        // Also test permission revocation while a UI-affinity event is queued behind a blocker.
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final AtomicInteger revokedLogDeliveries = new AtomicInteger();
        eventBus.subscribe(BlockerEvent.class, EventThreadAffinity.ASYNC, event -> {
            blockerEntered.countDown();
            await(releaseBlocker);
        });
        eventBus.subscribe(CubismLogBatchEvent.class, EventThreadAffinity.UI, event -> {
            revokedLogDeliveries.incrementAndGet();
        });

        owner.activate();

        eventBus.publish(new TestEvent("affinity-check"));
        assertTrue(uiDelivered.await(3, TimeUnit.SECONDS));
        assertTrue(asyncDelivered.await(3, TimeUnit.SECONDS));
        assertTrue(annotatedUiDelivered.await(3, TimeUnit.SECONDS));
        assertTrue(uiRanOnEdt.get(), "UI affinity programmatic callback must run on Swing EDT");
        assertTrue(annotatedUiRanOnEdt.get(), "UI affinity @SubscribeEvent callback must run on Swing EDT");
        assertFalse(asyncRanOnEdt.get(), "ASYNC affinity callback must run on event worker thread, not EDT");

        // Enqueue a UI-affinity log event while blocked, then revoke permission before drain reaches it.
        eventBus.publish(new BlockerEvent("hold"));
        assertTrue(blockerEntered.await(2, TimeUnit.SECONDS));
        broker.publishRuntime(logBatch("secret-after-revoke", 1L));
        logPermissionGranted.set(false);
        releaseBlocker.countDown();

        Await.condition(
                "permission denial diagnostic emitted",
                () -> diagnostics.stream()
                        .anyMatch(
                                d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.DELIVERY_PERMISSION_DENIED),
                Duration.ofSeconds(3));
        owner.beginClosing();
        assertTrue(owner.awaitQuiescence(Duration.ofSeconds(3)));
        assertEquals(0, revokedLogDeliveries.get(), "revoked queued UI event must not be delivered");

        // Synchronous transform and cancellable contracts must reject UI affinity.
        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.subscribe(ParameterValueEvent.Before.class, EventThreadAffinity.UI, ignored -> {}));
        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.subscribe(PluginConfigChangedEvent.Before.class, EventThreadAffinity.UI, ignored -> {}));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EntrypointSubscriberCatalog().inspect(List.of(new InvalidSyncUiSubscriber())));
        scheduler.shutdown();
    }

    @Test
    void programmaticSubscribeAndSubscribeCustomTriggerExceptionAdviceAndFailureSink() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.SubscriberFailure> failures = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, failures::add);

        final PluginDescriptor providerDescriptor = descriptor(
                "dev.example.provider",
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventExport(
                        "demo.alert", "1.0.0", PluginCustomEvent.class.getName())),
                List.of());
        final PluginDescriptor consumerDescriptor = descriptor(
                "dev.example.consumer",
                List.of(new CorePluginDescriptor.CoreDependencyRef(
                        "dev.example.provider", "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                List.of(),
                List.of(new CorePluginDescriptor.CoreEventImport(
                        "dev.example.provider",
                        "demo.alert",
                        "[1.0.0,2.0.0)",
                        PluginCustomEvent.class.getName(),
                        true)));

        final RuntimeEventBroker.Owner provider = broker.admit(providerDescriptor);
        final RuntimeEventBroker.Owner consumer = broker.admit(consumerDescriptor);

        final CountDownLatch advisedLatch = new CountDownLatch(2);
        final List<FailureContext> advisedContexts = new CopyOnWriteArrayList<>();
        final RecordingAdvice advice = new RecordingAdvice(advisedContexts, advisedLatch);
        consumer.registerAnnotated(List.of(), List.of(advice));

        final EventBus providerBus = new PluginEventBus(broker, provider.key(), PermissionChecker.allowAll());
        final EventBus consumerBus = new PluginEventBus(broker, consumer.key(), PermissionChecker.allowAll());

        consumerBus.subscribe(TestEvent.class, event -> {
            throw new IllegalStateException("typed lambda boom");
        });
        consumerBus.subscribeCustom("dev.example.provider", "demo.alert", event -> {
            throw new IllegalStateException("custom lambda boom");
        });

        provider.activate();
        consumer.activate();

        consumerBus.publish(new TestEvent("fail-typed"));
        providerBus.publishCustom("demo.alert", Map.of("severity", "high"));

        assertTrue(advisedLatch.await(3, TimeUnit.SECONDS), "both programmatic failures must invoke @ExceptionAdvice");
        Await.condition("two SubscriberFailure records emitted", () -> failures.size() >= 2, Duration.ofSeconds(2));

        assertEquals(2, advisedContexts.size());
        assertTrue(
                failures.stream()
                        .anyMatch(f -> f.eventType().equals(TestEvent.class.getName())
                                && f.exceptionType().equals(IllegalStateException.class.getName())
                                && f.advised()),
                "typed EventBus.subscribe failure must be recorded with advised=true: " + failures);
        assertTrue(
                failures.stream()
                        .anyMatch(f -> f.eventType().equals(PluginCustomEvent.class.getName())
                                && f.exceptionType().equals(IllegalStateException.class.getName())
                                && f.advised()),
                "EventBus.subscribeCustom failure must be recorded with advised=true: " + failures);
        scheduler.shutdown();
    }

    @Test
    void slowNonCriticalRouteIsQuarantinedEventDrivenWithoutBlockingCriticalLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(25));
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.slow-quarantine");
        final AtomicInteger slowCalls = new AtomicInteger();
        final AtomicBoolean slowMode = new AtomicBoolean(true);
        final CountDownLatch recoveredDelivery = new CountDownLatch(1);
        final CountDownLatch criticalDelivered = new CountDownLatch(1);

        broker.subscribe(subscriber.key(), TestEvent.class, event -> {
            if (slowMode.get()) {
                sleepQuietly(45L);
            }
            slowCalls.incrementAndGet();
            if ("after-reset".equals(event.value())) {
                recoveredDelivery.countDown();
            }
        });
        broker.subscribe(subscriber.key(), EditorStartupEvent.After.class, event -> {
            criticalDelivered.countDown();
        });
        publisher.activate();
        subscriber.activate();

        // Trigger 3 consecutive slow deliveries to trip quarantine.
        for (int i = 0; i < 3; i++) {
            broker.publish(publisher.key(), new TestEvent("slow-" + i));
        }

        Await.condition(
                "SUBSCRIBER_QUARANTINED emitted",
                () -> diagnostics.stream()
                        .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED),
                Duration.ofSeconds(3));
        assertEquals(3, slowCalls.get());

        // Subsequent non-critical events on the quarantined route must be dropped, while critical events still deliver.
        for (int i = 0; i < 5; i++) {
            broker.publish(publisher.key(), new TestEvent("dropped-while-quarantined-" + i));
        }
        broker.publishRuntime(editorStartupAfter());
        assertTrue(criticalDelivered.await(2, TimeUnit.SECONDS), "critical event must still deliver immediately");
        assertEquals(3, slowCalls.get(), "quarantined route must not execute further non-critical deliveries");

        // Explicit recovery restores the route.
        slowMode.set(false);
        assertEquals(1, subscriber.resetQuarantinedRoutes());
        broker.publish(publisher.key(), new TestEvent("after-reset"));
        assertTrue(recoveredDelivery.await(2, TimeUnit.SECONDS), "route should resume after explicit recovery");
        scheduler.shutdown();
    }

    @Test
    void rejectsUiThreadAffinityForAllSynchronousEventsAndFamilyRoots() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {});
        final RuntimeEventBroker.Owner owner = broker.admit("dev.example.affinity");
        final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

        final List<Class<? extends EventBus.TurboismEvent>> rejectedTypes = List.of(
                ParameterValueEvent.Before.class,
                EditorExitEvent.Before.class,
                EditorExitEvent.After.class,
                ProjectFileLifecycleEvent.After.class,
                HistoryLifecycleEvent.Before.class,
                ParameterValueEvent.class,
                EditorExitEvent.class,
                ProjectFileLifecycleEvent.class,
                CancellableEvent.class,
                TurboismEvent.class,
                EventBus.TurboismEvent.class);

        for (final Class<? extends EventBus.TurboismEvent> type : rejectedTypes) {
            final IllegalArgumentException brokerEx = assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.subscribe(owner.key(), type, EventPriority.NORMAL, EventThreadAffinity.UI, e -> {}),
                    () -> "RuntimeEventBroker must reject UI affinity for " + type.getName());
            assertTrue(brokerEx.getMessage().contains("EventThreadAffinity.UI"));
        }

        assertThrows(
                IllegalArgumentException.class,
                () -> bus.subscribe(TurboismEvent.class, EventThreadAffinity.UI, e -> {}));
        assertThrows(
                IllegalArgumentException.class,
                () -> bus.subscribe(EditorExitEvent.After.class, EventThreadAffinity.UI, e -> {}));
        assertThrows(
                IllegalArgumentException.class,
                () -> bus.subscribe(ParameterValueEvent.class, EventThreadAffinity.UI, e -> {}));

        final EntrypointSubscriberCatalog catalog = new EntrypointSubscriberCatalog();
        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new InvalidUiRootSubscriber())));
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.inspect(List.of(new InvalidUiLifecycleBarrierSubscriber())));
        scheduler.shutdown();
    }

    @Test
    void rejectsPublishDispatchPathMismatches() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {});
        assertThrows(IllegalArgumentException.class, () -> broker.publishRuntime(projectFileAfter()));
        assertThrows(IllegalArgumentException.class, () -> broker.publishRuntime(editorExitAfter()));
        assertThrows(IllegalArgumentException.class, () -> broker.publishRuntimeSync(editorStartupAfter()));
        assertThrows(
                IllegalArgumentException.class,
                () -> broker.publishRuntimeSync(
                        new PluginConfigChangedEvent.Before("dev.example.p", "config.toml", Optional.of("k"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> broker.publishRuntimeCancellableScoped(EditorExitEvent.After.class, () -> {
                    throw new AssertionError("factory must not be invoked");
                }));
        scheduler.shutdown();
    }

    public static final class InvalidUiRootSubscriber {
        @SubscribeEvent(thread = EventThreadAffinity.UI)
        public void onAny(final TurboismEvent event) {}
    }

    public static final class InvalidUiLifecycleBarrierSubscriber {
        @SubscribeEvent(thread = EventThreadAffinity.UI)
        public void onExit(final EditorExitEvent.After event) {}
    }

    private static EditorStartupEvent.After editorStartupAfter() {
        return new EditorStartupEvent.After(new EditorLifecycleSnapshot("5.3.05", CLOCK.instant()));
    }

    private static PluginLifecycleEvent.After pluginLifecycleAfter() {
        return new PluginLifecycleEvent.After(new PluginLifecycleEvent(
                "dev.example.p", 1L, PluginLifecycleEvent.Phase.ENABLE, PluginLifecycleEvent.Outcome.SUCCEEDED));
    }

    private static CubismLogBatchEvent logBatch(final String message, final long nanos) {
        return new CubismLogBatchEvent(
                List.of(new CubismLogBatchEvent.Entry(CubismLogService.LogLevel.INFO, message, nanos)), 0L);
    }

    private static ProjectFileLifecycleEvent.After projectFileAfter() {
        final ProjectFileOperation operation = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.SAVE,
                Optional.of("doc-1"),
                "Hero.cmo3",
                Optional.of("Hero.cmo3"));
        return new ProjectFileLifecycleEvent.After(
                new ProjectFileOperationResult(operation, Optional.empty(), true, Optional.empty()));
    }

    private static EditorExitEvent.After editorExitAfter() {
        return new EditorExitEvent.After(
                new EditorExitResult(new EditorLifecycleSnapshot("5.3.05", CLOCK.instant()), true, Optional.empty()));
    }

    private static SelectionChangedEvent selectionChanged(final String paramId) {
        final SelectionSummary next = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(new ParameterId(paramId)),
                List.of(),
                List.of(),
                List.of());
        return new SelectionChangedEvent(SelectionSummary.empty(), next);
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

    private static void await(final CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleepQuietly(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    public record TestEvent(String value) implements TurboismEvent {}

    public record BlockerEvent(String value) implements TurboismEvent {}

    public static final class UiAnnotatedSubscriber {
        private final AtomicBoolean ranOnEdt;
        private final CountDownLatch delivered;

        UiAnnotatedSubscriber(final AtomicBoolean ranOnEdt, final CountDownLatch delivered) {
            this.ranOnEdt = ranOnEdt;
            this.delivered = delivered;
        }

        @SubscribeEvent(priority = EventPriority.HIGH, thread = EventThreadAffinity.UI)
        public void onEvent(final TestEvent event) {
            ranOnEdt.set(SwingUtilities.isEventDispatchThread());
            delivered.countDown();
        }
    }

    public static final class InvalidSyncUiSubscriber {
        @SubscribeEvent(thread = EventThreadAffinity.UI)
        public void onTransform(final ParameterValueEvent.Before event) {}
    }

    @ExceptionAdvice
    public static final class RecordingAdvice {
        private final List<FailureContext> contexts;
        private final CountDownLatch latch;

        RecordingAdvice(final List<FailureContext> contexts, final CountDownLatch latch) {
            this.contexts = contexts;
            this.latch = latch;
        }

        @HandlesException(IllegalStateException.class)
        public void handle(final IllegalStateException failure, final FailureContext context) {
            contexts.add(context);
            latch.countDown();
        }
    }
}
