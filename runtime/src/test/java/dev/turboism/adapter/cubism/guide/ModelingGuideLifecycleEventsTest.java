package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ModelingGuideLifecycleEvent} and deferred {@link CubismOperationLifecycleEvent}
 * integration in {@link RuntimeModelingGuideService}.
 */
final class ModelingGuideLifecycleEventsTest {

    @Test
    void allThreeWriteOperationsEmitOrderedDomainAndSemanticLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.guide.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingGuideLifecycleEvents lifecycleEvents = new ModelingGuideLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final FakeBridgeOps bridge = new FakeBridgeOps(events);
            final RuntimeModelingGuideService service = new RuntimeModelingGuideService(
                    RuntimeModelingGuideState.shared(), lifecycleEvents, semanticRunner(semantic), bridge);

            // 1. setGuideAngle (normalizes 390 -> 30)
            assertTrue(service.setGuideAngle(GuideId.of("g-1"), 390.0f));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(30.0f, bridge.lastAngle.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_ANGLE:g-1:30.0:",
                            "Semantic:Before:UPDATE_MODELING_GUIDE:TURBOISM_API:g-1",
                            "Domain:Before:SET_ANGLE:g-1:30.0:",
                            "WORK:SET_ANGLE:g-1:30.0",
                            "Domain:On:SET_ANGLE:g-1:30.0:",
                            "Domain:After:SET_ANGLE:true",
                            "Semantic:On:UPDATE_MODELING_GUIDE",
                            "Semantic:After:UPDATE_MODELING_GUIDE:true"),
                    events);

            // 2. resetGuideAngles
            events.clear();
            service.resetGuideAngles();
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, bridge.resetCount.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:RESET_ANGLES:::",
                            "Semantic:Before:UPDATE_MODELING_GUIDE:TURBOISM_API:",
                            "Domain:Before:RESET_ANGLES:::",
                            "WORK:RESET_ANGLES",
                            "Domain:On:RESET_ANGLES:::",
                            "Domain:After:RESET_ANGLES:true",
                            "Semantic:On:UPDATE_MODELING_GUIDE",
                            "Semantic:After:UPDATE_MODELING_GUIDE:true"),
                    events);

            // 3. setDirectionConstraintEnabled
            events.clear();
            service.setDirectionConstraintEnabled(true);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(bridge.directionConstraint.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_DIRECTION_CONSTRAINT:::true",
                            "Semantic:Before:UPDATE_MODELING_GUIDE:TURBOISM_API:",
                            "Domain:Before:SET_DIRECTION_CONSTRAINT:::true",
                            "WORK:SET_DIRECTION_CONSTRAINT:true",
                            "Domain:On:SET_DIRECTION_CONSTRAINT:::true",
                            "Domain:After:SET_DIRECTION_CONSTRAINT:true",
                            "Semantic:On:UPDATE_MODELING_GUIDE",
                            "Semantic:After:UPDATE_MODELING_GUIDE:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksWriteLeavesStateUnchangedAndEmitsNoDownstreamOrSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.guide.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), ModelingGuideLifecycleEvent.BeforeVeto.class, e -> e.cancel("guide locked"));
            broker.subscribe(owner.key(), ModelingGuideLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ModelingGuideLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ModelingGuideLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingGuideLifecycleEvents lifecycleEvents = new ModelingGuideLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final List<String> work = new CopyOnWriteArrayList<>();
            final FakeBridgeOps bridge = new FakeBridgeOps(work);
            final RuntimeModelingGuideService service = new RuntimeModelingGuideService(
                    RuntimeModelingGuideState.shared(), lifecycleEvents, semanticRunner(semantic), bridge);

            final LifecycleOperationVetoedException angleEx = assertThrows(
                    LifecycleOperationVetoedException.class, () -> service.setGuideAngle(GuideId.of("g-1"), 45.0f));
            assertTrue(angleEx.getMessage().contains("guide locked"));
            assertThrows(LifecycleOperationVetoedException.class, service::resetGuideAngles);
            assertThrows(LifecycleOperationVetoedException.class, () -> service.setDirectionConstraintEnabled(true));

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(work.isEmpty(), "Vetoed operations must not invoke bridge");
            assertTrue(downstream.isEmpty(), "Vetoed operations must not publish Before/On/After or semantic events");
            assertFalse(bridge.directionConstraint.get());
            assertEquals(0, bridge.resetCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failedSetGuideAnglePublishesAfterSucceededFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.guide.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingGuideLifecycleEvents lifecycleEvents = new ModelingGuideLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final FakeBridgeOps bridge = new FakeBridgeOps(events);
            bridge.setAngleResult = false;
            final RuntimeModelingGuideService service = new RuntimeModelingGuideService(
                    RuntimeModelingGuideState.shared(), lifecycleEvents, semanticRunner(semantic), bridge);

            assertFalse(service.setGuideAngle(GuideId.of("missing"), 12.0f));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_ANGLE:missing:12.0:",
                            "Semantic:Before:UPDATE_MODELING_GUIDE:TURBOISM_API:missing",
                            "Domain:Before:SET_ANGLE:missing:12.0:",
                            "WORK:SET_ANGLE:missing:12.0",
                            "Domain:After:SET_ANGLE:false",
                            "Semantic:After:UPDATE_MODELING_GUIDE:false"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observeContinuesToWorkAndDoesNotEmitLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.guide.observe");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingGuideLifecycleEvents lifecycleEvents = new ModelingGuideLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
            final RuntimeModelingGuideService service =
                    new RuntimeModelingGuideService(state, lifecycleEvents, null, new FakeBridgeOps(events));

            final List<List<ModelingGuide>> snapshots = new CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch received = new java.util.concurrent.CountDownLatch(1);
            try (Registration reg = service.observe(guides -> {
                snapshots.add(guides);
                received.countDown();
            })) {
                state.updateGuides(
                        "model-observe-test",
                        List.of(new RuntimeModelingGuideState.GuideMetadata(
                                "g-obs", dev.turboism.sdk.cubism.guide.GuideOrientation.VERTICAL, 10.0f)));
                assertTrue(
                        received.await(2, java.util.concurrent.TimeUnit.SECONDS),
                        "Expected observe() listener to receive updated guides");
            } finally {
                state.clearActiveContext();
            }
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertFalse(snapshots.isEmpty());
            assertTrue(events.isEmpty(), "observe() must not emit write lifecycle events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observePermissionAllowsObservationPhasesAndBlocksBeforeVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.guide.observe.perm");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingGuideLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingGuideLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingGuideLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ModelingGuideLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.guide.intercept.perm");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_MODELING_GUIDE_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(ModelingGuideLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ModelingGuideLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + format(e)));
        broker.subscribe(
                owner.key(), ModelingGuideLifecycleEvent.Before.class, e -> events.add("Domain:Before:" + format(e)));
        broker.subscribe(owner.key(), ModelingGuideLifecycleEvent.On.class, e -> events.add("Domain:On:" + format(e)));
        broker.subscribe(
                owner.key(),
                ModelingGuideLifecycleEvent.After.class,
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

    private static RuntimeModelingGuideService.SemanticLifecycleRunner semanticRunner(
            final SemanticOperationLifecycleCoordinator coordinator) {
        return (operation, origin, subjectId, admittedOutcome) -> coordinator.runWithOutcome(
                operation, origin, subjectId, admittedOutcome::getAsBoolean, Boolean::booleanValue);
    }

    private static String format(final ModelingGuideLifecycleEvent event) {
        return event.operation()
                + ":"
                + event.guideId().map(GuideId::value).orElse("")
                + ":"
                + event.angleDegrees().map(Object::toString).orElse("")
                + ":"
                + event.directionConstraintEnabled().map(Object::toString).orElse("");
    }

    private static final class FakeBridgeOps implements RuntimeModelingGuideService.BridgeOps {
        private final List<String> events;
        final AtomicReference<Float> lastAngle = new AtomicReference<>();
        final AtomicInteger resetCount = new AtomicInteger();
        final AtomicBoolean directionConstraint = new AtomicBoolean();
        boolean setAngleResult = true;

        FakeBridgeOps(final List<String> events) {
            this.events = events;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public List<ModelingGuide> currentGuides() {
            return List.of();
        }

        @Override
        public boolean setGuideAngle(final GuideId id, final float normalizedAngle) {
            events.add("WORK:SET_ANGLE:" + id.value() + ":" + normalizedAngle);
            lastAngle.set(normalizedAngle);
            return setAngleResult;
        }

        @Override
        public void resetGuideAngles() {
            events.add("WORK:RESET_ANGLES");
            resetCount.incrementAndGet();
        }

        @Override
        public void setDirectionConstraintEnabled(final boolean enabled) {
            events.add("WORK:SET_DIRECTION_CONSTRAINT:" + enabled);
            directionConstraint.set(enabled);
        }

        @Override
        public boolean isDirectionConstraintEnabled() {
            return directionConstraint.get();
        }
    }
}
