package dev.turboism.adapter.cubism.tempsnapshot;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.host.connect.DynamicModelingTempSnapshotService;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TempSnapshotVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ModelingTempSnapshotLifecycleEvent} and deferred
 * {@link CubismOperationLifecycleEvent} integration in {@link RuntimeModelingTempSnapshotService}
 * and {@link DynamicModelingTempSnapshotService}.
 */
final class ModelingTempSnapshotLifecycleEventsTest {

    private static final RuntimeModelingTempSnapshotService.EdtExecutor DIRECT_EDT =
            new RuntimeModelingTempSnapshotService.EdtExecutor() {
                @Override
                public <T> T run(final java.util.function.Supplier<T> action) {
                    return action.get();
                }
            };

    private RuntimeModelingTempSnapshotServiceTest.FakeModelingViewContext modelingView;

    @BeforeEach
    void setUpFakeHost() {
        RuntimeModelingTempSnapshotServiceTest.FakeController.INSTANCE =
                new RuntimeModelingTempSnapshotServiceTest.FakeController();
        modelingView = new RuntimeModelingTempSnapshotServiceTest.FakeModelingViewContext();
        final RuntimeModelingTempSnapshotServiceTest.FakeAppController app =
                new RuntimeModelingTempSnapshotServiceTest.FakeAppController();
        app.currentViewContext = modelingView;
        RuntimeModelingTempSnapshotServiceTest.FakeAppController.instance = app;
    }

    @AfterEach
    void tearDownFakeHost() {
        RuntimeModelingTempSnapshotServiceTest.FakeAppController.instance = null;
    }

    @Test
    void saveShowToggleAndHideEmitOrderedDomainAndDeferredSemanticSequences() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.tempsnapshot.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingTempSnapshotLifecycleEvents lifecycleEvents = new ModelingTempSnapshotLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            try (RuntimeModelingTempSnapshotService service = newService(lifecycleEvents, DIRECT_EDT)) {
                assertTrue(service.isVetoGuarded());

                // 1. save(0)
                final TempSnapshotOperationResult saveResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("save:0"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> service.save(0));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.APPLIED, saveResult.status());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SAVE:0",
                                "Semantic:Before:MANAGE_MODELING_TEMP_SNAPSHOT:TURBOISM_API:save:0",
                                "Domain:Before:SAVE:0",
                                "Domain:On:SAVE:0",
                                "Domain:After:SAVE:0:true",
                                "Semantic:On:MANAGE_MODELING_TEMP_SNAPSHOT",
                                "Semantic:After:MANAGE_MODELING_TEMP_SNAPSHOT:true"),
                        events);

                // 2. show(0)
                events.clear();
                final TempSnapshotOperationResult showResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("show:0"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> service.show(0));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.APPLIED, showResult.status());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SHOW:0",
                                "Semantic:Before:MANAGE_MODELING_TEMP_SNAPSHOT:TURBOISM_API:show:0",
                                "Domain:Before:SHOW:0",
                                "Domain:On:SHOW:0",
                                "Domain:After:SHOW:0:true",
                                "Semantic:On:MANAGE_MODELING_TEMP_SNAPSHOT",
                                "Semantic:After:MANAGE_MODELING_TEMP_SNAPSHOT:true"),
                        events);

                // 3. toggle(0)
                events.clear();
                final TempSnapshotOperationResult toggleResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("toggle:0"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> service.toggle(0));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.APPLIED, toggleResult.status());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:TOGGLE:0",
                                "Semantic:Before:MANAGE_MODELING_TEMP_SNAPSHOT:TURBOISM_API:toggle:0",
                                "Domain:Before:TOGGLE:0",
                                "Domain:On:TOGGLE:0",
                                "Domain:After:TOGGLE:0:true",
                                "Semantic:On:MANAGE_MODELING_TEMP_SNAPSHOT",
                                "Semantic:After:MANAGE_MODELING_TEMP_SNAPSHOT:true"),
                        events);

                // 4. hide() -> slotIndex == -1
                events.clear();
                final TempSnapshotOperationResult hideResult = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("hide"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        service::hide);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.NO_OP, hideResult.status());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:HIDE:-1",
                                "Semantic:Before:MANAGE_MODELING_TEMP_SNAPSHOT:TURBOISM_API:hide",
                                "Domain:Before:HIDE:-1",
                                "Domain:On:HIDE:-1",
                                "Domain:After:HIDE:-1:true",
                                "Semantic:On:MANAGE_MODELING_TEMP_SNAPSHOT",
                                "Semantic:After:MANAGE_MODELING_TEMP_SNAPSHOT:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksHostMutationAndEmitsNoDownstreamOrSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.tempsnapshot.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), ModelingTempSnapshotLifecycleEvent.BeforeVeto.class, e -> e.cancel("snapshot locked"));
            broker.subscribe(
                    owner.key(), ModelingTempSnapshotLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ModelingTempSnapshotLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ModelingTempSnapshotLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingTempSnapshotLifecycleEvents lifecycleEvents = new ModelingTempSnapshotLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            try (RuntimeModelingTempSnapshotService service = newService(lifecycleEvents, DIRECT_EDT)) {
                final LifecycleOperationVetoedException ex = assertThrows(
                        LifecycleOperationVetoedException.class,
                        () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                                admitted -> semantic.runWithOutcome(
                                        CubismOperation.MANAGE_MODELING_TEMP_SNAPSHOT,
                                        CubismOperationOrigin.TURBOISM_API,
                                        Optional.of("save:1"),
                                        admitted::getAsBoolean,
                                        Boolean::booleanValue),
                                () -> service.save(1)));
                assertTrue(ex.getMessage().contains("snapshot locked"));
                assertTrue(
                        RuntimeModelingTempSnapshotServiceTest.FakeController.INSTANCE.savedSlots.isEmpty(),
                        "Vetoed save must not invoke host controller");
                assertFalse(service.state().slots().get(1).saved());

                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertTrue(downstream.isEmpty(), "Vetoed write must emit no Before/On/After or semantic events");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCallbackEnforcesOpenWindowAndThreadAffinity() throws Exception {
        final AtomicReference<ModelingTempSnapshotLifecycleEvent.BeforeVeto> captured = new AtomicReference<>();
        try (ModelingTempSnapshotLifecycleEvent.BeforeVeto.Callback callback =
                ModelingTempSnapshotLifecycleEvent.BeforeVeto.openCallback(
                        ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 2, Optional.of("slot=2"))) {
            captured.set(callback.event());
            assertEquals(
                    ModelingTempSnapshotLifecycleEvent.Operation.SAVE,
                    callback.event().operation());
            assertEquals(2, callback.event().slotIndex());
            assertEquals(Optional.of("slot=2"), callback.event().detail());

            final AtomicReference<Throwable> crossThreadError = new AtomicReference<>();
            final Thread other = new Thread(() -> {
                try {
                    callback.event().cancel("wrong-thread");
                } catch (Throwable error) {
                    crossThreadError.set(error);
                }
            });
            other.start();
            other.join(2000L);
            assertTrue(
                    crossThreadError.get() instanceof IllegalStateException,
                    "Cross-thread cancel must throw IllegalStateException");
            assertFalse(callback.event().isCancelled());
        }
        assertThrows(IllegalStateException.class, () -> captured.get().cancel("after-close"));
    }

    @Test
    void nonSucceededStatusesAndHostExceptionsEmitAfterSucceededFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.tempsnapshot.failure");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingTempSnapshotLifecycleEvents lifecycleEvents = new ModelingTempSnapshotLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            // 1. SLOT_EMPTY -> After(false), no On
            try (RuntimeModelingTempSnapshotService service = newService(lifecycleEvents, DIRECT_EDT)) {
                final TempSnapshotOperationResult emptyResult = service.show(0);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.SLOT_EMPTY, emptyResult.status());
                assertEquals(
                        List.of("Domain:BeforeVeto:SHOW:0", "Domain:Before:SHOW:0", "Domain:After:SHOW:0:false"),
                        events);

                // 2. NOT_MODELING_VIEW -> After(false), no On
                events.clear();
                RuntimeModelingTempSnapshotServiceTest.FakeAppController.instance.currentViewContext =
                        new RuntimeModelingTempSnapshotServiceTest.FakeAnimationViewContext();
                final TempSnapshotOperationResult wrongView = service.save(0);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.NOT_MODELING_VIEW, wrongView.status());
                assertEquals(
                        List.of("Domain:BeforeVeto:SAVE:0", "Domain:Before:SAVE:0", "Domain:After:SAVE:0:false"),
                        events);
            }

            // 3. Thrown host exception -> After(false), no On
            events.clear();
            final RuntimeModelingTempSnapshotService.EdtExecutor failingEdt =
                    new RuntimeModelingTempSnapshotService.EdtExecutor() {
                        @Override
                        public <T> T run(final java.util.function.Supplier<T> action) {
                            throw new IllegalStateException("simulated temp snapshot host failure");
                        }
                    };
            try (RuntimeModelingTempSnapshotService service = newService(lifecycleEvents, failingEdt)) {
                assertThrows(IllegalStateException.class, () -> service.save(0));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of("Domain:BeforeVeto:SAVE:0", "Domain:Before:SAVE:0", "Domain:After:SAVE:0:false"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nestedReentrantCallIsGuardedAgainstDuplicateLifecycleEmission() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.tempsnapshot.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingTempSnapshotLifecycleEvents lifecycleEvents = new ModelingTempSnapshotLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            try (RuntimeModelingTempSnapshotService service = newService(lifecycleEvents, DIRECT_EDT)) {
                final AtomicBoolean nestedTriggered = new AtomicBoolean();
                broker.subscribe(owner.key(), ModelingTempSnapshotLifecycleEvent.Before.class, e -> {
                    if (nestedTriggered.compareAndSet(false, true)) {
                        service.save(1);
                    }
                });

                final TempSnapshotOperationResult result = service.save(0);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(TempSnapshotOperationStatus.APPLIED, result.status());
                assertTrue(nestedTriggered.get());
                assertEquals(List.of(1, 0), RuntimeModelingTempSnapshotServiceTest.FakeController.INSTANCE.savedSlots);
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SAVE:0",
                                "Domain:Before:SAVE:0",
                                "Domain:On:SAVE:0",
                                "Domain:After:SAVE:0:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void dynamicServiceDelegatesIsVetoGuardedAndPermissionBoundariesEnforced() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.tempsnapshot.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingTempSnapshotLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingTempSnapshotLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingTempSnapshotLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ModelingTempSnapshotLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.tempsnapshot.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_TEMP_SNAPSHOT_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(
                    () -> interceptBus.subscribe(ModelingTempSnapshotLifecycleEvent.BeforeVeto.class, e -> {}));

            final ModelingTempSnapshotLifecycleEvents lifecycleEvents = new ModelingTempSnapshotLifecycleEvents();
            try (RuntimeModelingTempSnapshotService runtime = newService(lifecycleEvents, DIRECT_EDT)) {
                final DynamicModelingTempSnapshotService dynamic = new DynamicModelingTempSnapshotService();
                assertFalse(dynamic.isVetoGuarded());
                dynamic.connect(runtime);
                assertTrue(dynamic.isVetoGuarded());
                dynamic.deactivate();
                assertFalse(dynamic.isVetoGuarded());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    private static RuntimeModelingTempSnapshotService newService(
            final ModelingTempSnapshotLifecycleEvents lifecycleEvents,
            final RuntimeModelingTempSnapshotService.EdtExecutor edt) {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                TempSnapshotVerificationManifest.ADAPTER_SLICE_ID,
                TempSnapshotVerificationManifest.CAPABILITY_IDS,
                RuntimeModelingTempSnapshotServiceTest.buildSelectors(),
                ModelingTempSnapshotLifecycleEventsTest.class.getClassLoader());
        return new RuntimeModelingTempSnapshotService(resolver, lifecycleEvents, edt);
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ModelingTempSnapshotLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation() + ":" + e.slotIndex()));
        broker.subscribe(
                owner.key(),
                ModelingTempSnapshotLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation() + ":" + e.slotIndex()));
        broker.subscribe(
                owner.key(),
                ModelingTempSnapshotLifecycleEvent.On.class,
                e -> events.add("Domain:On:" + e.operation() + ":" + e.slotIndex()));
        broker.subscribe(
                owner.key(),
                ModelingTempSnapshotLifecycleEvent.After.class,
                e -> events.add("Domain:After:" + e.operation() + ":" + e.slotIndex() + ":" + e.succeeded()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.Before.class,
                e -> events.add("Semantic:Before:"
                        + e.operation().operation()
                        + ":"
                        + e.operation().origin()
                        + ":"
                        + e.operation().subjectId().orElse("")));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.On.class,
                e -> events.add("Semantic:On:" + e.operation().operation()));
        broker.subscribe(
                owner.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> events.add("Semantic:After:" + e.operation().operation() + ":" + e.confirmed()));
    }
}
