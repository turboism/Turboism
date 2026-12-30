package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorConfiguration;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskAction;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskOutcomeStatus;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.concurrent.ManualScheduledExecutor;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.ui.RuntimeUiScheduler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Contract-governance and end-to-end gateway regression tests verifying that Java gateway
 * contracts automatically dispatch synchronous {@code void} callbacks for real Python wire
 * payloads ({@code {"$cb": cid}} / {@code {"$cbm": method_map}}) without requiring {@code "sync": true}.
 */
final class GatewaySyncCallbackContractsTest {

    private static final String OWNER_ID = "exec:gateway-sync-void-callback-contracts-test";

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final PythonSdkGatewaySession.CallbackSender sender,
            final EventBus eventBus,
            final PluginPermission... permissions) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext.Builder ctxBuilder = FakePluginContext.builder();
        if (eventBus != null) {
            ctxBuilder.eventBus(eventBus);
        }
        if (permissions.length > 0) {
            ctxBuilder.permissions(List.of(permissions));
        }
        return new PythonSdkGatewaySession(
                OWNER_ID, ctxBuilder.build(), null, handles, dispatcher, null, sender, Duration.ofSeconds(5));
    }

    @Test
    void contractCatalogMatchesRealPublicSdkMethodsAndPreservesNegativeGuardrails() throws Exception {
        // 1. Audit CALL_SCOPED_SYNC_CALLBACK_METHODS against actual public SDK methods.
        for (Map.Entry<String, Set<String>> entry :
                GatewayCallbackLifecycle.SyncVoidCallbackContracts.callScopedSyncCallbackMethods()
                        .entrySet()) {
            final Class<?> owner = Class.forName(entry.getKey());
            for (String methodName : entry.getValue()) {
                final boolean found = Arrays.stream(owner.getMethods())
                        .anyMatch(m -> m.getName().equals(methodName) && Modifier.isPublic(m.getModifiers()));
                assertTrue(
                        found,
                        () -> "Declared call-scoped sync method must exist publicly on SDK type: "
                                + entry.getKey()
                                + "#"
                                + methodName);
            }
        }

        // 2. Audit SYNCHRONOUS_VOID_INTERFACE_METHODS against actual void interface methods.
        for (Map.Entry<Class<?>, Set<String>> entry :
                GatewayCallbackLifecycle.SyncVoidCallbackContracts.synchronousVoidInterfaceMethods()
                        .entrySet()) {
            final Class<?> iface = entry.getKey();
            assertTrue(iface.isInterface(), () -> "Contract owner must be an interface: " + iface.getName());
            for (String methodName : entry.getValue()) {
                final Method matched = Arrays.stream(iface.getMethods())
                        .filter(m -> m.getName().equals(methodName))
                        .findFirst()
                        .orElse(null);
                assertNotNull(
                        matched,
                        () -> "Declared sync void interface method must exist: " + iface.getName() + "#" + methodName);
                assertTrue(
                        matched.getReturnType() == void.class || matched.getReturnType() == Void.class,
                        () -> "Declared sync void interface method must return void: " + matched);
                assertTrue(
                        GatewayCallbackLifecycle.SyncVoidCallbackContracts.isSynchronousVoidInterfaceMethod(matched));
            }
        }

        // 3. Audit HOST_METHOD_SYNC_VOID_BINDINGS against actual public SDK methods and parameter types.
        for (GatewayCallbackLifecycle.SyncVoidCallbackContracts.HostMethodSyncVoidBinding binding :
                GatewayCallbackLifecycle.SyncVoidCallbackContracts.hostMethodSyncVoidBindings()) {
            final boolean found = Arrays.stream(binding.ownerType().getMethods())
                    .anyMatch(m -> m.getName().equals(binding.memberName())
                            && Modifier.isPublic(m.getModifiers())
                            && Arrays.stream(m.getParameterTypes())
                                    .anyMatch(param -> param.isAssignableFrom(binding.callbackType())));
            assertTrue(
                    found,
                    () -> "Declared host method sync binding must match a public SDK method parameter: " + binding);
        }

        // 4. Negative guardrails: generic functional interfaces outside sync contracts stay async.
        assertFalse(GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(Runnable.class, null));
        assertFalse(GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(Consumer.class, null));
        assertFalse(
                GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(AutoCloseable.class, null));

        final GatewayCallbackLifecycle.CallCallbackContext runOnUiCtx =
                new GatewayCallbackLifecycle.CallCallbackContext(
                        null, false, UiScheduler.class.getName(), UiScheduler.class, "runOnUiThread");
        assertFalse(GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(
                Runnable.class, runOnUiCtx));

        final GatewayCallbackLifecycle.CallCallbackContext runLaterCtx =
                new GatewayCallbackLifecycle.CallCallbackContext(
                        null, false, UiScheduler.class.getName(), UiScheduler.class, "runOnUiThreadLater");
        assertFalse(GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(
                Runnable.class, runLaterCtx));

        final GatewayCallbackLifecycle.CallCallbackContext subscribeCtx =
                new GatewayCallbackLifecycle.CallCallbackContext(
                        null, false, EventBus.class.getName(), EventBus.class, "subscribe");
        assertFalse(GatewayCallbackLifecycle.SyncVoidCallbackContracts.requiresSynchronousProxy(
                Consumer.class, subscribeCtx));
    }

    @Test
    void batchStoredSourceWritesBlocksUntilPythonCallbackCompletesBeforeReleasingAndPropagatesException()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final CountDownLatch syncStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> syncFutureRef = new AtomicReference<>();
        final AtomicInteger asyncDispatches = new AtomicInteger();
        final AtomicInteger syncDispatches = new AtomicInteger();
        final AtomicBoolean scopeExited = new AtomicBoolean(false);
        final AtomicBoolean rollbackObserved = new AtomicBoolean(false);

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                syncDispatches.incrementAndGet();
                if (callbackId == 101) {
                    final CompletableFuture<Object> future = new CompletableFuture<>();
                    syncFutureRef.set(future);
                    syncStarted.countDown();
                    return future;
                }
                if (callbackId == 102) {
                    return CompletableFuture.failedFuture(new IllegalStateException("python-batch-boom"));
                }
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session = newSession(
                scope,
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                sender,
                null,
                permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    return AuthoringTransactionResult.unavailable("unused");
                }

                @Override
                public void batchStoredSourceWrites(final Runnable work) {
                    try {
                        work.run();
                    } catch (RuntimeException failure) {
                        rollbackObserved.set(true);
                        throw failure;
                    } finally {
                        scopeExited.set(true);
                    }
                }
            };
            final long txHandle = handles.register(OWNER_ID, txService, AuthoringTransactionService.class.getName());

            final Future<PythonSdkGatewaySession.InvokeResponse> invokeFuture =
                    callerPool.submit(() -> session.handleOverloadWithMetadata(
                            AuthoringTransactionService.class.getName(),
                            "batchStoredSourceWrites",
                            txHandle,
                            List.of(Map.of("$cb", 101))));

            if (!syncStarted.await(5, TimeUnit.SECONDS)) {
                if (invokeFuture.isDone()) {
                    invokeFuture.get();
                }
                throw new AssertionError("batchStoredSourceWrites must dispatch synchronously");
            }
            assertFalse(scopeExited.get(), "Host batch scope must not exit before Python callback completes");
            assertFalse(invokeFuture.isDone(), "RES and relCbs must not return before Python callback completes");

            syncFutureRef.get().complete(null);
            final PythonSdkGatewaySession.InvokeResponse response = invokeFuture.get(5, TimeUnit.SECONDS);
            assertTrue(scopeExited.get(), "Host batch scope must exit once Python callback finishes");
            assertEquals(List.of(101), response.releasedCallbackIds());
            assertEquals(1, syncDispatches.get());
            assertEquals(0, asyncDispatches.get());

            final RuntimeException failure = assertThrows(
                    RuntimeException.class,
                    () -> session.handleOverloadWithMetadata(
                            AuthoringTransactionService.class.getName(),
                            "batchStoredSourceWrites",
                            txHandle,
                            List.of(Map.of("$cb", 102))));
            assertTrue(rollbackObserved.get(), "Host transaction batch must observe Python failure");
            assertTrue(failure.getMessage().contains("python-batch-boom"));
        } finally {
            callerPool.shutdownNow();
            session.close();
            scope.close();
        }
    }

    @Test
    void modelTexturesWithImageGroupBlocksUntilPythonCallbackCompletesAndPropagatesException() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final CountDownLatch syncStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> syncFutureRef = new AtomicReference<>();
        final AtomicInteger asyncDispatches = new AtomicInteger();
        final AtomicBoolean scopeExited = new AtomicBoolean(false);

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                if (callbackId == 201) {
                    final CompletableFuture<Object> future = new CompletableFuture<>();
                    syncFutureRef.set(future);
                    syncStarted.countDown();
                    return future;
                }
                return CompletableFuture.failedFuture(new IllegalArgumentException("python-image-group-boom"));
            }
        };

        final PythonSdkGatewaySession session = newSession(
                scope,
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                sender,
                null,
                permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            final ModelTextures textures = new ModelTextures() {
                @Override
                public List<RawTexture> rawImages() {
                    return List.of();
                }

                @Override
                public List<ModelImageGroup> modelImageGroups() {
                    return List.of();
                }

                @Override
                public List<AtlasTexture> textureAtlases() {
                    return List.of();
                }

                @Override
                public void addModelImageGroup(final String name) {}

                @Override
                public void removeModelImage(final ModelImageId id) {}

                @Override
                public TextureAtlasId addTextureAtlas(
                        final String name, final int widthPixels, final int heightPixels) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void removeTextureAtlas(final TextureAtlasId id) {}

                @Override
                public void removeRawImage(final RawImageId id) {}

                @Override
                public void withImageGroup(
                        final String groupName, final List<AuthorizedImageContent> images, final Runnable work) {
                    try {
                        work.run();
                    } finally {
                        scopeExited.set(true);
                    }
                }
            };
            final long texturesHandle = handles.register(OWNER_ID, textures, ModelTextures.class.getName());

            final Future<PythonSdkGatewaySession.InvokeResponse> invokeFuture =
                    callerPool.submit(() -> session.handleOverloadWithMetadata(
                            ModelTextures.class.getName(),
                            "withImageGroup",
                            texturesHandle,
                            List.of("group-a", List.of(), Map.of("$cb", 201))));

            if (!syncStarted.await(5, TimeUnit.SECONDS)) {
                if (invokeFuture.isDone()) {
                    invokeFuture.get();
                }
                throw new AssertionError("withImageGroup must dispatch synchronously");
            }
            assertFalse(scopeExited.get(), "withImageGroup must not exit before Python callback finishes");
            assertFalse(invokeFuture.isDone(), "RES and relCbs must not return before Python callback finishes");

            syncFutureRef.get().complete(null);
            final PythonSdkGatewaySession.InvokeResponse response = invokeFuture.get(5, TimeUnit.SECONDS);
            assertTrue(scopeExited.get());
            assertEquals(List.of(201), response.releasedCallbackIds());
            assertEquals(0, asyncDispatches.get());

            final RuntimeException failure = assertThrows(
                    RuntimeException.class,
                    () -> session.handleOverloadWithMetadata(
                            ModelTextures.class.getName(),
                            "withImageGroup",
                            texturesHandle,
                            List.of("group-b", List.of(), Map.of("$cb", 202))));
            assertTrue(failure.getMessage().contains("python-image-group-boom"));
        } finally {
            callerPool.shutdownNow();
            session.close();
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    void pluginTaskActionExecutesSynchronouslyInOneShotAndFixedDelayTaskHandles() throws Exception {
        final ManualScheduledExecutor timeouts = new ManualScheduledExecutor();
        final ManualScheduledExecutor delays = new ManualScheduledExecutor();
        final RuntimeScheduler runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(
                        PluginWorkExecutorConfiguration.of(5_000L, 2, 8, 50.0f)
                                .withShutdownTimeout(Duration.ofMillis(50)),
                        ignored -> {},
                        Clock.systemUTC(),
                        ignored -> timeouts),
                ignored -> {},
                delays);
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final RuntimePluginTaskScheduler taskScheduler = new RuntimePluginTaskScheduler(
                "plugin.sync.tasks", runtimeScheduler, scope, new CleanupEvidenceCollector());

        final CountDownLatch oneShotStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> oneShotFutureRef = new AtomicReference<>();
        final CountDownLatch fixedDelayIter1Started = new CountDownLatch(1);
        final CountDownLatch fixedDelayIter2Started = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> fixedDelayIter1FutureRef = new AtomicReference<>();
        final AtomicInteger fixedDelayRuns = new AtomicInteger();
        final AtomicInteger asyncDispatches = new AtomicInteger();

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                if (callbackId == 301) {
                    final CompletableFuture<Object> f = new CompletableFuture<>();
                    oneShotFutureRef.set(f);
                    oneShotStarted.countDown();
                    return f;
                }
                if (callbackId == 302) {
                    return CompletableFuture.failedFuture(new IllegalStateException("python-task-failed"));
                }
                if (callbackId == 303) {
                    final int run = fixedDelayRuns.incrementAndGet();
                    if (run == 1) {
                        final CompletableFuture<Object> f = new CompletableFuture<>();
                        fixedDelayIter1FutureRef.set(f);
                        fixedDelayIter1Started.countDown();
                        return f;
                    }
                    fixedDelayIter2Started.countDown();
                    return CompletableFuture.completedFuture(null);
                }
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session =
                newSession(scope, handles, GeneratedSdkDispatcher.INSTANCE, sender, null);
        try {
            // 1. OneShotTaskHandle: does not mark SUCCEEDED until Python callback finishes.
            final PluginTaskAction oneShotAction = session.fromWire(Map.of("$cb", 301), PluginTaskAction.class);
            final TaskSubmission oneShotSub = taskScheduler.submit(new PluginTaskRequest(
                    new TaskId("one-shot-sync"),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.NORMAL,
                    oneShotAction));
            assertTrue(oneShotSub.accepted());
            assertTrue(
                    oneShotStarted.await(5, TimeUnit.SECONDS), "One-shot PluginTaskAction must dispatch synchronously");
            assertFalse(
                    oneShotSub.handle().completion().toCompletableFuture().isDone(),
                    "OneShotTaskHandle must not mark SUCCEEDED before Python callback finishes");
            oneShotFutureRef.get().complete(null);
            final TaskOutcome oneShotOutcome =
                    oneShotSub.handle().completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(TaskOutcomeStatus.SUCCEEDED, oneShotOutcome.status());

            // 2. OneShotTaskHandle: Python exception records FAILED status.
            final PluginTaskAction failingAction = session.fromWire(Map.of("$cb", 302), PluginTaskAction.class);
            final TaskSubmission failingSub = taskScheduler.submit(new PluginTaskRequest(
                    new TaskId("one-shot-fail"),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.NORMAL,
                    failingAction));
            assertTrue(failingSub.accepted());
            final TaskOutcome failedOutcome =
                    failingSub.handle().completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(TaskOutcomeStatus.FAILED, failedOutcome.status());

            // 3. FixedDelayTaskHandle: does not schedule iteration 2 until iteration 1 completes.
            final PluginTaskAction fixedDelayAction = session.fromWire(Map.of("$cb", 303), PluginTaskAction.class);
            final TaskSubmission fixedSub = taskScheduler.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    new TaskId("fixed-delay-sync"),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    Duration.ZERO,
                    Duration.ofMillis(10),
                    fixedDelayAction));
            assertTrue(fixedSub.accepted());
            delays.advanceBy(Duration.ZERO);
            assertTrue(fixedDelayIter1Started.await(5, TimeUnit.SECONDS), "Fixed-delay iteration 1 must start");
            delays.advanceBy(Duration.ofSeconds(1));
            assertEquals(
                    1,
                    fixedDelayRuns.get(),
                    "FixedDelayTaskHandle must not run iteration 2 while iteration 1 is active");

            fixedDelayIter1FutureRef.get().complete(null);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (delays.pendingTaskCount() == 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            delays.advanceBy(Duration.ofMillis(10));
            assertTrue(
                    fixedDelayIter2Started.await(5, TimeUnit.SECONDS),
                    "Iteration 2 must run after iteration 1 completes");
            fixedSub.handle().cancel();

            assertEquals(0, asyncDispatches.get(), "PluginTaskAction must never fall back to async dispatch");
        } finally {
            session.close();
            scope.close();
            runtimeScheduler.shutdown();
        }
    }

    @Test
    void runtimeUiSchedulerRunUiTeardownRunsSynchronouslyOnEdtWithoutInlineRelCbsAndPropagatesFailure()
            throws Exception {
        final ManualScheduledExecutor timeouts = new ManualScheduledExecutor();
        final RuntimeScheduler runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(
                        PluginWorkExecutorConfiguration.of(5_000L, 1, 4, 50.0f)
                                .withShutdownTimeout(Duration.ofMillis(50)),
                        ignored -> {},
                        Clock.systemUTC(),
                        ignored -> timeouts),
                ignored -> {});
        final RuntimeUiScheduler uiScheduler = new RuntimeUiScheduler(runtimeScheduler, "plugin.ui.teardown");
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();

        final AtomicInteger syncDispatches = new AtomicInteger();
        final AtomicInteger asyncDispatches = new AtomicInteger();
        final AtomicBoolean ranOnEdt = new AtomicBoolean(false);

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                syncDispatches.incrementAndGet();
                ranOnEdt.set(javax.swing.SwingUtilities.isEventDispatchThread());
                if (callbackId == 402) {
                    return CompletableFuture.failedFuture(new IllegalStateException("python-teardown-boom"));
                }
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session =
                newSession(scope, handles, GeneratedSdkDispatcher.INSTANCE, sender, null);
        try {
            final long uiHandle = handles.register(OWNER_ID, uiScheduler, UiScheduler.class.getName());
            final PythonSdkGatewaySession.InvokeResponse okResp = session.handleOverloadWithMetadata(
                    UiScheduler.class.getName(), "runUiTeardown", uiHandle, List.of(Map.of("$cb", 401), 2.0d));
            assertEquals(Boolean.TRUE, okResp.wireValue());
            assertTrue(okResp.releasedCallbackIds().isEmpty(), "runUiTeardown must not inline-release callbacks");
            assertEquals(1, syncDispatches.get());
            assertTrue(ranOnEdt.get(), "runUiTeardown cleanup must execute synchronously on Swing EDT");
            assertEquals(0, asyncDispatches.get());

            final RuntimeException failure = assertThrows(
                    RuntimeException.class,
                    () -> session.handleOverloadWithMetadata(
                            UiScheduler.class.getName(), "runUiTeardown", uiHandle, List.of(Map.of("$cb", 402), 2.0d)));
            assertTrue(failure.getMessage().contains("python-teardown-boom"));
        } finally {
            uiScheduler.close();
            session.close();
            scope.close();
            runtimeScheduler.shutdown();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void settingsBindingOfAndDirectProxyDispatchWriteSynchronouslyAndPropagateException() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final AtomicInteger asyncDispatches = new AtomicInteger();
        final List<Object> writtenValues = new CopyOnWriteArrayList<>();

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                if (callbackId == 501 || callbackId == 503) {
                    return CompletableFuture.completedFuture("current-value");
                }
                if (callbackId == 502 || callbackId == 504) {
                    final Object value = wireArgs.get(0);
                    if ("reject".equals(value)) {
                        return CompletableFuture.failedFuture(new IllegalArgumentException("invalid-setting"));
                    }
                    writtenValues.add(value);
                    return CompletableFuture.completedFuture(null);
                }
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session =
                newSession(scope, handles, GeneratedSdkDispatcher.INSTANCE, sender, null);
        try {
            // 1. SettingsBinding.of(reader, writer) via static gateway invocation (parameterized Consumer<? super T>)
            final PythonSdkGatewaySession.InvokeResponse ofResp = session.handleOverloadWithMetadata(
                    SettingsBinding.class.getName(), "of", null, List.of(Map.of("$cb", 501), Map.of("$cb", 502)));
            final long bindingHandle = ((Number) ((Map<?, ?>) ofResp.wireValue()).get("$h")).longValue();
            final SettingsBinding<String> createdBinding =
                    (SettingsBinding<String>) handles.resolve(OWNER_ID, bindingHandle);

            assertEquals("current-value", createdBinding.read());
            createdBinding.write("accepted-from-of");
            assertEquals(List.of("accepted-from-of"), writtenValues);

            final RuntimeException ofFailure =
                    assertThrows(RuntimeException.class, () -> createdBinding.write("reject"));
            assertTrue(ofFailure.getMessage().contains("invalid-setting"));

            // 2. Direct SettingsBinding multi-method callback proxy ($cbm) without "sync": true
            final SettingsBinding<String> directProxy = (SettingsBinding<String>)
                    session.fromWire(Map.of("$cbm", Map.of("read", 503, "write", 504)), SettingsBinding.class);
            assertEquals("current-value", directProxy.read());
            directProxy.write("accepted-from-cbm");
            assertEquals(List.of("accepted-from-of", "accepted-from-cbm"), writtenValues);

            final RuntimeException cbmFailure = assertThrows(RuntimeException.class, () -> directProxy.write("reject"));
            assertTrue(cbmFailure.getMessage().contains("invalid-setting"));

            assertEquals(0, asyncDispatches.get());
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void pngEncoderEncodeArgbToStreamExecutesSynchronouslyAndPropagatesFailure() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final CountDownLatch encodeStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> encodeFutureRef = new AtomicReference<>();
        final AtomicReference<OutputStream> capturedOutputStream = new AtomicReference<>();
        final AtomicInteger asyncDispatches = new AtomicInteger();

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                if (callbackId == 602) {
                    final long streamHandle = ((Number) ((Map<?, ?>) wireArgs.get(4)).get("$h")).longValue();
                    try {
                        capturedOutputStream.set((OutputStream) handles.resolve(OWNER_ID, streamHandle));
                    } catch (Exception e) {
                        return CompletableFuture.failedFuture(e);
                    }
                    final CompletableFuture<Object> future = new CompletableFuture<>();
                    encodeFutureRef.set(future);
                    encodeStarted.countDown();
                    return future;
                }
                if (callbackId == 604) {
                    return CompletableFuture.failedFuture(new IllegalStateException("python-png-encode-boom"));
                }
                return CompletableFuture.completedFuture(new byte[] {1, 2, 3});
            }
        };

        final PythonSdkGatewaySession session =
                newSession(scope, handles, GeneratedSdkDispatcher.INSTANCE, sender, null);
        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            final CubismExportTexture.PngEncoder encoder = session.fromWire(
                    Map.of("$cbm", Map.of("encodeArgbToBytes", 601, "encodeArgbToStream", 602)),
                    CubismExportTexture.PngEncoder.class);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final int[] pixels = new int[] {0xFF112233};

            final Future<?> encodeCall = callerPool.submit(() -> {
                try {
                    encoder.encodeArgbToStream(pixels, 1, 1, true, out);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });

            assertTrue(encodeStarted.await(5, TimeUnit.SECONDS), "encodeArgbToStream must dispatch synchronously");
            assertFalse(encodeCall.isDone(), "encodeArgbToStream must block until Python finishes writing");

            final byte[] payload = "PNG-BYTES".getBytes(StandardCharsets.UTF_8);
            capturedOutputStream.get().write(payload);
            encodeFutureRef.get().complete(null);
            encodeCall.get(5, TimeUnit.SECONDS);

            assertArrayEquals(payload, out.toByteArray());
            assertEquals(0, asyncDispatches.get());

            final CubismExportTexture.PngEncoder failingEncoder = session.fromWire(
                    Map.of("$cbm", Map.of("encodeArgbToBytes", 603, "encodeArgbToStream", 604)),
                    CubismExportTexture.PngEncoder.class);
            final RuntimeException failure = assertThrows(
                    RuntimeException.class, () -> failingEncoder.encodeArgbToStream(pixels, 1, 1, true, out));
            assertTrue(failure.getMessage().contains("python-png-encode-boom"));
        } finally {
            callerPool.shutdownNow();
            session.close();
            scope.close();
        }
    }

    @Test
    void disposableScopeRegisterAndCloseExecutePythonCallbacksInStrictLifoOrderAndAggregateExceptions()
            throws Exception {
        final DisposableScope sessionScope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final AtomicInteger asyncDispatches = new AtomicInteger();
        final List<Integer> startOrder = new CopyOnWriteArrayList<>();
        final List<Integer> finishOrder = new CopyOnWriteArrayList<>();
        final Map<Integer, CountDownLatch> startedLatches = new ConcurrentHashMap<>();
        final Map<Integer, CompletableFuture<Object>> futures = new ConcurrentHashMap<>();
        for (int id : List.of(701, 702, 703)) {
            startedLatches.put(id, new CountDownLatch(1));
            futures.put(id, new CompletableFuture<>());
        }

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncDispatches.incrementAndGet();
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                startOrder.add(callbackId);
                if (futures.containsKey(callbackId)) {
                    startedLatches.get(callbackId).countDown();
                    return futures.get(callbackId).whenComplete((r, e) -> finishOrder.add(callbackId));
                }
                if (callbackId == 711) {
                    return CompletableFuture.failedFuture(new IllegalStateException("close-err-1"));
                }
                if (callbackId == 712) {
                    return CompletableFuture.failedFuture(new IllegalArgumentException("close-err-2"));
                }
                if (callbackId == 713) {
                    return CompletableFuture.failedFuture(new UnsupportedOperationException("close-err-3"));
                }
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session =
                newSession(sessionScope, handles, GeneratedSdkDispatcher.INSTANCE, sender, null);
        final ExecutorService callerPool = Executors.newSingleThreadExecutor();
        try {
            // 1. Strict LIFO synchronous ordering
            final DisposableScope lifoScope = new DisposableScope();
            final long lifoHandle = handles.register(OWNER_ID, lifoScope, DisposableScope.class.getName());
            for (int id : List.of(701, 702, 703)) {
                final PythonSdkGatewaySession.InvokeResponse regResp = session.handleOverloadWithMetadata(
                        DisposableScope.class.getName(), "register", lifoHandle, List.of(Map.of("$cb", id)));
                assertTrue(regResp.releasedCallbackIds().isEmpty());
            }

            final Future<?> closeFuture = callerPool.submit(() -> {
                try {
                    lifoScope.close();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });

            assertTrue(startedLatches.get(703).await(5, TimeUnit.SECONDS), "LIFO must start 703 first");
            assertEquals(List.of(703), new ArrayList<>(startOrder));
            assertEquals(1, startedLatches.get(702).getCount(), "702 must not start before 703 completes");

            futures.get(703).complete(null);
            assertTrue(startedLatches.get(702).await(5, TimeUnit.SECONDS), "LIFO must start 702 second");
            assertEquals(List.of(703, 702), new ArrayList<>(startOrder));
            assertEquals(1, startedLatches.get(701).getCount(), "701 must not start before 702 completes");

            futures.get(702).complete(null);
            assertTrue(startedLatches.get(701).await(5, TimeUnit.SECONDS), "LIFO must start 701 last");
            futures.get(701).complete(null);
            closeFuture.get(5, TimeUnit.SECONDS);

            assertEquals(List.of(703, 702, 701), startOrder);
            assertEquals(List.of(703, 702, 701), finishOrder);

            // 2. Exception aggregation and suppression in LIFO order
            final DisposableScope failingScope = new DisposableScope();
            final long failingHandle = handles.register(OWNER_ID, failingScope, DisposableScope.class.getName());
            for (int id : List.of(711, 712, 713)) {
                session.handleOverloadWithMetadata(
                        DisposableScope.class.getName(), "register", failingHandle, List.of(Map.of("$cb", id)));
            }

            final Exception aggregated = assertThrows(Exception.class, failingScope::close);
            assertInstanceOf(UnsupportedOperationException.class, aggregated);
            assertTrue(aggregated.getMessage().contains("close-err-3"));
            assertEquals(2, aggregated.getSuppressed().length);
            assertTrue(aggregated.getSuppressed()[0].getMessage().contains("close-err-2"));
            assertTrue(aggregated.getSuppressed()[1].getMessage().contains("close-err-1"));
            assertEquals(0, asyncDispatches.get());
        } finally {
            callerPool.shutdownNow();
            session.close();
            sessionScope.close();
        }
    }

    @Test
    void asyncEventSubscriptionAndRegularUiRunnableRemainAsyncWhileExplicitWireSyncFlagStaysCompatible()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final RecordingEventBus eventBus = new RecordingEventBus();
        final List<Integer> asyncIds = new CopyOnWriteArrayList<>();
        final List<Integer> syncIds = new CopyOnWriteArrayList<>();
        final AtomicReference<Runnable> capturedUiWork = new AtomicReference<>();

        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncIds.add(callbackId);
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                syncIds.add(callbackId);
                return CompletableFuture.completedFuture(null);
            }
        };

        final PythonSdkGatewaySession session = newSession(
                scope,
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                sender,
                eventBus,
                permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                permission(PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE));
        try {
            // 1. Async EventBus subscription stays on async dispatch
            final long busHandle = handles.register(OWNER_ID, eventBus, EventBus.class.getName());
            session.handleOverloadWithMetadata(
                    EventBus.class.getName(),
                    "subscribe",
                    busHandle,
                    List.of(Map.of("$cls", SelectionChangedEvent.class.getName()), Map.of("$cb", 801)));
            eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            assertEquals(List.of(801), asyncIds);
            assertTrue(syncIds.isEmpty());

            // 2. Regular UiScheduler.runOnUiThread Runnable stays on async dispatch
            final UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    capturedUiWork.set(work);
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    return () -> {};
                }
            };
            final long uiHandle = handles.register(OWNER_ID, uiScheduler, UiScheduler.class.getName());
            session.handleOverloadWithMetadata(
                    UiScheduler.class.getName(), "runOnUiThread", uiHandle, List.of(Map.of("$cb", 802)));
            assertNotNull(capturedUiWork.get());
            capturedUiWork.get().run();
            assertEquals(List.of(801, 802), asyncIds);
            assertTrue(syncIds.isEmpty());

            // 3. Explicit wire "sync": true remains backward-compatible
            final Runnable explicitSync = session.fromWire(Map.of("$cb", 803, "sync", true), Runnable.class);
            explicitSync.run();
            assertEquals(List.of(803), syncIds);
        } finally {
            session.close();
            scope.close();
        }
    }
}
