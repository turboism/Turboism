package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Exhaustive reflection-based contract tests for {@link CubismHookDispatchCatalog} and
 * {@link PythonSdkGatewaySession#invokeHookCallback}.
 */
final class CubismHookDispatchCatalogTest {
    private static final int ALLOCATION_WARMUP_ITERATIONS = 500;
    private static final int ALLOCATION_MEASURE_ITERATIONS = 200;
    private static final int ALLOCATION_MEASUREMENT_ROUNDS = 10;

    @SuppressWarnings("deprecation") // Verifies catalog coverage of all legacy *Hooks interfaces
    private static final Set<CubismHookDispatchCatalog.HookMethodKey> EXPECTED_SYNC_VOID_HOOKS = Set.of(
            new CubismHookDispatchCatalog.HookMethodKey(EditorLifecycleHooks.class, "beforeEditorStartup"),
            new CubismHookDispatchCatalog.HookMethodKey(EditorLifecycleHooks.class, "beforeEditorExit"),
            new CubismHookDispatchCatalog.HookMethodKey(EditorLifecycleHooks.class, "onEditorExiting"),
            new CubismHookDispatchCatalog.HookMethodKey(EditorLifecycleHooks.class, "afterEditorExit"),
            new CubismHookDispatchCatalog.HookMethodKey(ModelFileHooks.class, "beforeCreateModel"),
            new CubismHookDispatchCatalog.HookMethodKey(ModelFileHooks.class, "beforeOpenModel"),
            new CubismHookDispatchCatalog.HookMethodKey(ModelFileHooks.class, "beforeSaveModel"),
            new CubismHookDispatchCatalog.HookMethodKey(ModelFileHooks.class, "beforeCloseModel"),
            new CubismHookDispatchCatalog.HookMethodKey(AnimationFileHooks.class, "beforeCreateAnimation"),
            new CubismHookDispatchCatalog.HookMethodKey(AnimationFileHooks.class, "beforeOpenAnimation"),
            new CubismHookDispatchCatalog.HookMethodKey(AnimationFileHooks.class, "beforeSaveAnimation"),
            new CubismHookDispatchCatalog.HookMethodKey(AnimationFileHooks.class, "beforeCloseAnimation"),
            new CubismHookDispatchCatalog.HookMethodKey(SemanticOperationHooks.class, "beforeCubismOperation"));

    @Test
    void allSeventyEightCubismPluginHookMethodsAcrossEightInterfacesAreExplicitlyClassified() {
        final Set<Class<?>> cubismPluginHookInterfaces = Arrays.stream(CubismPlugin.class.getInterfaces())
                .filter(iface -> iface != TurboismPlugin.class)
                .collect(Collectors.toUnmodifiableSet());

        assertEquals(8, cubismPluginHookInterfaces.size(), "CubismPlugin must inherit exactly 8 *Hooks interfaces");
        assertEquals(
                cubismPluginHookInterfaces,
                CubismHookDispatchCatalog.hookInterfaces(),
                "Catalog hookInterfaces() must match CubismPlugin superinterfaces");
        assertEquals(13, CubismHookDispatchCatalog.synchronousVoidHooks().size());
        assertEquals(EXPECTED_SYNC_VOID_HOOKS, CubismHookDispatchCatalog.synchronousVoidHooks());

        final List<Method> allHookMethods = new ArrayList<>();
        final List<Method> syncTransform = new ArrayList<>();
        final List<Method> syncVoid = new ArrayList<>();
        final List<Method> asyncObserve = new ArrayList<>();
        final Set<CubismHookDispatchCatalog.HookMethodKey> seenKeys = new HashSet<>();

        for (final Class<?> hookInterface : cubismPluginHookInterfaces) {
            for (final Method method : hookInterface.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                allHookMethods.add(method);
                final CubismHookDispatchCatalog.HookMethodKey key =
                        new CubismHookDispatchCatalog.HookMethodKey(method.getDeclaringClass(), method.getName());
                assertTrue(seenKeys.add(key), () -> "Duplicate hook method key: " + key);

                final CubismHookDispatchCatalog.DispatchMode mode = CubismHookDispatchCatalog.classify(method);
                assertNotNull(mode, () -> "Unclassified hook method: " + method);
                assertEquals(
                        method.getDeclaringClass().getSimpleName() + "#" + method.getName(),
                        CubismHookDispatchCatalog.diagnosticName(method));

                switch (mode) {
                    case SYNC_TRANSFORM -> {
                        assertFalse(
                                method.getReturnType() == void.class || method.getReturnType() == Void.class,
                                () -> "SYNC_TRANSFORM hook must return a non-void value: " + method);
                        assertFalse(CubismHookDispatchCatalog.isSynchronousVoidHook(method));
                        syncTransform.add(method);
                    }
                    case SYNC_VOID -> {
                        assertTrue(
                                method.getReturnType() == void.class || method.getReturnType() == Void.class,
                                () -> "SYNC_VOID hook must return void: " + method);
                        assertTrue(CubismHookDispatchCatalog.isSynchronousVoidHook(method));
                        syncVoid.add(method);
                    }
                    case ASYNC_OBSERVE -> {
                        assertTrue(
                                method.getReturnType() == void.class || method.getReturnType() == Void.class,
                                () -> "ASYNC_OBSERVE hook must return void: " + method);
                        assertFalse(CubismHookDispatchCatalog.isSynchronousVoidHook(method));
                        asyncObserve.add(method);
                    }
                }
            }
        }

        assertEquals(78, allHookMethods.size(), "Expected exactly 78 CubismPlugin hook methods");
        assertEquals(15, syncTransform.size(), "Expected exactly 15 non-void transform hooks");
        assertEquals(13, syncVoid.size(), "Expected exactly 13 synchronous void hooks");
        assertEquals(50, asyncObserve.size(), "Expected exactly 50 asynchronous observation void hooks");

        // Every registered sync-void key must correspond to a real declared hook method.
        for (final CubismHookDispatchCatalog.HookMethodKey registered :
                CubismHookDispatchCatalog.synchronousVoidHooks()) {
            assertTrue(seenKeys.contains(registered), () -> "Orphaned synchronous void hook entry: " + registered);
        }
        assertFalse(CubismHookDispatchCatalog.isSynchronousVoidHook(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> CubismHookDispatchCatalog.classify(Object.class.getMethod("toString")));
    }

    private static volatile Object catalogAllocationSink;

    @Test
    void preCachedHookDispatchMetadataMatchesCatalogAndAllocatesZeroBytesAfterWarmup() throws Exception {
        final List<Method> allHookMethods = new ArrayList<>();
        for (final Class<?> hookInterface : CubismHookDispatchCatalog.hookInterfaces()) {
            for (final Method method : hookInterface.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                allHookMethods.add(method);
                final CubismHookDispatchCatalog.HookDispatchMetadata metadata =
                        CubismHookDispatchCatalog.metadata(method);
                assertNotNull(metadata, () -> "Pre-cached metadata missing for " + method);
                assertEquals(CubismHookDispatchCatalog.classify(method), metadata.mode());
                assertEquals(CubismHookDispatchCatalog.isSynchronousVoidHook(method), metadata.synchronousVoid());
                assertEquals(CubismHookDispatchCatalog.diagnosticName(method), metadata.diagnosticName());
            }
        }
        assertEquals(78, allHookMethods.size());
        assertNull(CubismHookDispatchCatalog.metadata(null));
        assertNull(CubismHookDispatchCatalog.metadata(Object.class.getMethod("toString")));

        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        final var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);

        final Method[] methods = allHookMethods.toArray(Method[]::new);
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            for (final Method method : methods) {
                final var meta = CubismHookDispatchCatalog.metadata(method);
                catalogAllocationSink = meta.diagnosticName();
                catalogAllocationSink = CubismHookDispatchCatalog.isSynchronousVoidHook(method);
                catalogAllocationSink = CubismHookDispatchCatalog.diagnosticName(method);
            }
        }

        final long threadId = Thread.currentThread().getId();
        allocations.getThreadAllocatedBytes(threadId);
        long minBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long before = allocations.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                for (final Method method : methods) {
                    final var meta = CubismHookDispatchCatalog.metadata(method);
                    catalogAllocationSink = meta.diagnosticName();
                    catalogAllocationSink = CubismHookDispatchCatalog.isSynchronousVoidHook(method);
                    catalogAllocationSink = CubismHookDispatchCatalog.diagnosticName(method);
                }
            }
            minBytes = Math.min(minBytes, allocations.getThreadAllocatedBytes(threadId) - before);
            if (minBytes == 0L) {
                break;
            }
        }
        final long bytes = minBytes;
        assertNotNull(catalogAllocationSink);
        assertEquals(0L, bytes, "Pre-cached CubismHookDispatchCatalog lookups must allocate zero bytes after warmup");
    }

    @Test
    void invokeHookCallbackRoutesAllSeventyEightHooksAccordingToCatalogAndTelemetryPolicy() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final Duration slowThreshold = Duration.ofMillis(45);
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, slowThreshold);
            final var owner = broker.admit("test.hook.catalog.routing");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<SyncCall> syncCalls = new CopyOnWriteArrayList<>();
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, syncCalls, asyncCalls, null);

            int callbackId = 100;
            for (final Class<?> hookInterface : CubismHookDispatchCatalog.hookInterfaces()) {
                for (final Method method : hookInterface.getDeclaredMethods()) {
                    if (method.isSynthetic() || method.isBridge()) {
                        continue;
                    }
                    final Object[] args = new Object[method.getParameterCount()];
                    final Object result = session.invokeHookCallback(method, callbackId++, args);
                    final CubismHookDispatchCatalog.DispatchMode mode = CubismHookDispatchCatalog.classify(method);
                    if (mode == CubismHookDispatchCatalog.DispatchMode.SYNC_VOID
                            || mode == CubismHookDispatchCatalog.DispatchMode.ASYNC_OBSERVE) {
                        assertNull(result, () -> "void hook must return null: " + method);
                    }
                }
            }

            assertEquals(28, syncCalls.size(), "15 SYNC_TRANSFORM + 13 SYNC_VOID hooks must invoke sync dispatch");
            assertEquals(50, asyncCalls.size(), "50 ASYNC_OBSERVE hooks must invoke async telemetry dispatch");

            for (final AsyncCall call : asyncCalls) {
                assertNotNull(call.eventTypeName(), "Async observe hook must carry normalized diagnostic name");
                assertTrue(
                        call.eventTypeName().endsWith("#" + call.methodName()),
                        () -> "Unexpected diagnostic name: " + call.eventTypeName());
                assertEquals(slowThreshold.toNanos(), call.slowThresholdNanos());
            }

            // Without a backing PluginEventBus, async observe hooks still dispatch via 4-arg fallback.
            final List<SyncCall> noBusSyncCalls = new CopyOnWriteArrayList<>();
            final List<AsyncCall> noBusAsyncCalls = new CopyOnWriteArrayList<>();
            final PythonSdkGatewaySession noBusSession =
                    createSession(scope, null, noBusSyncCalls, noBusAsyncCalls, null);
            final Method onEditorStarted = EditorLifecycleHooks.class.getMethod(
                    "onEditorStarted", dev.turboism.sdk.cubism.EditorLifecycleSnapshot.class);
            assertNull(noBusSession.invokeHookCallback(onEditorStarted, 999, new Object[] {null}));
            assertEquals(0, noBusSyncCalls.size());
            assertEquals(1, noBusAsyncCalls.size());
            assertEquals("onEditorStarted", noBusAsyncCalls.get(0).methodName());
            assertNull(noBusAsyncCalls.get(0).eventTypeName());
            assertEquals(0L, noBusAsyncCalls.get(0).slowThresholdNanos());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    @SuppressWarnings("deprecation") // Exercises EditorLifecycleHooks.beforeEditorExit on Swing EDT
    void syncVoidHookOnSwingEdtUsesEdtTimeoutAndRejectsReentrantSyncCallback() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<SyncCall> syncCalls = new CopyOnWriteArrayList<>();
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicReference<Runnable> onSyncSend = new AtomicReference<>();
            final PythonSdkGatewaySession session = createSession(scope, null, syncCalls, asyncCalls, onSyncSend);

            final Method beforeEditorExit = EditorLifecycleHooks.class.getMethod(
                    "beforeEditorExit", dev.turboism.sdk.cubism.EditorLifecycleSnapshot.class);
            final Method beforeSaveModel = ModelFileHooks.class.getMethod(
                    "beforeSaveModel", dev.turboism.sdk.cubism.ProjectFileOperation.class);

            final AtomicReference<Throwable> reentrantFailure = new AtomicReference<>();
            final AtomicReference<Throwable> outerFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    onSyncSend.set(() -> {
                        onSyncSend.set(null);
                        try {
                            session.invokeHookCallback(beforeSaveModel, 202, new Object[] {null});
                        } catch (Throwable failure) {
                            reentrantFailure.set(failure);
                        }
                    });
                    session.invokeHookCallback(beforeEditorExit, 201, new Object[] {null});
                } catch (Throwable failure) {
                    outerFailure.set(failure);
                } finally {
                    onSyncSend.set(null);
                }
            });

            assertNull(outerFailure.get(), "Outer EDT sync void hook must complete cleanly");
            assertEquals(1, syncCalls.size());
            assertEquals(
                    PythonSdkGatewaySession.DEFAULT_EDT_CALLBACK_TIMEOUT,
                    syncCalls.get(0).timeout(),
                    "Swing EDT sync void hook must be bounded by DEFAULT_EDT_CALLBACK_TIMEOUT (250ms)");
            assertNotNull(reentrantFailure.get(), "Reentrant sync void hook on Swing EDT must be rejected");
            assertTrue(reentrantFailure.get() instanceof IllegalStateException);
            assertTrue(
                    reentrantFailure.get().getMessage().contains("Reentrant synchronous Python callback on Swing EDT"),
                    () -> "Unexpected message: " + reentrantFailure.get().getMessage());
        } finally {
            scope.close();
        }
    }

    private static PythonSdkGatewaySession createSession(
            final DisposableScope scope,
            final PluginEventBus eventBus,
            final List<SyncCall> syncCalls,
            final List<AsyncCall> asyncCalls,
            final AtomicReference<Runnable> onSyncSend) {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-hook-catalog", scope);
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
                syncCalls.add(new SyncCall(callbackId, methodName, timeout));
                if (onSyncSend != null) {
                    final Runnable callback = onSyncSend.get();
                    if (callback != null) {
                        callback.run();
                    }
                }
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
                "owner-hook-catalog",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                sender,
                Duration.ofSeconds(3),
                PythonSdkGatewaySession.DEFAULT_EDT_CALLBACK_TIMEOUT);
    }

    private record SyncCall(int callbackId, String methodName, Duration timeout) {}

    private record AsyncCall(int callbackId, String methodName, String eventTypeName, long slowThresholdNanos) {}
}
