package dev.turboism.adapter.cubism.warpalt;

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
import dev.turboism.sdk.cubism.event.modeling.ArtMeshMirrorLifecycleEvent;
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
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ArtMeshMirrorLifecycleEvent} and deferred {@link CubismOperationLifecycleEvent}
 * integration in {@link RuntimeArtMeshMirrorService}.
 */
final class ArtMeshMirrorLifecycleEventsTest {

    @Test
    void setEnabledAndResetAxisEmitOrderedDomainAndSemanticLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.artmesh.mirror.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ArtMeshMirrorLifecycleEvents lifecycleEvents = new ArtMeshMirrorLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final FakeBridgeOps bridge = new FakeBridgeOps(events);
            final RuntimeArtMeshMirrorService service = new RuntimeArtMeshMirrorService(
                    new AtomicInteger(), lifecycleEvents, semanticRunner(semantic), bridge);

            // 1. setEnabled(true)
            service.setEnabled(true);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(bridge.enabled.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_ENABLED:true",
                            "Semantic:Before:UPDATE_ART_MESH_MIRROR:TURBOISM_API:",
                            "Domain:Before:SET_ENABLED:true",
                            "WORK:SET_MODE:2",
                            "Domain:On:SET_ENABLED:true",
                            "Domain:After:SET_ENABLED:true",
                            "Semantic:On:UPDATE_ART_MESH_MIRROR",
                            "Semantic:After:UPDATE_ART_MESH_MIRROR:true"),
                    events);

            // 2. resetAxis()
            events.clear();
            service.resetAxis();
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, bridge.resetCount.get());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:RESET_AXIS:",
                            "Semantic:Before:UPDATE_ART_MESH_MIRROR:TURBOISM_API:",
                            "Domain:Before:RESET_AXIS:",
                            "WORK:RESET_AXES",
                            "Domain:On:RESET_AXIS:",
                            "Domain:After:RESET_AXIS:true",
                            "Semantic:On:UPDATE_ART_MESH_MIRROR",
                            "Semantic:After:UPDATE_ART_MESH_MIRROR:true"),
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.artmesh.mirror.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.BeforeVeto.class, e -> e.cancel("mirror locked"));
            broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ArtMeshMirrorLifecycleEvents lifecycleEvents = new ArtMeshMirrorLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final List<String> work = new CopyOnWriteArrayList<>();
            final FakeBridgeOps bridge = new FakeBridgeOps(work);
            final RuntimeArtMeshMirrorService service = new RuntimeArtMeshMirrorService(
                    new AtomicInteger(), lifecycleEvents, semanticRunner(semantic), bridge);

            final LifecycleOperationVetoedException ex =
                    assertThrows(LifecycleOperationVetoedException.class, () -> service.setEnabled(true));
            assertTrue(ex.getMessage().contains("mirror locked"));
            assertThrows(LifecycleOperationVetoedException.class, service::resetAxis);

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(work.isEmpty());
            assertTrue(downstream.isEmpty());
            assertFalse(bridge.enabled.get());
            assertEquals(0, bridge.resetCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void hostFailurePublishesAfterSucceededFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.artmesh.mirror.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ArtMeshMirrorLifecycleEvents lifecycleEvents = new ArtMeshMirrorLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final FakeBridgeOps bridge = new FakeBridgeOps(events);
            bridge.failReset = true;
            final RuntimeArtMeshMirrorService service = new RuntimeArtMeshMirrorService(
                    new AtomicInteger(), lifecycleEvents, semanticRunner(semantic), bridge);

            assertThrows(IllegalStateException.class, service::resetAxis);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:RESET_AXIS:",
                            "Semantic:Before:UPDATE_ART_MESH_MIRROR:TURBOISM_API:",
                            "Domain:Before:RESET_AXIS:",
                            "WORK:RESET_AXES",
                            "Domain:After:RESET_AXIS:false",
                            "Semantic:After:UPDATE_ART_MESH_MIRROR:false"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void participateCloseAutoDisablesAndHandlesVetoSafelyDuringTeardown() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.artmesh.mirror.teardown");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final AtomicBoolean vetoDisable = new AtomicBoolean(false);
            broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.BeforeVeto.class, e -> {
                if (vetoDisable.get() && e.targetEnabled().equals(java.util.Optional.of(false))) {
                    e.cancel("teardown veto");
                }
            });

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ArtMeshMirrorLifecycleEvents lifecycleEvents = new ArtMeshMirrorLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final FakeBridgeOps bridge = new FakeBridgeOps(events);
            final RuntimeArtMeshMirrorService service = new RuntimeArtMeshMirrorService(
                    new AtomicInteger(), lifecycleEvents, semanticRunner(semantic), bridge);

            // Admitted teardown auto-disable emits SET_ENABLED(false)
            final Registration reg1 = service.participate();
            service.setEnabled(true);
            events.clear();
            reg1.close();
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertFalse(service.hasParticipants());
            assertFalse(bridge.enabled.get());
            assertTrue(events.contains("Domain:On:SET_ENABLED:false"));

            // Vetoed teardown auto-disable does not throw out of Registration.close()
            final Registration reg2 = service.participate();
            service.setEnabled(true);
            vetoDisable.set(true);
            assertDoesNotThrow(reg2::close);
            assertFalse(service.hasParticipants());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observePermissionAllowsObservationPhasesAndBlocksBeforeVeto() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.artmesh.mirror.observe.perm");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(ArtMeshMirrorLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ArtMeshMirrorLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ArtMeshMirrorLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ArtMeshMirrorLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.artmesh.mirror.intercept.perm");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_ART_MESH_MIRROR_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(ArtMeshMirrorLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ArtMeshMirrorLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + format(e)));
        broker.subscribe(
                owner.key(), ArtMeshMirrorLifecycleEvent.Before.class, e -> events.add("Domain:Before:" + format(e)));
        broker.subscribe(owner.key(), ArtMeshMirrorLifecycleEvent.On.class, e -> events.add("Domain:On:" + format(e)));
        broker.subscribe(
                owner.key(),
                ArtMeshMirrorLifecycleEvent.After.class,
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

    private static RuntimeArtMeshMirrorService.SemanticLifecycleRunner semanticRunner(
            final SemanticOperationLifecycleCoordinator coordinator) {
        return (operation, origin, subjectId, admittedOutcome) -> coordinator.runWithOutcome(
                operation, origin, subjectId, admittedOutcome::getAsBoolean, Boolean::booleanValue);
    }

    private static String format(final ArtMeshMirrorLifecycleEvent event) {
        return event.operation()
                + ":"
                + event.targetEnabled().map(Object::toString).orElse("");
    }

    private static final class FakeBridgeOps implements RuntimeArtMeshMirrorService.BridgeOps {
        private final List<String> events;
        final AtomicBoolean enabled = new AtomicBoolean();
        final AtomicInteger resetCount = new AtomicInteger();
        boolean failReset;

        FakeBridgeOps(final List<String> events) {
            this.events = events;
        }

        @Override
        public void setMode(final int mode) {
            events.add("WORK:SET_MODE:" + mode);
            enabled.set(mode != 0);
        }

        @Override
        public boolean isEnabled() {
            return enabled.get();
        }

        @Override
        public void resetAxes() {
            events.add("WORK:RESET_AXES");
            if (failReset) {
                throw new IllegalStateException("reset failed");
            }
            resetCount.incrementAndGet();
        }

        @Override
        public boolean nativeMirrorActive() {
            return false;
        }
    }
}
