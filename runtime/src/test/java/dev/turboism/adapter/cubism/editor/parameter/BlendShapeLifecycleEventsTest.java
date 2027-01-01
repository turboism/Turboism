package dev.turboism.adapter.cubism.editor.parameter;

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
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent;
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
 * Verifies {@link BlendShapeLifecycleEvents} ordering, veto short-circuiting, failure settlement,
 * reentrancy guarding, and permission isolation across all 17 {@code BlendShapeOperations} write
 * operations.
 */
final class BlendShapeLifecycleEventsTest {

    private static final ParameterBindingTarget TARGET = ParameterBindingTarget.artMesh(new ArtMeshId("ArtMeshFace"));
    private static final ParameterId PARAM_ID = new ParameterId("ParamEyeSmile");

    @Test
    void allSeventeenOperationsEmitOrderedDomainAndDeferredSemanticLifecycleSequences() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.blendshape.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final BlendShapeLifecycleEvents lifecycle = new BlendShapeLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            assertEquals(17, BlendShapeLifecycleEvent.Operation.values().length);
            for (final BlendShapeLifecycleEvent.Operation op : BlendShapeLifecycleEvent.Operation.values()) {
                events.clear();
                DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.UPDATE_MODEL,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of(PARAM_ID.value()),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> {
                            lifecycle.runVetoedVoidLifecycle(
                                    op, "model-1", TARGET, PARAM_ID, Optional.of(1.0F), () -> {});
                            return null;
                        });
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:" + op.name() + ":ParamEyeSmile",
                                "Semantic:Before:UPDATE_MODEL:TURBOISM_API:ParamEyeSmile",
                                "Domain:Before:" + op.name() + ":ParamEyeSmile",
                                "Domain:On:" + op.name() + ":ParamEyeSmile",
                                "Domain:After:" + op.name() + ":ParamEyeSmile:true",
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.blendshape.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), BlendShapeLifecycleEvent.BeforeVeto.class, e -> e.cancel("blendshape locked"));
            broker.subscribe(owner.key(), BlendShapeLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), BlendShapeLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), BlendShapeLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final BlendShapeLifecycleEvents lifecycle = new BlendShapeLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final AtomicInteger hostCalls = new AtomicInteger();
            final LifecycleOperationVetoedException ex = assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> semantic.runWithOutcome(
                                    CubismOperation.UPDATE_MODEL,
                                    CubismOperationOrigin.TURBOISM_API,
                                    Optional.of(PARAM_ID.value()),
                                    admitted::getAsBoolean,
                                    Boolean::booleanValue),
                            () -> {
                                lifecycle.runVetoedVoidLifecycle(
                                        BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY,
                                        "model-1",
                                        TARGET,
                                        PARAM_ID,
                                        Optional.of(1.0F),
                                        hostCalls::incrementAndGet);
                                return null;
                            }));
            assertTrue(ex.getMessage().contains("blendshape locked"));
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.blendshape.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final BlendShapeLifecycleEvents lifecycle = new BlendShapeLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            assertThrows(
                    IllegalStateException.class,
                    () -> lifecycle.runVetoedVoidLifecycle(
                            BlendShapeLifecycleEvent.Operation.BAKE_EXTENDED_INTERPOLATION,
                            "model-1",
                            TARGET,
                            PARAM_ID,
                            Optional.empty(),
                            () -> {
                                throw new IllegalStateException("bake failed");
                            }));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:BAKE_EXTENDED_INTERPOLATION:ParamEyeSmile",
                            "Domain:Before:BAKE_EXTENDED_INTERPOLATION:ParamEyeSmile",
                            "Domain:After:BAKE_EXTENDED_INTERPOLATION:ParamEyeSmile:false"),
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.blendshape.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final BlendShapeLifecycleEvents lifecycle = new BlendShapeLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            lifecycle.runVetoedVoidLifecycle(
                    BlendShapeLifecycleEvent.Operation.SET_INTERPOLATION,
                    "model-1",
                    TARGET,
                    PARAM_ID,
                    Optional.empty(),
                    () -> lifecycle.runVetoedVoidLifecycle(
                            BlendShapeLifecycleEvent.Operation.WRITE_OPACITY,
                            "model-1",
                            TARGET,
                            PARAM_ID,
                            Optional.of(0.5F),
                            () -> {}));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:SET_INTERPOLATION:ParamEyeSmile",
                            "Domain:Before:SET_INTERPOLATION:ParamEyeSmile",
                            "Domain:On:SET_INTERPOLATION:ParamEyeSmile",
                            "Domain:After:SET_INTERPOLATION:ParamEyeSmile:true"),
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
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.blendshape.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });

            assertDoesNotThrow(() -> observeBus.subscribe(BlendShapeLifecycleEvent.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(BlendShapeLifecycleEvent.Before.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(BlendShapeLifecycleEvent.On.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(BlendShapeLifecycleEvent.After.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(BlendShapeLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.blendshape.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_BLEND_SHAPE_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(BlendShapeLifecycleEvent.BeforeVeto.class, ignored -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                BlendShapeLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation() + ":"
                        + e.parameterId().value()));
        broker.subscribe(
                owner.key(),
                BlendShapeLifecycleEvent.Before.class,
                e -> events.add(
                        "Domain:Before:" + e.operation() + ":" + e.parameterId().value()));
        broker.subscribe(
                owner.key(),
                BlendShapeLifecycleEvent.On.class,
                e -> events.add(
                        "Domain:On:" + e.operation() + ":" + e.parameterId().value()));
        broker.subscribe(
                owner.key(),
                BlendShapeLifecycleEvent.After.class,
                e -> events.add(
                        "Domain:After:" + e.operation() + ":" + e.parameterId().value() + ":" + e.succeeded()));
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
