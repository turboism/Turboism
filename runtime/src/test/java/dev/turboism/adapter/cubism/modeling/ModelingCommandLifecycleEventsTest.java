package dev.turboism.adapter.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ModelingCommandLifecycleEvent}, {@link ModelingCommandLifecycleEvents}, deferred
 * {@link CubismOperationLifecycleEvent} coordination, reentrancy suppression, and permission gates.
 */
final class ModelingCommandLifecycleEventsTest {

    @Test
    void allThirteenOperationsEmitFullLifecycleAndDeferredSemanticOrder() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingcmd.lifecycle");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingCommandLifecycleEvents lifecycleEvents = new ModelingCommandLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            assertEquals(14, ModelingCommandLifecycleEvent.Operation.values().length);

            for (final ModelingCommandLifecycleEvent.Operation op : ModelingCommandLifecycleEvent.Operation.values()) {
                events.clear();
                final AtomicInteger executions = new AtomicInteger();
                final EditorCommandResult result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> semantic.runWithOutcome(
                                CubismOperation.EXECUTE_EDITOR_COMMAND,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of(op.name()),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> lifecycleEvents.runLifecycle(
                                op,
                                Optional.of("detail:" + op.name()),
                                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, op.name()),
                                () -> {
                                    executions.incrementAndGet();
                                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, op.name());
                                },
                                r -> r.status() == EditorCommandResult.Status.EXECUTED));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, executions.get());
                assertEquals(
                        List.of(
                                "Domain:BeforeVeto:" + op,
                                "Semantic:Before:EXECUTE_EDITOR_COMMAND:TURBOISM_API:" + op.name(),
                                "Domain:Before:" + op,
                                "Domain:On:" + op,
                                "Domain:After:" + op + ":true",
                                "Semantic:On:EXECUTE_EDITOR_COMMAND",
                                "Semantic:After:EXECUTE_EDITOR_COMMAND:true"),
                        events);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoBlocksActionAndEmitsZeroDownstreamOrSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingcmd.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(),
                    ModelingCommandLifecycleEvent.BeforeVeto.class,
                    e -> e.cancel("blocked:" + e.operation()));
            broker.subscribe(owner.key(), ModelingCommandLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ModelingCommandLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ModelingCommandLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);
            final ModelingCommandLifecycleEvents lifecycleEvents = new ModelingCommandLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final AtomicInteger executions = new AtomicInteger();
            final EditorCommandResult result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of("MODEL_SETTING"),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> lifecycleEvents.runLifecycle(
                            ModelingCommandLifecycleEvent.Operation.MODEL_SETTING,
                            Optional.of("canvasSize=2048x2048"),
                            () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, "MODEL_SETTING"),
                            () -> {
                                executions.incrementAndGet();
                                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "MODEL_SETTING");
                            },
                            r -> r.status() == EditorCommandResult.Status.EXECUTED));

            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(0, executions.get(), "Vetoed command must not execute host action");
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertTrue(
                    downstream.isEmpty(),
                    "Vetoed modeling command must emit no Before/On/After or CubismOperationLifecycleEvent");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failedActionEmitsAfterFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingcmd.failure");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingCommandLifecycleEvents lifecycleEvents = new ModelingCommandLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final EditorCommandResult failedResult = lifecycleEvents.runLifecycle(
                    ModelingCommandLifecycleEvent.Operation.RESIZE_MODEL_DOCUMENT,
                    Optional.of("scale=2.0"),
                    () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, "RESIZE"),
                    () -> new EditorCommandResult(EditorCommandResult.Status.FAILED, "RESIZE"),
                    r -> r.status() == EditorCommandResult.Status.EXECUTED);
            assertEquals(EditorCommandResult.Status.FAILED, failedResult.status());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:RESIZE_MODEL_DOCUMENT",
                            "Domain:Before:RESIZE_MODEL_DOCUMENT",
                            "Domain:After:RESIZE_MODEL_DOCUMENT:false"),
                    events);

            events.clear();
            assertThrows(
                    IllegalStateException.class,
                    () -> lifecycleEvents.runLifecycle(
                            ModelingCommandLifecycleEvent.Operation.MODELING_REFLECTION,
                            Optional.empty(),
                            () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, "REFLECT"),
                            () -> {
                                throw new IllegalStateException("host failure");
                            },
                            r -> r.status() == EditorCommandResult.Status.EXECUTED));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:MODELING_REFLECTION",
                            "Domain:Before:MODELING_REFLECTION",
                            "Domain:After:MODELING_REFLECTION:false"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nestedReentrantCallIsSuppressedWithoutDuplicateLifecyclePhases() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.modelingcmd.reentrant");
            owner.activate();

            final List<String> events = new CopyOnWriteArrayList<>();
            subscribeAll(broker, owner, events);

            final ModelingCommandLifecycleEvents lifecycleEvents = new ModelingCommandLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final AtomicBoolean innerRan = new AtomicBoolean();
            final EditorCommandResult result = lifecycleEvents.runLifecycle(
                    ModelingCommandLifecycleEvent.Operation.AUTO_BLEND_4_CORNER,
                    Optional.of("outer"),
                    () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, "OUTER"),
                    () -> {
                        assertTrue(lifecycleEvents.isActiveOnCurrentThread());
                        return lifecycleEvents.runLifecycle(
                                ModelingCommandLifecycleEvent.Operation.EDIT_MULTIKEY,
                                Optional.of("inner"),
                                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, "INNER"),
                                () -> {
                                    innerRan.set(true);
                                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "OUTER");
                                },
                                r -> r.status() == EditorCommandResult.Status.EXECUTED);
                    },
                    r -> r.status() == EditorCommandResult.Status.EXECUTED);

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertFalse(lifecycleEvents.isActiveOnCurrentThread());
            assertTrue(innerRan.get());
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals(
                    List.of(
                            "Domain:BeforeVeto:AUTO_BLEND_4_CORNER",
                            "Domain:Before:AUTO_BLEND_4_CORNER",
                            "Domain:On:AUTO_BLEND_4_CORNER",
                            "Domain:After:AUTO_BLEND_4_CORNER:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCallbackEnforcesOpenWindowAndThreadAffinity() throws Exception {
        final AtomicReference<ModelingCommandLifecycleEvent.BeforeVeto> captured = new AtomicReference<>();
        try (ModelingCommandLifecycleEvent.BeforeVeto.Callback callback =
                ModelingCommandLifecycleEvent.BeforeVeto.openCallback(
                        ModelingCommandLifecycleEvent.Operation.OPEN_PARAMETER_BOOKMARK_SETTING,
                        Optional.of("bookmarks=2"))) {
            captured.set(callback.event());
            assertEquals(
                    ModelingCommandLifecycleEvent.Operation.OPEN_PARAMETER_BOOKMARK_SETTING,
                    callback.event().operation());
            assertEquals(Optional.of("bookmarks=2"), callback.event().detail());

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
    void permissionBoundariesSeparateObserveFromIntercept() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.modelingcmd.observe");
            observeOwner.activate();
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOwner.key(), (perm, op) -> {
                if (!Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingCommandLifecycleEvent.Before.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingCommandLifecycleEvent.On.class, e -> {}));
            assertDoesNotThrow(() -> observeBus.subscribe(ModelingCommandLifecycleEvent.After.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ModelingCommandLifecycleEvent.BeforeVeto.class, e -> {}));

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("dev.example.modelingcmd.intercept");
            interceptOwner.activate();
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptOwner.key(), (perm, op) -> {
                if (!Set.of(
                                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                                PermissionIds.TURBOISM_CUBISM_MODELING_COMMAND_INTERCEPT)
                        .contains(perm)) {
                    throw new CubismPermissionException("denied: " + perm);
                }
            });
            assertDoesNotThrow(() -> interceptBus.subscribe(ModelingCommandLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static void subscribeAll(
            final RuntimeEventBroker broker, final RuntimeEventBroker.Owner owner, final List<String> events) {
        broker.subscribe(
                owner.key(),
                ModelingCommandLifecycleEvent.BeforeVeto.class,
                e -> events.add("Domain:BeforeVeto:" + e.operation()));
        broker.subscribe(
                owner.key(),
                ModelingCommandLifecycleEvent.Before.class,
                e -> events.add("Domain:Before:" + e.operation()));
        broker.subscribe(
                owner.key(), ModelingCommandLifecycleEvent.On.class, e -> events.add("Domain:On:" + e.operation()));
        broker.subscribe(
                owner.key(),
                ModelingCommandLifecycleEvent.After.class,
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
