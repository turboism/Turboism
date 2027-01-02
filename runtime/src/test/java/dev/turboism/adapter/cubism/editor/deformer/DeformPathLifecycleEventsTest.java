package dev.turboism.adapter.cubism.editor.deformer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link DeformPathLifecycleEvents} ordering, veto short-circuiting, failure settlement,
 * reentrancy guarding, broker binding, and permission isolation across both deform-path point-update
 * operations ({@code UPDATE_POINTS}, {@code UPDATE_TARGET_POINTS}).
 */
final class DeformPathLifecycleEventsTest {

    @Test
    void allOperationsEmitOrderedDomainAndDeferredSemanticLifecycleSequences() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformpath.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final DeformPathLifecycleEvents lifecycle = new DeformPathLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            for (final DeformPathLifecycleEvent.Operation op : DeformPathLifecycleEvent.Operation.values()) {
                events.clear();
                final String result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.UPDATE_MODEL,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("ArtMeshHair"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> lifecycle.runVetoedLifecycle(
                                op,
                                DeformPathService.TargetType.ART_MESH,
                                "ArtMeshHair",
                                Optional.of("curve-1"),
                                4,
                                true,
                                Optional.of("points"),
                                () -> "ok-" + op.name(),
                                ignored -> true,
                                ignored -> Optional.of("points")));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals("ok-" + op.name(), result);
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:" + op.name() + ":ArtMeshHair:4",
                                "Semantic:Before:UPDATE_MODEL:TURBOISM_API:ArtMeshHair",
                                "Domain:Before:" + op.name() + ":ArtMeshHair:4",
                                "Domain:On:" + op.name() + ":ArtMeshHair:4",
                                "Domain:After:" + op.name() + ":ArtMeshHair:true",
                                "Semantic:On:UPDATE_MODEL",
                                "Semantic:After:UPDATE_MODEL:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksActionAndSuppressesAllDownstreamAndSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformpath.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), DeformPathLifecycleEvent.BeforeVeto.class, e -> e.cancel("curve locked"));
            broker.subscribe(owner.key(), DeformPathLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), DeformPathLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), DeformPathLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final DeformPathLifecycleEvents lifecycle = new DeformPathLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final AtomicInteger hostCalls = new AtomicInteger();
            final LifecycleOperationVetoedException ex = assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> semantic.runWithOutcome(
                                    CubismOperation.UPDATE_MODEL,
                                    CubismOperationOrigin.TURBOISM_API,
                                    Optional.of("ArtMeshHair"),
                                    admitted::getAsBoolean,
                                    Boolean::booleanValue),
                            () -> lifecycle.runVetoedLifecycle(
                                    DeformPathLifecycleEvent.Operation.UPDATE_TARGET_POINTS,
                                    DeformPathService.TargetType.WARP_DEFORMER,
                                    "D_HAIR",
                                    Optional.of("curve-2"),
                                    6,
                                    false,
                                    Optional.empty(),
                                    () -> {
                                        hostCalls.incrementAndGet();
                                        return "never";
                                    },
                                    ignored -> true,
                                    ignored -> Optional.empty())));
            assertTrue(ex.getMessage().contains("curve locked"));
            assertEquals(0, hostCalls.get());

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(downstream.isEmpty(), "Vetoed write must emit no downstream or semantic events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void hostWriteFailureEmitsAfterSucceededFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformpath.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final DeformPathLifecycleEvents lifecycle = new DeformPathLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            assertThrows(
                    IllegalStateException.class,
                    () -> lifecycle.runVetoedLifecycle(
                            DeformPathLifecycleEvent.Operation.UPDATE_POINTS,
                            DeformPathService.TargetType.ART_MESH,
                            "ArtMeshHair",
                            Optional.of("curve-1"),
                            3,
                            true,
                            Optional.empty(),
                            () -> {
                                throw new IllegalStateException("host failure");
                            },
                            ignored -> true,
                            ignored -> Optional.empty()));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:UPDATE_POINTS:ArtMeshHair:3",
                            "Domain:Before:UPDATE_POINTS:ArtMeshHair:3",
                            "Domain:After:UPDATE_POINTS:ArtMeshHair:false"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nestedInvocationIsGuardedAgainstDoubleEmission() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.deformpath.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final DeformPathLifecycleEvents lifecycle = new DeformPathLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final String out = lifecycle.runVetoedLifecycle(
                    DeformPathLifecycleEvent.Operation.UPDATE_POINTS,
                    DeformPathService.TargetType.ART_MESH,
                    "ArtMeshHair",
                    Optional.of("curve-1"),
                    4,
                    true,
                    Optional.empty(),
                    () -> lifecycle.runVetoedLifecycle(
                            DeformPathLifecycleEvent.Operation.UPDATE_TARGET_POINTS,
                            DeformPathService.TargetType.ART_MESH,
                            "ArtMeshHair",
                            Optional.of("curve-1"),
                            4,
                            true,
                            Optional.empty(),
                            () -> "nested-ok",
                            ignored -> true,
                            ignored -> Optional.empty()),
                    ignored -> true,
                    ignored -> Optional.empty());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals("nested-ok", out);
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:UPDATE_POINTS:ArtMeshHair:4",
                            "Domain:Before:UPDATE_POINTS:ArtMeshHair:4",
                            "Domain:On:UPDATE_POINTS:ArtMeshHair:4",
                            "Domain:After:UPDATE_POINTS:ArtMeshHair:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void permissionsIsolateObserveFromBeforeVetoIntercept() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.deformpath.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });

            assertDoesNotThrow(() -> observeBus.subscribe(DeformPathLifecycleEvent.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(DeformPathLifecycleEvent.Before.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(DeformPathLifecycleEvent.On.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(DeformPathLifecycleEvent.After.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(DeformPathLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.deformpath.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_DEFORM_PATH_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(DeformPathLifecycleEvent.BeforeVeto.class, ignored -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                DeformPathLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation() + ":" + e.targetId() + ":" + e.pointCount()));
        broker.subscribe(
                owner.key(),
                DeformPathLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation() + ":" + e.targetId() + ":" + e.pointCount()));
        broker.subscribe(
                owner.key(),
                DeformPathLifecycleEvent.On.class,
                e -> events.add("Domain:On:" + e.operation() + ":" + e.targetId() + ":" + e.pointCount()));
        broker.subscribe(
                owner.key(),
                DeformPathLifecycleEvent.After.class,
                e -> events.add("Domain:After:" + e.operation() + ":" + e.targetId() + ":" + e.succeeded()));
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
