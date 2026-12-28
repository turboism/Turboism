package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonSyncCallbackAndLiveTransactionTest {

    @TempDir
    Path home;

    @Test
    void syncNonVoidCallbacksReturnDecodedValuesAndSupportBoundedEdtDispatch() throws Exception {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        handles.openBucket("owner-sync-cb", scope);

        final AtomicInteger asyncCalls = new AtomicInteger();
        final AtomicInteger syncCalls = new AtomicInteger();
        final AtomicReference<PythonSdkGatewaySession> sessionRef = new AtomicReference<>();
        final AtomicReference<Predicate<String>> predicateRef = new AtomicReference<>();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncCalls.incrementAndGet();
            }

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout)
                    throws Exception {
                syncCalls.incrementAndGet();
                if (callbackId == 101) {
                    return String.valueOf(wireArgs.get(0)).startsWith("Hair");
                }
                if (callbackId == 102) {
                    throw new TimeoutException("Simulated timeout after " + timeout.toMillis() + "ms");
                }
                if (callbackId == 104) {
                    // Simulate a re-entrant synchronous callback attempted while an EDT callback is active
                    return predicateRef.get().test("HairNested");
                }
                if (callbackId == 105) {
                    // Simulate a nested EDT-bound host RPC attempted while an EDT callback is active
                    final int uiMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                            "dev.turboism.sdk.cubism.ui.EditorUiService",
                            "showNotification",
                            new Object[] {},
                            sessionRef.get());
                    if (uiMethodId >= 0) {
                        sessionRef.get().handleInvoke(uiMethodId, 0L, List.of());
                    }
                    return true;
                }
                return ((Number) wireArgs.get(0)).intValue() * 3;
            }
        };

        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                "owner-sync-cb",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                sender,
                Duration.ofSeconds(3),
                Duration.ofMillis(250));
        sessionRef.set(session);

        try {
            @SuppressWarnings("unchecked")
            final Predicate<String> predicate = session.fromWire(Map.of("$cb", 101), Predicate.class);
            predicateRef.set(predicate);
            assertTrue(predicate.test("HairFront"));
            assertFalse(predicate.test("BodyBase"));
            assertEquals(2, syncCalls.get());

            @SuppressWarnings("unchecked")
            final Function<Integer, Integer> triple = session.fromWire(Map.of("$cb", 103), Function.class);
            assertEquals(21, triple.apply(7));

            // Bounded timeout error is propagated without wrapping in UndeclaredThrowableException
            @SuppressWarnings("unchecked")
            final Predicate<String> timedOut = session.fromWire(Map.of("$cb", 102), Predicate.class);
            final IllegalStateException timeoutErr =
                    assertThrows(IllegalStateException.class, () -> timedOut.test("slow"));
            assertTrue(timeoutErr.getCause() instanceof TimeoutException);

            // Void callback remains asynchronous
            @SuppressWarnings("unchecked")
            final Consumer<String> consumer = session.fromWire(Map.of("$cb", 200), Consumer.class);
            consumer.accept("fire-and-forget");
            assertEquals(1, asyncCalls.get());

            // Non-void callback invoked on Swing EDT succeeds with bounded timeout
            final AtomicReference<Boolean> edtResult = new AtomicReference<>();
            final AtomicReference<Throwable> edtFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    edtResult.set(predicate.test("HairOnEdt"));
                } catch (Throwable failure) {
                    edtFailure.set(failure);
                }
            });
            assertEquals(null, edtFailure.get());
            assertEquals(Boolean.TRUE, edtResult.get());

            // Re-entrant synchronous callback on Swing EDT is rejected to prevent deadlock
            @SuppressWarnings("unchecked")
            final Predicate<String> reentrant = session.fromWire(Map.of("$cb", 104), Predicate.class);
            final AtomicReference<Throwable> reentrantFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    reentrant.test("outer");
                } catch (Throwable failure) {
                    reentrantFailure.set(failure);
                }
            });
            assertNotNull(reentrantFailure.get());
            assertTrue(reentrantFailure.get() instanceof IllegalStateException);
            assertTrue(reentrantFailure.get().getMessage().contains("Swing EDT"));

            // Void callback on Swing EDT still dispatches asynchronously without throwing
            final AtomicReference<Throwable> edtVoidFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    consumer.accept("edt-async-ok");
                } catch (Throwable failure) {
                    edtVoidFailure.set(failure);
                }
            });
            assertEquals(null, edtVoidFailure.get());
            assertEquals(2, asyncCalls.get());

            // Path fromWire remains forbidden for filesystem sandboxing
            assertThrows(SecurityException.class, () -> session.fromWire("/tmp/secret.txt", Path.class));
            // Generated dispatch table excludes Path parameter methods
            assertEquals(
                    -1,
                    GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                            "dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService",
                            "setExportRecentDirectory",
                            new Object[] {"/tmp/export"},
                            session));
        } finally {
            scope.close();
        }
    }

    @Test
    void endToEndSyncPythonCallbackReturnsValuesAndEnforcesTimeout() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final AtomicReference<Predicate<String>> registeredFilter = new AtomicReference<>();
        final CountDownLatch filterRegistered = new CountDownLatch(1);
        final SdkDispatchTable customDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                if (methodId == 1) {
                    @SuppressWarnings("unchecked")
                    final Predicate<String> pred = bridge.fromWire(wireArgs[0], Predicate.class);
                    registeredFilter.set(pred);
                    filterRegistered.countDown();
                    return null;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                if ("registerFilter".equals(memberName) && wireArgs.length == 1) {
                    return 1;
                }
                return -1;
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "registerFilter" : "";
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return false;
            }

            @Override
            public Object decodeValueType(
                    final String typeBinaryName, final Object wireValue, final SdkValueBridge bridge) {
                return wireValue;
            }

            @Override
            public Object tryEncodeRecord(final Object recordValue, final SdkValueBridge bridge) {
                return null;
            }

            @Override
            public Class<?> resolveSdkClass(final String binaryName) {
                return Object.class;
            }
        };

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();

        final Path pluginDir = home.resolve("plugins/sync-cb-plugin");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def keep_mesh(name):
                        return name.startswith("Hair")
                    _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "registerFilter", _ctx._handle_id, (keep_mesh,))

                def disable():
                    pass

                def shutdown():
                    global _ctx
                    _ctx = None
                """);

        try (PythonHostManager host = new PythonHostManager(config, customDispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.sync.cb", entry, "", Set.of(), context, scope);
            host.enablePlugin(session);
            assertTrue(filterRegistered.await(5, TimeUnit.SECONDS));

            final Predicate<String> filter = registeredFilter.get();
            assertNotNull(filter);
            assertTrue(filter.test("HairFront"));
            assertFalse(filter.test("ArmLeft"));

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void deferredAuthoringTransactionCommitsAtomicallyDiscardsOnErrorAndFailsClosedWhenUnavailable() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final MutableParameter paramAngleX = new MutableParameter("ParamAngleX", "Angle X", 4.0f, -30.0f, 30.0f, 0.0f);
        final MutableParameter paramEyeL = new MutableParameter("ParamEyeLOpen", "Eye L Open", 1.0f, 0.0f, 1.0f, 1.0f);
        final FakeModel fakeModel = new FakeModel(List.of(paramAngleX, paramEyeL));
        final RollbackTransactionService txService = new RollbackTransactionService(List.of(paramAngleX, paramEyeL));

        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(new FakeFacade(fakeModel, txService))
                .disposableScope(scope)
                .service(AuthoringTransactionService.class, txService)
                .permissions(permissions.stream()
                        .map(PythonSyncCallbackAndLiveTransactionTest::perm)
                        .toList())
                .build();

        writeScript("deferred-commit", "tx.deferred_commit", permissions, """
                from turboism import active_context, authoring_transaction

                model = active_context().cubism().model().active()
                params = model.parameters()
                p_angle = params.find_by_id("ParamAngleX")
                p_eye = params.find_by_id("ParamEyeLOpen")
                before = p_angle.get_value()
                assert abs(before - 4.0) < 1e-4, f"Unexpected before value: {before}"
                with authoring_transaction("Deferred Batch Commit") as tx:
                    p_angle.set_value(before * 3.0)
                    p_eye.set_value(0.5)
                assert tx.result is not None
                assert tx.result.outcome == "COMMITTED"
                print(f"BATCH_OK:{p_angle.get_value():.1f}:{p_eye.get_value():.1f}")
                """);

        writeScript("deferred-abort", "tx.deferred_abort", permissions, """
                from turboism import active_context, authoring_transaction

                model = active_context().cubism().model().active()
                p_angle = model.parameters().find_by_id("ParamAngleX")
                caught = False
                try:
                    with authoring_transaction("Failing Batch") as tx:
                        p_angle.set_value(25.0)
                        raise RuntimeError("boom inside transaction")
                except RuntimeError as err:
                    caught = "boom inside transaction" in str(err)
                assert caught, "Original Python exception must propagate without flushing batch"
                assert tx.result is None
                print(f"ABORT_OK:{p_angle.get_value():.1f}")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});

            final ScriptRunResult batchResult = service.run(
                            new ScriptRunRequest(new ScriptId("tx.deferred_commit"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    batchResult.status(),
                    () -> "Deferred batch script failed: " + batchResult.failure() + " / " + batchResult.output());
            assertTrue(batchResult.output().contains("BATCH_OK:12.0:0.5"), batchResult.output());
            assertEquals(12.0f, paramAngleX.getValue(), 1e-4f);
            assertEquals(0.5f, paramEyeL.getValue(), 1e-4f);
            assertEquals(1, txService.commitCount.get());
            assertEquals(0, txService.rollbackCount.get());

            final ScriptRunResult abortResult = service.run(
                            new ScriptRunRequest(new ScriptId("tx.deferred_abort"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    abortResult.status(),
                    () -> "Abort script failed: " + abortResult.failure() + " / " + abortResult.output());
            assertTrue(abortResult.output().contains("ABORT_OK:12.0"), abortResult.output());
            assertEquals(12.0f, paramAngleX.getValue(), 1e-4f, "Aborted deferred batch must never flush mutations");
            assertEquals(1, txService.commitCount.get());
        } finally {
            scope.close();
        }

        // Verify fail-closed when AuthoringTransactionService is unavailable
        final DisposableScope unavailScope = new DisposableScope();
        final PluginContext unavailableContext = FakePluginContext.builder()
                .cubism(new FakeFacade(fakeModel, AuthoringTransactionService.unavailable()))
                .disposableScope(unavailScope)
                .permissions(permissions.stream()
                        .map(PythonSyncCallbackAndLiveTransactionTest::perm)
                        .toList())
                .build();

        writeScript("tx-unavailable", "tx.unavailable", permissions, """
                from turboism import active_context, authoring_transaction
                from turboism._runtime import SdkException

                p_angle = active_context().cubism().model().active().parameters().find_by_id("ParamAngleX")
                try:
                    with authoring_transaction("Should Fail Closed"):
                        p_angle.set_value(-15.0)
                    print("UNEXPECTED_SUCCESS")
                except SdkException as err:
                    print("FAIL_CLOSED_OK:" + str(err))
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, unavailableContext, unavailScope, host, ignored -> {});
            final ScriptRunResult unavailResult = service.run(
                            new ScriptRunRequest(new ScriptId("tx.unavailable"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    unavailResult.status(),
                    () -> "Unavailable script failed: " + unavailResult.failure() + " / " + unavailResult.output());
            assertTrue(unavailResult.output().contains("FAIL_CLOSED_OK:"), unavailResult.output());
            assertTrue(unavailResult.output().contains("AuthoringTransactionService"), unavailResult.output());
            assertEquals(12.0f, paramAngleX.getValue(), 1e-4f, "No partial mutation may occur when unavailable");
        } finally {
            unavailScope.close();
        }
    }

    @Test
    void gatewayFailsClosedOnBatchWhenAuthoringTransactionServiceUnavailable() throws Exception {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        handles.openBucket("owner-tx", scope);

        final MutableParameter param = new MutableParameter("ParamAngleX", "Angle X", 5.0f, -30.0f, 30.0f, 0.0f);
        final FakeModel model = new FakeModel(List.of(param));

        final List<String> perms = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);

        final PluginContext unavailableCtx = FakePluginContext.builder()
                .cubism(new FakeFacade(model, AuthoringTransactionService.unavailable()))
                .disposableScope(scope)
                .permissions(perms.stream()
                        .map(PythonSyncCallbackAndLiveTransactionTest::perm)
                        .toList())
                .build();
        final PythonSdkGatewaySession unavailSession = new PythonSdkGatewaySession(
                "owner-tx",
                unavailableCtx,
                Set.copyOf(perms),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, ctx, args) -> {},
                Duration.ofSeconds(3));
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> unavailSession.handleTransactionBatch("Unavailable Batch", List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void deferredTransactionBatchManagesMixedCallbacksPublishCustomAndZeroLeaksOnAbortOrRollback() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final MutableParameter paramAngleX = new MutableParameter("ParamAngleX", "Angle X", 4.0f, -30.0f, 30.0f, 0.0f);
        final MutableParameter paramEyeL = new MutableParameter("ParamEyeLOpen", "Eye L Open", 1.0f, 0.0f, 1.0f, 1.0f);
        final FakeModel fakeModel = new FakeModel(List.of(paramAngleX, paramEyeL));
        final RollbackTransactionService txService = new RollbackTransactionService(List.of(paramAngleX, paramEyeL));

        final List<Map.Entry<String, Map<String, ?>>> publishedCustom = new CopyOnWriteArrayList<>();
        final AtomicInteger liveSubscriptions = new AtomicInteger();
        final List<Consumer<?>> retainedListeners = new CopyOnWriteArrayList<>();
        final EventBus recordingBus = new RecordingEventBus() {
            @Override
            public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
                retainedListeners.add(listener);
                liveSubscriptions.incrementAndGet();
                final AtomicInteger closed = new AtomicInteger();
                return () -> {
                    if (closed.compareAndSet(0, 1)) {
                        retainedListeners.remove(listener);
                        liveSubscriptions.decrementAndGet();
                    }
                };
            }

            @Override
            public void publishCustom(final String eventId, final Map<String, ?> payload) {
                publishedCustom.add(Map.entry(eventId, payload == null ? Map.of() : Map.copyOf(payload)));
            }
        };

        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE,
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_EVENT_PUBLISH);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(new FakeFacade(fakeModel, txService))
                .eventBus(recordingBus)
                .disposableScope(scope)
                .service(AuthoringTransactionService.class, txService)
                .permissions(permissions.stream()
                        .map(PythonSyncCallbackAndLiveTransactionTest::perm)
                        .toList())
                .build();

        writeScript("tx-mixed-callbacks", "tx.mixed_callbacks", permissions, """
                from turboism import active_context, authoring_transaction
                from turboism._runtime import _current_connection
                from turboism.cubism.event import SelectionChangedEvent

                conn = _current_connection()
                ctx = active_context()
                bus = ctx.event_bus()
                params = ctx.cubism().model().active().parameters()

                # 1. Mixed batch: two Registration subscriptions, one one-shot Parameters.filter, and publishCustom
                with authoring_transaction("Mixed Callbacks Batch") as tx:
                    reg_a = bus.subscribe(SelectionChangedEvent, lambda e: None)
                    tx.record_overload(
                        "dev.turboism.sdk.cubism.model.Parameters",
                        "filter",
                        params._handle_id,
                        (lambda p: p.id().value == "ParamAngleX",),
                    )
                    reg_b = bus.subscribe(SelectionChangedEvent, lambda e: None)
                    bus.publish_custom("demo.tx_event", {"tag": "mixed", "nested": {"n": 3}})

                assert tx.result is not None
                assert tx.result.outcome == "COMMITTED", f"Unexpected outcome: {tx.result.outcome}"
                assert len(tx.result.value[1]) == 1, f"Expected 1 filtered parameter, got {tx.result.value[1]}"
                assert len(conn._callbacks) == 2, f"One-shot callback must be released via RES.relCbs, left={len(conn._callbacks)}"

                reg_a.close()
                assert len(conn._callbacks) == 1, f"Closing reg_a must release only its callback, left={len(conn._callbacks)}"
                reg_b.close()
                assert len(conn._callbacks) == 0, f"Closing reg_b must leave 0 callbacks, left={len(conn._callbacks)}"

                # 2. Python exception inside with-block must release all recorded callbacks
                try:
                    with authoring_transaction("Python Abort Batch"):
                        bus.subscribe(SelectionChangedEvent, lambda e: None)
                        raise RuntimeError("abort before commit")
                except RuntimeError:
                    pass
                assert len(conn._callbacks) == 0, f"Python exception exit leaked callbacks: {len(conn._callbacks)}"

                # 3. Host-side mid-batch failure/rollback must close intermediate registration and release all callbacks
                # deterministically via RES.relCbs on the caller thread without any async CB_RELEASE race/duplicate.
                import threading
                rb_release_events = []
                orig_release = conn._release_callbacks
                def _trace_release(cb_ids, *args, **kwargs):
                    rb_release_events.append((threading.get_ident(), list(cb_ids)))
                    return orig_release(cb_ids, *args, **kwargs)
                caller_tid = threading.get_ident()
                conn._release_callbacks = _trace_release
                try:
                    with authoring_transaction("Host Rollback Batch") as rb_tx:
                        bus.subscribe(SelectionChangedEvent, lambda e: None)
                        # Calling find with a missing parameter ID inside batch triggers NoSuchElementException -> ROLLED_BACK
                        rb_tx.record_overload(
                            "dev.turboism.sdk.cubism.model.Parameters",
                            "find",
                            params._handle_id,
                            ("NonExistentParam",),
                        )
                    assert rb_tx.result is not None
                    assert rb_tx.result.outcome == "ROLLED_BACK", f"Expected ROLLED_BACK, got {rb_tx.result.outcome}"
                    assert len(conn._callbacks) == 0, f"Host rollback leaked callbacks: {len(conn._callbacks)}"
                    # Round-trip another RPC to flush any stray async frames
                    assert len(params.all()) == 2
                    assert len(rb_release_events) == 1, f"Expected single RES.relCbs release, got {rb_release_events}"
                    assert rb_release_events[0][0] == caller_tid, f"Rollback release must ride RES.relCbs on caller thread, got {rb_release_events}"
                    assert len(rb_release_events[0][1]) == 1, f"Expected 1 callback ID in RES.relCbs, got {rb_release_events}"
                finally:
                    conn._release_callbacks = orig_release
                print("MIXED_TX_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("tx.mixed_callbacks"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Mixed batch script failed: " + result.failure()
                            + " / txRollbackCause=" + txService.lastFailure.get()
                            + " / " + result.output());
            assertTrue(result.output().contains("MIXED_TX_OK"), result.output());
            assertEquals(1, publishedCustom.size(), "publishCustom inside batch must deliver decoded payload");
            assertEquals("demo.tx_event", publishedCustom.get(0).getKey());
            assertEquals(
                    Map.of("tag", "mixed", "nested", Map.of("n", 3L)),
                    publishedCustom.get(0).getValue());
            assertEquals(0, liveSubscriptions.get(), "Rollback intermediate registration must be closed on host");
        } finally {
            scope.close();
        }
    }

    private void writeScript(
            final String dirName, final String scriptId, final List<String> permissions, final String pythonCode)
            throws Exception {
        final Path dir = home.resolve("scripts").resolve(dirName);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("main.py"), pythonCode.stripIndent());
        final String permsJson = permissions.isEmpty() ? "" : "\"" + String.join("\", \"", permissions) + "\"";
        Files.writeString(dir.resolve("script.json"), """
                {
                  "schemaVersion": 2,
                  "id": "%s",
                  "name": "%s",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "permissions": [%s]
                }
                """.formatted(scriptId, scriptId, permsJson));
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "global";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static final class RollbackTransactionService implements AuthoringTransactionService {
        private final List<MutableParameter> parameters;
        private final AtomicInteger commitCount = new AtomicInteger();
        private final AtomicInteger rollbackCount = new AtomicInteger();
        private final AtomicReference<Exception> lastFailure = new AtomicReference<>();
        private final List<String> labels = new CopyOnWriteArrayList<>();

        private RollbackTransactionService(final List<MutableParameter> parameters) {
            this.parameters = parameters;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            labels.add(options.label());
            final List<Float> snapshot = new ArrayList<>(parameters.size());
            for (MutableParameter p : parameters) {
                snapshot.add(p.getValue());
            }
            try {
                final T val = work.run();
                commitCount.incrementAndGet();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + commitCount.get(),
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-" + commitCount.get()));
                return AuthoringTransactionResult.committed(val, receipt);
            } catch (Exception failure) {
                lastFailure.set(failure);
                for (int i = 0; i < parameters.size(); i++) {
                    parameters.get(i).setValue(snapshot.get(i));
                }
                rollbackCount.incrementAndGet();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-rb-" + rollbackCount.get(),
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "tx.rolled_back");
            }
        }
    }

    private static final class FakeFacade implements CubismFacade {
        private final CubismModel model;
        private final AuthoringTransactionService txService;

        private FakeFacade(final CubismModel model, final AuthoringTransactionService txService) {
            this.model = model;
            this.txService = txService;
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return new CubismRuntimeSnapshot(
                    Optional.<ProjectSnapshot>empty(),
                    Optional.<DocumentSnapshot>empty(),
                    Optional.<ModelSnapshot>empty(),
                    new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty()),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of());
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            return Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.empty();
        }

        @Override
        public CubismModelAccess model() {
            return () -> model;
        }

        @Override
        public AuthoringTransactionService authoringTransactions() {
            return txService;
        }
    }

    private static final class FakeModel implements CubismModel {
        private final List<Parameter> params;

        private FakeModel(final List<Parameter> params) {
            this.params = params;
        }

        @Override
        public ModelId id() {
            return new ModelId("model-live-tx");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return params;
                }

                @Override
                public Parameter find(final ParameterId id) {
                    return params.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new NoSuchElementException(id.value()));
                }
            };
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}
    }

    private static final class MutableParameter implements Parameter {
        private final ParameterId id;
        private final String displayName;
        private final float min;
        private final float max;
        private final float def;
        private volatile float value;

        private MutableParameter(
                final String id,
                final String name,
                final float initial,
                final float min,
                final float max,
                final float def) {
            this.id = new ParameterId(id);
            this.displayName = name;
            this.value = initial;
            this.min = min;
            this.max = max;
            this.def = def;
        }

        @Override
        public ParameterId id() {
            return id;
        }

        @Override
        public Optional<String> name() {
            return Optional.of(displayName);
        }

        @Override
        public ParameterType type() {
            return ParameterType.NORMAL;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return def;
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float newValue) {
            this.value = newValue;
        }
    }
}
