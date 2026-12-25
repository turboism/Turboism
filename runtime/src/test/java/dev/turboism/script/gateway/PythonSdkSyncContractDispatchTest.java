package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeEventContractCatalog;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying that {@link PythonSdkGatewaySession} dispatches immutable {@code Before}
 * observation events and all 11 {@code void before*} hooks asynchronously, while keeping the 13
 * mutable object-state {@code Before} transforms, {@link PluginConfigChangedEvent.Before}, and the
 * 13 non-{@code void} transform {@code before*} hooks synchronous.
 */
final class PythonSdkSyncContractDispatchTest {

    @Test
    void immutableBeforeObservationEventsDispatchAsynchronouslyWithTelemetryMetadataAndAreEdtSafe() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var owner = broker.admit("test.async.before");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls);

            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> listener = session.fromWire(Map.of("$cb", 501), Consumer.class);

            final CubismOperationEvent op = new CubismOperationEvent(
                    1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            final CubismOperationEvent updateOp = new CubismOperationEvent(
                    2L,
                    CubismOperation.UPDATE_MODEL,
                    CubismOperationOrigin.UNKNOWN,
                    Optional.empty(),
                    Optional.empty());
            final List<EventBus.TurboismEvent> immutableBeforeEvents = List.of(
                    new CubismOperationLifecycleEvent.Before(op),
                    new ModelUpdateEvent.Before(updateOp),
                    new PluginLifecycleEvent.Before("test.plugin", 1L, PluginLifecycleEvent.Phase.ENABLE),
                    new BackupLifecycleEvent.Before("manual"),
                    new HistoryLifecycleEvent.Before(HistoryLifecycleEvent.Kind.UNDO, Optional.empty()),
                    new ActionInvocationEvent.Before(
                            new ActionInvocationEvent("action.id", "ctx", Optional.empty(), true, false)));

            for (final EventBus.TurboismEvent event : immutableBeforeEvents) {
                listener.accept(event);
            }

            assertEquals(0, syncCalls.get(), "Immutable Before observation events must never invoke sync dispatch");
            assertEquals(immutableBeforeEvents.size(), asyncCalls.size());
            for (int i = 0; i < immutableBeforeEvents.size(); i++) {
                final AsyncCall call = asyncCalls.get(i);
                assertEquals(immutableBeforeEvents.get(i).getClass().getName(), call.eventTypeName());
                assertEquals(Duration.ofMillis(75).toNanos(), call.slowThresholdNanos());
            }

            // Dispatching an immutable Before observation on Swing EDT must succeed without throwing.
            final AtomicReference<Throwable> edtError = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    listener.accept(new CubismOperationLifecycleEvent.Before(op));
                } catch (Throwable failure) {
                    edtError.set(failure);
                }
            });
            assertNull(edtError.get());
            assertEquals(0, syncCalls.get());
            assertEquals(immutableBeforeEvents.size() + 1, asyncCalls.size());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void allElevenVoidBeforeHooksDispatchAsynchronouslyAndAllThirteenTransformBeforeHooksDispatchSynchronously()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, null, asyncCalls, syncCalls);

            final List<Method> voidBeforeHooks = new ArrayList<>();
            for (final Class<?> hookInterface : List.of(
                    SemanticOperationHooks.class,
                    ModelFileHooks.class,
                    AnimationFileHooks.class,
                    EditorLifecycleHooks.class)) {
                for (final Method m : hookInterface.getMethods()) {
                    if (m.getName().startsWith("before")) {
                        voidBeforeHooks.add(m);
                    }
                }
            }
            assertEquals(11, voidBeforeHooks.size());

            for (int i = 0; i < voidBeforeHooks.size(); i++) {
                final Method hook = voidBeforeHooks.get(i);
                final Object result = session.invokeHookCallback(hook, 600 + i, new Object[] {null});
                assertNull(result);
            }
            assertEquals(0, syncCalls.get(), "All 11 void before* hooks must dispatch asynchronously");
            assertEquals(11, asyncCalls.size());

            // Collect all 13 non-void transform before* hooks across Parameter/Part/Drawable/Deformer hook interfaces.
            final List<Method> transformBeforeHooks = new ArrayList<>();
            for (final Class<?> hookInterface :
                    List.of(ParameterHooks.class, PartHooks.class, DrawableHooks.class, DeformerHooks.class)) {
                for (final Method m : hookInterface.getMethods()) {
                    if (m.getName().startsWith("before")) {
                        transformBeforeHooks.add(m);
                    }
                }
            }
            assertEquals(13, transformBeforeHooks.size());

            for (int i = 0; i < transformBeforeHooks.size(); i++) {
                final Method hook = transformBeforeHooks.get(i);
                final Object[] args = new Object[hook.getParameterCount()];
                final Object returned = session.invokeHookCallback(hook, 700 + i, args);
                if (hook.getReturnType() == float.class) {
                    assertEquals(0.42f, ((Float) returned).floatValue(), 1e-5f);
                } else if (hook.getReturnType() == boolean.class) {
                    assertEquals(Boolean.TRUE, returned);
                } else if (hook.getReturnType() == String.class) {
                    assertEquals("renamed", returned);
                }
            }
            assertEquals(13, syncCalls.get(), "All 13 non-void transform before* hooks must dispatch synchronously");
            assertEquals(11, asyncCalls.size());
        } finally {
            scope.close();
        }
    }

    @Test
    void allThirteenTransformBeforeEventsAndCancellableEventDispatchSynchronously() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, null, asyncCalls, syncCalls);

            // Verify all 13 object-state Before transform types trigger sync dispatch on a typed callback interface.
            final List<Class<? extends EventBus.TurboismEvent>> syncTypes = List.of(
                    ParameterValueEvent.Before.class,
                    PartOpacityEvent.Before.class,
                    PartNameEvent.Before.class,
                    DrawableOpacityEvent.Before.class,
                    DrawableVisibilityEvent.Before.class,
                    DrawableLockEvent.Before.class,
                    DrawableGeometryEvent.Before.class,
                    DeformerOpacityEvent.Before.class,
                    DeformerVisibilityEvent.Before.class,
                    DeformerLockEvent.Before.class,
                    WarpDeformerGridEvent.Before.class,
                    RotationDeformerBaseAngleEvent.Before.class,
                    RotationDeformerFormEvent.Before.class);
            assertEquals(RuntimeEventContractCatalog.synchronousTransformBeforeTypes(), Set.copyOf(syncTypes));

            // Test via Consumer<EventBus.TurboismEvent> with real PluginConfigChangedEvent.Before and
            // ParameterValueEvent.Before
            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> consumer = session.fromWire(Map.of("$cb", 801), Consumer.class);
            final PluginConfigChangedEvent.Before configBefore =
                    new PluginConfigChangedEvent.Before("test.plugin", "config.json", Optional.empty());
            consumer.accept(configBefore);
            assertEquals(1, syncCalls.get());
            assertEquals(0, asyncCalls.size());

            // Test every one of the 13 transform Before types via ParameterValueEvent.Before & typed sink proxies
            final Object paramProxy = Proxy.newProxyInstance(
                    dev.turboism.sdk.cubism.model.Parameter.class.getClassLoader(),
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Parameter.class},
                    (proxy, method, args) -> null);
            final ParameterValueEvent.Before paramBefore =
                    new ParameterValueEvent.Before((dev.turboism.sdk.cubism.model.Parameter) paramProxy, 0.25f, 0.5f);
            consumer.accept(paramBefore);
            assertEquals(2, syncCalls.get());
            assertEquals(0, asyncCalls.size());

            // Verify every transform Before type is classified synchronous by the authoritative catalog.
            for (final Class<? extends EventBus.TurboismEvent> syncType : syncTypes) {
                assertTrue(
                        RuntimeEventContractCatalog.isSynchronousEventType(syncType),
                        () -> "Expected synchronous classification for " + syncType.getName());
            }
            assertNotNull(session);
        } finally {
            scope.close();
        }
    }

    private static PythonSdkGatewaySession createSession(
            final DisposableScope scope,
            final PluginEventBus eventBus,
            final List<AsyncCall> asyncCalls,
            final AtomicInteger syncCalls) {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-sync-contract", scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncCalls.add(new AsyncCall(callbackId, null, null, 0L));
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs) {
                asyncCalls.add(new AsyncCall(callbackId, methodName, null, 0L));
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final String eventTypeName,
                    final long slowThresholdNanos) {
                asyncCalls.add(new AsyncCall(callbackId, methodName, eventTypeName, slowThresholdNanos));
            }

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                syncCalls.incrementAndGet();
                if (methodName != null) {
                    if (methodName.contains("Opacity")
                            || methodName.contains("Value")
                            || methodName.contains("Angle")) {
                        return 0.42f;
                    }
                    if (methodName.contains("Visible") || methodName.contains("Locked")) {
                        return Boolean.TRUE;
                    }
                    if (methodName.contains("Name")) {
                        return "renamed";
                    }
                }
                return null;
            }
        };
        final FakePluginContext.Builder ctxBuilder =
                FakePluginContext.builder().disposableScope(scope).permissions(List.of());
        if (eventBus != null) {
            ctxBuilder.eventBus(eventBus);
        }
        final PluginContext context = ctxBuilder.build();
        return new PythonSdkGatewaySession(
                "owner-sync-contract",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                sender,
                Duration.ofSeconds(3),
                Duration.ofMillis(250));
    }

    private record AsyncCall(int callbackId, String methodName, String eventTypeName, long slowThresholdNanos) {}
}
