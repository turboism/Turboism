package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies inline pumping of reentrant synchronous Python callbacks, per-worker bounded elastic
 * call lane isolation, Swing EDT safety guardrails, and clean thread teardown.
 */
final class PythonSyncCallbackPumpAndWorkerLaneTest {

    @TempDir
    Path home;

    @Test
    void sixConcurrentPluginsExecuteReentrantInvOvlTxbInsideSyncCallbacksWithoutDeadlock() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for concurrency tests");

        final int pluginCount = 6;
        final CountDownLatch allEnteredSyncCallback = new CountDownLatch(pluginCount);
        final AtomicInteger txCommitCount = new AtomicInteger();
        final AuthoringTransactionService txService = new SimpleTransactionService(txCommitCount);

        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                return switch (methodId) {
                    case 1 -> {
                        final int token = ((Number) wireArgs[0]).intValue();
                        @SuppressWarnings("unchecked")
                        final Function<Integer, Object> cb = bridge.fromWire(wireArgs[1], Function.class);
                        allEnteredSyncCallback.countDown();
                        assertTrue(
                                allEnteredSyncCallback.await(10, TimeUnit.SECONDS),
                                "All 6 plugins must overlap inside synchronous callbacks");
                        yield cb.apply(token);
                    }
                    case 2 -> ((Number) wireArgs[0]).intValue() + 10;
                    case 3 -> ((Number) wireArgs[0]).intValue() * 2;
                    case 4 -> ((Number) wireArgs[0]).intValue() + 100;
                    default -> throw new IllegalArgumentException("Unknown methodId: " + methodId);
                };
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return switch (memberName) {
                    case "runInSyncScope" -> 1;
                    case "overloadedDouble" -> 3;
                    default -> -1;
                };
            }

            @Override
            public String memberName(final int methodId) {
                return switch (methodId) {
                    case 1 -> "runInSyncScope";
                    case 2 -> "directAddTen";
                    case 3 -> "overloadedDouble";
                    case 4 -> "txAddHundred";
                    default -> "";
                };
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return methodId == 2 || methodId == 3;
            }
        };

        final List<DisposableScope> scopes = new ArrayList<>();
        final List<PythonHostManager.PluginSession> sessions = new ArrayList<>();
        final List<PluginPermission> perms = List.of(perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        final ExecutorService callerPool = Executors.newFixedThreadPool(pluginCount);
        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            for (int i = 0; i < pluginCount; i++) {
                final int idx = i;
                final Path dir = Files.createDirectories(home.resolve("concurrent-plugin-" + idx));
                final Path entry = dir.resolve("main.py");
                Files.writeString(entry, """
                        from turboism._runtime import _THREAD_STATE, _invoke_overload

                        _ctx = None
                        _result = None

                        def init(ctx):
                            global _ctx
                            _ctx = ctx

                        def enable():
                            global _result
                            def _inside_sync(token):
                                conn = _THREAD_STATE.connection
                                inv_val = conn.invoke_method(2, _ctx._handle_id, (token,))
                                ovl_val = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "overloadedDouble", _ctx._handle_id, (inv_val,))
                                tx_res = conn.commit_transaction_batch(
                                    "reentrant-tx",
                                    [{"kind": "id", "m": 4, "h": _ctx._handle_id, "a": [ovl_val]}],
                                )
                                assert tx_res is not None
                                return ovl_val + 100
                            _result = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "runInSyncScope", _ctx._handle_id, (%d, _inside_sync))
                            expected = (%d + 10) * 2 + 100
                            assert _result == expected, f"Expected {expected}, got {_result}"

                        def disable():
                            pass

                        def shutdown():
                            pass
                        """.formatted(idx, idx), StandardCharsets.UTF_8);
                final DisposableScope scope = new DisposableScope();
                scopes.add(scope);
                final PluginContext ctx = FakePluginContext.builder()
                        .disposableScope(scope)
                        .service(AuthoringTransactionService.class, txService)
                        .permissions(perms)
                        .build();
                sessions.add(host.initPlugin(
                        "test.concurrent." + idx,
                        entry,
                        "",
                        Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                        ctx,
                        scope));
            }

            final List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (PythonHostManager.PluginSession session : sessions) {
                futures.add(CompletableFuture.runAsync(
                        () -> {
                            try {
                                host.enablePlugin(session);
                            } catch (Exception failure) {
                                throw new RuntimeException(failure);
                            }
                        },
                        callerPool));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(20, TimeUnit.SECONDS);
            assertEquals(pluginCount, txCommitCount.get(), "All 6 plugins must commit their reentrant TXB");

            for (PythonHostManager.PluginSession session : sessions) {
                host.disablePlugin(session);
                host.shutdownPlugin(session);
            }
        } finally {
            callerPool.shutdownNow();
            for (DisposableScope scope : scopes) {
                scope.close();
            }
        }
    }

    @Test
    void deeplyNestedSyncCallbacksInSinglePluginUseSingleWorkerThread() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for nesting tests");

        final int nestingDepth = 10;
        final Set<String> observedThreadNames = ConcurrentHashMap.newKeySet();
        final AtomicInteger maxDepthObserved = new AtomicInteger(0);
        final AtomicInteger activeDepth = new AtomicInteger(0);

        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                observedThreadNames.add(Thread.currentThread().getName());
                if (methodId == 1) {
                    final int level = ((Number) wireArgs[0]).intValue();
                    @SuppressWarnings("unchecked")
                    final Function<Integer, Integer> cb = bridge.fromWire(wireArgs[1], Function.class);
                    final int depth = activeDepth.incrementAndGet();
                    maxDepthObserved.accumulateAndGet(depth, Math::max);
                    try {
                        return cb.apply(level);
                    } finally {
                        activeDepth.decrementAndGet();
                    }
                }
                if (methodId == 2) {
                    return ((Number) wireArgs[0]).intValue() * 3;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "enterLevel".equals(memberName) ? 1 : -1;
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "enterLevel" : "leafTriple";
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return true;
            }
        };

        final Path dir = Files.createDirectories(home.resolve("nested-plugin"));
        final Path entry = dir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _THREAD_STATE, _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def _step(remaining):
                        if remaining <= 1:
                            return _THREAD_STATE.connection.invoke_method(2, _ctx._handle_id, (42,))
                        return _invoke_overload(
                            "dev.turboism.sdk.plugin.PluginContext",
                            "enterLevel",
                            _ctx._handle_id,
                            (remaining - 1, _step),
                        ) + 1
                    result = _invoke_overload(
                        "dev.turboism.sdk.plugin.PluginContext",
                        "enterLevel",
                        _ctx._handle_id,
                        (%d, _step),
                    )
                    expected = 42 * 3 + (%d - 1)
                    assert result == expected, f"Expected {expected}, got {result}"

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(nestingDepth, nestingDepth), StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginContext ctx =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.nested.deep", entry, "", Set.of(), ctx, scope);
            host.enablePlugin(session);

            assertEquals(
                    nestingDepth, maxDepthObserved.get(), "All 10 sync callback levels must be concurrently active");
            assertEquals(
                    1,
                    observedThreadNames.size(),
                    () -> "Nested sync callbacks must pump inline on the same worker thread, saw: "
                            + observedThreadNames);
            assertEquals(
                    1,
                    session.workerCallLaneLargestPoolSize(),
                    "Nested sync callbacks must not allocate additional worker call lane threads");

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void slowCallsInOnePluginDoNotStarveSiblingRegularCallsOrEdtSyncCallback() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for isolation tests");

        final CountDownLatch slowSlotsOccupied = new CountDownLatch(4);
        final CountDownLatch releaseSlowCalls = new CountDownLatch(1);
        final AtomicReference<Function<String, String>> siblingEdtCallback = new AtomicReference<>();
        final CountDownLatch siblingReady = new CountDownLatch(1);

        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                return switch (methodId) {
                    case 1 -> {
                        slowSlotsOccupied.countDown();
                        assertTrue(
                                releaseSlowCalls.await(15, TimeUnit.SECONDS),
                                "Slow call latch should be released by test");
                        yield "slow-done";
                    }
                    case 2 -> "fast-" + wireArgs[0];
                    case 3 -> {
                        @SuppressWarnings("unchecked")
                        final Function<String, String> cb = bridge.fromWire(wireArgs[0], Function.class);
                        siblingEdtCallback.set(cb);
                        siblingReady.countDown();
                        yield null;
                    }
                    case 4 -> "edt-ro-" + wireArgs[0] + "-" + SwingUtilities.isEventDispatchThread();
                    default -> throw new IllegalArgumentException("Unknown methodId: " + methodId);
                };
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return switch (memberName) {
                    case "slowUiCall" -> 1;
                    case "fastRead" -> 2;
                    case "registerEdtCallback" -> 3;
                    case "edtReadOnly" -> 4;
                    default -> -1;
                };
            }

            @Override
            public String memberName(final int methodId) {
                return switch (methodId) {
                    case 1 -> "slowUiCall";
                    case 2 -> "fastRead";
                    case 3 -> "registerEdtCallback";
                    case 4 -> "edtReadOnly";
                    default -> "";
                };
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return methodId == 4;
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return methodId == 2 || methodId == 4;
            }
        };

        final Path dirA = Files.createDirectories(home.resolve("slow-plugin-a"));
        final Path entryA = dirA.resolve("main.py");
        Files.writeString(entryA, """
                import threading
                from turboism._runtime import _THREAD_STATE, _invoke_overload

                _ctx = None
                _threads = []

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    owner_id = _THREAD_STATE.owner_id
                    conn = _THREAD_STATE.connection
                    def _slow_worker():
                        _THREAD_STATE.connection = conn
                        _THREAD_STATE.owner_id = owner_id
                        _THREAD_STATE.context = _ctx
                        _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "slowUiCall", _ctx._handle_id, ())
                    for _ in range(5):
                        t = threading.Thread(target=_slow_worker, daemon=True)
                        t.start()
                        _threads.append(t)

                def disable():
                    for t in _threads:
                        t.join(timeout=10.0)

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final Path dirB = Files.createDirectories(home.resolve("fast-plugin-b"));
        final Path entryB = dirB.resolve("main.py");
        Files.writeString(entryB, """
                from turboism._runtime import _THREAD_STATE, _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def _on_edt(tag):
                        conn = _THREAD_STATE.connection
                        regular = conn.invoke_method(2, _ctx._handle_id, (tag,))
                        edt_ro = conn.invoke_method(4, _ctx._handle_id, (tag,))
                        return f"{regular}|{edt_ro}"
                    _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "registerEdtCallback", _ctx._handle_id, (_on_edt,))

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext ctxB =
                FakePluginContext.builder().disposableScope(scopeB).build();

        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.slow.a", entryA, "", Set.of(), ctxA, scopeA);
            final PythonHostManager.PluginSession sessionB =
                    host.initPlugin("test.fast.b", entryB, "", Set.of(), ctxB, scopeB);
            host.enablePlugin(sessionB);
            assertTrue(siblingReady.await(5, TimeUnit.SECONDS));

            // Saturate plugin A's entire 4-thread call lane with slow calls.
            host.enablePlugin(sessionA);
            assertTrue(
                    slowSlotsOccupied.await(5, TimeUnit.SECONDS),
                    "Plugin A must occupy all 4 slots of its isolated call lane");

            // While plugin A is fully saturated, plugin B's 250ms EDT sync callback (with regular + EDT read-only RPC)
            // must complete promptly without HOST_BUSY or timeout.
            final AtomicReference<String> edtOutput = new AtomicReference<>();
            final AtomicReference<Throwable> edtFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    edtOutput.set(siblingEdtCallback.get().apply("ping"));
                } catch (Throwable failure) {
                    edtFailure.set(failure);
                }
            });
            assertNull(edtFailure.get(), () -> "Sibling EDT callback failed: " + edtFailure.get());
            assertEquals("fast-ping|edt-ro-ping-true", edtOutput.get());

            releaseSlowCalls.countDown();
            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
            host.disablePlugin(sessionB);
            host.shutdownPlugin(sessionB);
        } finally {
            releaseSlowCalls.countDown();
            scopeA.close();
            scopeB.close();
        }
    }

    @Test
    void edtSyncCallbackEnforcesWriteRejectionNoNestedSyncAndIsolatesThreadLocals() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for EDT guardrail tests");

        final AtomicReference<Function<String, String>> edtCallbackRef = new AtomicReference<>();
        final CountDownLatch callbackReady = new CountDownLatch(1);
        final AtomicBoolean writeRejected = new AtomicBoolean(false);
        final AtomicBoolean nestedSyncRejected = new AtomicBoolean(false);

        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                return switch (methodId) {
                    case 1 -> {
                        @SuppressWarnings("unchecked")
                        final Function<String, String> cb = bridge.fromWire(wireArgs[0], Function.class);
                        edtCallbackRef.set(cb);
                        callbackReady.countDown();
                        yield null;
                    }
                    case 2 -> "ro-ok-" + SwingUtilities.isEventDispatchThread();
                    case 3 -> "write-should-not-run";
                    case 4 -> {
                        @SuppressWarnings("unchecked")
                        final Function<String, String> nested = bridge.fromWire(wireArgs[0], Function.class);
                        yield nested.apply("nested");
                    }
                    default -> throw new IllegalArgumentException("Unknown methodId: " + methodId);
                };
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return switch (memberName) {
                    case "registerEdtCb" -> 1;
                    case "triggerNestedSync" -> 4;
                    default -> -1;
                };
            }

            @Override
            public String memberName(final int methodId) {
                return switch (methodId) {
                    case 1 -> "registerEdtCb";
                    case 2 -> "readOnlyUi";
                    case 3 -> "writeUi";
                    case 4 -> "triggerNestedSync";
                    default -> "";
                };
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return methodId == 2 || methodId == 3;
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return methodId == 2;
            }
        };

        final Path dir = Files.createDirectories(home.resolve("edt-guardrails-plugin"));
        final Path entry = dir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _THREAD_STATE, SdkException, _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def _on_edt(mode):
                        conn = _THREAD_STATE.connection
                        if mode == "ro":
                            return conn.invoke_method(2, _ctx._handle_id, ())
                        if mode == "write":
                            try:
                                conn.invoke_method(3, _ctx._handle_id, ())
                                return "UNEXPECTED_WRITE_OK"
                            except SdkException as err:
                                return f"WRITE_REJECTED:{err.java_type}:{err}"
                        if mode == "nested":
                            try:
                                _invoke_overload(
                                    "dev.turboism.sdk.plugin.PluginContext",
                                    "triggerNestedSync",
                                    _ctx._handle_id,
                                    (lambda x: x,),
                                )
                                return "UNEXPECTED_NESTED_OK"
                            except SdkException as err:
                                return f"NESTED_REJECTED:{err.java_type}:{err}"
                        return "unknown"
                    _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "registerEdtCb", _ctx._handle_id, (_on_edt,))

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginContext ctx =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.edt.guardrails", entry, "", Set.of(), ctx, scope);
            host.enablePlugin(session);
            assertTrue(callbackReady.await(5, TimeUnit.SECONDS));

            final AtomicReference<String> roOut = new AtomicReference<>();
            final AtomicReference<String> writeOut = new AtomicReference<>();
            final AtomicReference<String> nestedOut = new AtomicReference<>();
            final AtomicReference<Throwable> edtFailure = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    roOut.set(edtCallbackRef.get().apply("ro"));
                    writeOut.set(edtCallbackRef.get().apply("write"));
                    nestedOut.set(edtCallbackRef.get().apply("nested"));
                } catch (Throwable failure) {
                    edtFailure.set(failure);
                }
            });
            assertNull(edtFailure.get(), () -> "Unexpected EDT failure: " + edtFailure.get());
            assertEquals("ro-ok-true", roOut.get());
            assertNotNull(writeOut.get());
            assertTrue(writeOut.get().startsWith("WRITE_REJECTED:java.lang.IllegalStateException:"), writeOut.get());
            writeRejected.set(true);
            assertNotNull(nestedOut.get());
            assertTrue(nestedOut.get().startsWith("NESTED_REJECTED:java.lang.IllegalStateException:"), nestedOut.get());
            nestedSyncRejected.set(true);
            assertTrue(writeRejected.get());
            assertTrue(nestedSyncRejected.get());

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void closingWorkerSessionAndHostManagerShutsDownAllCallLanesWithoutLeakedThreads() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for thread cleanup tests");

        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge) {
                return "ok";
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "ping".equals(memberName) ? 1 : -1;
            }

            @Override
            public String memberName(final int methodId) {
                return "ping";
            }
        };

        final Path dirA = Files.createDirectories(home.resolve("cleanup-a"));
        final Path entryA = dirA.resolve("main.py");
        final Path dirB = Files.createDirectories(home.resolve("cleanup-b"));
        final Path entryB = dirB.resolve("main.py");
        final String script = """
                from turboism._runtime import _invoke_overload
                _ctx = None
                def init(ctx):
                    global _ctx
                    _ctx = ctx
                def enable():
                    assert _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "ping", _ctx._handle_id, ()) == "ok"
                def disable():
                    pass
                def shutdown():
                    pass
                """;
        Files.writeString(entryA, script, StandardCharsets.UTF_8);
        Files.writeString(entryB, script, StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext ctxB =
                FakePluginContext.builder().disposableScope(scopeB).build();

        final PythonHostManager.PluginSession sessionA;
        final PythonHostManager.PluginSession sessionB;
        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            sessionA = host.initPlugin("test.cleanup.a", entryA, "", Set.of(), ctxA, scopeA);
            sessionB = host.initPlugin("test.cleanup.b", entryB, "", Set.of(), ctxB, scopeB);
            host.enablePlugin(sessionA);
            host.enablePlugin(sessionB);

            assertTrue(sessionA.workerCallLaneLargestPoolSize() >= 1);
            assertTrue(sessionB.workerCallLaneLargestPoolSize() >= 1);
            assertFalse(sessionA.isWorkerCallLaneShutdown());
            assertFalse(sessionB.isWorkerCallLaneShutdown());

            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
            assertTrue(sessionA.isWorkerCallLaneShutdown(), "Plugin A call lane must shut down with its worker");
            assertFalse(sessionB.isWorkerCallLaneShutdown(), "Plugin B call lane must remain active");
        } finally {
            scopeA.close();
            scopeB.close();
        }
        assertTrue(sessionB.isWorkerCallLaneShutdown(), "Host close must shut down remaining worker call lanes");

        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (hasLivePythonSdkCallThreads() && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertFalse(hasLivePythonSdkCallThreads(), "No turboism-python-sdk-call threads may remain alive after close");
    }

    @Test
    void legacyFrameWithoutCbReqFallsBackToIsolatedWorkerCallLane() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for fallback compatibility tests");

        final Set<String> observedThreads = ConcurrentHashMap.newKeySet();
        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                observedThreads.add(Thread.currentThread().getName());
                if (methodId == 1) {
                    @SuppressWarnings("unchecked")
                    final Function<Integer, Integer> cb = bridge.fromWire(wireArgs[0], Function.class);
                    return cb.apply(7);
                }
                if (methodId == 2) {
                    return ((Number) wireArgs[0]).intValue() + 1;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "runSync".equals(memberName) ? 1 : -1;
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "runSync" : "inc";
            }
        };

        final Path dir = Files.createDirectories(home.resolve("legacy-fallback-plugin"));
        final Path entry = dir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _THREAD_STATE, _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def _legacy_cb(n):
                        # Simulate a legacy client that omits cbReq by clearing sync_callback_stack.
                        saved = list(getattr(_THREAD_STATE, "sync_callback_stack", []))
                        _THREAD_STATE.sync_callback_stack = []
                        try:
                            return _THREAD_STATE.connection.invoke_method(2, _ctx._handle_id, (n,))
                        finally:
                            _THREAD_STATE.sync_callback_stack = saved
                    res = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "runSync", _ctx._handle_id, (_legacy_cb,))
                    assert res == 8, f"Expected 8, got {res}"

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginContext ctx =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.legacy.fallback", entry, "", Set.of(), ctx, scope);
            host.enablePlugin(session);
            assertTrue(
                    session.workerCallLaneLargestPoolSize() >= 2,
                    "Legacy RPC without cbReq must fall back to the worker's call lane");
            assertEquals(2, observedThreads.size(), "Outer and fallback legacy RPC should execute on distinct threads");
            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void syncCallbackBaseExceptionsFailFastOnEdtWithoutTimeoutOrFreezingWorker() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for sync callback tests");

        final AtomicReference<Function<Integer, Object>> capturedCallback = new AtomicReference<>();
        final SdkDispatchTable dispatcher = new BaseTestDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                if (methodId == 1) {
                    @SuppressWarnings("unchecked")
                    final Function<Integer, Object> cb = bridge.fromWire(wireArgs[0], Function.class);
                    capturedCallback.set(cb);
                    return Boolean.TRUE;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "registerSyncCallback".equals(memberName) ? 1 : -1;
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "registerSyncCallback" : "";
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return false;
            }
        };

        final Path dir = Files.createDirectories(home.resolve("sync-base-exception-plugin"));
        final Path entry = dir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _invoke_overload

                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    def _cb(mode):
                        if mode == 1:
                            raise SystemExit(1)
                        if mode == 2:
                            raise KeyboardInterrupt("ctrl-c")
                        if mode == 3:
                            raise GeneratorExit()
                        return mode + 100
                    _invoke_overload(
                        "dev.turboism.sdk.plugin.PluginContext",
                        "registerSyncCallback",
                        _ctx._handle_id,
                        (_cb,),
                    )

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginContext ctx =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, dispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.sync.baseexception", entry, "", Set.of(), ctx, scope);
            host.enablePlugin(session);

            final Function<Integer, Object> cb = capturedCallback.get();
            assertNotNull(cb, "Expected Python plugin to register synchronous callback");

            final String[] expectedNames = {"SystemExit", "KeyboardInterrupt", "GeneratorExit"};
            for (int i = 0; i < expectedNames.length; i++) {
                final int mode = i + 1;
                final String expectedName = expectedNames[i];
                final AtomicReference<Throwable> thrown = new AtomicReference<>();
                final long startNanos = System.nanoTime();
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        cb.apply(mode);
                    } catch (Throwable failure) {
                        thrown.set(failure);
                    }
                });
                final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                assertNotNull(thrown.get(), "Expected exception for " + expectedName);
                assertTrue(
                        elapsedMillis < 2_500L,
                        "Expected fail-fast CBR well below 5s EDT timeout for " + expectedName + ", took "
                                + elapsedMillis + "ms");
                assertTrue(
                        String.valueOf(thrown.get().getMessage()).contains(expectedName),
                        "Expected error message to contain " + expectedName + ", got: " + thrown.get());
            }

            // Verify subsequent sync callback still succeeds on EDT after all BaseExceptions.
            final AtomicReference<Object> okResult = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> okResult.set(cb.apply(7)));
            assertEquals(107, ((Number) okResult.get()).intValue());

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    private static boolean hasLivePythonSdkCallThreads() {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("turboism-python-sdk-call-")) {
                return true;
            }
        }
        return false;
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

    private abstract static class BaseTestDispatchTable implements SdkDispatchTable {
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
    }

    private static final class SimpleTransactionService implements AuthoringTransactionService {
        private final AtomicInteger commitCount;

        private SimpleTransactionService(final AtomicInteger commitCount) {
            this.commitCount = commitCount;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            try {
                final T value = work.run();
                final int count = commitCount.incrementAndGet();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + count,
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-" + count));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (Exception failure) {
                throw new IllegalStateException("Transaction failed", failure);
            }
        }
    }
}
