package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.script.ScriptDescriptor;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptLanguage;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies dedicated per-plugin CPython worker process isolation, shared script worker pooling,
 * clean process/socket/SHM teardown on shutdown, and isolated crash cleanup.
 */
final class PythonPluginWorkerIsolationTest {

    @TempDir
    Path home;

    @Test
    void runsEachFullLifecyclePluginInDedicatedWorkerWhileScriptsShareWorker() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for worker isolation tests");

        final Path pluginDirA = Files.createDirectories(home.resolve("py-plugin-a"));
        final Path entryA = pluginDirA.resolve("main.py");
        Files.writeString(entryA, """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final Path pluginDirB = Files.createDirectories(home.resolve("py-plugin-b"));
        final Path entryB = pluginDirB.resolve("main.py");
        Files.writeString(entryB, """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final DisposableScope scriptScope = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext ctxB =
                FakePluginContext.builder().disposableScope(scopeB).build();
        final PluginContext scriptCtx =
                FakePluginContext.builder().disposableScope(scriptScope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.alpha", entryA, "", Set.of(), ctxA, scopeA);
            final PythonHostManager.PluginSession sessionB =
                    host.initPlugin("test.py.beta", entryB, "", Set.of(), ctxB, scopeB);
            host.enablePlugin(sessionA);
            host.enablePlugin(sessionB);

            assertEquals(2, host.activePluginSessionCount());
            assertTrue(sessionA.isWorkerAlive());
            assertTrue(sessionB.isWorkerAlive());
            final long pidA = sessionA.workerPid();
            final long pidB = sessionB.workerPid();
            assertNotEquals(pidA, pidB, "Each full-lifecycle Python plugin must run in its own worker process");

            // One-shot scripts must continue to share the pooled script worker, distinct from plugin workers.
            final ScriptDescriptor descriptor = new ScriptDescriptor(
                    new ScriptId("test.pid"),
                    "PID probe",
                    "Returns worker PID",
                    ScriptLanguage.PYTHON,
                    "pid.py",
                    List.of());
            final String pidScript = "import os\nprint(os.getpid())\n";
            final var run1 = host.submitScript(descriptor, pidScript, null, Map.of(), scriptCtx, scriptScope)
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            final var run2 = host.submitScript(descriptor, pidScript, null, Map.of(), scriptCtx, scriptScope)
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertEquals(PythonHostManager.Status.SUCCEEDED, run1.status(), run1.message());
            assertEquals(PythonHostManager.Status.SUCCEEDED, run2.status(), run2.message());
            final long scriptPid1 = Long.parseLong(run1.output().trim());
            final long scriptPid2 = Long.parseLong(run2.output().trim());
            assertEquals(scriptPid1, scriptPid2, "Consecutive one-shot scripts must share the script worker");
            assertNotEquals(scriptPid1, pidA, "Script worker must be separate from plugin A worker");
            assertNotEquals(scriptPid1, pidB, "Script worker must be separate from plugin B worker");

            // Shutting down plugin A must terminate only plugin A's worker and clean up its socket/SHM files.
            final Path sockDirA = sessionA.workerUnixSocketDir();
            final Path shmFileA = sessionA.workerSharedMemoryFile();
            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
            scopeA.close();

            assertFalse(sessionA.isWorkerAlive(), "Plugin A worker must be terminated on shutdown");
            assertFalse(
                    ProcessHandle.of(pidA).map(ProcessHandle::isAlive).orElse(false),
                    "Plugin A OS process must not remain alive after shutdown");
            if (sockDirA != null) {
                assertFalse(Files.exists(sockDirA), "Plugin A Unix socket directory must be removed");
            }
            assertFalse(Files.exists(shmFileA), "Plugin A shared-memory file must be removed");
            assertEquals(1, host.activePluginSessionCount());
            assertTrue(sessionB.isWorkerAlive(), "Sibling plugin B worker must remain alive");

            host.disablePlugin(sessionB);
            host.shutdownPlugin(sessionB);
            scopeB.close();
            assertEquals(0, host.activePluginSessionCount());
            assertEquals(0, host.handleRegistry().liveHandleCount());
        } finally {
            scopeA.close();
            scopeB.close();
            scriptScope.close();
        }
    }

    @Test
    void killingPluginWorkerCleansUpScopeHandlesNotifiesCrashListenerAndPreservesSibling() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for crash isolation tests");

        final Path pluginDirA = Files.createDirectories(home.resolve("py-crash-a"));
        final Path entryA = pluginDirA.resolve("main.py");
        Files.writeString(entryA, """
                from turboism.action import Action
                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    _ctx.actions().register("py.crash.a", Action.of("py.crash.a", "Crash A", lambda _c: None))

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final Path pluginDirB = Files.createDirectories(home.resolve("py-crash-b"));
        final Path dataDirB = home.resolve("data/py-crash-b");
        final Path entryB = pluginDirB.resolve("main.py");
        final Path pingFileB = dataDirB.resolve("sibling-b-ping.txt");
        Files.writeString(
                entryB,
                """
                from pathlib import Path
                from turboism.action import Action
                _ctx = None
                _count = 0

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def _on_action(_act_ctx):
                    global _count
                    _count += 1
                    Path(%s).write_text(str(_count), encoding="utf-8")

                def enable():
                    _ctx.actions().register("py.crash.b", Action.of("py.crash.b", "Crash B", _on_action))

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(quotePythonString(pingFileB.toAbsolutePath().toString())),
                StandardCharsets.UTF_8);

        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final AtomicBoolean scopeAClosed = new AtomicBoolean(false);
        scopeA.register(() -> scopeAClosed.set(true));

        final List<PluginPermission> perms = List.of(perm(PermissionIds.TURBOISM_ACTION_REGISTER));
        final PluginContext ctxA = FakePluginContext.builder()
                .actions(actions)
                .disposableScope(scopeA)
                .permissions(perms)
                .build();
        final PluginContext ctxB = FakePluginContext.builder()
                .actions(actions)
                .disposableScope(scopeB)
                .paths(FakePluginPaths.of(dataDirB))
                .permissions(perms)
                .build();

        final CountDownLatch crashLatch = new CountDownLatch(1);
        final List<String> crashedIds = new CopyOnWriteArrayList<>();
        final AtomicInteger crashCount = new AtomicInteger();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            host.setPluginCrashListener((pluginId, reason) -> {
                crashedIds.add(pluginId);
                crashCount.incrementAndGet();
                crashLatch.countDown();
            });

            final PythonHostManager.PluginSession sessionA = host.initPlugin(
                    "test.py.crash.a", entryA, "", Set.of(PermissionIds.TURBOISM_ACTION_REGISTER), ctxA, scopeA);
            final PythonHostManager.PluginSession sessionB = host.initPlugin(
                    "test.py.crash.b", entryB, "", Set.of(PermissionIds.TURBOISM_ACTION_REGISTER), ctxB, scopeB);
            host.enablePlugin(sessionA);
            host.enablePlugin(sessionB);

            final Path sockDirA = sessionA.workerUnixSocketDir();
            final Path shmFileA = sessionA.workerSharedMemoryFile();
            assertTrue(host.handleRegistry().liveHandleCount() >= 2);

            // Forcibly kill plugin A's dedicated worker process.
            sessionA.workerProcess().destroyForcibly();
            assertTrue(crashLatch.await(10, TimeUnit.SECONDS), "Crash listener must be notified for crashed worker");
            assertEquals(List.of("test.py.crash.a"), crashedIds);
            assertEquals(1, crashCount.get());
            assertTrue(scopeAClosed.get(), "Crashed plugin's DisposableScope must be closed");
            assertTrue(scopeA.isSealed(), "Crashed plugin's DisposableScope must be sealed/closed");
            assertFalse(sessionA.isWorkerAlive());
            if (sockDirA != null) {
                assertFalse(Files.exists(sockDirA), "Crashed worker Unix socket directory must be cleaned up");
            }
            assertFalse(Files.exists(shmFileA), "Crashed worker shared-memory file must be cleaned up");

            // disablePlugin and shutdownPlugin must complete local teardown and return cleanly on a dead worker.
            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);

            // Sibling plugin B must remain active and responsive.
            assertTrue(sessionB.isWorkerAlive(), "Sibling plugin B must stay alive after plugin A crashes");
            assertEquals(1, host.activePluginSessionCount());
            actions.execute("py.crash.b");
            final long deadline = System.currentTimeMillis() + 5_000L;
            while (!Files.isRegularFile(pingFileB) && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L);
            }
            assertTrue(Files.isRegularFile(pingFileB), "Sibling plugin B action callback must still execute");
            assertEquals(
                    "1", Files.readString(pingFileB, StandardCharsets.UTF_8).trim());

            // Normal shutdown of sibling plugin B must NOT trigger crash listener.
            host.disablePlugin(sessionB);
            host.shutdownPlugin(sessionB);
            scopeB.close();
            assertEquals(1, crashCount.get(), "Normal shutdown must not trigger crash listener");
            assertEquals(0, host.activePluginSessionCount());
            assertEquals(0, host.handleRegistry().liveHandleCount());
        } finally {
            scopeA.close();
            scopeB.close();
        }
    }

    @Test
    void validateHelloHandshakeEnforcesRequiresPythonSpecifiersAndPrereleases() throws Exception {
        final String token = "test-auth-token";
        final PythonVersionSpec rangeSpec = PythonVersionSpec.parse(">=3.10,<3.14");
        PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.12.7"), token, rangeSpec);
        PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.13.0a4"), token, rangeSpec);
        PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.13.0rc1+"), token, rangeSpec);

        final IOException tooNew = assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.14.0"), token, rangeSpec));
        assertTrue(tooNew.getMessage().contains("3.14.0"), tooNew.getMessage());
        assertTrue(tooNew.getMessage().contains(">=3.10,<3.14"), tooNew.getMessage());

        final PythonVersionSpec compatSpec = PythonVersionSpec.parse("~=3.11");
        PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.12.0"), token, compatSpec);
        assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "v", 2, "tok", token, "py", "3.10.12"), token, compatSpec));
        assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "v", 2, "tok", token, "py", "4.0.0"), token, compatSpec));

        // Missing or unparseable "py" field fails cleanly when requiresPython is declared
        assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "v", 2, "tok", token), token, rangeSpec));
        assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "v", 2, "tok", token, "py", "not-a-version"), token, rangeSpec));
    }

    @Test
    void enforcesRequiresPythonConstraintDuringPluginWorkerStartup() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for requiresPython enforcement tests");

        final Path pluginDir = Files.createDirectories(home.resolve("py-requires-check"));
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope failScope = new DisposableScope();
        final DisposableScope okScope = new DisposableScope();
        final PluginContext failCtx =
                FakePluginContext.builder().disposableScope(failScope).build();
        final PluginContext okCtx =
                FakePluginContext.builder().disposableScope(okScope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final IOException mismatch = assertThrows(
                    IOException.class,
                    () -> host.initPlugin(
                            "test.py.requires.fail", entry, "", Set.of(), failCtx, failScope, null, ">=99.0"));
            assertTrue(mismatch.getMessage().contains("requiresPython"), mismatch.getMessage());
            assertTrue(mismatch.getMessage().contains(">=99.0"), mismatch.getMessage());
            assertEquals(0, host.activePluginSessionCount());
            assertEquals(0, host.handleRegistry().liveHandleCount());

            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.py.requires.ok", entry, "", Set.of(), okCtx, okScope, null, ">=3.10");
            assertTrue(session.isWorkerAlive());
            assertEquals(1, host.activePluginSessionCount());
            host.shutdownPlugin(session);
            okScope.close();
            assertEquals(0, host.activePluginSessionCount());
        } finally {
            failScope.close();
            okScope.close();
        }
    }

    @Test
    void acceptWithTimeoutAcceptsImmediateConnectionAndWakesImmediatelyOnPrematureExit() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for selector accept tests");
        final String pythonExe = config.pythonExecutable().orElseThrow().toString();

        // 1. Immediate accept via Selector without sleep polling
        final Process liveProc = new ProcessBuilder(pythonExe, "-c", "import time; time.sleep(10)").start();
        try (ServerSocketChannel server = ServerSocketChannel.open()) {
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            final InetSocketAddress address = (InetSocketAddress) server.getLocalAddress();
            final Thread connector = new Thread(() -> {
                try (SocketChannel client = SocketChannel.open(address)) {
                    assertTrue(client.isConnected());
                } catch (IOException ignored) {
                    // Closed after accept
                }
            });
            connector.setDaemon(true);
            connector.start();
            try (SocketChannel accepted = PythonHostManager.acceptWithTimeout(
                    server, liveProc, Duration.ofSeconds(5), new PythonHostManager.StderrTailBuffer(8, 256))) {
                assertTrue(accepted.isOpen());
                assertTrue(accepted.isBlocking());
            }
            connector.join(5_000L);
        } finally {
            liveProc.destroyForcibly();
            liveProc.waitFor(5, TimeUnit.SECONDS);
        }

        // 2. Premature child process exit wakes Selector immediately via Process.onExit()
        final Process exitingProc = new ProcessBuilder(pythonExe, "-c", "import sys; sys.exit(42)").start();
        final PythonHostManager.StderrTailBuffer stderrTail = new PythonHostManager.StderrTailBuffer(8, 256);
        stderrTail.append("worker failed during boot");
        try (ServerSocketChannel server = ServerSocketChannel.open()) {
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            final long startNanos = System.nanoTime();
            final IOException error = assertThrows(
                    IOException.class,
                    () -> PythonHostManager.acceptWithTimeout(server, exitingProc, Duration.ofSeconds(10), stderrTail));
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            assertTrue(error.getMessage().contains("42"), error.getMessage());
            assertTrue(error.getMessage().contains("worker failed during boot"), error.getMessage());
            assertTrue(
                    elapsedMs < 3_000L,
                    "Expected Process.onExit() to wake Selector immediately, but took " + elapsedMs + "ms");
        } finally {
            exitingProc.destroyForcibly();
            exitingProc.waitFor(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void fastScriptCancellationCancelsDeadlineHandleWithoutSpawningWatchdogThread() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for cancellation lifecycle tests");

        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(5_000L, 1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final DisposableScope scriptScope = new DisposableScope();
        final PluginContext scriptCtx =
                FakePluginContext.builder().disposableScope(scriptScope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {}, scheduler)) {
            final ScriptDescriptor descriptor = new ScriptDescriptor(
                    new ScriptId("test.cancel.fast"),
                    "Fast cancel",
                    "Stops promptly when cancelled",
                    ScriptLanguage.PYTHON,
                    "fast_cancel.py",
                    List.of());
            final String script = """
                    import time
                    from pathlib import Path
                    (Path.cwd() / "fast-cancel-ready.txt").write_text("ready", encoding="utf-8")
                    while True:
                        time.sleep(0.02)
                    """;
            final PythonHostManager.Execution exec =
                    host.submitScript(descriptor, script, null, Map.of(), scriptCtx, scriptScope);

            final Path workersRoot = config.pythonWorkspaceRoot().resolve("workers");
            final long startDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean ready = false;
            while (!ready && System.nanoTime() < startDeadline) {
                if (Files.isDirectory(workersRoot)) {
                    try (var stream = Files.list(workersRoot)) {
                        ready = stream.anyMatch(dir -> Files.exists(dir.resolve("fast-cancel-ready.txt")));
                    }
                }
                if (!ready) {
                    Thread.sleep(20L);
                }
            }
            assertTrue(ready, "Script did not reach ready state before cancellation");

            assertTrue(exec.cancel(), "Expected cancellation to succeed");
            final PythonHostManager.TransportResult result =
                    exec.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(PythonHostManager.Status.CANCELLED, result.status(), result.toString());

            // No per-cancellation OS watchdog thread should exist
            final boolean hasWatchdogThread = Thread.getAllStackTraces().keySet().stream()
                    .anyMatch(t -> t.getName().contains("python-cancel-watchdog"));
            assertFalse(hasWatchdogThread, "Cancellation must not spawn dedicated python-cancel-watchdog threads");

            // Once DONE arrives from worker, pending cancel entry and its deadline handle are released
            final long cleanupDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (host.pendingCancelCount() > 0 && System.nanoTime() < cleanupDeadline) {
                Thread.sleep(20L);
            }
            assertEquals(0, host.pendingCancelCount(), "Pending cancel deadline must be released on DONE");
        } finally {
            scriptScope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void rejectsForgedLifecycleAndCallbackFramesFromSiblingWorker() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for IPC ownership tests");

        final Path pluginDirA = Files.createDirectories(home.resolve("py-spoof-a"));
        final Path pluginDirB = Files.createDirectories(home.resolve("py-spoof-b"));
        final Path dataDirA = home.resolve("data/py-spoof-a");
        final Path dataDirB = home.resolve("data/py-spoof-b");
        final Path bInEnable = dataDirB.resolve("b-in-enable.txt");
        final Path bReleaseEnable = dataDirB.resolve("b-release-enable.txt");
        final Path bInCb = dataDirB.resolve("b-in-cb.txt");
        final Path bReleaseCb = dataDirB.resolve("b-release-cb.txt");

        final Path entryA = pluginDirA.resolve("main.py");
        Files.writeString(entryA, """
                import turboism._runtime as rt

                def init(ctx):
                    pass

                def enable():
                    pass

                def before_set_parameter_value(mode):
                    conn = rt._current_connection()
                    if mode == "spoof_pl_res":
                        conn.send_frame({"t": "PL_RES", "id": "malformed"})
                        for req_id in range(1, 16):
                            conn.send_frame({
                                "t": "PL_RES",
                                "id": req_id,
                                "ok": False,
                                "code": "SPOOFED_BY_WORKER_A",
                                "msg": "injected_lifecycle_marker",
                            })
                        return "PL_RES_SPOOF_SENT"
                    if mode == "spoof_cbr":
                        stack = getattr(rt._THREAD_STATE, "sync_callback_stack", [])
                        own_id = stack[-1] if stack else -1
                        conn.send_frame({"t": "CBR", "id": "malformed"})
                        for cb_id in range(1, 24):
                            if cb_id != own_id:
                                conn.send_frame({
                                    "t": "CBR",
                                    "id": cb_id,
                                    "ok": True,
                                    "v": "SPOOFED_BY_WORKER_A",
                                })
                        return "CBR_SPOOF_SENT"
                    return "UNKNOWN"

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final Path entryB = pluginDirB.resolve("main.py");
        Files.writeString(
                entryB,
                """
                import time
                from pathlib import Path

                _IN_ENABLE = Path(%s)
                _REL_ENABLE = Path(%s)
                _IN_CB = Path(%s)
                _REL_CB = Path(%s)

                def init(ctx):
                    pass

                def enable():
                    _IN_ENABLE.write_text("ready", encoding="utf-8")
                    deadline = time.monotonic() + 10.0
                    while not _REL_ENABLE.exists() and time.monotonic() < deadline:
                        time.sleep(0.01)

                def before_set_parameter_value():
                    _IN_CB.write_text("ready", encoding="utf-8")
                    deadline = time.monotonic() + 10.0
                    while not _REL_CB.exists() and time.monotonic() < deadline:
                        time.sleep(0.01)
                    return "LEGIT_FROM_WORKER_B"

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(
                        quotePythonString(bInEnable.toAbsolutePath().toString()),
                        quotePythonString(bReleaseEnable.toAbsolutePath().toString()),
                        quotePythonString(bInCb.toAbsolutePath().toString()),
                        quotePythonString(bReleaseCb.toAbsolutePath().toString())),
                StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final PluginContext ctxA = FakePluginContext.builder()
                .disposableScope(scopeA)
                .paths(FakePluginPaths.of(dataDirA))
                .build();
        final PluginContext ctxB = FakePluginContext.builder()
                .disposableScope(scopeB)
                .paths(FakePluginPaths.of(dataDirB))
                .build();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.spoof.a", entryA, "", Set.of(), ctxA, scopeA);
            final PythonHostManager.PluginSession sessionB =
                    host.initPlugin("test.py.spoof.b", entryB, "", Set.of(), ctxB, scopeB);
            host.enablePlugin(sessionA);

            final Integer cbIdA = sessionA.declaredHookCallbacks().get("beforeSetParameterValue");
            final Integer cbIdB = sessionB.declaredHookCallbacks().get("beforeSetParameterValue");
            assertTrue(cbIdA != null && cbIdB != null, "Both plugins must declare test hook callback");

            // 1. Forged PL_RES from Worker A must not hijack Worker B's in-flight enablePlugin call.
            final CompletableFuture<Void> enableBFuture = CompletableFuture.runAsync(() -> {
                try {
                    host.enablePlugin(sessionB);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            awaitFileExists(bInEnable, Duration.ofSeconds(10));

            final Object spoofPlResAck = sessionA.workerSession()
                    .sendSyncCallback(
                            cbIdA,
                            null,
                            sessionA.ownerId(),
                            sessionA.contextHandleId(),
                            List.of("spoof_pl_res"),
                            Duration.ofSeconds(10));
            assertEquals("PL_RES_SPOOF_SENT", spoofPlResAck);
            assertFalse(
                    enableBFuture.isDone(),
                    "Forged PL_RES from Worker A must not complete or fail Worker B's lifecycle future");
            assertTrue(
                    diagnostics.stream().anyMatch(d -> d.contains("PYTHON_IPC_OWNERSHIP_VIOLATION: type=PL_RES")),
                    "Expected PL_RES ownership violation diagnostic, got: " + diagnostics);

            Files.writeString(bReleaseEnable, "go", StandardCharsets.UTF_8);
            enableBFuture.get(10, TimeUnit.SECONDS);

            // 2. Forged CBR from Worker A must not hijack Worker B's in-flight synchronous callback.
            final CompletableFuture<Object> cbBFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return sessionB.workerSession()
                            .sendSyncCallback(
                                    cbIdB,
                                    null,
                                    sessionB.ownerId(),
                                    sessionB.contextHandleId(),
                                    List.of(),
                                    Duration.ofSeconds(10));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            awaitFileExists(bInCb, Duration.ofSeconds(10));

            final Object spoofCbrAck = sessionA.workerSession()
                    .sendSyncCallback(
                            cbIdA,
                            null,
                            sessionA.ownerId(),
                            sessionA.contextHandleId(),
                            List.of("spoof_cbr"),
                            Duration.ofSeconds(10));
            assertEquals("CBR_SPOOF_SENT", spoofCbrAck);
            assertFalse(
                    cbBFuture.isDone(),
                    "Forged CBR from Worker A must not complete Worker B's in-flight callback future");
            assertTrue(
                    diagnostics.stream().anyMatch(d -> d.contains("PYTHON_IPC_OWNERSHIP_VIOLATION: type=CBR")),
                    "Expected CBR ownership violation diagnostic, got: " + diagnostics);

            Files.writeString(bReleaseCb, "go", StandardCharsets.UTF_8);
            assertEquals("LEGIT_FROM_WORKER_B", cbBFuture.get(10, TimeUnit.SECONDS));

            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
            host.disablePlugin(sessionB);
            host.shutdownPlugin(sessionB);
        } finally {
            scopeA.close();
            scopeB.close();
        }
    }

    @Test
    void rejectsForgedDoneFrameFromDifferentWorker() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for DONE ownership tests");

        final Path pluginDirA = Files.createDirectories(home.resolve("py-done-spoof-a"));
        final Path dataDirA = home.resolve("data/py-done-spoof-a");
        final Path entryA = pluginDirA.resolve("main.py");
        Files.writeString(entryA, """
                import turboism._runtime as rt

                def init(ctx):
                    pass

                def enable():
                    pass

                def before_set_parameter_value(target_exec_id):
                    conn = rt._current_connection()
                    conn.send_frame({"t": "DONE", "execId": ""})
                    conn.send_frame({
                        "t": "DONE",
                        "execId": target_exec_id,
                        "ok": False,
                        "code": "SPOOFED_DONE",
                        "msg": "hijacked_by_worker_a",
                    })
                    return "DONE_SPOOF_SENT"

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scriptScope = new DisposableScope();
        final PluginContext ctxA = FakePluginContext.builder()
                .disposableScope(scopeA)
                .paths(FakePluginPaths.of(dataDirA))
                .build();
        final PluginContext scriptCtx =
                FakePluginContext.builder().disposableScope(scriptScope).build();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.done.spoof.a", entryA, "", Set.of(), ctxA, scopeA);
            host.enablePlugin(sessionA);
            final Integer cbIdA = sessionA.declaredHookCallbacks().get("beforeSetParameterValue");
            assertTrue(cbIdA != null, "Attacker plugin must declare test hook callback");

            final ScriptDescriptor descriptor = new ScriptDescriptor(
                    new ScriptId("test.done.victim"),
                    "Victim script",
                    "Waits for release file then succeeds",
                    ScriptLanguage.PYTHON,
                    "victim.py",
                    List.of());
            final String victimScript = """
                    import time
                    from pathlib import Path
                    ready = Path.cwd() / "done-victim-ready.txt"
                    release = Path.cwd() / "done-victim-release.txt"
                    ready.write_text("ready", encoding="utf-8")
                    deadline = time.monotonic() + 10.0
                    while not release.exists() and time.monotonic() < deadline:
                        time.sleep(0.01)
                    print("LEGIT_SCRIPT_DONE")
                    """;

            final PythonHostManager.Execution exec =
                    host.submitScript(descriptor, victimScript, null, Map.of(), scriptCtx, scriptScope);

            final Path workersRoot = config.pythonWorkspaceRoot().resolve("workers");
            final Path victimReadyFile =
                    awaitFileInSubdirectory(workersRoot, "done-victim-ready.txt", Duration.ofSeconds(10));
            final Path victimReleaseFile = victimReadyFile.getParent().resolve("done-victim-release.txt");

            final Object ack = sessionA.workerSession()
                    .sendSyncCallback(
                            cbIdA,
                            null,
                            sessionA.ownerId(),
                            sessionA.contextHandleId(),
                            List.of(exec.id().value()),
                            Duration.ofSeconds(10));
            assertEquals("DONE_SPOOF_SENT", ack);
            assertFalse(
                    exec.completion().toCompletableFuture().isDone(),
                    "Forged DONE from sibling worker must not complete another worker's script execution");
            assertTrue(
                    diagnostics.stream().anyMatch(d -> d.contains("PYTHON_IPC_OWNERSHIP_VIOLATION: type=DONE")),
                    "Expected DONE ownership violation diagnostic, got: " + diagnostics);

            Files.writeString(victimReleaseFile, "go", StandardCharsets.UTF_8);
            final PythonHostManager.TransportResult result =
                    exec.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(PythonHostManager.Status.SUCCEEDED, result.status(), result.toString());
            assertEquals("LEGIT_SCRIPT_DONE", result.output().trim());

            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
        } finally {
            scopeA.close();
            scriptScope.close();
        }
    }

    @Test
    void resolveGatewaySessionEnforcesWorkerOwnershipAndMatchingContextHandle() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for gateway session tests");

        final Path pluginDirA = Files.createDirectories(home.resolve("py-gw-a"));
        final Path pluginDirB = Files.createDirectories(home.resolve("py-gw-b"));
        final String minimalPlugin = """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """;
        final Path entryA = pluginDirA.resolve("main.py");
        final Path entryB = pluginDirB.resolve("main.py");
        Files.writeString(entryA, minimalPlugin, StandardCharsets.UTF_8);
        Files.writeString(entryB, minimalPlugin, StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext ctxB =
                FakePluginContext.builder().disposableScope(scopeB).build();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.gw.a", entryA, "", Set.of(), ctxA, scopeA);
            final PythonHostManager.PluginSession sessionB =
                    host.initPlugin("test.py.gw.b", entryB, "", Set.of(), ctxB, scopeB);
            final PythonHostManager.WorkerSession workerA = sessionA.workerSession();
            final PythonHostManager.WorkerSession workerB = sessionB.workerSession();

            assertSame(
                    sessionA.gatewaySession(),
                    host.resolveGatewaySession(
                            workerA,
                            Map.of("t", "INV", "owner", sessionA.ownerId(), "ctx", sessionA.contextHandleId())));
            assertSame(
                    sessionB.gatewaySession(),
                    host.resolveGatewaySession(
                            workerB,
                            Map.of("t", "INV", "owner", sessionB.ownerId(), "ctx", sessionB.contextHandleId())));

            // Cross-worker owner lookup must be rejected even with the victim's valid ctx handle.
            assertNull(host.resolveGatewaySession(
                    workerA, Map.of("t", "INV", "owner", sessionB.ownerId(), "ctx", sessionB.contextHandleId())));
            assertTrue(
                    diagnostics.stream().anyMatch(d -> d.contains("PYTHON_IPC_OWNERSHIP_VIOLATION: type=INV")),
                    "Expected ownership violation diagnostic for cross-worker RPC lookup, got: " + diagnostics);

            // Missing, non-numeric, or mismatched ctx handle must be rejected even for the owning worker.
            assertNull(host.resolveGatewaySession(workerB, Map.of("t", "INV", "owner", sessionB.ownerId())));
            assertNull(host.resolveGatewaySession(
                    workerB, Map.of("t", "INV", "owner", sessionB.ownerId(), "ctx", "not-a-number")));
            assertNull(host.resolveGatewaySession(
                    workerB, Map.of("t", "INV", "owner", sessionB.ownerId(), "ctx", sessionB.contextHandleId() + 1L)));
            assertTrue(
                    diagnostics.stream().anyMatch(d -> d.contains("PYTHON_IPC_CONTEXT_MISMATCH: type=INV")),
                    "Expected context mismatch diagnostic for missing/mismatched ctx, got: " + diagnostics);

            host.shutdownPlugin(sessionA);
            host.shutdownPlugin(sessionB);
        } finally {
            scopeA.close();
            scopeB.close();
        }
    }

    private static void awaitFileExists(final Path file, final Duration timeout) throws InterruptedException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (!Files.isRegularFile(file) && System.nanoTime() < deadline) {
            Thread.sleep(15L);
        }
        assertTrue(Files.isRegularFile(file), "Timed out waiting for file: " + file);
    }

    private static Path awaitFileInSubdirectory(final Path root, final String fileName, final Duration timeout)
            throws IOException, InterruptedException {
        final long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (Files.isDirectory(root)) {
                try (var stream = Files.list(root)) {
                    final var found = stream.map(dir -> dir.resolve(fileName))
                            .filter(Files::isRegularFile)
                            .findFirst();
                    if (found.isPresent()) {
                        return found.get();
                    }
                }
            }
            Thread.sleep(15L);
        }
        throw new AssertionError("Timed out waiting for " + fileName + " under " + root);
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "application";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static String quotePythonString(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
