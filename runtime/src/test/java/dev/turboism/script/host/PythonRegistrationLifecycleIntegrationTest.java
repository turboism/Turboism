package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptLanguage;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves the host-driven lifecycle paths release programmatic Python {@code Registration} handles:
 * disabling a full-lifecycle plugin releases the subscriptions its {@code enable()} created,
 * re-enabling registers fresh ones without duplicates, shutdown releases the remainder, and a
 * crashed worker leaves no live subscription behind.
 */
final class PythonRegistrationLifecycleIntegrationTest {

    private static final String PLUGIN_ID = "test.py.registration-lifecycle";

    private static final Set<String> PLUGIN_PERMISSIONS =
            Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);

    /** Plugin that subscribes programmatically in {@code enable()} and never closes it itself. */
    private static final String PLUGIN_SOURCE = """
            from turboism.runtime import PluginLifecycleEvent

            _ctx = None
            _subscriptions = []

            def _on_lifecycle(event):
                pass

            def init(ctx):
                global _ctx
                _ctx = ctx

            def enable():
                _subscriptions.append(
                    _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_lifecycle)
                )

            def disable():
                pass

            def shutdown():
                pass
            """;

    /** Plugin whose {@code enable()} subscribes and then fails before completing. */
    private static final String FAILING_ENABLE_PLUGIN_SOURCE = """
            from turboism.runtime import PluginLifecycleEvent

            _ctx = None

            def _on_lifecycle(event):
                pass

            def init(ctx):
                global _ctx
                _ctx = ctx

            def enable():
                _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_lifecycle)
                raise RuntimeError("enable boom")

            def disable():
                pass

            def shutdown():
                pass
            """;

    @TempDir
    Path home;

    @Test
    void disableReleasesProgrammaticSubscriptionsAndReEnableRegistersFresh() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin();
        final PluginContext context = pluginContext(broker, scope);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", PLUGIN_PERMISSIONS, context, scope);
            host.enablePlugin(session);

            assertTrue(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "enable() must leave a live programmatic subscription");
            assertEquals(1, session.gatewaySession().liveRegistrationCount());

            host.disablePlugin(session);

            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "disablePlugin must release enable-phase registrations deterministically");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());

            host.enablePlugin(session);

            assertTrue(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "re-enabling must be able to subscribe again");
            assertEquals(
                    1,
                    session.gatewaySession().liveRegistrationCount(),
                    "re-enabling must not duplicate the registration released by disable");

            host.shutdownPlugin(session);

            assertFalse(broker.hasObserversFor(PluginLifecycleEvent.On.class));
            assertEquals(0, session.gatewaySession().liveRegistrationCount());
        } finally {
            scope.close();
        }
    }

    @Test
    void crashedWorkerLeavesNoLiveSubscriptionBehind() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin();
        final PluginContext context = pluginContext(broker, scope);
        final CountDownLatch crashLatch = new CountDownLatch(1);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            host.setPluginCrashListener((pluginId, reason) -> crashLatch.countDown());
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", PLUGIN_PERMISSIONS, context, scope);
            host.enablePlugin(session);
            assertTrue(broker.hasObserversFor(PluginLifecycleEvent.On.class));
            assertEquals(1, session.gatewaySession().liveRegistrationCount());

            session.workerProcess().destroyForcibly();
            assertTrue(crashLatch.await(15, TimeUnit.SECONDS), "crash cleanup must run for a killed worker");

            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "a crashed worker must not leave a live programmatic subscription behind");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());
        } finally {
            scope.close();
        }
    }

    @Test
    void failedEnableRollsBackProgrammaticSubscriptions() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin("py-plugin-failing-enable", FAILING_ENABLE_PLUGIN_SOURCE);
        final PluginContext context = pluginContext(broker, scope);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", PLUGIN_PERMISSIONS, context, scope);

            assertThrows(Exception.class, () -> host.enablePlugin(session));
            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "a failed enable() must roll back programmatic subscriptions");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());

            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void repeatedOneShotScriptRunsReleaseAllPythonCallbacks() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final List<String> scriptPermissions =
                List.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);
        final ScriptDescriptor okDescriptor = new ScriptDescriptor(
                new ScriptId("test.cb.ok"),
                "Callback OK",
                "Subscribes and exits cleanly",
                ScriptLanguage.PYTHON,
                "ok.py",
                scriptPermissions);
        final ScriptDescriptor failDescriptor = new ScriptDescriptor(
                new ScriptId("test.cb.fail"),
                "Callback Fail",
                "Subscribes and raises",
                ScriptLanguage.PYTHON,
                "fail.py",
                scriptPermissions);
        final ScriptDescriptor probeDescriptor = new ScriptDescriptor(
                new ScriptId("test.cb.probe"),
                "Callback Probe",
                "Inspects BridgeConnection callback maps",
                ScriptLanguage.PYTHON,
                "probe.py",
                scriptPermissions);
        final String okScript = """
                from turboism.runtime import PluginLifecycleEvent

                ctx.event_bus().subscribe(PluginLifecycleEvent.On, lambda event: None)
                """;
        final String failingScript = """
                from turboism.runtime import PluginLifecycleEvent

                ctx.event_bus().subscribe(PluginLifecycleEvent.On, lambda event: None)
                raise RuntimeError("boom")
                """;
        final String probeScript = """
                import json
                import turboism._runtime as rt

                conn = rt._current_connection()
                with conn._cb_lock:
                    snapshot = {
                        "callbacks": len(conn._callbacks),
                        "owner_callbacks": len(conn._owner_callbacks),
                        "owner_phase_callbacks": len(conn._owner_phase_callbacks),
                        "callback_owners": len(conn._callback_owners),
                    }
                print(json.dumps(snapshot))
                """;

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            for (int i = 0; i < 20; i++) {
                final DisposableScope runScope = new DisposableScope();
                try {
                    final PluginContext ctx = pluginContext(broker, runScope);
                    if (i % 2 == 0) {
                        final var result = host.submitScript(okDescriptor, okScript, null, Map.of(), ctx, runScope)
                                .completion()
                                .toCompletableFuture()
                                .get(15, TimeUnit.SECONDS);
                        assertEquals(PythonHostManager.Status.SUCCEEDED, result.status(), result.message());
                    } else {
                        final var result = host.submitScript(
                                        failDescriptor, failingScript, null, Map.of(), ctx, runScope)
                                .completion()
                                .toCompletableFuture()
                                .get(15, TimeUnit.SECONDS);
                        assertEquals(PythonHostManager.Status.FAILED, result.status(), result.message());
                    }
                } finally {
                    runScope.close();
                }
            }

            final String snapshot;
            final DisposableScope probeScope = new DisposableScope();
            try {
                final var probeResult = host.submitScript(
                                probeDescriptor,
                                probeScript,
                                null,
                                Map.of(),
                                pluginContext(broker, probeScope),
                                probeScope)
                        .completion()
                        .toCompletableFuture()
                        .get(15, TimeUnit.SECONDS);
                assertEquals(PythonHostManager.Status.SUCCEEDED, probeResult.status(), probeResult.message());
                snapshot = probeResult.output().trim();
            } finally {
                probeScope.close();
            }

            assertEquals(
                    "{\"callbacks\": 0, \"owner_callbacks\": 0, \"owner_phase_callbacks\": 0, \"callback_owners\": 0}",
                    snapshot,
                    "Repeated one-shot script runs must leave zero retained callbacks in Python worker");
            assertFalse(broker.hasObserversFor(PluginLifecycleEvent.On.class));
        }
    }

    @Test
    void pluginEnableDisableAndManualCloseReleasePythonCallbacksWithoutAccumulation() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path reportPath = home.resolve("plugin-callback-report.txt");
        final Set<String> reportPermissions = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE,
                PermissionIds.TURBOISM_FILE_WRITE);
        final String source = """
                from pathlib import Path
                import turboism._runtime as rt
                from turboism.runtime import PluginLifecycleEvent

                _ctx = None
                _report = Path(%s)

                def _record(stage):
                    conn = rt._current_connection()
                    with conn._cb_lock:
                        line = f"{stage}:{len(conn._callbacks)}\\n"
                    with _report.open("a", encoding="utf-8") as fh:
                        fh.write(line)

                def init(ctx):
                    global _ctx
                    _ctx = ctx
                    _record("init")

                def enable():
                    manual = _ctx.event_bus().subscribe(PluginLifecycleEvent.On, lambda event: None)
                    _record("after_manual_sub")
                    manual.close()
                    _record("after_manual_close")
                    _ctx.event_bus().subscribe(PluginLifecycleEvent.On, lambda event: None)
                    _record("after_enable_sub")

                def disable():
                    _record("during_disable")

                def shutdown():
                    _record("during_shutdown")
                """.formatted(jsonQuote(reportPath.toString()));
        final Path entry = writePlugin("py-plugin-cb-lifecycle", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(reportPermissions.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", reportPermissions, context, scope);
            host.enablePlugin(session);
            host.disablePlugin(session);
            host.enablePlugin(session);
            host.disablePlugin(session);
            host.shutdownPlugin(session);

            final var lines = Files.readAllLines(reportPath, StandardCharsets.UTF_8);
            // Lifecycle hook callbacks (enable, disable, shutdown) remain constant (3) while
            // manual reg.close() releases immediately via CB_RELEASE and disable releases enable-phase callbacks.
            final int initCount = Integer.parseInt(lines.get(0).split(":")[1]);
            final int afterManualSub1 = Integer.parseInt(lines.get(1).split(":")[1]);
            final int afterManualClose1 = Integer.parseInt(lines.get(2).split(":")[1]);
            final int afterEnableSub1 = Integer.parseInt(lines.get(3).split(":")[1]);
            final int afterManualSub2 = Integer.parseInt(lines.get(5).split(":")[1]);
            final int afterManualClose2 = Integer.parseInt(lines.get(6).split(":")[1]);
            final int afterEnableSub2 = Integer.parseInt(lines.get(7).split(":")[1]);
            final int duringShutdown = Integer.parseInt(lines.get(9).split(":")[1]);

            assertEquals(initCount + 1, afterManualSub1, "manual subscribe adds 1 callback");
            assertEquals(
                    initCount, afterManualClose1, "manual reg.close() releases callback immediately via CB_RELEASE");
            assertEquals(initCount + 1, afterEnableSub1, "enable subscribe adds 1 callback");
            assertEquals(afterManualSub1, afterManualSub2, "re-enable must not accumulate leaked callbacks");
            assertEquals(afterManualClose1, afterManualClose2, "manual close stays balanced on second cycle");
            assertEquals(afterEnableSub1, afterEnableSub2, "enable callback count stays constant across cycles");
            assertEquals(initCount, duringShutdown, "disable must release enable-phase callbacks before shutdown");
            assertFalse(broker.hasObserversFor(PluginLifecycleEvent.On.class));
        } finally {
            scope.close();
        }
    }

    @Test
    void repeatedAuthoringTransactionExecuteReclaimsCallbacksInlineWithoutLeak() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path reportPath = home.resolve("tx-callback-report.txt");
        final Set<String> perms = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_FILE_WRITE);
        final AtomicInteger executions = new AtomicInteger();
        final AuthoringTransactionService fakeTx = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                executions.incrementAndGet();
                try {
                    work.run();
                } catch (RuntimeException failure) {
                    throw failure;
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
                return AuthoringTransactionResult.unavailable("test.ok");
            }
        };
        final String source = """
                import json
                from pathlib import Path
                import turboism._runtime as rt
                from turboism.cubism.transaction import AuthoringTransactionOptions, AuthoringTransactionService

                _ctx = None
                _report = Path(%s)

                def _snapshot():
                    conn = rt._current_connection()
                    with conn._cb_lock:
                        return {
                            "callbacks": len(conn._callbacks),
                            "owner_callbacks": len(conn._owner_callbacks),
                            "owner_phase_callbacks": len(conn._owner_phase_callbacks),
                            "callback_owners": len(conn._callback_owners),
                        }

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    tx = _ctx.services().require(AuthoringTransactionService)
                    before = _snapshot()
                    opts = AuthoringTransactionOptions.of("batch")
                    for _ in range(100):
                        tx.execute(opts, lambda: None)
                    after = _snapshot()
                    _report.write_text(json.dumps({"before": before, "after": after}), encoding="utf-8")

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(jsonQuote(reportPath.toString()));
        final Path entry = writePlugin("py-plugin-sync-tx-reclaim", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .service(AuthoringTransactionService.class, fakeTx)
                .permissions(perms.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", perms, context, scope);
            host.enablePlugin(session);
            host.disablePlugin(session);
            host.shutdownPlugin(session);

            assertEquals(100, executions.get(), "all 100 synchronous transaction callbacks must execute");
            final String content = Files.readString(reportPath, StandardCharsets.UTF_8);
            // Parse before and after snapshots by exact equality
            assertTrue(content.contains("\"before\""), content);
            final String[] parts = content.split("\"after\": ");
            final String beforePart =
                    parts[0].substring(parts[0].indexOf("\"before\": ") + 10).trim();
            final String normalizedBefore = beforePart.endsWith(",")
                    ? beforePart.substring(0, beforePart.length() - 1).trim()
                    : beforePart;
            final String normalizedAfter =
                    parts[1].substring(0, parts[1].length() - 1).trim();
            assertEquals(
                    normalizedBefore,
                    normalizedAfter,
                    "100 synchronous one-shot transaction calls must leave callback registries unchanged");
        } finally {
            scope.close();
        }
    }

    @Test
    void concurrentEventsDuringDisableAndReEnableNeverHitUnknownCallback() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final Path reportPath = home.resolve("concurrent-disable-report.txt");
        final Set<String> perms = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE,
                PermissionIds.TURBOISM_FILE_WRITE);
        final String source = """
                from pathlib import Path
                import turboism._runtime as rt
                from turboism.runtime import PluginLifecycleEvent

                _ctx = None
                _reg = None
                _report = Path(%s)

                def _on_event(event):
                    pass

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    global _reg
                    _reg = _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_event)

                def disable():
                    # Verify enable-phase handle is still accessible during disable()
                    assert _reg is not None
                    _reg.close()

                def shutdown():
                    conn = rt._current_connection()
                    with conn._cb_lock:
                        enable_remaining = sum(
                            len(cids)
                            for (_owner, phase), cids in conn._owner_phase_callbacks.items()
                            if phase == "enable"
                        )
                    _report.write_text(str(enable_remaining), encoding="utf-8")
                """.formatted(jsonQuote(reportPath.toString()));
        final Path entry = writePlugin("py-plugin-concurrent-disable", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(perms.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        final AtomicBoolean stopPublishing = new AtomicBoolean(false);
        final List<Throwable> publishErrors = new CopyOnWriteArrayList<>();
        final ExecutorService publisher = Executors.newSingleThreadExecutor();
        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", perms, context, scope);
            final Future<?> pubFuture = publisher.submit(() -> {
                while (!stopPublishing.get()) {
                    try {
                        broker.publishRuntime(
                                new PluginLifecycleEvent.On("other.plugin", 1L, PluginLifecycleEvent.Phase.ENABLE));
                    } catch (Throwable failure) {
                        publishErrors.add(failure);
                    }
                }
            });

            for (int cycle = 0; cycle < 5; cycle++) {
                host.enablePlugin(session);
                host.disablePlugin(session);
                assertEquals(0, session.gatewaySession().liveRegistrationCount());
            }
            stopPublishing.set(true);
            pubFuture.get(10, TimeUnit.SECONDS);

            host.shutdownPlugin(session);

            assertTrue(publishErrors.isEmpty(), "Concurrent publishing must not fail: " + publishErrors);
            assertFalse(
                    diagnostics.stream().anyMatch(msg -> msg.contains("Unknown callback")),
                    "Must never observe Unknown callback during disable/enable: " + diagnostics);
            assertEquals(
                    "0",
                    Files.readString(reportPath, StandardCharsets.UTF_8).trim(),
                    "Python enable-phase callbacks must be zero after disable");
        } finally {
            stopPublishing.set(true);
            publisher.shutdownNow();
            scope.close();
        }
    }

    @Test
    void standaloneInitPluginRestoresSubscribeEventOnReEnableAndRollsBackOnFailedEnable() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path counterPath = home.resolve("standalone-sub-events.txt");
        final Path failFlagPath = home.resolve("fail-next-enable.flag");
        final Set<String> perms = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE,
                PermissionIds.TURBOISM_FILE_WRITE,
                PermissionIds.TURBOISM_FILE_READ);
        final String source = """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.runtime import PluginLifecycleEvent

                _counter = Path(%s)
                _fail_flag = Path(%s)

                @subscribe_event(PluginLifecycleEvent.On)
                def on_lifecycle(event):
                    with _counter.open("a", encoding="utf-8") as fh:
                        fh.write(f"{event.plugin_id}\\n")

                def init(ctx):
                    pass

                def enable():
                    if _fail_flag.exists():
                        raise RuntimeError("simulated enable failure")

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(jsonQuote(counterPath.toString()), jsonQuote(failFlagPath.toString()));
        final Path entry = writePlugin("py-plugin-standalone-sub", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(perms.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", perms, context, scope);

            host.enablePlugin(session);
            assertTrue(broker.hasObserversFor(PluginLifecycleEvent.On.class));
            broker.publishRuntime(new PluginLifecycleEvent.On("evt-1", 1L, PluginLifecycleEvent.Phase.ENABLE));

            // Disable unregisters standalone @subscribe_event subscribers
            host.disablePlugin(session);
            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "disablePlugin must close standalone @subscribe_event registrations");

            // Failed re-enable must roll back standalone @subscribe_event registrations
            Files.writeString(failFlagPath, "fail", StandardCharsets.UTF_8);
            assertThrows(Exception.class, () -> host.enablePlugin(session));
            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "failed PL_ENABLE must roll back standalone @subscribe_event registrations");

            // Successful re-enable must restore @subscribe_event delivery
            Files.delete(failFlagPath);
            host.enablePlugin(session);
            assertTrue(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "re-enabling standalone plugin must restore @subscribe_event registrations");
            broker.publishRuntime(new PluginLifecycleEvent.On("evt-2", 2L, PluginLifecycleEvent.Phase.ENABLE));

            // Wait for both async events to be observed by shutting down cleanly after delivery
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            List<String> observed = List.of();
            while (System.nanoTime() < deadline) {
                if (Files.exists(counterPath)) {
                    observed = Files.readAllLines(counterPath, StandardCharsets.UTF_8);
                    if (observed.contains("evt-1") && observed.contains("evt-2")) {
                        break;
                    }
                }
                Thread.yield();
            }
            assertTrue(observed.contains("evt-1"), "first enable must deliver evt-1, got: " + observed);
            assertTrue(observed.contains("evt-2"), "re-enable must deliver evt-2, got: " + observed);

            host.shutdownPlugin(session);
            assertFalse(broker.hasObserversFor(PluginLifecycleEvent.On.class));
        } finally {
            scope.close();
        }
    }

    @Test
    void runPluginInitSynchronizesEmptyHooksMapWhenInitRemovesAllDynamicHooks() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final String source = """
                def on_parameter_value_changed(event):
                    pass

                def init(ctx):
                    globals().pop("on_parameter_value_changed", None)

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """;
        final Path entry = writePlugin("py-plugin-clear-hooks", source);
        final PluginContext context = pluginContext(broker, scope);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.loadPlugin(PLUGIN_ID, entry, "", PLUGIN_PERMISSIONS, context, scope, null, null, null);
            assertTrue(
                    session.declaredHookCallbacks().containsKey("onParameterValueChanged"),
                    "PL_LOAD must discover initial hook: " + session.declaredHookCallbacks());

            host.runPluginInit(session);
            assertTrue(
                    session.declaredHookCallbacks().isEmpty(),
                    "PL_RUN_INIT with empty hooks must clear declaredHookCallbacks: "
                            + session.declaredHookCallbacks());

            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void queuedAsyncCallbacksPreserveFifoOrderingAheadOfPhaseReleaseOnDisable() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final Path observedPath = home.resolve("fifo-observed.txt");
        final Path phaseCountPath = home.resolve("fifo-phase-count.txt");
        final Set<String> perms = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE,
                PermissionIds.TURBOISM_FILE_WRITE,
                PermissionIds.TURBOISM_FILE_READ);
        final String source = """
                from pathlib import Path
                from turboism import _runtime as rt
                from turboism.runtime import PluginLifecycleEvent

                _ctx = None
                _observed = Path(%s)
                _phase_count = Path(%s)

                def _on_event(event):
                    with _observed.open("a", encoding="utf-8") as fh:
                        fh.write(f"{event.plugin_id}\\n")

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_event)

                def disable():
                    pass

                def shutdown():
                    conn = rt._THREAD_STATE.connection
                    owner = rt._THREAD_STATE.owner_id
                    with conn._cb_lock:
                        enable_cbs = len(conn._owner_phase_callbacks.get((owner, "enable"), ()))
                    _phase_count.write_text(str(enable_cbs), encoding="utf-8")
                """.formatted(jsonQuote(observedPath.toString()), jsonQuote(phaseCountPath.toString()));
        final Path entry = writePlugin("py-plugin-fifo-release", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(perms.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession session =
                    host.loadPlugin(PLUGIN_ID, entry, "", perms, context, scope, null, null, null);
            host.runPluginInit(session);
            host.enablePlugin(session);

            final int burstSize = 20;
            final List<String> expectedOrder = new ArrayList<>(burstSize);
            for (int i = 0; i < burstSize; i++) {
                final String eventId = "burst-" + i;
                expectedOrder.add(eventId);
                broker.publishRuntime(new PluginLifecycleEvent.On(eventId, i, PluginLifecycleEvent.Phase.ENABLE));
            }
            // Immediately disable while the 20 async CB frames are still queued in writerLane / Python mailbox.
            host.disablePlugin(session);
            assertEquals(0, session.gatewaySession().liveRegistrationCount());

            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            List<String> observed = List.of();
            while (System.nanoTime() < deadline) {
                if (Files.exists(observedPath)) {
                    observed = Files.readAllLines(observedPath, StandardCharsets.UTF_8);
                    if (observed.size() >= burstSize) {
                        break;
                    }
                }
                Thread.yield();
            }

            host.shutdownPlugin(session);

            assertEquals(
                    expectedOrder,
                    observed,
                    "All queued CB frames must arrive and execute in FIFO order before CB_RELEASE removes them");
            assertFalse(
                    diagnostics.stream().anyMatch(msg -> msg.contains("Unknown callback")),
                    "Must never hit Unknown callback when CB_RELEASE follows queued CB frames: " + diagnostics);
            assertEquals(
                    "0",
                    Files.readString(phaseCountPath, StandardCharsets.UTF_8).trim(),
                    "Python enable-phase callbacks must be zero after disablePlugin");
        } finally {
            scope.close();
        }
    }

    @Test
    void failedEnableDoesNotPrematurelyReleaseCallbacksUnderConcurrentEvents() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final Path readyPath = home.resolve("failed-enable-ready.flag");
        final Path phaseCountPath = home.resolve("failed-enable-phase-count.txt");
        final Set<String> perms = Set.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE,
                PermissionIds.TURBOISM_FILE_WRITE,
                PermissionIds.TURBOISM_FILE_READ);
        final String source = """
                import time
                from pathlib import Path
                from turboism import _runtime as rt
                from turboism.runtime import PluginLifecycleEvent

                _ctx = None
                _ready = Path(%s)
                _phase_count = Path(%s)

                def _on_event(event):
                    _ = event.plugin_id

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_event)
                    _ready.write_text("ready", encoding="utf-8")
                    time.sleep(0.05)
                    raise RuntimeError("simulated enable failure after subscribe")

                def disable():
                    pass

                def shutdown():
                    conn = rt._THREAD_STATE.connection
                    owner = rt._THREAD_STATE.owner_id
                    with conn._cb_lock:
                        enable_cbs = len(conn._owner_phase_callbacks.get((owner, "enable"), ()))
                    _phase_count.write_text(str(enable_cbs), encoding="utf-8")
                """.formatted(jsonQuote(readyPath.toString()), jsonQuote(phaseCountPath.toString()));
        final Path entry = writePlugin("py-plugin-failed-enable-race", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(perms.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        final AtomicBoolean stopPublishing = new AtomicBoolean(false);
        final List<Throwable> publishErrors = new CopyOnWriteArrayList<>();
        final ExecutorService publisher = Executors.newSingleThreadExecutor();
        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession session =
                    host.loadPlugin(PLUGIN_ID, entry, "", perms, context, scope, null, null, null);
            host.runPluginInit(session);

            final Future<?> pubFuture = publisher.submit(() -> {
                while (!stopPublishing.get()) {
                    try {
                        broker.publishRuntime(new PluginLifecycleEvent.On(
                                "concurrent.plugin", 1L, PluginLifecycleEvent.Phase.ENABLE));
                    } catch (Throwable failure) {
                        publishErrors.add(failure);
                    }
                }
            });

            assertThrows(Exception.class, () -> host.enablePlugin(session));
            assertEquals(0, session.gatewaySession().liveRegistrationCount());
            stopPublishing.set(true);
            pubFuture.get(10, TimeUnit.SECONDS);

            host.shutdownPlugin(session);

            assertTrue(publishErrors.isEmpty(), "Concurrent publishing must not fail: " + publishErrors);
            assertFalse(
                    diagnostics.stream().anyMatch(msg -> msg.contains("Unknown callback")),
                    "Must never hit Unknown callback on failed PL_ENABLE: " + diagnostics);
            assertEquals(
                    "0",
                    Files.readString(phaseCountPath, StandardCharsets.UTF_8).trim(),
                    "Python enable-phase callbacks must be zero after failed enable rollback");
        } finally {
            stopPublishing.set(true);
            publisher.shutdownNow();
            scope.close();
        }
    }

    @Test
    void repeatedEnableDisableCyclesCloseTrackedTaskHandlesWithoutQuotaExhaustionOrUnknownCallbacks() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeScheduler runtimeScheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        final RuntimePluginTaskScheduler taskScheduler =
                new RuntimePluginTaskScheduler(PLUGIN_ID, runtimeScheduler, scope);
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final String source = """
                from turboism.task import FixedDelayTaskRequest, PluginTaskKind, PluginTaskPriority, TaskId

                _ctx = None
                _cycle = 0

                def _tick(token):
                    pass

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    global _cycle
                    _cycle += 1
                    submission = _ctx.tasks().schedule_with_fixed_delay(
                        FixedDelayTaskRequest(
                            id=TaskId(f"enable.tick.{_cycle}"),
                            kind=PluginTaskKind.LOW_FREQUENCY_REFRESH,
                            priority=PluginTaskPriority.NORMAL,
                            initial_delay=0.005,
                            delay=0.005,
                            action=_tick,
                        )
                    )
                    if not submission.accepted():
                        raise RuntimeError(
                            f"Task rejected on cycle {_cycle}: {submission.rejection_reason}"
                        )

                def disable():
                    pass

                def shutdown():
                    pass
                """;
        final Path entry = writePlugin("py-plugin-task-quota", source);
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .tasks(taskScheduler)
                .permissions(PLUGIN_PERMISSIONS.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin(PLUGIN_ID, entry, "", PLUGIN_PERMISSIONS, context, scope);

            final int cycles = 70; // Exceeds RuntimePluginTaskScheduler's 64-active-task quota
            for (int cycle = 1; cycle <= cycles; cycle++) {
                host.enablePlugin(session);
                assertEquals(
                        1,
                        session.gatewaySession().liveRegistrationCount(),
                        "TaskHandle must be tracked during enable phase on cycle " + cycle);
                host.disablePlugin(session);
                assertEquals(
                        0,
                        session.gatewaySession().liveRegistrationCount(),
                        "TaskHandle must be closed and untracked after disablePlugin on cycle " + cycle);
            }

            host.shutdownPlugin(session);
            assertFalse(
                    diagnostics.stream().anyMatch(msg -> msg.contains("Unknown callback")),
                    "Must never emit Unknown callback errors after closing tracked TaskHandles: " + diagnostics);
        } finally {
            scope.close();
            runtimeScheduler.shutdown();
        }
    }

    private static String jsonQuote(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private Path writePlugin() throws Exception {
        return writePlugin("py-plugin", PLUGIN_SOURCE);
    }

    private Path writePlugin(final String directoryName, final String source) throws Exception {
        final Path pluginDir = Files.createDirectories(home.resolve(directoryName));
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, source, StandardCharsets.UTF_8);
        return entry;
    }

    private static PluginContext pluginContext(final RuntimeEventBroker broker, final DisposableScope scope) {
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        return FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(PLUGIN_PERMISSIONS.stream()
                        .map(PythonRegistrationLifecycleIntegrationTest::permission)
                        .toList())
                .build();
    }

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
}
