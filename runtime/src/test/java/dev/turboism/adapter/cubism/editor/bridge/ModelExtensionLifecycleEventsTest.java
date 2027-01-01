package dev.turboism.adapter.cubism.editor.bridge;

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
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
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
 * Verifies {@link ModelExtensionLifecycleEvents} ordering, veto short-circuiting, failure
 * settlement, reentrancy guarding, and permission isolation across all 7 {@code AutoYure},
 * {@code Rotate3D}, and {@code AutoFace} write operations.
 */
final class ModelExtensionLifecycleEventsTest {

    @Test
    void allSevenOperationsEmitOrderedDomainAndDeferredSemanticLifecycleSequences() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelext.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            assertEquals(7, ModelExtensionLifecycleEvent.Operation.values().length);
            for (final ModelExtensionLifecycleEvent.Operation op : ModelExtensionLifecycleEvent.Operation.values()) {
                events.clear();
                final ModelExtensionLifecycleEvent.ExtensionKind kind = kindFor(op);
                final String result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.UPDATE_MODEL,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of("model-1"),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> lifecycle.runVetoedLifecycle(
                                op,
                                "model-1",
                                kind,
                                Optional.of("target-" + op.name()),
                                Optional.of("detail"),
                                () -> "done-" + op.name(),
                                ignored -> true));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals("done-" + op.name(), result);
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:" + op.name() + ":" + kind.name(),
                                "Semantic:Before:UPDATE_MODEL:TURBOISM_API:model-1",
                                "Domain:Before:" + op.name() + ":" + kind.name(),
                                "Domain:On:" + op.name() + ":" + kind.name(),
                                "Domain:After:" + op.name() + ":" + kind.name() + ":true",
                                "Semantic:On:UPDATE_MODEL",
                                "Semantic:After:UPDATE_MODEL:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksVoidAndReturningWritesAndSuppressesAllDownstreamAndSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelext.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), ModelExtensionLifecycleEvent.BeforeVeto.class, e -> e.cancel("extension locked"));
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ModelExtensionLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            final AtomicInteger hostCalls = new AtomicInteger();
            final LifecycleOperationVetoedException ex = assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(
                            admitted -> semantic.runWithOutcome(
                                    CubismOperation.UPDATE_MODEL,
                                    CubismOperationOrigin.TURBOISM_API,
                                    Optional.of("model-1"),
                                    admitted::getAsBoolean,
                                    Boolean::booleanValue),
                            () -> {
                                lifecycle.runVetoedVoidLifecycle(
                                        ModelExtensionLifecycleEvent.Operation.APPLY_ROTATE3D_BINDING,
                                        "model-1",
                                        ModelExtensionLifecycleEvent.ExtensionKind.ROTATE_3D,
                                        Optional.of("D_HEAD"),
                                        Optional.empty(),
                                        hostCalls::incrementAndGet);
                                return null;
                            }));
            assertTrue(ex.getMessage().contains("extension locked"));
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelext.fail");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            assertThrows(
                    IllegalStateException.class,
                    () -> lifecycle.runVetoedVoidLifecycle(
                            ModelExtensionLifecycleEvent.Operation.GENERATE_AUTO_FACE_MOTION,
                            "model-1",
                            ModelExtensionLifecycleEvent.ExtensionKind.AUTO_FACE,
                            Optional.empty(),
                            Optional.of("motion"),
                            () -> {
                                throw new IllegalStateException("autoface failed");
                            }));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:GENERATE_AUTO_FACE_MOTION:AUTO_FACE",
                            "Domain:Before:GENERATE_AUTO_FACE_MOTION:AUTO_FACE",
                            "Domain:After:GENERATE_AUTO_FACE_MOTION:AUTO_FACE:false"),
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
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelext.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelExtensionLifecycleEvents lifecycle = new ModelExtensionLifecycleEvents();
            lifecycle.attachEventBroker(broker);

            lifecycle.runVetoedVoidLifecycle(
                    ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING,
                    "model-1",
                    ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                    Optional.of("D_HAIR:ParamHair"),
                    Optional.empty(),
                    () -> lifecycle.runVetoedVoidLifecycle(
                            ModelExtensionLifecycleEvent.Operation.REMOVE_AUTO_YURE_BINDING,
                            "model-1",
                            ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                            Optional.of("D_HAIR:ParamHair"),
                            Optional.empty(),
                            () -> {}));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:APPLY_AUTO_YURE_BINDING:AUTO_YURE",
                            "Domain:Before:APPLY_AUTO_YURE_BINDING:AUTO_YURE",
                            "Domain:On:APPLY_AUTO_YURE_BINDING:AUTO_YURE",
                            "Domain:After:APPLY_AUTO_YURE_BINDING:AUTO_YURE:true"),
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
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.modelext.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });

            assertDoesNotThrow(() -> observeBus.subscribe(ModelExtensionLifecycleEvent.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelExtensionLifecycleEvent.Before.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelExtensionLifecycleEvent.On.class, ignored -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelExtensionLifecycleEvent.After.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ModelExtensionLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.modelext.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_MODEL_EXTENSION_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(
                    () -> interceptBus.subscribe(ModelExtensionLifecycleEvent.BeforeVeto.class, ignored -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static ModelExtensionLifecycleEvent.ExtensionKind kindFor(final ModelExtensionLifecycleEvent.Operation op) {
        return switch (op) {
            case APPLY_AUTO_YURE_BINDING, REMOVE_AUTO_YURE_BINDING ->
                ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE;
            case APPLY_ROTATE3D_BINDING, REMOVE_ROTATE3D_BINDING ->
                ModelExtensionLifecycleEvent.ExtensionKind.ROTATE_3D;
            case GENERATE_AUTO_FACE_DEFORMERS, GENERATE_AUTO_FACE_MOTION, ADJUST_AUTO_FACE_MOTION_SLIDERS ->
                ModelExtensionLifecycleEvent.ExtensionKind.AUTO_FACE;
        };
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ModelExtensionLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation() + ":" + e.extensionKind()));
        broker.subscribe(
                owner.key(),
                ModelExtensionLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation() + ":" + e.extensionKind()));
        broker.subscribe(
                owner.key(),
                ModelExtensionLifecycleEvent.On.class,
                e -> events.add("Domain:On:" + e.operation() + ":" + e.extensionKind()));
        broker.subscribe(
                owner.key(),
                ModelExtensionLifecycleEvent.After.class,
                e -> events.add("Domain:After:" + e.operation() + ":" + e.extensionKind() + ":" + e.succeeded()));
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
