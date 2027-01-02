package dev.turboism.adapter.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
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
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ModelingSoloLifecycleEvent} and deferred {@link CubismOperationLifecycleEvent}
 * integration in {@link EditorModelingSoloAccess} and {@link ModelingSoloCoordinator}.
 */
final class ModelingSoloLifecycleEventsTest {

    @AfterEach
    void resetFakeHost() {
        EditorModelingSoloAccessTest.FakeAppController.currentInstance = null;
    }

    @Test
    void updateAndAllConvenienceMethodsEmitSingleDedicatedOperationAndDeferredSemanticLifecycle() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingsolo.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            final List<ModelingSoloStateChangedEvent> stateEvents = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);
            broker.subscribe(owner.key(), ModelingSoloStateChangedEvent.class, stateEvents::add);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingSoloLifecycleEvents lifecycleEvents = new ModelingSoloLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final EditorModelingSoloAccessTest.FakeModelingView view =
                    new EditorModelingSoloAccessTest.FakeModelingView();
            EditorModelingSoloAccessTest.FakeAppController.currentInstance =
                    new EditorModelingSoloAccessTest.FakeAppController(view);

            try (ModelingSoloCoordinator coordinator = new ModelingSoloCoordinator(lifecycleEvents)) {
                coordinator.attachEventBroker(broker);
                coordinator.connect(EditorModelingSoloAccessTest.createResolver("5.3.05"));
                assertTrue(coordinator.isVetoGuarded());

                // 1. update -> UPDATE
                final ModelingSoloState updated = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.UPDATE_MODELING_SOLO,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("update"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> coordinator.update(new ModelingSoloUpdateRequest(
                                Optional.of(true),
                                Optional.of(List.of("ObjA")),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty())));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertTrue(updated.active());
                assertEquals(1, stateEvents.size());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:UPDATE",
                                "Semantic:Before:UPDATE_MODELING_SOLO:TURBOISM_API:update",
                                "Domain:Before:UPDATE",
                                "Domain:On:UPDATE",
                                "Domain:After:UPDATE:true",
                                "Semantic:On:UPDATE_MODELING_SOLO",
                                "Semantic:After:UPDATE_MODELING_SOLO:true"),
                        events);

                // 2. setActive -> SET_ACTIVE (no duplicate UPDATE)
                events.clear();
                DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.UPDATE_MODELING_SOLO,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("setActive:false"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> coordinator.setActive(false));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_ACTIVE",
                                "Semantic:Before:UPDATE_MODELING_SOLO:TURBOISM_API:setActive:false",
                                "Domain:Before:SET_ACTIVE",
                                "Domain:On:SET_ACTIVE",
                                "Domain:After:SET_ACTIVE:true",
                                "Semantic:On:UPDATE_MODELING_SOLO",
                                "Semantic:After:UPDATE_MODELING_SOLO:true"),
                        events);

                // 3. setTargetObjectIds -> SET_TARGET_OBJECTS
                events.clear();
                coordinator.setTargetObjectIds(List.of("ObjB"));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_TARGET_OBJECTS",
                                "Domain:Before:SET_TARGET_OBJECTS",
                                "Domain:On:SET_TARGET_OBJECTS",
                                "Domain:After:SET_TARGET_OBJECTS:true"),
                        events);

                // 4. setMaskColor -> SET_MASK_COLOR
                events.clear();
                coordinator.setMaskColor(new Color(0.1f, 0.2f, 0.3f, 0.8f));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_MASK_COLOR",
                                "Domain:Before:SET_MASK_COLOR",
                                "Domain:On:SET_MASK_COLOR",
                                "Domain:After:SET_MASK_COLOR:true"),
                        events);

                // 5. setApplyOpacity -> SET_APPLY_OPACITY
                events.clear();
                coordinator.setApplyOpacity(false);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_APPLY_OPACITY",
                                "Domain:Before:SET_APPLY_OPACITY",
                                "Domain:On:SET_APPLY_OPACITY",
                                "Domain:After:SET_APPLY_OPACITY:true"),
                        events);

                // 6. setApplyColor -> SET_APPLY_COLOR
                events.clear();
                coordinator.setApplyColor(false);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_APPLY_COLOR",
                                "Domain:Before:SET_APPLY_COLOR",
                                "Domain:On:SET_APPLY_COLOR",
                                "Domain:After:SET_APPLY_COLOR:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksHostMutationAndEmitsNoDownstreamSemanticOrStateChangedEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingsolo.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), ModelingSoloLifecycleEvent.BeforeVeto.class, e -> e.cancel("solo locked"));
            broker.subscribe(owner.key(), ModelingSoloLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ModelingSoloLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ModelingSoloLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(owner.key(), ModelingSoloStateChangedEvent.class, e -> downstream.add("StateChanged"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingSoloLifecycleEvents lifecycleEvents = new ModelingSoloLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final EditorModelingSoloAccessTest.FakeModelingView view =
                    new EditorModelingSoloAccessTest.FakeModelingView();
            EditorModelingSoloAccessTest.FakeAppController.currentInstance =
                    new EditorModelingSoloAccessTest.FakeAppController(view);

            try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(
                    EditorModelingSoloAccessTest.createResolver("5.3.05"),
                    event -> broker.publishRuntime(event),
                    lifecycleEvents)) {
                assertTrue(access.isVetoGuarded());
                assertFalse(access.state().active());

                final LifecycleOperationVetoedException ex = assertThrows(
                        LifecycleOperationVetoedException.class,
                        () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                                admitted -> semantic.runWithOutcome(
                                        CubismOperation.UPDATE_MODELING_SOLO,
                                        CubismOperationOrigin.TURBOISM_API,
                                        Optional.of("setActive:true"),
                                        admitted::getAsBoolean,
                                        Boolean::booleanValue),
                                () -> access.setActive(true)));
                assertTrue(ex.getMessage().contains("solo locked"));
                assertFalse(access.state().active(), "Vetoed setActive must not mutate host state");

                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertTrue(
                        downstream.isEmpty(),
                        "Vetoed write must emit no Before/On/After, semantic, or ModelingSoloStateChangedEvent");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCallbackEnforcesOpenWindowAndThreadAffinity() throws Exception {
        final AtomicReference<ModelingSoloLifecycleEvent.BeforeVeto> captured = new AtomicReference<>();
        try (ModelingSoloLifecycleEvent.BeforeVeto.Callback callback =
                ModelingSoloLifecycleEvent.BeforeVeto.openCallback(
                        ModelingSoloLifecycleEvent.Operation.SET_MASK_COLOR, Optional.of("rgba"))) {
            captured.set(callback.event());
            assertEquals(
                    ModelingSoloLifecycleEvent.Operation.SET_MASK_COLOR,
                    callback.event().operation());
            assertEquals(Optional.of("rgba"), callback.event().detail());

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
    void hostFailureEmitsAfterSucceededFalseWithoutOnOrStateChangedEvent() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingsolo.failure");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            final List<ModelingSoloStateChangedEvent> stateEvents = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingSoloLifecycleEvents lifecycleEvents = new ModelingSoloLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final EditorModelingSoloAccessTest.FakeModelingView view =
                    new EditorModelingSoloAccessTest.FakeModelingView();
            view.failOnSetApplyColor = true;
            EditorModelingSoloAccessTest.FakeAppController.currentInstance =
                    new EditorModelingSoloAccessTest.FakeAppController(view);

            try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(
                    EditorModelingSoloAccessTest.createResolver("5.3.05"), stateEvents::add, lifecycleEvents)) {
                assertThrows(VerifiedAccessException.class, () -> access.setApplyColor(false));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertTrue(stateEvents.isEmpty(), "Failed write must not emit ModelingSoloStateChangedEvent");
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_APPLY_COLOR",
                                "Domain:Before:SET_APPLY_COLOR",
                                "Domain:After:SET_APPLY_COLOR:false"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nestedReentrantCallIsGuardedAndNativeExitHookRemainsBackwardCompatible() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingsolo.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            final List<ModelingSoloStateChangedEvent> stateEvents = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingSoloLifecycleEvents lifecycleEvents = new ModelingSoloLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final EditorModelingSoloAccessTest.FakeModelingView view =
                    new EditorModelingSoloAccessTest.FakeModelingView();
            EditorModelingSoloAccessTest.FakeAppController.currentInstance =
                    new EditorModelingSoloAccessTest.FakeAppController(view);

            try (EditorModelingSoloAccess access = new EditorModelingSoloAccess(
                    EditorModelingSoloAccessTest.createResolver("5.3.05"), stateEvents::add, lifecycleEvents)) {
                view.hookHandler = access;
                final AtomicBoolean nestedTriggered = new AtomicBoolean();
                broker.subscribe(owner.key(), ModelingSoloLifecycleEvent.Before.class, e -> {
                    if (nestedTriggered.compareAndSet(false, true)) {
                        access.setApplyOpacity(false);
                    }
                });

                access.setActive(true);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertTrue(nestedTriggered.get());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:SET_ACTIVE",
                                "Domain:Before:SET_ACTIVE",
                                "Domain:On:SET_ACTIVE",
                                "Domain:After:SET_ACTIVE:true"),
                        events);

                // Native UI exit hook still emits ModelingSoloStateChangedEvent without synthetic BeforeVeto.
                events.clear();
                final int beforeNativeCount = stateEvents.size();
                view.setSolo(false);
                view.updateSoloState();
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(beforeNativeCount + 1, stateEvents.size());
                assertFalse(
                        stateEvents.get(stateEvents.size() - 1).currentState().active());
                assertTrue(events.isEmpty(), "Native post-hoc exit hook must not synthesize BeforeVeto");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void permissionBoundariesAndClosedIsVetoGuarded() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.modelingsolo.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingSoloLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingSoloLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingSoloLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ModelingSoloLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.modelingsolo.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_MODELING_SOLO_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(ModelingSoloLifecycleEvent.BeforeVeto.class, e -> {}));

            final EditorModelingSoloAccess access =
                    new EditorModelingSoloAccess(EditorModelingSoloAccessTest.createResolver("5.3.05"), ignored -> {});
            assertTrue(access.isVetoGuarded());
            access.close();
            assertFalse(access.isVetoGuarded());
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ModelingSoloLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation()));
        broker.subscribe(
                owner.key(),
                ModelingSoloLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation()));
        broker.subscribe(
                owner.key(), ModelingSoloLifecycleEvent.On.class, e -> events.add("Domain:On:" + e.operation()));
        broker.subscribe(
                owner.key(),
                ModelingSoloLifecycleEvent.After.class,
                e -> events.add("Domain:After:" + e.operation() + ":" + e.succeeded()));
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
