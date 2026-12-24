package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
