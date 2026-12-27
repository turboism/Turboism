package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.core.runtime.work.PluginWorkSubmission;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.backup.BackupArtifact;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RuntimeEventBrokerTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void eventPublishedByOneFacadeReachesSubscriberOwnedByAnotherPlugin() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus publisher =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());
        final PluginEventBus subscriber =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), PermissionChecker.allowAll());
        final CountDownLatch delivered = new CountDownLatch(1);
        final AtomicReference<TestEvent> received = new AtomicReference<>();
        final TestEvent event = new TestEvent("cross-plugin");
        subscriber.subscribe(TestEvent.class, value -> {
            received.set(value);
            delivered.countDown();
        });

        publisher.publish(event);

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        assertSame(event, received.get());
        scheduler.shutdown();
    }

    public interface ParentTestEvent extends TurboismEvent {}

    public record SubTestEvent(String value) implements ParentTestEvent {}

    @Test
    void hasObserversForTracksSubscriptionsParentRoutesAndUnregistration() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("demand-test-owner");
        owner.activate();

        // 1. Initially false
        assertFalse(broker.hasObserversFor(SubTestEvent.class));

        // 2. Parent interface subscription
        final Registration reg1 = broker.subscribe(owner.key(), ParentTestEvent.class, ignored -> {});
        assertTrue(broker.hasObserversFor(SubTestEvent.class), "subtype demand covered by supertype subscription");

        // 3. Unregistration clears demand
        reg1.close();
        assertFalse(broker.hasObserversFor(SubTestEvent.class));

        // 4. Root interface (TurboismEvent) route
        final Registration reg2 = broker.subscribe(owner.key(), TurboismEvent.class, ignored -> {});
        assertTrue(broker.hasObserversFor(SubTestEvent.class));

        reg2.close();
        assertFalse(broker.hasObserversFor(SubTestEvent.class));
        scheduler.shutdown();
    }

    @Test
    void hasExactObserversForIgnoresSupertypeSubscriptionsAndTracksExactRoutes() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("exact-demand-owner");
        owner.activate();

        assertFalse(broker.hasExactObserversFor(SubTestEvent.class));

        final Registration parentReg = broker.subscribe(owner.key(), ParentTestEvent.class, ignored -> {});
        final Registration rootReg = broker.subscribe(owner.key(), TurboismEvent.class, ignored -> {});
        assertTrue(broker.hasObserversFor(SubTestEvent.class));
        assertFalse(
                broker.hasExactObserversFor(SubTestEvent.class),
                "supertype subscriptions must not satisfy hasExactObserversFor");

        final Registration exactReg = broker.subscribe(owner.key(), SubTestEvent.class, ignored -> {});
        assertTrue(broker.hasExactObserversFor(SubTestEvent.class));

        exactReg.close();
        assertFalse(broker.hasExactObserversFor(SubTestEvent.class));
        parentReg.close();
        rootReg.close();
        scheduler.shutdown();
    }

    @Test
    void subscriptionDemandListenerNotifiesOnSubscribeUnsubscribeAndOwnerClose() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final List<String> notifications = new ArrayList<>();
        broker.addSubscriptionDemandListener(
                type -> notifications.add(type.getSimpleName() + ":" + broker.hasObserversFor(SubTestEvent.class)));

        final RuntimeEventBroker.Owner firstOwner = broker.admit("demand-notify-first");
        firstOwner.activate();
        final Registration firstReg = broker.subscribe(firstOwner.key(), SubTestEvent.class, ignored -> {});
        firstReg.close();
        // Idempotent second close must not emit a duplicate notification.
        firstReg.close();

        final RuntimeEventBroker.Owner secondOwner = broker.admit("demand-notify-second");
        secondOwner.activate();
        broker.subscribe(secondOwner.key(), ParentTestEvent.class, ignored -> {});
        secondOwner.beginClosing();

        assertEquals(
                List.of("SubTestEvent:true", "SubTestEvent:false", "ParentTestEvent:true", "ParentTestEvent:false"),
                notifications);
        scheduler.shutdown();
    }

    @Test
    void closedRegistrationDoesNotChangePublicationSnapshot() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        final CountDownLatch closedDelivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, event -> {
            if ("block".equals(event.value())) {
                blockerEntered.countDown();
                await(releaseBlocker);
            }
        });
        final dev.turboism.sdk.plugin.Registration registration =
                broker.subscribe(subscriber.key(), TestEvent.class, event -> {
                    if ("queued".equals(event.value())) {
                        closedDelivered.countDown();
                    }
                });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("block"));
        assertTrue(blockerEntered.await(1, TimeUnit.SECONDS));
        broker.publish(publisher.key(), new TestEvent("queued"));
        registration.close();
        releaseBlocker.countDown();

        assertTrue(closedDelivered.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
    }

    @Test
    void closedRegistrationIsSkippedDuringSynchronousTransform() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.transform");
        final AtomicReference<dev.turboism.sdk.plugin.Registration> second = new AtomicReference<>();
        broker.subscribe(subscriber.key(), TestTransformEvent.class, event -> {
            event.value += 1;
            second.get().close();
        });
        second.set(broker.subscribe(subscriber.key(), TestTransformEvent.class, event -> event.value *= 2));
        subscriber.activate();

        final int transformed = broker.publishRuntimeCancellableTransform(
                        TestTransformEvent.class,
                        2,
                        value -> new TestTransformCallback(value),
                        event -> ((TestTransformEvent) event).value,
                        ignored -> true)
                .value();

        assertEquals(3, transformed);
        scheduler.shutdown();
    }

    @Test
    void manualSubscriberRunsWithPluginContextClassLoader() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final ClassLoader pluginClassLoader = new ClassLoader(RuntimeEventBrokerTest.class.getClassLoader()) {};
        final PluginEventBus eventBus =
                new PluginEventBus(broker, subscriber.key(), PermissionChecker.allowAll(), pluginClassLoader);
        final CountDownLatch delivered = new CountDownLatch(1);
        final AtomicReference<ClassLoader> observed = new AtomicReference<>();
        eventBus.subscribe(TestEvent.class, ignored -> {
            observed.set(Thread.currentThread().getContextClassLoader());
            delivered.countDown();
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("tccl"));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        assertSame(pluginClassLoader, observed.get());
        scheduler.shutdown();
    }

    @Test
    void admittedOwnerStagesSubscriptionsUntilActivation() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch delivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> delivered.countDown());
        publisher.activate();

        broker.publish(publisher.key(), new TestEvent("inactive-subscriber"));
        assertFalse(delivered.await(100, TimeUnit.MILLISECONDS));

        subscriber.activate();
        broker.publish(publisher.key(), new TestEvent("active-subscriber"));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
    }

    @Test
    void initializingOwnerMayPublishToAnnotatedSubscribersDuringLifecycle() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.initializing");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.active");
        final CountDownLatch manualDelivered = new CountDownLatch(1);
        final CountDownLatch annotatedDelivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> manualDelivered.countDown());
        broker.registerAnnotated(
                publisher.key(),
                new EntrypointSubscriberCatalog()
                        .inspect(List.of(new InitializingAnnotatedSubscriber(annotatedDelivered))));
        subscriber.activate();
        publisher.beginInitializing();

        broker.publish(publisher.key(), new TestEvent("init"));

        assertTrue(manualDelivered.await(1, TimeUnit.SECONDS));
        assertTrue(annotatedDelivered.await(1, TimeUnit.SECONDS));
        publisher.beginEnabling();
        publisher.activate();
        scheduler.shutdown();
    }

    @Test
    void enablingOwnerMayUseManualEventBusBeforeActivationCommit() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("dev.example.enabling");
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
        final CountDownLatch delivered = new CountDownLatch(1);
        owner.beginInitializing();
        owner.beginEnabling();

        eventBus.subscribe(TestEvent.class, ignored -> delivered.countDown());
        eventBus.publish(new TestEvent("enable"));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        owner.activate();
        scheduler.shutdown();
    }

    @Test
    void closingOwnerRejectsPublicationAndQuiescesWithoutInvokingQueuedWork() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch secondDelivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, event -> {
            if ("first".equals(event.value())) {
                entered.countDown();
                await(release);
            } else {
                secondDelivered.countDown();
            }
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("first"));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        broker.publish(publisher.key(), new TestEvent("second"));
        subscriber.beginClosing();

        assertFalse(subscriber.awaitQuiescence(Duration.ofMillis(50)));
        assertThrows(IllegalStateException.class, () -> broker.publish(subscriber.key(), new TestEvent("closed")));
        release.countDown();
        assertTrue(subscriber.awaitQuiescence(Duration.ofSeconds(1)));
        assertFalse(secondDelivered.await(100, TimeUnit.MILLISECONDS));
        subscriber.close();
        assertEquals(RuntimeEventBroker.OwnerLifecycle.CLOSED, subscriber.lifecycle());
        scheduler.shutdown();
    }

    @Test
    void staleGenerationCloseCannotDetachReplacementSubscriptions() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner first = broker.admit("dev.example.subscriber");
        final RuntimeEventBroker.Owner replacement = broker.admit("dev.example.subscriber");
        final CountDownLatch replacementDelivered = new CountDownLatch(1);
        broker.subscribe(first.key(), TestEvent.class, ignored -> {});
        broker.subscribe(replacement.key(), TestEvent.class, ignored -> replacementDelivered.countDown());
        publisher.activate();
        first.activate();
        replacement.activate();

        first.beginClosing();
        assertTrue(first.awaitQuiescence(Duration.ZERO));
        first.close();
        broker.publish(publisher.key(), new TestEvent("replacement"));

        assertTrue(replacementDelivered.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
    }

    @Test
    void manualSubscriberFailureIsContainedAsAnEventDiagnostic() throws Exception {
        final List<PluginWorkBudgetEvent> workDiagnostics = new CopyOnWriteArrayList<>();
        final List<RuntimeEventBroker.DeliveryDiagnostic> eventDiagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = scheduler(workDiagnostics);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, eventDiagnostics::add);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.failure"), PermissionChecker.allowAll());
        final CountDownLatch laterSubscriber = new CountDownLatch(1);
        eventBus.subscribe(TestEvent.class, ignored -> {
            throw new IllegalStateException("subscriber failed");
        });
        eventBus.subscribe(TestEvent.class, ignored -> laterSubscriber.countDown());

        eventBus.publish(new TestEvent("failure"));

        assertTrue(laterSubscriber.await(1, TimeUnit.SECONDS));
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (eventDiagnostics.stream()
                        .noneMatch(
                                event -> event.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED)
                && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertTrue(eventDiagnostics.stream()
                .anyMatch(event -> event.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED
                        && event.owner().pluginId().equals("dev.example.failure")));
        assertFalse(workDiagnostics.stream()
                .anyMatch(event -> event.pluginId().equals("dev.example.failure")
                        && event.phase() == PluginWorkBudgetEvent.Phase.FAILED));
        scheduler.shutdown();
    }

    @Test
    void parameterEventSubscriptionsRequireTheirDomainPermissions() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), (permissionId, operation) -> {
                    if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                        return;
                    }
                    throw new CubismPermissionException("missing " + permissionId);
                });

        assertThrows(
                CubismPermissionException.class,
                () -> eventBus.subscribe(ParameterValueEvent.Before.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class, () -> eventBus.subscribe(ParameterValueEvent.On.class, ignored -> {}));
        scheduler.shutdown();
    }

    @Test
    void pluginCannotPublishRuntimeOwnedParameterEvents() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());
        final ParameterValueEvent.After event = new ParameterValueEvent.After(new TestParameter(), 1.0F);

        assertThrows(IllegalArgumentException.class, () -> eventBus.publish(event));
        scheduler.shutdown();
    }

    @Test
    void pluginsCannotForgeRuntimeOwnedAppearanceOrBackupObservations() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());
        final AppearanceStatus nativeStatus = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                java.util.Optional.empty(),
                AppearanceBase.DARK,
                0L,
                java.util.Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new AppearanceChangedEvent(
                        nativeStatus,
                        new AppearanceStatus(
                                AppearanceStatus.Availability.AVAILABLE,
                                AppearanceStatus.Source.PLUGIN_OVERLAY,
                                java.util.Optional.of("theme"),
                                AppearanceBase.DARK,
                                1L,
                                java.util.Optional.empty()),
                        "dev.example.publisher")));
        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new BackupCompletedEvent(
                        1L, List.of(new BackupArtifact("model_backup.cmo3", 128L, false)), List.of())));
        scheduler.shutdown();
    }

    @Test
    void appearanceAndBackupSubscriptionsRequireDomainPermissions() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), (permissionId, operation) -> {
                    if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                        return;
                    }
                    throw new CubismPermissionException("missing " + permissionId);
                });

        assertThrows(
                CubismPermissionException.class, () -> eventBus.subscribe(AppearanceChangedEvent.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class, () -> eventBus.subscribe(BackupCompletedEvent.class, ignored -> {}));
        scheduler.shutdown();
    }

    @Test
    void selectionAndSceneTableSubscriptionsRequireDomainPermissions() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), (permissionId, operation) -> {
                    if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                        return;
                    }
                    throw new CubismPermissionException("missing " + permissionId);
                });

        assertThrows(
                CubismPermissionException.class, () -> eventBus.subscribe(SelectionChangedEvent.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> eventBus.subscribe(SceneTableHeaderClickEvent.class, ignored -> {}));
        scheduler.shutdown();
    }

    @Test
    void pluginsCannotForgeRuntimeOwnedSelectionOrSceneTableObservations() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());

        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty())));
        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new SceneTableHeaderClickEvent(
                        new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "name"))));
        scheduler.shutdown();
    }

    @Test
    void genericObservationSubscriptionsRequireDomainPermissions() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), (permissionId, operation) -> {
                    if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                        return;
                    }
                    throw new CubismPermissionException("missing " + permissionId);
                });

        assertThrows(
                CubismPermissionException.class,
                () -> eventBus.subscribe(dev.turboism.sdk.runtime.CubismLogBatchEvent.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> eventBus.subscribe(dev.turboism.sdk.performance.PerformanceSampleEvent.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> eventBus.subscribe(dev.turboism.sdk.action.ActionInvocationEvent.class, ignored -> {}));
        scheduler.shutdown();
    }

    @Test
    void pluginsCannotForgeGenericRuntimeObservations() {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus eventBus =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());

        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new dev.turboism.sdk.runtime.CubismLogBatchEvent(
                        List.of(new dev.turboism.sdk.runtime.CubismLogBatchEvent.Entry(
                                dev.turboism.sdk.runtime.CubismLogService.LogLevel.INFO, "forged", 1L)),
                        0L)));
        assertThrows(
                IllegalArgumentException.class,
                () -> eventBus.publish(new dev.turboism.sdk.action.ActionInvocationEvent(
                        "dev.example.publisher", "forged.action", java.util.Optional.empty(), false, false)));
        scheduler.shutdown();
    }

    @Test
    void reviewedFamilySubscriptionReceivesConcreteParameterState() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.observer");
        final CountDownLatch delivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), ParameterValueEvent.class, ignored -> delivered.countDown());
        subscriber.activate();

        broker.publishRuntime(new ParameterValueEvent.After(new TestParameter(), 1.0F));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
    }

    @Test
    void keyedRetainedEventsReplayMultipleInstancesInOrderAndEvictIndividually() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final Object key1 = new Object();
            final Object key2 = new Object();
            final Object key3 = new Object();
            broker.publishRuntimeRetained(new TestEvent("first"), key1);
            broker.publishRuntimeRetained(new TestEvent("second"), key2);
            broker.publishRuntimeRetained(new TestEvent("third"), key3);

            final RuntimeEventBroker.Owner firstLate = broker.admit("dev.example.keyed-late-1");
            final List<String> replayedAll = new CopyOnWriteArrayList<>();
            final CountDownLatch allLatch = new CountDownLatch(3);
            broker.subscribe(firstLate.key(), TestEvent.class, event -> {
                replayedAll.add(event.value());
                allLatch.countDown();
            });
            firstLate.activate();

            assertTrue(allLatch.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("first", "second", "third"), replayedAll);

            // Evict only the middle key; late subscribers must see first and third in publication order.
            broker.evictRuntimeRetained(TestEvent.class, key2);
            final RuntimeEventBroker.Owner secondLate = broker.admit("dev.example.keyed-late-2");
            final List<String> replayedRemaining = new CopyOnWriteArrayList<>();
            final CountDownLatch remainingLatch = new CountDownLatch(2);
            broker.subscribe(secondLate.key(), TestEvent.class, event -> {
                replayedRemaining.add(event.value());
                remainingLatch.countDown();
            });
            secondLate.activate();

            assertTrue(remainingLatch.await(1, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(List.of("first", "third"), replayedRemaining);

            // Evict remaining keys; late subscriber must see zero retained events.
            broker.evictRuntimeRetained(TestEvent.class, key1);
            broker.evictRuntimeRetained(TestEvent.class, key3);
            final RuntimeEventBroker.Owner thirdLate = broker.admit("dev.example.keyed-late-3");
            final List<String> replayedNone = new CopyOnWriteArrayList<>();
            broker.subscribe(thirdLate.key(), TestEvent.class, event -> replayedNone.add(event.value()));
            thirdLate.activate();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertTrue(replayedNone.isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void evictingRetainedPublishDeliversLiveEventClearsReplayAndSuppressesStaleConcurrentReplay() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final Object key1 = new Object();
            final Object key2 = new Object();
            broker.publishRuntimeRetained(
                    new SceneTableHeaderClickEvent(
                            new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "open-1")),
                    key1);
            broker.publishRuntimeRetained(
                    new SceneTableHeaderClickEvent(
                            new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "open-2")),
                    key2);

            // Pause activation replay of key1 inside permission check while key1 closes concurrently.
            final RuntimeEventBroker.Owner activatingOwner = broker.admit("dev.example.concurrent-activate");
            final AtomicBoolean armPause = new AtomicBoolean(false);
            final CountDownLatch replayPaused = new CountDownLatch(1);
            final CountDownLatch resumeReplay = new CountDownLatch(1);
            broker.bindOwnerPermissions(activatingOwner.key(), (permissionId, operation) -> {
                if (armPause.compareAndSet(true, false)) {
                    replayPaused.countDown();
                    await(resumeReplay);
                }
            });
            final List<String> observed = new CopyOnWriteArrayList<>();
            final CountDownLatch expectedDeliveries = new CountDownLatch(2);
            broker.subscribe(activatingOwner.key(), SceneTableHeaderClickEvent.class, event -> {
                observed.add(event.click().columnId());
                expectedDeliveries.countDown();
            });
            armPause.set(true);

            final Thread activator = new Thread(activatingOwner::activate, "keyed-replay-activate");
            activator.start();
            try {
                assertTrue(replayPaused.await(2, TimeUnit.SECONDS));
                broker.publishRuntimeEvictingRetained(
                        new SceneTableHeaderClickEvent(
                                new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "close-1")),
                        key1);
            } finally {
                resumeReplay.countDown();
                activator.join(2_000L);
            }
            assertFalse(activator.isAlive(), "activation replay must complete");
            assertTrue(expectedDeliveries.await(2, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));

            // Stale open-1 must be suppressed after live close-1, while independent key2 still replays.
            assertEquals(List.of("close-1", "open-2"), observed);

            // A subsequent late subscriber sees only open-2 and zero close-1 events.
            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.post-close-late");
            broker.bindOwnerPermissions(lateOwner.key(), PermissionChecker.allowAll());
            final List<String> lateObserved = new CopyOnWriteArrayList<>();
            final CountDownLatch lateLatch = new CountDownLatch(1);
            broker.subscribe(lateOwner.key(), SceneTableHeaderClickEvent.class, event -> {
                lateObserved.add(event.click().columnId());
                lateLatch.countDown();
            });
            lateOwner.activate();
            assertTrue(lateLatch.await(1, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(List.of("open-2"), lateObserved);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void singleSlotRetainedEventPreservesLatestWins() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            broker.publishRuntimeRetained(new TestEvent("v1"));
            broker.publishRuntimeRetained(new TestEvent("v2"));

            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.single-slot");
            final List<String> observed = new CopyOnWriteArrayList<>();
            final CountDownLatch latch = new CountDownLatch(1);
            broker.subscribe(lateOwner.key(), TestEvent.class, event -> {
                observed.add(event.value());
                latch.countDown();
            });
            lateOwner.activate();

            assertTrue(latch.await(1, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(List.of("v2"), observed);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void internalSubscriptionSkipsRetainedReplayWhileAdapterPreservesStartupReplay() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            broker.publishRuntimeRetained(new TestEvent("retained-before-subscribe"));

            // Active internal owner (pluginOwner defaults to ACTIVE) must skip retained replay.
            final PluginEventOwnerKey activeInternal = broker.pluginOwner("dev.example.internal-active");
            final List<String> activeInternalObserved = new CopyOnWriteArrayList<>();
            final CountDownLatch liveLatch = new CountDownLatch(1);
            broker.subscribeInternal(
                    activeInternal, TestEvent.class, dev.turboism.sdk.event.EventPriority.NORMAL, event -> {
                        activeInternalObserved.add(event.value());
                        if ("live-after-subscribe".equals(event.value())) {
                            liveLatch.countDown();
                        }
                    });

            // Staged internal owner must also skip retained replay upon activate().
            final RuntimeEventBroker.Owner stagedInternal = broker.admit("dev.example.internal-staged");
            final List<String> stagedInternalObserved = new CopyOnWriteArrayList<>();
            broker.subscribeInternal(
                    stagedInternal.key(),
                    TestEvent.class,
                    dev.turboism.sdk.event.EventPriority.NORMAL,
                    event -> stagedInternalObserved.add(event.value()));
            stagedInternal.activate();

            // Legacy lifecycle adapter must still receive retained replay upon activate().
            final RuntimeEventBroker.Owner adapterOwner = broker.admit("dev.example.legacy-adapter");
            final List<String> adapterObserved = new CopyOnWriteArrayList<>();
            final CountDownLatch adapterReplayLatch = new CountDownLatch(1);
            broker.subscribeAdapter(adapterOwner.key(), TestEvent.class, 0, 0, event -> {
                adapterObserved.add(event.value());
                adapterReplayLatch.countDown();
            });
            adapterOwner.activate();

            assertTrue(adapterReplayLatch.await(1, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertTrue(activeInternalObserved.isEmpty(), "active subscribeInternal must not receive retained replay");
            assertTrue(stagedInternalObserved.isEmpty(), "staged subscribeInternal must not receive retained replay");
            assertEquals(List.of("retained-before-subscribe"), adapterObserved);

            // Subsequent live events are still delivered to internal subscriptions.
            broker.publishRuntime(new TestEvent("live-after-subscribe"));
            assertTrue(liveLatch.await(1, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(List.of("live-after-subscribe"), activeInternalObserved);
            assertEquals(List.of("live-after-subscribe"), stagedInternalObserved);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void retainedRuntimeEventReplaysOnceAfterStagedSubscriberActivates() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        broker.publishRuntimeRetained(new TestEvent("latest"));
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.replay");
        final java.util.concurrent.atomic.AtomicInteger deliveries = new java.util.concurrent.atomic.AtomicInteger();
        final CountDownLatch delivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> {
            deliveries.incrementAndGet();
            delivered.countDown();
        });

        subscriber.activate();

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        // Intentionally assert nothing happens: verify no duplicate event is delivered within 50ms.
        Thread.sleep(50L);
        assertEquals(1, deliveries.get());
        scheduler.shutdown();
    }

    @Test
    void dispatchPlanInvalidatesWhenFamilySubscriberIsAdded() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.observer");
        subscriber.activate();
        broker.publishRuntime(new ParameterValueEvent.After(new TestParameter(), 1.0F));
        final CountDownLatch delivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), ParameterValueEvent.class, ignored -> delivered.countDown());

        broker.publishRuntime(new ParameterValueEvent.After(new TestParameter(), 2.0F));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
    }

    @Test
    void mailboxSaturationProducesStructuredDiagnostic() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 1, diagnostics::add);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> {
            entered.countDown();
            await(release);
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("running"));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        broker.publish(publisher.key(), new TestEvent("queued"));
        broker.publish(publisher.key(), new TestEvent("dropped"));

        assertEquals(1L, subscriber.droppedDeliveries());
        assertEquals(
                List.of(RuntimeEventBroker.DeliveryDiagnostic.Code.MAILBOX_SATURATED),
                diagnostics.stream()
                        .map(RuntimeEventBroker.DeliveryDiagnostic::code)
                        .toList());
        release.countDown();
        subscriber.beginClosing();
        assertTrue(subscriber.awaitQuiescence(Duration.ofSeconds(1)));
        scheduler.shutdown();
    }

    @Test
    void slowSubscriberDeliveryIsNotInterruptedByTaskTimeLimiter() throws Exception {
        // Given: a plugin executor whose task time limiter fires long before the subscriber
        // returns. Event delivery must not inherit that wall-clock interrupt.
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(50, 1, 8, ignored -> {}, CLOCK),
                ignored -> {});
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, diagnostics::add);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch delivered = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean();
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> {
            try {
                Thread.sleep(200L);
            } catch (InterruptedException exception) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
                return;
            }
            delivered.countDown();
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("slow"));

        assertTrue(
                delivered.await(2, TimeUnit.SECONDS),
                "a subscriber slower than the task timeout must still finish its delivery");
        assertFalse(interrupted.get(), "event delivery must never interrupt a subscriber");
        assertTrue(
                diagnostics.stream()
                        .noneMatch(diagnostic ->
                                diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED),
                "no subscriber failure may be reported for a merely slow delivery: " + diagnostics);
        scheduler.shutdown();
    }

    @Test
    void eventDeliveryDoesNotCompeteWithSaturatedTaskExecutor() throws Exception {
        // Given: one worker and a queue of one; plugin task work saturates both.
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(500, 1, 1, ignored -> {}, CLOCK),
                ignored -> {});
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch delivered = new CountDownLatch(1);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> delivered.countDown());
        publisher.activate();
        subscriber.activate();

        final CountDownLatch blockerRunning = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final RuntimeCancellationToken token = new RuntimeCancellationToken();
        final PluginTask saturatingTask =
                new PluginTask("plugin.compute.normal", "dev.example.subscriber", "saturating work", "none");
        final PluginWorkSubmission running = scheduler.submitLightweight(saturatingTask, token, () -> {
            blockerRunning.countDown();
            await(release);
        });
        assertTrue(running.accepted());
        assertTrue(blockerRunning.await(1, TimeUnit.SECONDS));
        assertTrue(
                scheduler.submitLightweight(saturatingTask, token, () -> {}).accepted(),
                "the queue slot must be occupied so the task executor is saturated");

        broker.publish(publisher.key(), new TestEvent("delivery"));

        assertTrue(
                delivered.await(2, TimeUnit.SECONDS),
                "event delivery must not queue behind the saturated plugin task executor");
        release.countDown();
        scheduler.shutdown();
    }

    @Test
    void eventDeliveryFailuresDoNotOpenTheTaskCircuitBreaker() throws Exception {
        // Given: drains that exceed the task time limiter must not charge the task circuit.
        final List<PluginWorkBudgetEvent> workDiagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(50, 1, 8, workDiagnostics::add, CLOCK),
                workDiagnostics::add);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final int rounds = 4;
        final List<CountDownLatch> entered = new ArrayList<>();
        final List<CountDownLatch> release = new ArrayList<>();
        final AtomicInteger entries = new AtomicInteger();
        for (int index = 0; index < rounds; index++) {
            entered.add(new CountDownLatch(1));
            release.add(new CountDownLatch(1));
        }
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> {
            final int slot = entries.incrementAndGet() - 1;
            if (slot < rounds) {
                entered.get(slot).countDown();
                await(release.get(slot));
            }
        });
        publisher.activate();
        subscriber.activate();

        // Four drains each blocked past the 50ms task timeout: enough to open the task
        // circuit if delivery timeouts were charged to it.
        for (int index = 0; index < rounds; index++) {
            broker.publish(publisher.key(), new TestEvent("blocked-" + index));
            assertTrue(entered.get(index).await(1, TimeUnit.SECONDS));
            Thread.sleep(100L);
            release.get(index).countDown();
            // Let the drain finish so the next publication schedules a fresh drain task.
            Thread.sleep(50L);
        }

        final PluginWorkSubmission submission = scheduler.submitLightweight(
                new PluginTask("plugin.compute.normal", "dev.example.subscriber", "probe", "none"),
                new RuntimeCancellationToken(),
                () -> {});
        assertTrue(submission.accepted(), "event drain failures must not open the plugin task circuit breaker");
        scheduler.shutdown();
    }

    @Test
    void slowSubscriberIsDiagnosedOncePerOwnerAndEventType() throws Exception {
        // Given: a broker whose slow-delivery threshold is small enough to trip in-test.
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(30));
        final RuntimeEventBroker.Owner publisher = broker.admit("dev.example.publisher");
        final RuntimeEventBroker.Owner subscriber = broker.admit("dev.example.subscriber");
        final CountDownLatch delivered = new CountDownLatch(2);
        broker.subscribe(subscriber.key(), TestEvent.class, ignored -> {
            try {
                Thread.sleep(60L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            delivered.countDown();
        });
        publisher.activate();
        subscriber.activate();

        broker.publish(publisher.key(), new TestEvent("one"));
        broker.publish(publisher.key(), new TestEvent("two"));

        assertTrue(delivered.await(2, TimeUnit.SECONDS));
        awaitTrue(() -> diagnostics.stream()
                .anyMatch(
                        diagnostic -> diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW));
        // The second delivery's dedup check runs right after its latch: give the drain a beat.
        // Intentionally assert nothing happens: two slow deliveries of one owner/type pair must diagnose exactly once.
        Thread.sleep(100L);
        assertEquals(
                1,
                diagnostics.stream()
                        .filter(diagnostic ->
                                diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW)
                        .count(),
                "two slow deliveries of one owner/type pair must diagnose exactly once");
        scheduler.shutdown();
    }

    @Test
    void slowSynchronousTransformSubscriberIsDiagnosedOncePerOwnerAndEventType() {
        // Given: a broker whose slow-delivery threshold is small enough to trip in-test.
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(30));
        final RuntimeEventBroker.Owner slow = broker.admit("dev.example.slow-transform");
        final RuntimeEventBroker.Owner fast = broker.admit("dev.example.fast-transform");
        final AtomicInteger slowTransformations = new AtomicInteger();
        final AtomicReference<Integer> fastValue = new AtomicReference<>();
        broker.subscribe(slow.key(), TestTransformEvent.class, event -> {
            sleepQuietly(60L);
            event.value += 1;
            slowTransformations.incrementAndGet();
        });
        broker.subscribe(fast.key(), TestTransformEvent.class, event -> fastValue.set(event.value));
        slow.activate();
        fast.activate();

        // When: the same synchronous transform runs twice, through both transform overloads.
        final int first = broker.publishRuntimeCancellableTransform(
                        TestTransformEvent.class,
                        1,
                        TestTransformCallback::new,
                        event -> ((TestTransformEvent) event).value,
                        ignored -> true)
                .value();
        final float second = broker.publishRuntimeCancellableTransform(
                        TestTransformEvent.class,
                        (float) first,
                        value -> new TestTransformCallback(value.intValue()),
                        event -> (float) ((TestTransformEvent) event).value)
                .value();

        // Then: the slow subscriber never changes delivery semantics...
        assertEquals(2, slowTransformations.get());
        assertEquals(3, second);
        assertEquals(2, fastValue.get());
        // ...and its host-thread cost is reported exactly once for the owner/event-type pair.
        assertEquals(
                1,
                diagnostics.stream()
                        .filter(diagnostic ->
                                diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW)
                        .count(),
                () -> diagnostics.toString());
        assertEquals(
                slow.key(),
                diagnostics.stream()
                        .filter(diagnostic ->
                                diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW)
                        .findFirst()
                        .orElseThrow()
                        .owner());
        scheduler.shutdown();
    }

    @Test
    void publishRuntimeSyncRunsOnCallerThreadIsolatesFailuresHonorsUnloadBarrierAndDiagnosesSlowSubscribers() {
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(30));
        final RuntimeEventBroker.Owner failingOwner = broker.admit("dev.example.sync-failing");
        final RuntimeEventBroker.Owner slowOwner = broker.admit("dev.example.sync-slow");
        final RuntimeEventBroker.Owner closedOwner = broker.admit("dev.example.sync-closed");
        final List<String> order = new ArrayList<>();
        final AtomicReference<Thread> observedThread = new AtomicReference<>();

        broker.subscribe(failingOwner.key(), TestEvent.class, event -> {
            order.add("failing:" + event.value());
            throw new IllegalStateException("boom");
        });
        broker.subscribe(slowOwner.key(), TestEvent.class, event -> {
            observedThread.set(Thread.currentThread());
            sleepQuietly(50L);
            order.add("slow:" + event.value());
        });
        broker.subscribe(closedOwner.key(), TestEvent.class, event -> order.add("closed:" + event.value()));

        failingOwner.activate();
        slowOwner.activate();
        closedOwner.activate();
        closedOwner.beginClosing();

        broker.publishRuntimeSync(new TestEvent("sync-before"));
        order.add("after-publish");

        assertSame(Thread.currentThread(), observedThread.get());
        assertEquals(List.of("failing:sync-before", "slow:sync-before", "after-publish"), order);
        assertTrue(diagnostics.stream()
                .anyMatch(
                        diagnostic -> diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED
                                && diagnostic.owner().equals(failingOwner.key())));
        assertTrue(diagnostics.stream()
                .anyMatch(diagnostic -> diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW
                        && diagnostic.owner().equals(slowOwner.key())));
        scheduler.shutdown();
    }

    private static void sleepQuietly(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitTrue(final java.util.function.BooleanSupplier condition) {
        Await.condition("condition did not become true in time", condition, Duration.ofSeconds(2));
    }

    @Test
    void taskAttributionBelongsToSubscriberRatherThanPublisher() throws Exception {
        final List<PluginWorkBudgetEvent> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeScheduler scheduler = scheduler(diagnostics);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final PluginEventBus publisher =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.publisher"), PermissionChecker.allowAll());
        final PluginEventBus subscriber =
                new PluginEventBus(broker, broker.pluginOwner("dev.example.subscriber"), PermissionChecker.allowAll());
        final CountDownLatch delivered = new CountDownLatch(1);
        subscriber.subscribe(TestEvent.class, ignored -> delivered.countDown());

        publisher.publish(new TestEvent("attributed"));

        assertTrue(delivered.await(1, TimeUnit.SECONDS));
        assertEquals(List.of(), diagnostics);
        scheduler.shutdown();
    }

    @Test
    void publishRuntimeCancellableSkipsInactiveSubscriptionAndShortCircuitsOnFirstVeto() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.order");
            final List<String> invoked = new ArrayList<>();
            final AtomicReference<Registration> closedByFirst = new AtomicReference<>();

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                invoked.add("first");
                closedByFirst.get().close();
            });
            closedByFirst.set(broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                invoked.add("second-closed");
                event.cancel("must not run");
            }));
            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                invoked.add("third-vetoes");
                event.cancel("veto-from-third");
            });
            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                invoked.add("fourth-short-circuited");
                event.cancel("veto-from-fourth");
            });
            owner.activate();

            final var reason = broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "settings.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });

            assertEquals(java.util.Optional.of("veto-from-third"), reason);
            assertEquals(List.of("first", "third-vetoes"), invoked);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableRetainsVetoReasonWhenSubscriberThrowsAfterCancel() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.throw");
            final AtomicBoolean secondCalled = new AtomicBoolean(false);

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                event.cancel("retained-before-throw");
                throw new IllegalStateException("boom after cancel");
            });
            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> secondCalled.set(true));
            owner.activate();

            final var reason = broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "settings.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });

            assertEquals(java.util.Optional.of("retained-before-throw"), reason);
            assertFalse(secondCalled.get(), "subsequent subscribers must be skipped after retained veto + throw");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableEnforcesReentrancyDepthLimitWithoutStackOverflow() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.reentrant");
            final AtomicInteger depthObserved = new AtomicInteger(0);

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                depthObserved.incrementAndGet();
                broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                    final var cb = PluginConfigChangedEvent.Before.openCallback(
                            "dev.example.p", "loop.json", java.util.Optional.empty());
                    return new RuntimeEventBroker.CancellableCallback() {
                        @Override
                        public CancellableEvent event() {
                            return cb.event();
                        }

                        @Override
                        public void close() {
                            cb.close();
                        }
                    };
                });
            });
            owner.activate();

            broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "loop.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });

            assertEquals(16, depthObserved.get());

            // Verify depth counter cleanly unwound to 0 so a subsequent call runs normally.
            depthObserved.set(0);
            broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "loop.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });
            assertEquals(16, depthObserved.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableTransformShortCircuitsAnEmptyDispatchPlan() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, diagnostics::add);
            final List<String> factories = new ArrayList<>();

            final RuntimeEventBroker.TransformResult<Float> result = broker.publishRuntimeCancellableTransform(
                    ParameterValueEvent.Before.class,
                    0.25F,
                    value -> {
                        factories.add("factory:" + value);
                        return new TestTransformCallback(0);
                    },
                    event -> 1.0F);

            assertEquals(0.25F, result.value());
            assertFalse(result.isCancelled());
            assertEquals(List.of(), factories, "no transform event may be allocated without a routed subscriber");
            assertEquals(List.of(), diagnostics, "an unobserved transform must not report at all");

            assertThrows(
                    NullPointerException.class,
                    () -> broker.publishRuntimeCancellableTransform(
                            null, 1.0F, value -> new TestTransformCallback(0), event -> 1.0F));
            assertThrows(
                    NullPointerException.class,
                    () -> broker.publishRuntimeCancellableTransform(
                            ParameterValueEvent.Before.class, 1.0F, null, event -> 1.0F));
            assertThrows(
                    NullPointerException.class,
                    () -> broker.publishRuntimeCancellableTransform(
                            ParameterValueEvent.Before.class, 1.0F, value -> new TestTransformCallback(0), null));
            assertThrows(
                    NullPointerException.class,
                    () -> broker.publishRuntimeCancellableTransform(
                            ParameterValueEvent.Before.class,
                            "candidate",
                            value -> new TestTransformCallback(0),
                            event -> "candidate",
                            null));

            // A routed subscriber keeps the full transform pipeline, so the fast path is conditional.
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.transform.empty-plan");
            broker.subscribe(
                    owner.key(), ParameterValueEvent.Before.class, event -> event.setValue(event.value() + 1.0F));
            owner.activate();
            factories.clear();

            final RuntimeEventBroker.TransformResult<Float> transformed = broker.publishRuntimeCancellableTransform(
                    ParameterValueEvent.Before.class,
                    0.25F,
                    value -> {
                        factories.add("factory:" + value);
                        final var callback = ParameterValueEvent.Before.openCallback(new TestParameter(), 0.25F, value);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public TurboismEvent event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((ParameterValueEvent.Before) event).value());

            assertFalse(transformed.isCancelled());
            assertEquals(1.25F, transformed.value());
            assertEquals(List.of("factory:0.25"), factories);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableScopedShortCircuitsAnEmptyDispatchPlan() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, diagnostics::add);
            final List<String> factories = new ArrayList<>();

            final java.util.Optional<String> reason =
                    broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                        factories.add("factory");
                        final var callback = PluginConfigChangedEvent.Before.openCallback(
                                "dev.example.p", "settings.json", java.util.Optional.empty());
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public CancellableEvent event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });

            assertEquals(java.util.Optional.empty(), reason);
            assertEquals(List.of(), factories, "no cancellable event may be allocated without a routed subscriber");
            assertEquals(List.of(), diagnostics, "an unobserved veto probe must not report at all");
            assertThrows(NullPointerException.class, () -> broker.publishRuntimeCancellableScoped(null, () -> null));
            assertThrows(
                    NullPointerException.class,
                    () -> broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, null));

            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.empty-plan");
            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> event.cancel("blocked"));
            owner.activate();
            factories.clear();

            final java.util.Optional<String> vetoed =
                    broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                        factories.add("factory");
                        final var callback = PluginConfigChangedEvent.Before.openCallback(
                                "dev.example.p", "settings.json", java.util.Optional.empty());
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public CancellableEvent event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });

            assertEquals(java.util.Optional.of("blocked"), vetoed);
            assertEquals(List.of("factory"), factories);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void emptyAndInactiveDispatchPlansSkipReentrancyDepthCheckAtMaxDepth() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 8, diagnostics::add);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.empty-at-max-depth");
            final RuntimeEventBroker.Owner inactiveOwner = broker.admit("dev.example.veto.inactive");
            final AtomicInteger depthObserved = new AtomicInteger(0);
            final List<String> shortCircuitFactories = new ArrayList<>();

            // Stage subscriptions that are closed before dispatch so their plan entries are inactive.
            final var closedTransform = broker.subscribe(
                    inactiveOwner.key(),
                    dev.turboism.sdk.cubism.event.PartOpacityEvent.Before.class,
                    event -> event.cancel("closed"));
            final var closedScoped = broker.subscribe(
                    inactiveOwner.key(),
                    dev.turboism.sdk.cubism.event.PartNameEvent.Before.class,
                    event -> event.cancel("closed"));
            closedTransform.close();
            closedScoped.close();

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, event -> {
                final int depth = depthObserved.incrementAndGet();
                if (depth == 16) {
                    // At MAX_SYNC_VETO_REENTRANCY_DEPTH (16), empty and inactive-only plans must
                    // short-circuit before touching syncVetoDepth and must not emit diagnostics.
                    final RuntimeEventBroker.TransformResult<Float> emptyTransform =
                            broker.publishRuntimeCancellableTransform(
                                    ParameterValueEvent.Before.class,
                                    0.5F,
                                    value -> {
                                        shortCircuitFactories.add("empty-transform");
                                        return new TestTransformCallback(0);
                                    },
                                    ignored -> 1.0F);
                    assertEquals(0.5F, emptyTransform.value());
                    assertFalse(emptyTransform.isCancelled());

                    final java.util.Optional<String> emptyScoped = broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.DrawableOpacityEvent.Before.class, () -> {
                                shortCircuitFactories.add("empty-scoped");
                                return null;
                            });
                    assertEquals(java.util.Optional.empty(), emptyScoped);

                    final RuntimeEventBroker.TransformResult<Float> inactiveTransform =
                            broker.publishRuntimeCancellableTransform(
                                    dev.turboism.sdk.cubism.event.PartOpacityEvent.Before.class,
                                    0.75F,
                                    value -> {
                                        shortCircuitFactories.add("inactive-transform");
                                        return new TestTransformCallback(0);
                                    },
                                    ignored -> 1.0F);
                    assertEquals(0.75F, inactiveTransform.value());
                    assertFalse(inactiveTransform.isCancelled());

                    final java.util.Optional<String> inactiveScoped = broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.PartNameEvent.Before.class, () -> {
                                shortCircuitFactories.add("inactive-scoped");
                                return null;
                            });
                    assertEquals(java.util.Optional.empty(), inactiveScoped);
                    assertEquals(
                            List.of(),
                            diagnostics,
                            "empty and inactive-only plans must not trigger reentrancy diagnostics");
                }
                broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                    final var cb = PluginConfigChangedEvent.Before.openCallback(
                            "dev.example.p", "loop.json", java.util.Optional.empty());
                    return new RuntimeEventBroker.CancellableCallback() {
                        @Override
                        public CancellableEvent event() {
                            return cb.event();
                        }

                        @Override
                        public void close() {
                            cb.close();
                        }
                    };
                });
            });
            owner.activate();

            broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "loop.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });

            assertEquals(16, depthObserved.get());
            assertEquals(List.of(), shortCircuitFactories);
            assertEquals(
                    1,
                    diagnostics.size(),
                    "only the 17th active reentrant dispatch should report a reentrancy diagnostic");
            assertEquals(
                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED,
                    diagnostics.get(0).code());
            assertEquals(
                    PluginConfigChangedEvent.Before.class.getName(),
                    diagnostics.get(0).eventType());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableClosesCallbackScopeSoPostCloseCancelFails() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.veto.scope");
            final AtomicReference<PluginConfigChangedEvent.Before> leaked = new AtomicReference<>();

            broker.subscribe(owner.key(), PluginConfigChangedEvent.Before.class, leaked::set);
            owner.activate();

            final var reason = broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
                final var cb = PluginConfigChangedEvent.Before.openCallback(
                        "dev.example.p", "scope.json", java.util.Optional.empty());
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public CancellableEvent event() {
                        return cb.event();
                    }

                    @Override
                    public void close() {
                        cb.close();
                    }
                };
            });

            assertTrue(reason.isEmpty());
            assertThrows(IllegalStateException.class, () -> leaked.get().cancel("too late"));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishRuntimeCancellableTransformSupportsTransformAndVetoWithShortCircuit() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.transform.veto");
            final AtomicBoolean thirdCalled = new AtomicBoolean(false);
            final AtomicReference<ParameterValueEvent.Before> leaked = new AtomicReference<>();

            broker.subscribe(owner.key(), ParameterValueEvent.Before.class, event -> {
                leaked.set(event);
                event.setValue(event.value() + 5.0F);
            });
            broker.subscribe(owner.key(), ParameterValueEvent.Before.class, event -> {
                if (event.value() > 10.0F) {
                    event.cancel("exceeded threshold");
                    throw new RuntimeException("post-veto exception");
                }
            });
            broker.subscribe(owner.key(), ParameterValueEvent.Before.class, event -> thirdCalled.set(true));
            owner.activate();

            // Non-vetoed path transforms normally.
            final var allowed = broker.publishRuntimeCancellableTransform(
                    ParameterValueEvent.Before.class,
                    2.0F,
                    v -> {
                        final var cb = ParameterValueEvent.Before.openCallback(new TestParameter(), 1.0F, v);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public TurboismEvent event() {
                                return cb.event();
                            }

                            @Override
                            public void close() {
                                cb.close();
                            }
                        };
                    },
                    e -> ((ParameterValueEvent.Before) e).value(),
                    Float::isFinite);
            assertFalse(allowed.isCancelled());
            assertEquals(7.0F, allowed.value());
            assertTrue(thirdCalled.get());
            assertThrows(IllegalStateException.class, () -> leaked.get().cancel("closed"));

            // Vetoed path retains reason across non-fatal throw and short-circuits third subscriber.
            thirdCalled.set(false);
            final var vetoed = broker.publishRuntimeCancellableTransform(
                    ParameterValueEvent.Before.class,
                    8.0F,
                    v -> {
                        final var cb = ParameterValueEvent.Before.openCallback(new TestParameter(), 1.0F, v);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public TurboismEvent event() {
                                return cb.event();
                            }

                            @Override
                            public void close() {
                                cb.close();
                            }
                        };
                    },
                    e -> ((ParameterValueEvent.Before) e).value(),
                    Float::isFinite);
            assertTrue(vetoed.isCancelled());
            assertEquals(java.util.Optional.of("exceeded threshold"), vetoed.cancellationReason());
            assertFalse(thirdCalled.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void repeatedRetainedEvictionsKeepSubscriberRetainedSequencesBounded() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 1024);
            final RuntimeEventBroker.Owner activeOwner = broker.admit("dev.example.evict-bounded-active");
            final RuntimeEventBroker.Owner supertypeOwner = broker.admit("dev.example.evict-bounded-super");
            final List<String> closedEvents = new CopyOnWriteArrayList<>();
            broker.subscribe(activeOwner.key(), SceneTableHeaderClickEvent.class, event -> {
                if (event.click().columnId().startsWith("close-")) {
                    closedEvents.add(event.click().columnId());
                }
            });
            broker.subscribe(supertypeOwner.key(), TurboismEvent.class, ignored -> {});
            activeOwner.activate();
            supertypeOwner.activate();

            final int cycles = 300;
            for (int i = 0; i < cycles; i++) {
                final Object retentionKey = new Object();
                broker.publishRuntimeRetained(
                        new SceneTableHeaderClickEvent(
                                new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "open-" + i)),
                        retentionKey);
                if (i % 2 == 0) {
                    broker.publishRuntimeEvictingRetained(
                            new SceneTableHeaderClickEvent(
                                    new SceneTableService.HeaderClick(SceneTableService.SCENE_TABLE_ID, "close-" + i)),
                            retentionKey);
                } else {
                    broker.evictRuntimeRetained(SceneTableHeaderClickEvent.class, retentionKey);
                }
            }

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(cycles / 2, closedEvents.size(), "active subscriber must receive every live close event");
            assertEquals(
                    0,
                    broker.retainedSequenceCount(activeOwner.key()),
                    "evicted retention keys must not accumulate in exact subscriber retainedSequences");
            assertEquals(
                    0,
                    broker.retainedSequenceCount(supertypeOwner.key()),
                    "evicted retention keys must not accumulate in supertype subscriber retainedSequences");

            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.evict-bounded-late");
            final List<String> lateObserved = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    lateOwner.key(),
                    SceneTableHeaderClickEvent.class,
                    event -> lateObserved.add(event.click().columnId()));
            lateOwner.activate();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertTrue(lateObserved.isEmpty(), "late subscriber must not receive any evicted retained snapshots");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void syncRetainedDeliveryDuringInitializingAndEnablingDoesNotDuplicateOnActivate() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner initializingOwner = broker.admit("dev.example.sync-retained-init");
            final RuntimeEventBroker.Owner enablingOwner = broker.admit("dev.example.sync-retained-enabling");
            final AtomicInteger initCount = new AtomicInteger();
            final AtomicInteger enablingCount = new AtomicInteger();

            broker.subscribe(
                    initializingOwner.key(), EditorStartupEvent.Before.class, ignored -> initCount.incrementAndGet());
            broker.subscribe(
                    enablingOwner.key(), EditorStartupEvent.Before.class, ignored -> enablingCount.incrementAndGet());

            initializingOwner.beginInitializing();
            enablingOwner.beginInitializing();
            enablingOwner.beginEnabling();

            broker.publishRuntimeSyncRetained(
                    new EditorStartupEvent.Before(new EditorLifecycleSnapshot("5.3.05", CLOCK.instant())));

            assertEquals(1, initCount.get(), "INITIALIZING deliverWhileEnabling subscriber receives sync event once");
            assertEquals(1, enablingCount.get(), "ENABLING deliverWhileEnabling subscriber receives sync event once");

            initializingOwner.beginEnabling();
            initializingOwner.activate();
            enablingOwner.activate();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));

            assertEquals(1, initCount.get(), "activate() replay must not duplicate sync retained delivery");
            assertEquals(1, enablingCount.get(), "activate() replay must not duplicate sync retained delivery");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void remoteSlowDeliveryUsesConcreteEventTypeNameForCriticalityAndDiagnostics() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(10));
            final RuntimeEventBroker.Owner remoteOwner = broker.admit("dev.example.remote-broad-critical");
            final AtomicReference<Long> routeIdRef = new AtomicReference<>(0L);
            final CountDownLatch routeCaptured = new CountDownLatch(1);
            broker.subscribe(
                    remoteOwner.key(),
                    TurboismEvent.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.ASYNC,
                    true,
                    ignored -> {
                        routeIdRef.compareAndSet(0L, RuntimeEventBroker.currentDeliveryRouteId());
                        routeCaptured.countDown();
                    });
            remoteOwner.activate();

            broker.publishRuntime(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            assertTrue(routeCaptured.await(1, TimeUnit.SECONDS));
            final long routeId = routeIdRef.get();
            assertTrue(routeId > 0L);

            final long slowNanos = Duration.ofMillis(50).toNanos();
            final String criticalFileEvent = ProjectFileLifecycleEvent.Before.class.getName();
            final String criticalStartupEvent = EditorStartupEvent.After.class.getName();
            for (int i = 0; i < 5; i++) {
                broker.reportAsyncSubscriberDuration(remoteOwner.key(), criticalFileEvent, slowNanos, routeId);
                broker.reportAsyncSubscriberDuration(remoteOwner.key(), criticalStartupEvent, slowNanos, routeId);
            }

            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW
                                    && criticalFileEvent.equals(d.eventType())),
                    "slow diagnostic must report concrete ProjectFileLifecycleEvent.Before name");
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW
                                    && criticalStartupEvent.equals(d.eventType())),
                    "slow diagnostic must report concrete EditorStartupEvent.After name");
            assertTrue(
                    diagnostics.stream()
                            .noneMatch(
                                    d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED),
                    "critical concrete lifecycle events must never quarantine a broad TurboismEvent route");

            final String nonCriticalEvent = ParameterValueEvent.After.class.getName();
            for (int i = 0; i < EventDeliveryDiagnostics.DEFAULT_SLOW_QUARANTINE_THRESHOLD; i++) {
                broker.reportAsyncSubscriberDuration(remoteOwner.key(), nonCriticalEvent, slowNanos, routeId);
            }

            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED
                                    && nonCriticalEvent.equals(d.eventType())),
                    "consecutive slow non-critical concrete events must still quarantine the route");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void coalescedMailboxSeparatesDistinctRetentionKeysWhileCoalescingSameKey() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.coalesce-retention-key");
            final CountDownLatch blockerEntered = new CountDownLatch(1);
            final CountDownLatch releaseBlocker = new CountDownLatch(1);
            final List<String> deliveredParams = new CopyOnWriteArrayList<>();

            broker.subscribe(owner.key(), TestEvent.class, event -> {
                blockerEntered.countDown();
                await(releaseBlocker);
            });
            broker.subscribe(owner.key(), SelectionChangedEvent.class, event -> {
                if (!event.currentSelection().selectedParameterIds().isEmpty()) {
                    deliveredParams.add(event.currentSelection()
                            .selectedParameterIds()
                            .get(0)
                            .value());
                }
            });
            owner.activate();

            broker.publishRuntime(new TestEvent("block-drain"));
            assertTrue(blockerEntered.await(1, TimeUnit.SECONDS));

            final Object keyA = new Object();
            final Object keyB = new Object();
            broker.publishRuntimeRetained(selectionChanged("a1"), keyA);
            broker.publishRuntimeRetained(selectionChanged("a2"), keyA);
            broker.publishRuntimeRetained(selectionChanged("b1"), keyB);
            broker.publishRuntimeRetained(selectionChanged("b2"), keyB);

            releaseBlocker.countDown();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));

            assertEquals(
                    List.of("a2", "b2"),
                    deliveredParams,
                    "distinct retentionKeys must coalesce independently and preserve each instance's latest snapshot");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void remoteSlowDeliveryRejectsSpoofedCriticalNameOnNonCriticalRouteAndNeverDowngradesCriticalRoute()
            throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, diagnostics::add, ignored -> {}, Duration.ofMillis(10));
            final RuntimeEventBroker.Owner nonCriticalOwner = broker.admit("dev.example.remote-spoof-non-critical");
            final RuntimeEventBroker.Owner criticalOwner = broker.admit("dev.example.remote-spoof-critical");
            final AtomicReference<Long> nonCriticalRouteId = new AtomicReference<>(0L);
            final AtomicReference<Long> criticalRouteId = new AtomicReference<>(0L);
            final CountDownLatch routesCaptured = new CountDownLatch(2);

            broker.subscribe(
                    nonCriticalOwner.key(),
                    SelectionChangedEvent.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.ASYNC,
                    true,
                    ignored -> {
                        if (nonCriticalRouteId.compareAndSet(0L, RuntimeEventBroker.currentDeliveryRouteId())) {
                            routesCaptured.countDown();
                        }
                    });
            broker.subscribe(
                    criticalOwner.key(),
                    EditorStartupEvent.After.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.ASYNC,
                    true,
                    ignored -> {
                        if (criticalRouteId.compareAndSet(0L, RuntimeEventBroker.currentDeliveryRouteId())) {
                            routesCaptured.countDown();
                        }
                    });
            nonCriticalOwner.activate();
            criticalOwner.activate();

            broker.publishRuntime(selectionChanged("seed"));
            broker.publishRuntime(new EditorStartupEvent.After(new EditorLifecycleSnapshot("5.3.05", CLOCK.instant())));
            assertTrue(routesCaptured.await(1, TimeUnit.SECONDS));

            final long slowNanos = Duration.ofMillis(50).toNanos();
            final String spoofedCriticalName = ProjectFileLifecycleEvent.Before.class.getName();
            final String untrustedRawName = "evil.untrusted.SpoofedEvent";
            for (int i = 0; i < EventDeliveryDiagnostics.DEFAULT_SLOW_QUARANTINE_THRESHOLD; i++) {
                final String reported = i == 0 ? untrustedRawName : spoofedCriticalName;
                broker.reportAsyncSubscriberDuration(
                        nonCriticalOwner.key(), reported, slowNanos, nonCriticalRouteId.get());
            }

            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.owner().equals(nonCriticalOwner.key())
                                    && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED
                                    && SelectionChangedEvent.class.getName().equals(d.eventType())),
                    "spoofed critical eventTypeName must not allow a non-critical route to evade quarantine");
            assertTrue(
                    diagnostics.stream()
                            .noneMatch(d -> spoofedCriticalName.equals(d.eventType())
                                    || untrustedRawName.equals(d.eventType())),
                    "untrusted or incompatible eventTypeName must never be forwarded into diagnostics");

            final String spoofedNonCriticalName = SelectionChangedEvent.class.getName();
            for (int i = 0; i < EventDeliveryDiagnostics.DEFAULT_SLOW_QUARANTINE_THRESHOLD + 2; i++) {
                broker.reportAsyncSubscriberDuration(
                        criticalOwner.key(), spoofedNonCriticalName, slowNanos, criticalRouteId.get());
            }

            assertTrue(
                    diagnostics.stream()
                            .anyMatch(d -> d.owner().equals(criticalOwner.key())
                                    && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW
                                    && EditorStartupEvent.After.class.getName().equals(d.eventType())),
                    "critical route slow diagnostic must fall back to the validated route type");
            assertTrue(
                    diagnostics.stream()
                            .noneMatch(d -> d.owner().equals(criticalOwner.key())
                                    && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED),
                    "spoofed non-critical eventTypeName must never downgrade and quarantine a critical route");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void coalescedEvictingPublishReplacesQueuedLiveRetainedEventWithoutLeakingSequence() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.coalesce-evict-order");
            final CountDownLatch blockerEntered = new CountDownLatch(1);
            final CountDownLatch releaseBlocker = new CountDownLatch(1);
            final List<String> deliveredParams = new CopyOnWriteArrayList<>();

            broker.subscribe(owner.key(), TestEvent.class, event -> {
                blockerEntered.countDown();
                await(releaseBlocker);
            });
            broker.subscribe(owner.key(), SelectionChangedEvent.class, event -> {
                if (!event.currentSelection().selectedParameterIds().isEmpty()) {
                    deliveredParams.add(event.currentSelection()
                            .selectedParameterIds()
                            .get(0)
                            .value());
                }
            });
            owner.activate();

            broker.publishRuntime(new TestEvent("block-drain"));
            assertTrue(blockerEntered.await(1, TimeUnit.SECONDS));

            final Object keyA = new Object();
            final Object keyB = new Object();
            broker.publishRuntimeRetained(selectionChanged("a1"), keyA);
            broker.publishRuntimeRetained(selectionChanged("b1"), keyB);
            broker.publishRuntimeEvictingRetained(selectionChanged("a-closed"), keyA);

            releaseBlocker.countDown();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));

            assertEquals(
                    List.of("b1", "a-closed"),
                    deliveredParams,
                    "evicting publish must drop stale queued coalesced snapshot and deliver only the live close event");
            assertEquals(
                    1,
                    broker.retainedSequenceCount(owner.key()),
                    "evicted key must be removed from retainedSequences while keeping unrelated keyB");

            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.coalesce-evict-late");
            final List<String> lateDelivered = new CopyOnWriteArrayList<>();
            broker.subscribe(lateOwner.key(), SelectionChangedEvent.class, event -> {
                if (!event.currentSelection().selectedParameterIds().isEmpty()) {
                    lateDelivered.add(event.currentSelection()
                            .selectedParameterIds()
                            .get(0)
                            .value());
                }
            });
            lateOwner.activate();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(
                    List.of("b1"),
                    lateDelivered,
                    "late subscriber must receive only retained keyB and not evicted keyA");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void evictionSequenceCeilingDoesNotEvictNewerRetainedSequenceOrQueuedReplay() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final EventOwnerGenerations generations = new EventOwnerGenerations(scheduler, 64);
            final PluginEventOwnerKey ownerKey = new PluginEventOwnerKey("dev.example.evict-ceiling", 1L);
            final EventOwnerGenerations.OwnerMailbox mailbox = generations.registerActive(ownerKey);
            final EventSubscription<SelectionChangedEvent> subscription = new EventSubscription<>(
                    1L,
                    ownerKey,
                    SelectionChangedEvent.class,
                    EventPriority.NORMAL,
                    EventThreadAffinity.ASYNC,
                    0,
                    0,
                    true,
                    false,
                    true,
                    ignored -> {});
            final RetainedEventKey key = RetainedEventKey.of(SelectionChangedEvent.class, "slot-1");
            final SelectionChangedEvent newerEvent = selectionChanged("newer-seq-2");

            final EventDelivery newerDelivery = new EventDelivery(newerEvent, subscription, key, 2L, true);
            mailbox.enqueue(newerDelivery, RuntimeEventContractCatalog.DeliveryLane.COALESCED, key, 2L, null);

            // Simulate a stale eviction for sequence 1 arriving after sequence 2 was published/enqueued.
            mailbox.evictRetained(subscription, key, 1L);

            synchronized (mailbox.monitor()) {
                assertEquals(
                        1,
                        subscription.retainedSequenceCount(),
                        "stale eviction ceiling must not remove newer claimed sequence 2");
                assertFalse(
                        subscription.claimRetainedSequence(key, 2L),
                        "newer sequence 2 must remain claimed after stale eviction for sequence 1");
            }
            final EventDelivery polled = mailbox.nextDelivery();
            assertNotNull(polled, "stale eviction ceiling must not drop newer queued replay for sequence 2");
            assertSame(newerEvent, polled.event());
            mailbox.deliveryFinished();
        } finally {
            scheduler.shutdown();
        }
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

    private static RuntimeScheduler scheduler() {
        return scheduler(new CopyOnWriteArrayList<>());
    }

    private static RuntimeScheduler scheduler(final List<PluginWorkBudgetEvent> diagnostics) {
        return RuntimeTestKit.scheduler(CLOCK, 1, 8, diagnostics);
    }

    private static final class TestParameter implements Parameter {
        @Override
        public ParameterId id() {
            return new ParameterId("ParamAngleX");
        }

        @Override
        public float getValue() {
            return 1.0F;
        }

        @Override
        public float getMinimumValue() {
            return -30.0F;
        }

        @Override
        public float getMaximumValue() {
            return 30.0F;
        }

        @Override
        public float getDefaultValue() {
            return 0.0F;
        }

        @Override
        public void setValue(final float value) {}
    }

    public static final class InitializingAnnotatedSubscriber {
        private final CountDownLatch delivered;

        private InitializingAnnotatedSubscriber(final CountDownLatch delivered) {
            this.delivered = delivered;
        }

        @SubscribeEvent
        public void onEvent(final TestEvent event) {
            delivered.countDown();
        }
    }

    @Test
    void pluginEventBusAsRemoteAsyncRegisterDescriptorForwardsRemoteAsyncDelivery() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final PluginEventOwnerKey owner = broker.pluginOwner("dev.test.remote-descriptor");
        final PluginEventBus remoteBus =
                new PluginEventBus(broker, owner, PermissionChecker.allowAll()).asRemoteAsync();
        final AtomicInteger received = new AtomicInteger();
        final java.lang.reflect.Method handlerMethod =
                InitializingAnnotatedSubscriber.class.getDeclaredMethod("onEvent", TestEvent.class);
        final EventSubscriberDescriptor nonBridgedDescriptor = new EventSubscriberDescriptor(
                new InitializingAnnotatedSubscriber(new CountDownLatch(1)),
                handlerMethod,
                TestEvent.class,
                EventPriority.NORMAL,
                EventThreadAffinity.ASYNC,
                0,
                0,
                "InitializingAnnotatedSubscriber#onEvent",
                event -> received.incrementAndGet(),
                null,
                false,
                null,
                null);
        assertFalse(nonBridgedDescriptor.isBridged(), "descriptor itself is non-bridged");

        try (Registration reg = remoteBus.registerDescriptor(nonBridgedDescriptor)) {
            final java.lang.reflect.Field registryField = RuntimeEventBroker.class.getDeclaredField("registry");
            registryField.setAccessible(true);
            final EventSubscriptionRegistry registry = (EventSubscriptionRegistry) registryField.get(broker);
            final List<? extends EventSubscription<?>> subs = registry.exactRoute(TestEvent.class);
            assertEquals(1, subs.size());
            assertTrue(
                    subs.get(0).remoteAsyncDelivery(),
                    "PluginEventBus.asRemoteAsync().registerDescriptor must mark subscription as remoteAsyncDelivery");

            broker.publishRuntime(new TestEvent("ping"));
            assertEquals(1, received.get());
        }
    }

    @Test
    void subscribeInterleavedWithConcurrentBeginClosingAndCloseNeverLeaksSubscription() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            broker.publishRuntimeRetained(new TestEvent("retained-bootstrap"));

            for (int iteration = 0; iteration < 200; iteration++) {
                final RuntimeEventBroker.Owner owner = broker.admit("dev.test.concurrent.close." + iteration);
                owner.activate();
                final CountDownLatch ready = new CountDownLatch(2);
                final CountDownLatch go = new CountDownLatch(1);
                final AtomicReference<Throwable> unexpectedFailure = new AtomicReference<>();

                final Thread subscriberThread = new Thread(
                        () -> {
                            ready.countDown();
                            await(go);
                            try {
                                broker.subscribe(owner.key(), TestEvent.class, ignored -> {});
                            } catch (IllegalStateException expectedWhenClosingOrClosed) {
                                // Expected when close wins the race before registration.
                            } catch (Throwable other) {
                                unexpectedFailure.compareAndSet(null, other);
                            }
                        },
                        "subscribe-race-" + iteration);

                final Thread closerThread = new Thread(
                        () -> {
                            ready.countDown();
                            await(go);
                            try {
                                owner.beginClosing();
                                assertTrue(owner.awaitQuiescence(Duration.ofSeconds(5)));
                                owner.close();
                            } catch (Throwable other) {
                                unexpectedFailure.compareAndSet(null, other);
                            }
                        },
                        "close-race-" + iteration);

                subscriberThread.start();
                closerThread.start();
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                go.countDown();
                subscriberThread.join(5_000L);
                closerThread.join(5_000L);

                assertFalse(subscriberThread.isAlive(), "subscriber thread must finish");
                assertFalse(closerThread.isAlive(), "closer thread must finish");
                if (unexpectedFailure.get() != null) {
                    throw new AssertionError("Unexpected failure in iteration " + iteration, unexpectedFailure.get());
                }
                assertFalse(
                        broker.hasObserversFor(TestEvent.class),
                        "Closed owner must not leave a leaked EventSubscription in iteration " + iteration);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void quiesceListenerRuntimeExceptionIsIsolatedAndReportedWithoutInterruptingRemainingListeners() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final List<RuntimeEventBroker.DeliveryDiagnostic> reported = new CopyOnWriteArrayList<>();
            final EventDeliveryDiagnostics diagnostics =
                    new EventDeliveryDiagnostics(reported::add, Duration.ofSeconds(5));
            final EventOwnerGenerations generations = new EventOwnerGenerations(scheduler, 64, diagnostics);
            final PluginEventOwnerKey key = generations.nextGeneration("dev.test.quiesce.isolation");
            generations.register(key);
            generations.activate(key, () -> {});

            final List<String> executed = new ArrayList<>();
            generations.whenQuiesced(key, () -> executed.add("first"));
            generations.whenQuiesced(key, () -> {
                executed.add("throwing");
                throw new IllegalStateException("quiesce listener boom");
            });
            generations.whenQuiesced(key, () -> executed.add("third"));

            assertTrue(generations.beginClosing(key));
            assertEquals(List.of("first", "throwing", "third"), executed);
            assertEquals(1, reported.size());
            assertEquals(key, reported.get(0).owner());
            assertEquals(
                    EventOwnerGenerations.QUIESCE_LISTENER_EVENT_TYPE,
                    reported.get(0).eventType());
            assertEquals(
                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED,
                    reported.get(0).code());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void quiesceListenerFatalErrorPropagatesImmediately() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final EventDeliveryDiagnostics diagnostics =
                    new EventDeliveryDiagnostics(ignored -> {}, Duration.ofSeconds(5));
            final EventOwnerGenerations generations = new EventOwnerGenerations(scheduler, 64, diagnostics);
            final PluginEventOwnerKey key = generations.nextGeneration("dev.test.quiesce.fatal");
            generations.register(key);
            generations.activate(key, () -> {});

            final AtomicBoolean afterFatalRan = new AtomicBoolean();
            generations.whenQuiesced(key, () -> {
                throw new OutOfMemoryError("fatal quiesce test");
            });
            generations.whenQuiesced(key, () -> afterFatalRan.set(true));

            assertThrows(OutOfMemoryError.class, () -> generations.beginClosing(key));
            assertFalse(afterFatalRan.get(), "fatal Error must propagate immediately without running later listeners");
        } finally {
            scheduler.shutdown();
        }
    }

    public record TestEvent(String value) implements TurboismEvent {}

    private static final class TestTransformEvent implements TurboismEvent {
        private int value;

        private TestTransformEvent(final int value) {
            this.value = value;
        }
    }

    private static final class TestTransformCallback implements RuntimeEventBroker.TransformCallback {
        private final TestTransformEvent event;

        private TestTransformCallback(final int value) {
            event = new TestTransformEvent(value);
        }

        @Override
        public TurboismEvent event() {
            return event;
        }

        @Override
        public void close() {}
    }
}
