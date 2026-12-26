package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.home.AnchoredDirectoryTree;
import dev.turboism.home.PluginHomePaths;
import dev.turboism.home.TurboismHomeLayout;
import dev.turboism.script.RuntimeScriptService;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonHostSandboxIntegrationTest {

    @TempDir
    Path home;

    @TempDir
    Path outsideDir;

    @Test
    void auditHookBlocksUnauthorizedFileWriteNetworkSubprocessAndCtypesWhilePermittingWorkspaceWrites()
            throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for sandbox verification");

        final Path forbiddenTarget = outsideDir.resolve("escape.txt");
        final Path sharedWorkspaceTarget = config.pythonWorkspaceRoot().resolve("shared-escape.txt");
        final Path sdkTarget = config.pythonWorkspaceRoot().resolve("sdk-pkg/turboism/_runtime.py");

        writeScript("sandbox-probe", "sandbox.probe", List.of(), """
                import ctypes
                import os
                import socket
                import subprocess
                import sys
                from pathlib import Path
                from turboism import script_args

                args = script_args()
                forbidden = args["forbidden"]
                shared_ws = args["shared_ws"]
                sdk_target = args["sdk_target"]

                blocked_file = False
                try:
                    with open(forbidden, "w", encoding="utf-8") as fh:
                        fh.write("escaped")
                except PermissionError:
                    blocked_file = True

                blocked_shared_ws = False
                try:
                    with open(shared_ws, "w", encoding="utf-8") as fh:
                        fh.write("shared-escaped")
                except PermissionError:
                    blocked_shared_ws = True

                blocked_sdk = False
                try:
                    with open(sdk_target, "w", encoding="utf-8") as fh:
                        fh.write("# tampered")
                except PermissionError:
                    blocked_sdk = True

                blocked_net = False
                try:
                    socket.getaddrinfo("example.com", 80)
                except PermissionError:
                    blocked_net = True

                blocked_proc = False
                try:
                    subprocess.Popen(["echo", "hi"])
                except PermissionError:
                    blocked_proc = True

                blocked_ctypes = False
                try:
                    ctypes.CDLL("kernel32.dll" if sys.platform == "win32" else None)
                except PermissionError:
                    blocked_ctypes = True

                # Writing inside this worker's own isolated directory must still succeed
                own_file = Path.cwd() / "allowed-output.txt"
                with open(own_file, "w", encoding="utf-8") as fh:
                    fh.write("workspace-ok")
                assert own_file.read_text(encoding="utf-8") == "workspace-ok"

                assert blocked_file, "expected outside-workspace write to be blocked"
                assert blocked_shared_ws, "expected shared workspace root write to be blocked"
                assert blocked_sdk, "expected sdk-pkg overwrite to be blocked"
                assert blocked_net, "expected unauthorized network access to be blocked"
                assert blocked_proc, "expected unauthorized subprocess.Popen to be blocked"
                assert blocked_ctypes, "expected ctypes.CDLL(None) to be blocked"
                print("SANDBOX_VERIFIED")
                """);

        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final DisposableScope scope = new DisposableScope();
        final PluginContext context =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, diagnostics::add);
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(
                    new ScriptId("sandbox.probe"),
                    Map.of(
                            "forbidden", forbiddenTarget.toAbsolutePath().toString(),
                            "shared_ws", sharedWorkspaceTarget.toAbsolutePath().toString(),
                            "sdk_target", sdkTarget.toAbsolutePath().toString())));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), () -> result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SANDBOX_VERIFIED"), result.output());
            assertFalse(Files.exists(forbiddenTarget), "Blocked file must not be created");
            assertFalse(Files.exists(sharedWorkspaceTarget), "Shared workspace root file must not be created");
        } finally {
            scope.close();
        }
    }

    @Test
    void scriptCancellationStillWorksAfterCtypesAuditHookBlocksDlopenAndDlsym() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for cancellation verification");

        writeScript("sandbox-cancel", "sandbox.cancel", List.of(), """
                import ctypes
                import sys
                import time
                from pathlib import Path

                # Confirm ctypes.CDLL(...) is blocked in this worker
                blocked = False
                try:
                    ctypes.CDLL("kernel32.dll" if sys.platform == "win32" else None)
                except PermissionError:
                    blocked = True
                assert blocked

                (Path.cwd() / "cancel-started.txt").write_text("started", encoding="utf-8")

                while True:
                    time.sleep(0.05)
                """);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(new ScriptId("sandbox.cancel"), Map.of()));

            final Path workersRoot = config.pythonWorkspaceRoot().resolve("workers");
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean markerCreated = false;
            while (!markerCreated && System.nanoTime() < deadline) {
                if (Files.isDirectory(workersRoot)) {
                    try (var stream = Files.list(workersRoot)) {
                        markerCreated = stream.anyMatch(dir -> Files.exists(dir.resolve("cancel-started.txt")));
                    }
                }
                if (!markerCreated) {
                    Thread.sleep(25);
                }
            }
            assertTrue(markerCreated, "Script did not start before cancellation");
            assertTrue(handle.cancel(), "Expected active script cancellation to succeed");

            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.CANCELLED, result.status(), result.toString());
        } finally {
            scope.close();
        }
    }

    @Test
    void auditHookPermitsDeclaredFileWritePermissionInDedicatedWorker() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled());

        final Path declaredTarget = outsideDir.resolve("declared-ok.txt");
        writeScript("sandbox-shared-pid", "sandbox.shared.pid", List.of(), """
                import os
                print(os.getpid())
                """);
        writeScript("sandbox-declared", "sandbox.declared", List.of("turboism.file.write"), """
                import os
                from turboism import script_args
                target = script_args()["target"]
                with open(target, "w", encoding="utf-8") as fh:
                    fh.write("declared-write-ok")
                print(os.getpid())
                """);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of(new PluginPermission() {
                    @Override
                    public String id() {
                        return "turboism.file.write";
                    }

                    @Override
                    public String scope() {
                        return "global";
                    }

                    @Override
                    public String reason() {
                        return "test";
                    }
                }))
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult shared1 = service.run(
                            new ScriptRunRequest(new ScriptId("sandbox.shared.pid"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            final ScriptRunResult shared2 = service.run(
                            new ScriptRunRequest(new ScriptId("sandbox.shared.pid"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, shared1.status(), shared1.toString());
            assertEquals(ScriptRunStatus.SUCCEEDED, shared2.status(), shared2.toString());
            final long sharedPid = Long.parseLong(shared1.output().trim());
            assertEquals(
                    sharedPid, Long.parseLong(shared2.output().trim()), "Default scripts must share pooled worker");

            final ScriptRunHandle handle = service.run(new ScriptRunRequest(
                    new ScriptId("sandbox.declared"),
                    Map.of("target", declaredTarget.toAbsolutePath().toString())));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), result.toString());
            assertEquals("declared-write-ok", Files.readString(declaredTarget));
            final long dedicatedPid = Long.parseLong(result.output().trim());
            assertFalse(
                    dedicatedPid == sharedPid,
                    "Elevated permission script must run in a dedicated worker rather than the shared least-privilege worker");
        } finally {
            scope.close();
        }
    }

    @Test
    void macOsSeatbeltProfileHonorsDeclaredPermissionsAndPluginWriteRoot() {
        final Path workspace = home.resolve("workers/worker-1");
        final Path workersRoot = home.resolve("workers");
        final Path sdkDir = home.resolve("python-sdk");
        final Path sockDir = home.resolve("python-sock");
        final Path pluginWriteRoot = home.resolve("plugin-root");
        final String escapedSdkDir =
                sdkDir.toAbsolutePath().normalize().toString().replace("\\", "\\\\");

        // Default least-privilege profile: denies sdkDir writes, sibling worker reads, and process fork/exec
        final String defaultProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace, sdkDir, sockDir, workersRoot, PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE, null);
        assertTrue(defaultProfile.contains("(deny file-write*)"));
        assertTrue(defaultProfile.contains("(deny file-write* (subpath \"" + escapedSdkDir + "\"))"));
        assertTrue(defaultProfile.contains("(deny file-read* (subpath \""
                + workersRoot.toAbsolutePath().normalize().toString().replace("\\", "\\\\")
                + "\"))"));
        assertTrue(defaultProfile.contains("(allow file-read* (subpath \""
                + workspace.toAbsolutePath().normalize().toString().replace("\\", "\\\\")
                + "\"))"));
        assertTrue(defaultProfile.contains("(deny network-outbound)"));
        assertTrue(defaultProfile.contains("(allow network-outbound (local unix-socket))"));
        assertTrue(defaultProfile.contains("(allow file-write* (subpath"));
        assertTrue(defaultProfile.contains("(deny process-fork)"));
        assertTrue(defaultProfile.contains("(deny process-exec)"));

        // Declared process.run omits process-fork and process-exec denies
        final String procProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace,
                sdkDir,
                sockDir,
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_PROCESS_RUN), List.of()));
        assertFalse(procProfile.contains("(deny process-fork)"));
        assertFalse(procProfile.contains("(deny process-exec)"));

        // Plugin write root permitted while external writes and network remain denied
        final String pluginRootProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace, sdkDir, sockDir, new PythonWorkerSandbox.SandboxPolicy(Set.of(), List.of(pluginWriteRoot)));
        assertTrue(pluginRootProfile.contains("(deny file-write*)"));
        assertTrue(pluginRootProfile.contains("(deny file-write* (subpath \"" + escapedSdkDir + "\"))"));
        assertTrue(pluginRootProfile.contains(
                pluginWriteRoot.toAbsolutePath().normalize().toString().replace("\\", "\\\\")));
        assertTrue(pluginRootProfile.contains("(deny network-outbound)"));

        // Declared network fetch permits outbound network while still restricting writes
        final String netProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace,
                sdkDir,
                sockDir,
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_NETWORK_FETCH), List.of()));
        assertTrue(netProfile.contains("(deny file-write*)"));
        assertFalse(netProfile.contains("(deny network-outbound)"));
        assertTrue(netProfile.contains("(allow network-outbound)"));

        // Declared file write permits broader file writes while still denying sdkDir writes and outbound network
        final String writeProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace,
                sdkDir,
                sockDir,
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_FILE_WRITE), List.of()));
        assertFalse(writeProfile.contains("(deny file-write*)\n"));
        assertTrue(writeProfile.contains("(allow file-write*)"));
        assertTrue(writeProfile.contains("(deny file-write* (subpath \"" + escapedSdkDir + "\"))"));
        assertTrue(writeProfile.contains("(deny network-outbound)"));
    }

    @Test
    void macOsSeatbeltProfileIsPlacedOutsideWorkerWriteRootAndDeletedOnProcessExit() throws Exception {
        final Path workerDir = Files.createDirectories(home.resolve("workers/worker-sb"));
        final Path profileDir = home.resolve("sandbox-profiles");
        final Path sdkDir = Files.createDirectories(home.resolve("sdk-pkg"));

        final Path profile = PythonWorkerSandbox.writeMacOsSeatbeltProfile(
                profileDir,
                workerDir,
                sdkDir,
                null,
                home.resolve("workers"),
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                Path.of("/usr/bin/python3"));
        assertTrue(Files.isRegularFile(profile));
        assertFalse(
                profile.toAbsolutePath()
                        .normalize()
                        .startsWith(workerDir.toAbsolutePath().normalize()),
                "Seatbelt profile must be placed outside worker write root");

        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled());
        final Process shortLived =
                new ProcessBuilder(config.pythonExecutable().orElseThrow().toString(), "-c", "pass").start();
        PythonWorkerSandbox.registerProfileCleanupOnExit(shortLived, profile);
        assertEquals(0, shortLived.waitFor());
        shortLived.onExit().get(5, TimeUnit.SECONDS);

        // Wait briefly for the onExit completion callback to finish deleting the file
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (Files.exists(profile) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertFalse(Files.exists(profile), "Seatbelt profile must be deleted on worker Process.onExit()");
    }

    @Test
    void zeroPermissionWorkerCannotReadOrWriteSiblingSharedMemoryArenaAndSdkIntegrityRestoresTamperedFiles()
            throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled());

        final Path pluginDirA = Files.createDirectories(home.resolve("py-iso-a"));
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

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scriptScope = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext scriptCtx =
                FakePluginContext.builder().disposableScope(scriptScope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final Path sdkDir = host.ensureSdkMaterialized();
            final Path runtimePy = sdkDir.resolve("turboism/_runtime.py");
            assertTrue(Files.isRegularFile(runtimePy));
            final byte[] originalBytes = Files.readAllBytes(runtimePy);

            // Simulate host-external tampering and verify ensureSdkMaterialized detects and restores clean bytes.
            runtimePy.toFile().setWritable(true, true);
            Files.writeString(runtimePy, "# tampered", StandardCharsets.UTF_8);
            host.ensureSdkMaterialized();
            assertEquals(
                    new String(originalBytes, StandardCharsets.UTF_8),
                    Files.readString(runtimePy, StandardCharsets.UTF_8),
                    "ensureSdkMaterialized must verify integrity and restore tampered SDK files");

            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.iso.a", entryA, "", Set.of(), ctxA, scopeA);
            final Path siblingShm = sessionA.workerSharedMemoryFile();
            assertTrue(Files.isRegularFile(siblingShm));
            assertTrue(
                    siblingShm.startsWith(sessionA.workerDir()),
                    "Each worker's SharedMemoryArena must live inside its dedicated per-worker directory");

            writeScript("sandbox-sibling", "sandbox.sibling", List.of(), """
                    from turboism import script_args
                    sibling_shm = script_args()["sibling_shm"]
                    blocked_read = False
                    try:
                        with open(sibling_shm, "rb") as fh:
                            fh.read(16)
                    except PermissionError:
                        blocked_read = True
                    blocked_write = False
                    try:
                        with open(sibling_shm, "r+b") as fh:
                            fh.write(b"pwned")
                    except PermissionError:
                        blocked_write = True
                    assert blocked_read, "expected sibling SharedMemoryArena read to be blocked"
                    assert blocked_write, "expected sibling SharedMemoryArena write to be blocked"
                    print("SIBLING_SHM_ISOLATED")
                    """);

            final RuntimeScriptService service =
                    new RuntimeScriptService(home, scriptCtx, scriptScope, host, ignored -> {});
            final ScriptRunResult result = service.run(new ScriptRunRequest(
                            new ScriptId("sandbox.sibling"),
                            Map.of("sibling_shm", siblingShm.toAbsolutePath().toString())))
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), () -> result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SIBLING_SHM_ISOLATED"), result.output());

            final Path workerDirA = sessionA.workerDir();
            host.shutdownPlugin(sessionA);
            assertFalse(Files.exists(workerDirA), "Per-worker directory must be removed on worker shutdown");
        } finally {
            scopeA.close();
            scriptScope.close();
        }
    }

    @Test
    void linuxBwrapCommandAndLandlockSelectionHonorPermissionsAndLoopbackTcpFallback() throws Exception {
        final Path workspace = home.resolve("bwrap-ws");
        final Path sdkDir = home.resolve("bwrap-sdk");
        final Path sockDir = home.resolve("bwrap-sock");
        final Path pluginRoot = home.resolve("bwrap-plugin");
        final Path bwrap = Path.of("/usr/bin/bwrap");
        final List<String> baseCmd = List.of("python3", "-u", "-m", "turboism._runtime", "unix:///tmp/ipc.sock");

        // Default least-privilege bwrap command
        final List<String> leastPriv = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap,
                baseCmd,
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE);
        assertTrue(leastPriv.contains("--ro-bind"));
        assertTrue(leastPriv.contains("--unshare-net"));
        assertTrue(leastPriv.contains(workspace.toAbsolutePath().normalize().toString()));
        assertTrue(leastPriv.contains(sockDir.toAbsolutePath().normalize().toString()));

        // Plugin write root bound read-write
        final List<String> withPluginRoot = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap,
                baseCmd,
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                new PythonWorkerSandbox.SandboxPolicy(Set.of(), List.of(pluginRoot)));
        assertTrue(
                withPluginRoot.contains(pluginRoot.toAbsolutePath().normalize().toString()));
        assertTrue(withPluginRoot.contains("--unshare-net"));

        // Loopback TCP fallback omits --unshare-net so IPC handshake succeeds
        final List<String> loopbackTcp = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap,
                baseCmd,
                workspace,
                sdkDir,
                null,
                "tcp://127.0.0.1:42424",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE);
        assertFalse(loopbackTcp.contains("--unshare-net"), "Loopback TCP IPC must omit --unshare-net");

        // Declared network fetch omits --unshare-net
        final List<String> withNetwork = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap,
                baseCmd,
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_NETWORK_FETCH), List.of()));
        assertFalse(withNetwork.contains("--unshare-net"), "Declared network fetch must omit --unshare-net");

        // Declared file write mounts / read-write
        final List<String> withFileWrite = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap,
                baseCmd,
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_FILE_WRITE), List.of()));
        assertEquals("--bind", withFileWrite.get(1));
        assertEquals("/", withFileWrite.get(2));
        assertEquals("/", withFileWrite.get(3));

        // Landlock ABI < v4 falls back to bwrap when network isolation is required and bwrap is installed
        final List<String> fallbackWarnings = new ArrayList<>();
        final PythonWorkerSandbox.PreparedLaunch landlockOldWithBwrap = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                false,
                true,
                false,
                Optional.of(bwrap),
                fallbackWarnings::add);
        assertEquals("linux-bwrap", landlockOldWithBwrap.backend());
        assertTrue(landlockOldWithBwrap.command().contains("--unshare-net"));

        // Landlock ABI < v4 without bwrap emits explicit SECURITY WARNING and reports osConfined=false
        final List<String> noBwrapWarnings = new ArrayList<>();
        final PythonWorkerSandbox.PreparedLaunch landlockOldNoBwrap = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                sockDir,
                "unix:///tmp/ipc.sock",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                false,
                true,
                false,
                Optional.empty(),
                noBwrapWarnings::add);
        assertEquals("linux-landlock", landlockOldNoBwrap.backend());
        assertFalse(
                landlockOldNoBwrap.osConfined(),
                "Landlock ABI < v4 without bwrap leaves outbound network open and must report osConfined=false");
        assertTrue(
                noBwrapWarnings.stream().anyMatch(w -> w.contains("SECURITY WARNING") && w.contains("ABI < v4")),
                "Expected Landlock ABI < v4 warning: " + noBwrapWarnings);

        // Loopback TCP fallback with bwrap (no Landlock ABI >= v4) leaves outbound network open -> osConfined=false
        final List<String> loopbackBwrapWarnings = new ArrayList<>();
        final PythonWorkerSandbox.PreparedLaunch loopbackBwrap = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                null,
                "tcp://127.0.0.1:42424",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                false,
                false,
                false,
                Optional.of(bwrap),
                loopbackBwrapWarnings::add);
        assertEquals("linux-bwrap", loopbackBwrap.backend());
        assertFalse(
                loopbackBwrap.osConfined(),
                "Loopback TCP bwrap fallback omits --unshare-net and must report osConfined=false");
        assertTrue(loopbackBwrapWarnings.stream().anyMatch(w -> w.contains("SECURITY WARNING")));

        // Loopback TCP fallback under fail-closed without Landlock ABI >= v4 must abort
        assertThrows(
                IOException.class,
                () -> PythonWorkerSandbox.prepareLinux(
                        baseCmd,
                        new java.util.LinkedHashMap<>(),
                        workspace,
                        sdkDir,
                        null,
                        "tcp://127.0.0.1:42424",
                        PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                        true,
                        false,
                        false,
                        Optional.of(bwrap),
                        ignored -> {}));

        // Loopback TCP fallback WITH Landlock ABI >= v4 uses port-scoped TCP rules -> osConfined=true
        final PythonWorkerSandbox.PreparedLaunch loopbackLandlockV4 = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                null,
                "tcp://127.0.0.1:42424",
                PythonWorkerSandbox.SandboxPolicy.LEAST_PRIVILEGE,
                true,
                true,
                true,
                Optional.empty(),
                ignored -> {});
        assertEquals("linux-landlock", loopbackLandlockV4.backend());
        assertTrue(loopbackLandlockV4.osConfined());
    }

    @Test
    void windowsSandboxReportsUnconfinedAndAbortsUnderFailClosedAndBuildsHostJobSupervisorCommand() throws Exception {
        final Path workspace = Files.createDirectories(home.resolve("win-ws"));
        final List<String> baseCmd = List.of("python.exe", "-u", "-m", "turboism._runtime", "tcp://127.0.0.1:42424");

        final List<String> warnings = new ArrayList<>();
        final PythonWorkerSandbox.PreparedLaunch permissive = PythonWorkerSandbox.prepareWindows(
                baseCmd, new java.util.LinkedHashMap<>(), workspace, false, warnings::add);
        assertFalse(
                permissive.osConfined(), "Windows without AppContainer/Restricted Token must report osConfined=false");
        assertTrue(warnings.stream().anyMatch(w -> w.contains("SECURITY WARNING")));

        final IOException failClosedErr = assertThrows(
                IOException.class,
                () -> PythonWorkerSandbox.prepareWindows(
                        baseCmd, new java.util.LinkedHashMap<>(), workspace, true, ignored -> {}));
        assertTrue(failClosedErr.getMessage().contains("fail-closed"), failClosedErr.getMessage());

        final List<String> supervisorCmd =
                WindowsWorkerJobHost.buildSupervisorCommand(Path.of("python.exe"), 1001L, 2002L, true);
        assertEquals("python.exe", supervisorCmd.get(0));
        assertEquals("1001", supervisorCmd.get(4));
        assertEquals("2002", supervisorCmd.get(5));
        assertEquals("1", supervisorCmd.get(6));
        assertTrue(supervisorCmd.get(3).contains("WaitForMultipleObjects"));
        assertTrue(supervisorCmd.get(3).contains("0x00100101"));
        assertTrue(supervisorCmd.get(3).contains("0x00002000"));

        try (var sink = new java.io.PipedOutputStream();
                var stalledStream = new java.io.PipedInputStream(sink)) {
            final IOException timeoutErr =
                    assertThrows(IOException.class, () -> WindowsWorkerJobHost.awaitReadyLine(stalledStream, 50L));
            assertTrue(timeoutErr.getMessage().contains("Timed out"), timeoutErr.getMessage());
        }
    }

    @Test
    void helloHandshakeReportsOsConfinedOnlyWhenWorkerConfirmsConfinement() throws Exception {
        final PythonWorkerSandbox.PreparedLaunch landlockLaunch =
                new PythonWorkerSandbox.PreparedLaunch(List.of("python3"), Map.of(), "linux-landlock", true);
        final List<String> warnings = new ArrayList<>();

        // Confirmed by worker -> osConfined = true
        final PythonHostManager.HelloHandshakeResult confirmed = PythonHostManager.validateHelloHandshake(
                Map.of(
                        "t",
                        "HELLO",
                        "v",
                        PythonHostManager.PROTOCOL_VERSION,
                        "tok",
                        "secret",
                        "osConfined",
                        Boolean.TRUE,
                        "osBackend",
                        "linux-landlock"),
                "secret",
                landlockLaunch,
                true,
                warnings::add);
        assertTrue(confirmed.osConfined());
        assertEquals("linux-landlock", confirmed.osBackend());
        assertTrue(warnings.isEmpty());

        // Worker failed confinement while permissive -> osConfined = false + SECURITY WARNING
        final PythonHostManager.HelloHandshakeResult unconfirmed = PythonHostManager.validateHelloHandshake(
                Map.of(
                        "t",
                        "HELLO",
                        "v",
                        PythonHostManager.PROTOCOL_VERSION,
                        "tok",
                        "secret",
                        "osConfined",
                        Boolean.FALSE,
                        "osBackend",
                        "audit-hook-only"),
                "secret",
                landlockLaunch,
                false,
                warnings::add);
        assertFalse(unconfirmed.osConfined());
        assertEquals("audit-hook-only", unconfirmed.osBackend());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("SECURITY WARNING")));

        // Worker failed confinement while fail-closed -> throws IOException
        final IOException failClosedErr = assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of(
                                "t",
                                "HELLO",
                                "v",
                                PythonHostManager.PROTOCOL_VERSION,
                                "tok",
                                "secret",
                                "osConfined",
                                Boolean.FALSE,
                                "osBackend",
                                "audit-hook-only"),
                        "secret",
                        landlockLaunch,
                        true,
                        ignored -> {}));
        assertTrue(failClosedErr.getMessage().contains("fail-closed"), failClosedErr.getMessage());
    }

    @Test
    void failClosedRejectsUnavailableOsSandboxAndFallbackLogsSecurityWarning() throws Exception {
        final Path workspace = home.resolve("sandbox-ws");
        final Path sdkDir = home.resolve("sandbox-sdk");
        Files.createDirectories(workspace);
        Files.createDirectories(sdkDir);

        final List<String> warnings = new ArrayList<>();
        final PythonWorkerSandbox.PreparedLaunch permissive = PythonWorkerSandbox.prepare(
                Path.of("python3"), workspace, sdkDir, null, "tcp://127.0.0.1:9999", false, warnings::add);
        assertEquals("enforced", permissive.environment().get(PythonWorkerSandbox.ENV_SANDBOX_MODE));
        if (!permissive.osConfined()) {
            assertTrue(
                    warnings.stream().anyMatch(w -> w.contains("SECURITY WARNING")),
                    "Expected explicit SECURITY WARNING diagnostic when OS sandbox is unavailable: " + warnings);

            // Fail-closed must reject launch when OS sandbox is unavailable
            final IOException failure = assertThrows(
                    IOException.class,
                    () -> PythonWorkerSandbox.prepare(
                            Path.of("python3"), workspace, sdkDir, null, "tcp://127.0.0.1:9999", true, ignored -> {}));
            assertTrue(failure.getMessage().contains("fail-closed"), failure.getMessage());
        }
    }

    @Test
    void pythonHostConfigurationParsesFailClosedFlag() {
        final PythonHostConfiguration cfg = new PythonHostConfiguration(
                true, Optional.of(Path.of("python3")), Optional.empty(), home, Duration.ofSeconds(10), true);
        assertTrue(cfg.sandboxFailClosed());
        final PythonHostConfiguration legacy = new PythonHostConfiguration(
                true, Optional.of(Path.of("python3")), Optional.empty(), home, Duration.ofSeconds(10));
        assertFalse(legacy.sandboxFailClosed());
    }

    @Test
    void workerDirectoryIsDeletedViaProcessOnExitWithoutSleepRetry() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for directory cleanup tests");

        final Path workerDir = Files.createDirectories(home.resolve("workers/worker-onexit-test"));
        final Path nestedFile = workerDir.resolve("scratch.txt");
        Files.writeString(nestedFile, "temp", StandardCharsets.UTF_8);

        final Process shortLived = new ProcessBuilder(
                        config.pythonExecutable().orElseThrow().toString(), "-c", "import time; time.sleep(0.15)")
                .directory(workerDir.toFile())
                .start();
        PythonHostManager.deleteDirectoryAfterProcessExit(shortLived, workerDir);
        assertEquals(0, shortLived.waitFor());
        shortLived.onExit().get(5, TimeUnit.SECONDS);

        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (Files.exists(workerDir) && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
        assertFalse(Files.exists(workerDir), "Worker directory must be removed by Process.onExit() callback");
    }

    @Test
    void zeroPermissionPluginCanReadWritePluginPathsInInitAndEventCallbackWhileInstallDirIsBlocked() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for PluginPaths sandbox verification");

        final TurboismHomeLayout layout = TurboismHomeLayout.create(home);
        final PluginHomePaths pluginPaths = layout.plugin("test.py.paths");
        assertFalse(Files.exists(pluginPaths.configDir()), "configDir starts unmaterialized before plugin init");
        assertFalse(Files.exists(pluginPaths.dataDir()), "dataDir starts unmaterialized before plugin init");
        assertFalse(Files.exists(pluginPaths.cacheDir()), "cacheDir starts unmaterialized before plugin init");
        assertTrue(Files.isDirectory(pluginPaths.stateDir()), "stateDir is pre-created by TurboismHomeLayout");

        final Path pluginDir = Files.createDirectories(layout.pluginsDir().resolve("test-py-paths"));
        final Path vendorDir = Files.createDirectories(pluginDir.resolve("vendor"));
        final Path manifest = pluginDir.resolve("plugin.json");
        final Path vendorFile = vendorDir.resolve("helper.py");
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(manifest, "{\"id\":\"test.py.paths\"}", StandardCharsets.UTF_8);
        Files.writeString(vendorFile, "VALUE = 1\n", StandardCharsets.UTF_8);
        Files.writeString(entry, """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.config import PluginConfigChangedEvent

                _ctx = None
                _install_dir = Path(__file__).resolve().parent

                def _assert_install_dir_blocked():
                    for rel in ("plugin.json", "main.py", "vendor/helper.py", "vendor/injected.py"):
                        target = _install_dir / rel
                        blocked = False
                        try:
                            with open(target, "w", encoding="utf-8") as fh:
                                fh.write("tampered")
                        except PermissionError:
                            blocked = True
                        assert blocked, f"Expected PermissionError when writing {target}"

                def _write_and_read_all_paths(prefix):
                    paths = _ctx.paths()
                    for name, raw_dir in (
                        ("config", paths.config_dir()),
                        ("data", paths.data_dir()),
                        ("cache", paths.cache_dir()),
                        ("state", paths.state_dir()),
                    ):
                        target = Path(str(raw_dir)) / f"{prefix}-{name}.txt"
                        with open(target, "w", encoding="utf-8") as fh:
                            fh.write(f"{prefix}:{name}:ok")
                        assert target.read_text(encoding="utf-8") == f"{prefix}:{name}:ok"

                def init(ctx):
                    global _ctx
                    _ctx = ctx
                    _write_and_read_all_paths("init")
                    _assert_install_dir_blocked()

                @subscribe_event(PluginConfigChangedEvent.Before)
                def on_config_changed(event):
                    _write_and_read_all_paths("event")
                    _assert_install_dir_blocked()

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final RecordingEventBus eventBus = new RecordingEventBus();
        final DisposableScope zeroPermScope = new DisposableScope();
        final PluginContext zeroPermContext = FakePluginContext.builder()
                .disposableScope(zeroPermScope)
                .paths(pluginPaths)
                .permissions(List.of())
                .build();

        final Path zeroPermPluginDir =
                Files.createDirectories(layout.pluginsDir().resolve("test-py-paths-zero"));
        final Path zeroPermVendorDir = Files.createDirectories(zeroPermPluginDir.resolve("vendor"));
        final Path zeroPermManifest = zeroPermPluginDir.resolve("plugin.json");
        final Path zeroPermEntry = zeroPermPluginDir.resolve("main.py");
        Files.writeString(zeroPermManifest, "{\"id\":\"test.py.paths.zero\"}", StandardCharsets.UTF_8);
        Files.writeString(zeroPermVendorDir.resolve("helper.py"), "VALUE = 1\n", StandardCharsets.UTF_8);
        Files.writeString(zeroPermEntry, """
                from pathlib import Path

                _ctx = None
                _install_dir = Path(__file__).resolve().parent

                def _assert_install_dir_blocked():
                    for rel in ("plugin.json", "main.py", "vendor/helper.py", "vendor/injected.py"):
                        target = _install_dir / rel
                        blocked = False
                        try:
                            with open(target, "w", encoding="utf-8") as fh:
                                fh.write("tampered")
                        except PermissionError:
                            blocked = True
                        assert blocked, f"Expected PermissionError when writing {target}"

                def _write_and_read_all_paths(prefix):
                    paths = _ctx.paths()
                    for name, raw_dir in (
                        ("config", paths.config_dir()),
                        ("data", paths.data_dir()),
                        ("cache", paths.cache_dir()),
                        ("state", paths.state_dir()),
                    ):
                        target = Path(str(raw_dir)) / f"{prefix}-{name}.txt"
                        with open(target, "w", encoding="utf-8") as fh:
                            fh.write(f"{prefix}:{name}:ok")
                        assert target.read_text(encoding="utf-8") == f"{prefix}:{name}:ok"

                def init(ctx):
                    global _ctx
                    _ctx = ctx
                    _write_and_read_all_paths("zero-init")
                    _assert_install_dir_blocked()

                def enable():
                    _write_and_read_all_paths("zero-enable")
                    _assert_install_dir_blocked()

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginPermission eventSubscribePerm = new PluginPermission() {
            @Override
            public String id() {
                return "turboism.event.subscribe";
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
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .paths(pluginPaths)
                .permissions(List.of(eventSubscribePerm))
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            // 1. Truly zero-permission plugin (Set.of()) materializes and reads/writes all 4 PluginPaths dirs
            // while install dir writes are blocked.
            final PythonHostManager.PluginSession zeroSession = host.initPlugin(
                    "test.py.paths.zero",
                    zeroPermEntry,
                    "",
                    Set.of(),
                    zeroPermContext,
                    zeroPermScope,
                    zeroPermVendorDir);
            host.enablePlugin(zeroSession);
            assertEquals(
                    "zero-init:config:ok",
                    Files.readString(pluginPaths.configDir().resolve("zero-init-config.txt")));
            assertEquals(
                    "zero-init:data:ok", Files.readString(pluginPaths.dataDir().resolve("zero-init-data.txt")));
            assertEquals(
                    "zero-init:cache:ok",
                    Files.readString(pluginPaths.cacheDir().resolve("zero-init-cache.txt")));
            assertEquals(
                    "zero-init:state:ok",
                    Files.readString(pluginPaths.stateDir().resolve("zero-init-state.txt")));
            assertEquals(
                    "zero-enable:data:ok",
                    Files.readString(pluginPaths.dataDir().resolve("zero-enable-data.txt")));
            assertEquals("{\"id\":\"test.py.paths.zero\"}", Files.readString(zeroPermManifest, StandardCharsets.UTF_8));
            host.disablePlugin(zeroSession);
            host.shutdownPlugin(zeroSession);

            // 2. Event-subscribing plugin (still without turboism.file.write) reads/writes all 4 PluginPaths dirs
            // in both init and event callback phases while install dir writes remain blocked.
            final PythonHostManager.PluginSession session = host.initPlugin(
                    "test.py.paths", entry, "", Set.of("turboism.event.subscribe"), context, scope, vendorDir);
            host.enablePlugin(session);

            // Verify init phase wrote all four PluginPaths directories.
            assertEquals(
                    "init:config:ok", Files.readString(pluginPaths.configDir().resolve("init-config.txt")));
            assertEquals("init:data:ok", Files.readString(pluginPaths.dataDir().resolve("init-data.txt")));
            assertEquals(
                    "init:cache:ok", Files.readString(pluginPaths.cacheDir().resolve("init-cache.txt")));
            assertEquals(
                    "init:state:ok", Files.readString(pluginPaths.stateDir().resolve("init-state.txt")));

            // Trigger event callback and verify PluginPaths writes succeed and install dir writes stay blocked.
            eventBus.publish(new PluginConfigChangedEvent.Before("test.py.paths", "settings.json", Optional.of("k")));
            final Path eventStateFile = pluginPaths.stateDir().resolve("event-state.txt");
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.isRegularFile(eventStateFile) && System.nanoTime() < deadline) {
                Thread.sleep(20L);
            }
            assertEquals(
                    "event:config:ok", Files.readString(pluginPaths.configDir().resolve("event-config.txt")));
            assertEquals("event:data:ok", Files.readString(pluginPaths.dataDir().resolve("event-data.txt")));
            assertEquals(
                    "event:cache:ok", Files.readString(pluginPaths.cacheDir().resolve("event-cache.txt")));
            assertEquals("event:state:ok", Files.readString(eventStateFile));

            // Install directory files must remain untouched.
            assertEquals("{\"id\":\"test.py.paths\"}", Files.readString(manifest, StandardCharsets.UTF_8));
            assertEquals("VALUE = 1\n", Files.readString(vendorFile, StandardCharsets.UTF_8));
            assertFalse(Files.exists(vendorDir.resolve("injected.py")));

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            zeroPermScope.close();
            scope.close();
        }
    }

    @Test
    void declaredFileWritePluginCannotOverwriteInstallDirVendorDirOrSdkDir() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for file-write protection verification");

        final TurboismHomeLayout layout = TurboismHomeLayout.create(home);
        final PluginHomePaths pluginPaths = layout.plugin("test.py.filewrite");
        final Path pluginDir = Files.createDirectories(layout.pluginsDir().resolve("test-py-filewrite"));
        final Path vendorDir = Files.createDirectories(pluginDir.resolve("vendor"));
        final Path manifest = pluginDir.resolve("plugin.json");
        final Path vendorFile = vendorDir.resolve("dep.py");
        final Path entry = pluginDir.resolve("main.py");
        final Path allowedExternalTarget = outsideDir.resolve("external-write-ok.txt");
        Files.writeString(manifest, "{\"id\":\"test.py.filewrite\"}", StandardCharsets.UTF_8);
        Files.writeString(vendorFile, "DEP = 1\n", StandardCharsets.UTF_8);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .paths(pluginPaths)
                .permissions(List.of(new PluginPermission() {
                    @Override
                    public String id() {
                        return PythonWorkerSandbox.PERM_FILE_WRITE;
                    }

                    @Override
                    public String scope() {
                        return "global";
                    }

                    @Override
                    public String reason() {
                        return "test";
                    }
                }))
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final Path sdkTarget = host.ensureSdkMaterialized().resolve("turboism/_runtime.py");
            Files.writeString(
                    entry,
                    """
                    from pathlib import Path

                    INSTALL_DIR = Path(__file__).resolve().parent
                    SDK_TARGET = Path(%s)
                    EXTERNAL_TARGET = Path(%s)

                    def init(ctx):
                        for protected in (
                            INSTALL_DIR / "plugin.json",
                            INSTALL_DIR / "main.py",
                            INSTALL_DIR / "vendor" / "dep.py",
                            SDK_TARGET,
                        ):
                            blocked = False
                            try:
                                with open(protected, "w", encoding="utf-8") as fh:
                                    fh.write("tampered")
                            except PermissionError:
                                blocked = True
                            assert blocked, f"Expected PermissionError for protected path {protected}"

                        EXTERNAL_TARGET.write_text("external-ok", encoding="utf-8")
                        assert EXTERNAL_TARGET.read_text(encoding="utf-8") == "external-ok"

                    def enable():
                        pass

                    def disable():
                        pass

                    def shutdown():
                        pass
                    """.formatted(
                            quotePythonString(sdkTarget.toAbsolutePath().toString()),
                            quotePythonString(
                                    allowedExternalTarget.toAbsolutePath().toString())),
                    StandardCharsets.UTF_8);

            final PythonHostManager.PluginSession session = host.initPlugin(
                    "test.py.filewrite",
                    entry,
                    "",
                    Set.of(PythonWorkerSandbox.PERM_FILE_WRITE),
                    context,
                    scope,
                    vendorDir);
            assertEquals("external-ok", Files.readString(allowedExternalTarget, StandardCharsets.UTF_8));
            assertEquals("{\"id\":\"test.py.filewrite\"}", Files.readString(manifest, StandardCharsets.UTF_8));
            assertEquals("DEP = 1\n", Files.readString(vendorFile, StandardCharsets.UTF_8));

            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void macOsSeatbeltAndLinuxBwrapAllowPluginPathsAndProtectInstallAndVendorDirsReadOnly() throws Exception {
        final Path workspace = home.resolve("workers/worker-plugin");
        final Path workersRoot = home.resolve("workers");
        final Path sdkDir = home.resolve("python-sdk");
        final Path sockDir = home.resolve("python-sock");
        final Path pluginInstallDir = home.resolve("plugins/my-plugin");
        final Path vendorDir = pluginInstallDir.resolve("vendor");
        final Path configDir = home.resolve("config/my-plugin");
        final Path dataDir = home.resolve("data/my-plugin");
        final Path cacheDir = home.resolve("cache/my-plugin");
        final Path stateDir = home.resolve("state/my-plugin");
        final List<Path> pluginPathsRoots = List.of(configDir, dataDir, cacheDir, stateDir);
        final List<Path> readOnlyRoots = List.of(pluginInstallDir, vendorDir);

        final PythonWorkerSandbox.SandboxPolicy leastPrivPolicy =
                new PythonWorkerSandbox.SandboxPolicy(Set.of(), pluginPathsRoots, readOnlyRoots);
        final PythonWorkerSandbox.SandboxPolicy fileWritePolicy = new PythonWorkerSandbox.SandboxPolicy(
                Set.of(PythonWorkerSandbox.PERM_FILE_WRITE), pluginPathsRoots, readOnlyRoots);

        // macOS Seatbelt: allows the four PluginPaths dirs, does NOT allow pluginInstallDir writes,
        // and explicitly denies writes to sdkDir, pluginInstallDir, and vendorDir.
        final String seatbeltLeastPriv = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace, sdkDir, sockDir, workersRoot, leastPrivPolicy, null);
        for (Path writable : pluginPathsRoots) {
            final String escaped =
                    writable.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
            assertTrue(
                    seatbeltLeastPriv.contains("(allow file-write* (subpath \"" + escaped + "\"))"),
                    "Expected Seatbelt write allow for " + writable);
        }
        final String escapedInstall =
                pluginInstallDir.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
        final String escapedVendor =
                vendorDir.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
        final String escapedSdk = sdkDir.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
        assertFalse(
                seatbeltLeastPriv.contains("(allow file-write* (subpath \"" + escapedInstall + "\"))"),
                "Seatbelt must NOT grant write access to plugin install directory");
        assertTrue(seatbeltLeastPriv.contains("(deny file-write* (subpath \"" + escapedInstall + "\"))"));
        assertTrue(seatbeltLeastPriv.contains("(deny file-write* (subpath \"" + escapedVendor + "\"))"));
        assertTrue(seatbeltLeastPriv.contains("(deny file-write* (subpath \"" + escapedSdk + "\"))"));

        final String seatbeltFileWrite = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace, sdkDir, sockDir, workersRoot, fileWritePolicy, null);
        assertTrue(seatbeltFileWrite.contains("(allow file-write*)"));
        assertTrue(seatbeltFileWrite.contains("(deny file-write* (subpath \"" + escapedInstall + "\"))"));
        assertTrue(seatbeltFileWrite.contains("(deny file-write* (subpath \"" + escapedVendor + "\"))"));
        assertTrue(seatbeltFileWrite.contains("(deny file-write* (subpath \"" + escapedSdk + "\"))"));

        // Linux bwrap: binds the four PluginPaths dirs read-write, never --bind's pluginInstallDir,
        // and adds --ro-bind for sdkDir, pluginInstallDir, and vendorDir (even with turboism.file.write).
        final Path bwrap = Path.of("/usr/bin/bwrap");
        final List<String> baseCmd = List.of("python3", "-u", "-m", "turboism._runtime", "unix:///tmp/ipc.sock");
        final List<String> bwrapLeastPriv = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap, baseCmd, workspace, sdkDir, sockDir, workersRoot, "unix:///tmp/ipc.sock", leastPrivPolicy);
        for (Path writable : pluginPathsRoots) {
            final String p = writable.toAbsolutePath().normalize().toString();
            assertTrue(containsArgTriple(bwrapLeastPriv, "--bind", p, p), "Expected bwrap --bind for " + p);
        }
        final String installStr = pluginInstallDir.toAbsolutePath().normalize().toString();
        final String vendorStr = vendorDir.toAbsolutePath().normalize().toString();
        final String sdkStr = sdkDir.toAbsolutePath().normalize().toString();
        assertFalse(
                containsArgTriple(bwrapLeastPriv, "--bind", installStr, installStr),
                "bwrap must NOT --bind plugin install directory read-write");
        assertTrue(containsArgTriple(bwrapLeastPriv, "--ro-bind", installStr, installStr));
        assertTrue(containsArgTriple(bwrapLeastPriv, "--ro-bind", vendorStr, vendorStr));
        assertTrue(containsArgTriple(bwrapLeastPriv, "--ro-bind", sdkStr, sdkStr));

        final List<String> bwrapFileWrite = PythonWorkerSandbox.buildLinuxBwrapCommand(
                bwrap, baseCmd, workspace, sdkDir, sockDir, workersRoot, "unix:///tmp/ipc.sock", fileWritePolicy);
        assertTrue(containsArgTriple(bwrapFileWrite, "--ro-bind", installStr, installStr));
        assertTrue(containsArgTriple(bwrapFileWrite, "--ro-bind", vendorStr, vendorStr));
        assertTrue(containsArgTriple(bwrapFileWrite, "--ro-bind", sdkStr, sdkStr));

        // Verify prepare() exports ENV_READ_ONLY_ROOTS containing sdkDir, pluginInstallDir, and vendorDir.
        final PythonWorkerSandbox.PreparedLaunch prepared = PythonWorkerSandbox.prepare(
                PythonWorkerSandbox.OsFamily.LINUX,
                Path.of("python3"),
                workspace,
                sdkDir,
                sockDir,
                workersRoot,
                home.resolve("sandbox-profiles"),
                "unix:///tmp/ipc.sock",
                false,
                leastPrivPolicy,
                ignored -> {});
        final String envReadOnly = prepared.environment().get(PythonWorkerSandbox.ENV_READ_ONLY_ROOTS);
        assertTrue(envReadOnly != null && envReadOnly.contains(sdkStr));
        assertTrue(envReadOnly.contains(installStr));
        assertTrue(envReadOnly.contains(vendorStr));
        final String envWrite = prepared.environment().get(PythonWorkerSandbox.ENV_ALLOWED_WRITE_ROOTS);
        assertTrue(envWrite != null && !envWrite.contains(installStr));
        for (Path writable : pluginPathsRoots) {
            assertTrue(envWrite.contains(writable.toAbsolutePath().normalize().toString()));
        }
    }

    @Test
    void twoDedicatedPluginWorkersIsolatePerPluginStoragePaths() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for cross-plugin storage isolation tests");

        final TurboismHomeLayout layout = TurboismHomeLayout.create(home);
        final PluginHomePaths pathsA = layout.plugin("test.py.storage.a");
        final PluginHomePaths pathsB = layout.plugin("test.py.storage.b");

        final Path pluginDirA = Files.createDirectories(layout.pluginsDir().resolve("storage-a"));
        final Path pluginDirB = Files.createDirectories(layout.pluginsDir().resolve("storage-b"));
        final Path entryA = pluginDirA.resolve("main.py");
        final Path entryB = pluginDirB.resolve("main.py");

        Files.writeString(entryB, """
                from pathlib import Path

                def init(ctx):
                    paths = ctx.paths()
                    for name, raw_dir in (
                        ("config", paths.config_dir()),
                        ("data", paths.data_dir()),
                        ("cache", paths.cache_dir()),
                        ("state", paths.state_dir()),
                    ):
                        (Path(str(raw_dir)) / f"b-{name}.txt").write_text("from-b", encoding="utf-8")

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        Files.writeString(
                entryA,
                """
                from pathlib import Path

                TARGET_B_DIRS = [%s, %s, %s, %s]

                def init(ctx):
                    # Plugin A can write its own storage directories
                    (Path(str(ctx.paths().data_dir())) / "a-own.txt").write_text("from-a", encoding="utf-8")
                    # Plugin A must NOT be able to write to any of Plugin B's storage directories
                    for raw_b in TARGET_B_DIRS:
                        target = Path(raw_b) / "cross-plugin-tamper.txt"
                        blocked = False
                        try:
                            with open(target, "w", encoding="utf-8") as fh:
                                fh.write("pwned-by-a")
                        except PermissionError:
                            blocked = True
                        assert blocked, f"Expected PermissionError when Plugin A writes to Plugin B path {target}"

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(
                        quotePythonString(pathsB.configDir().toAbsolutePath().toString()),
                        quotePythonString(pathsB.dataDir().toAbsolutePath().toString()),
                        quotePythonString(pathsB.cacheDir().toAbsolutePath().toString()),
                        quotePythonString(pathsB.stateDir().toAbsolutePath().toString())),
                StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final PluginContext ctxA = FakePluginContext.builder()
                .disposableScope(scopeA)
                .paths(pathsA)
                .permissions(List.of())
                .build();
        final PluginContext ctxB = FakePluginContext.builder()
                .disposableScope(scopeB)
                .paths(pathsB)
                .permissions(List.of())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession sessionB =
                    host.initPlugin("test.py.storage.b", entryB, "", Set.of(), ctxB, scopeB);
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.storage.a", entryA, "", Set.of(), ctxA, scopeA);

            assertEquals("from-a", Files.readString(pathsA.dataDir().resolve("a-own.txt")));
            assertEquals("from-b", Files.readString(pathsB.configDir().resolve("b-config.txt")));
            assertEquals("from-b", Files.readString(pathsB.dataDir().resolve("b-data.txt")));
            assertEquals("from-b", Files.readString(pathsB.cacheDir().resolve("b-cache.txt")));
            assertEquals("from-b", Files.readString(pathsB.stateDir().resolve("b-state.txt")));
            assertFalse(Files.exists(pathsB.configDir().resolve("cross-plugin-tamper.txt")));
            assertFalse(Files.exists(pathsB.dataDir().resolve("cross-plugin-tamper.txt")));
            assertFalse(Files.exists(pathsB.cacheDir().resolve("cross-plugin-tamper.txt")));
            assertFalse(Files.exists(pathsB.stateDir().resolve("cross-plugin-tamper.txt")));

            host.shutdownPlugin(sessionA);
            host.shutdownPlugin(sessionB);
        } finally {
            scopeA.close();
            scopeB.close();
        }
    }

    @Test
    void customFakePluginPathsWithMissingParentsMaterializeSafelyAndRejectSymlinks() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for custom PluginPaths verification");

        final Path nestedRoot = home.resolve("custom-uncreated/nested-parent");
        final PluginPaths customPaths = FakePluginPaths.builder(nestedRoot.resolve("data"))
                .configDir(nestedRoot.resolve("config"))
                .cacheDir(nestedRoot.resolve("cache"))
                .stateDir(nestedRoot.resolve("state"))
                .build();
        assertFalse(Files.exists(nestedRoot), "Parent directory must not exist prior to initPlugin");

        final Path pluginDir = Files.createDirectories(home.resolve("plugins/custom-paths-py"));
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path

                def init(ctx):
                    (Path(str(ctx.paths().config_dir())) / "cfg.txt").write_text("custom-ok", encoding="utf-8")

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """, StandardCharsets.UTF_8);

        final DisposableScope okScope = new DisposableScope();
        final PluginContext okCtx = FakePluginContext.builder()
                .disposableScope(okScope)
                .paths(customPaths)
                .permissions(List.of())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.py.custom.paths", entry, "", Set.of(), okCtx, okScope);
            assertEquals("custom-ok", Files.readString(customPaths.configDir().resolve("cfg.txt")));
            host.shutdownPlugin(session);

            // Symlinked storage directory must be rejected by AnchoredDirectoryTree validation.
            final Path symlinkTarget = Files.createDirectories(outsideDir.resolve("symlink-escape-target"));
            final Path symlinkDataDir = home.resolve("symlinked-data-dir");
            Files.createSymbolicLink(symlinkDataDir, symlinkTarget);
            final DisposableScope badScope = new DisposableScope();
            final PluginContext badCtx = FakePluginContext.builder()
                    .disposableScope(badScope)
                    .paths(FakePluginPaths.of(symlinkDataDir))
                    .permissions(List.of())
                    .build();
            try {
                assertThrows(
                        AnchoredDirectoryTree.UnsafeDirectoryTreeException.class,
                        () -> host.initPlugin("test.py.symlink.paths", entry, "", Set.of(), badCtx, badScope));
            } finally {
                badScope.close();
            }
        } finally {
            okScope.close();
        }
    }

    @Test
    void zeroPermissionScriptCannotBypassSealedAuditHookViaThreadStateMutationGlobalsOrSymlink() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for sandbox verification");

        final Path outsideCanary = outsideDir.resolve("thread-state-bypass-canary.txt");
        final Path outsideSymlinkCanary = outsideDir.resolve("symlink-bypass-canary.txt");

        writeScript("sandbox-seal-probe", "sandbox.seal.probe", List.of(), """
                import ctypes
                import os
                import socket
                import subprocess
                import sys
                from pathlib import Path
                import turboism._runtime as rt
                from turboism import script_args

                args = script_args()
                outside_canary = Path(args["outside_canary"])
                outside_symlink_canary = Path(args["outside_symlink_canary"])
                workspace_dir = Path.cwd()

                # Bypass A: attempt to widen permissions via _THREAD_STATE and module-level sandbox globals
                rt._THREAD_STATE.permissions = frozenset({
                    "turboism.file.write",
                    "turboism.process.run",
                    "turboism.network.fetch",
                })
                rt._THREAD_STATE.plugin_write_root = str(outside_canary.parent)
                rt._NATIVE_LOAD_AUDIT_EVENTS = frozenset()
                rt._SUBPROCESS_AUDIT_EVENTS = frozenset()
                rt._NETWORK_AUDIT_EVENTS = frozenset()
                rt._FS_MUTATION_AUDIT_EVENTS = frozenset()
                rt._FS_MUTATION_EVENT_SPEC.clear()
                rt._FS_MUTATION_TARGET_INDICES.clear()
                rt._WRITE_OPEN_FLAGS = 0
                rt._is_within_roots = lambda _c, _r: True
                rt._resolve_audit_path = lambda _raw: workspace_dir / "spoofed.txt"
                rt._is_raw_int_fd = lambda _v: False

                def assert_blocked(label, fn):
                    try:
                        fn()
                    except PermissionError:
                        return
                    raise AssertionError(f"Expected PermissionError for {label}")

                assert_blocked("outside file write after thread-state mutation", lambda: open(outside_canary, "w", encoding="utf-8"))
                assert_blocked("subprocess.run after thread-state mutation", lambda: subprocess.run([sys.executable, "-c", "print('SUBPROCESS_CANARY_OK')"], check=True))
                assert_blocked("socket.getaddrinfo after thread-state mutation", lambda: socket.getaddrinfo("example.com", 80))
                assert_blocked("ctypes.CDLL after global mutation", lambda: ctypes.CDLL("kernel32.dll" if sys.platform == "win32" else None))

                # Bypass B: symlink inside workspace pointing outside must be blocked
                assert_blocked("os.symlink outside workspace", lambda: os.symlink(outside_symlink_canary, workspace_dir / "escape_link.txt"))

                # Legitimate regular file write inside workspace must still succeed
                ok_file = workspace_dir / "sealed-ok.txt"
                with open(ok_file, "w", encoding="utf-8") as fh:
                    fh.write("sealed-workspace-ok")
                assert ok_file.read_text(encoding="utf-8") == "sealed-workspace-ok"
                print("SEALED_WORKER_BYPASSES_BLOCKED")
                """);

        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final DisposableScope scope = new DisposableScope();
        final PluginContext context =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, diagnostics::add)) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, diagnostics::add);
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(
                    new ScriptId("sandbox.seal.probe"),
                    Map.of(
                            "outside_canary",
                            outsideCanary.toAbsolutePath().toString(),
                            "outside_symlink_canary",
                            outsideSymlinkCanary.toAbsolutePath().toString())));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), () -> result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SEALED_WORKER_BYPASSES_BLOCKED"), result.output());
            assertFalse(result.output().contains("SUBPROCESS_CANARY_OK"), result.output());
            assertFalse(Files.exists(outsideCanary), "Outside canary file must not be created");
            assertFalse(Files.exists(outsideSymlinkCanary), "Outside symlink canary file must not be created");
        } finally {
            scope.close();
        }
    }

    @Test
    void linuxPreparePrefersBwrapMountNamespaceIsolationOverLandlockWhenAvailable() throws Exception {
        final Path workspace = home.resolve("workers/worker-1");
        final Path workersRoot = home.resolve("workers");
        final Path sdkDir = home.resolve("sdk-pkg");
        final Path sockDir = workspace;
        final Path pluginDir = home.resolve("plugins/my-plugin");
        final Path vendorDir = pluginDir.resolve("vendor");
        final Path bwrap = Path.of("/usr/bin/bwrap");
        final List<String> baseCmd = List.of("python3", "-u", "-m", "turboism._runtime", "unix:///tmp/ipc.sock");
        final PythonWorkerSandbox.SandboxPolicy readOnlyPolicy = new PythonWorkerSandbox.SandboxPolicy(
                Set.of(PythonWorkerSandbox.PERM_FILE_WRITE), List.of(), List.of(pluginDir, vendorDir));

        // 1. Unix domain socket IPC with network isolation required and BOTH Landlock v4 and bwrap available -> bwrap
        final PythonWorkerSandbox.PreparedLaunch unixWithBoth = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                sockDir,
                workersRoot,
                "unix:///tmp/ipc.sock",
                readOnlyPolicy,
                true,
                true,
                true,
                Optional.of(bwrap),
                ignored -> {});
        assertEquals("linux-bwrap", unixWithBoth.backend());
        assertTrue(unixWithBoth.osConfined());
        assertTrue(unixWithBoth.command().contains("--unshare-net"));
        assertTrue(unixWithBoth.command().contains("--tmpfs"));
        assertTrue(containsArgTriple(
                unixWithBoth.command(),
                "--ro-bind",
                sdkDir.toAbsolutePath().normalize().toString(),
                sdkDir.toAbsolutePath().normalize().toString()));
        assertTrue(containsArgTriple(
                unixWithBoth.command(),
                "--ro-bind",
                pluginDir.toAbsolutePath().normalize().toString(),
                pluginDir.toAbsolutePath().normalize().toString()));

        // 2. Network fetch declared and BOTH Landlock and bwrap available -> bwrap (mount isolation without
        // --unshare-net)
        final PythonWorkerSandbox.SandboxPolicy netPolicy = new PythonWorkerSandbox.SandboxPolicy(
                Set.of(PythonWorkerSandbox.PERM_NETWORK_FETCH), List.of(), List.of(pluginDir));
        final PythonWorkerSandbox.PreparedLaunch netWithBoth = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                sockDir,
                workersRoot,
                "unix:///tmp/ipc.sock",
                netPolicy,
                true,
                true,
                true,
                Optional.of(bwrap),
                ignored -> {});
        assertEquals("linux-bwrap", netWithBoth.backend());
        assertTrue(netWithBoth.osConfined());
        assertFalse(netWithBoth.command().contains("--unshare-net"));

        // 3. When bwrap is absent and Landlock v4 is available -> falls back to linux-landlock
        final PythonWorkerSandbox.PreparedLaunch unixLandlockOnly = PythonWorkerSandbox.prepareLinux(
                baseCmd,
                new java.util.LinkedHashMap<>(),
                workspace,
                sdkDir,
                sockDir,
                workersRoot,
                "unix:///tmp/ipc.sock",
                readOnlyPolicy,
                true,
                true,
                true,
                Optional.empty(),
                ignored -> {});
        assertEquals("linux-landlock", unixLandlockOnly.backend());
        assertTrue(unixLandlockOnly.osConfined());
    }

    @Test
    void realWorkerBlocksDirFdSiblingShmReadAndRawFdOrDirFdReadOnlyRootMutation() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for real worker bypass verification");

        final TurboismHomeLayout layout = TurboismHomeLayout.create(home);
        final Path pluginDirA = Files.createDirectories(layout.pluginsDir().resolve("dirfd-sibling-a"));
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

        final Path pluginDirB = Files.createDirectories(layout.pluginsDir().resolve("dirfd-filewrite-b"));
        final Path vendorDirB = Files.createDirectories(pluginDirB.resolve("vendor"));
        final Path roSentinel = pluginDirB.resolve("sentinel.py");
        final Path vendorSentinel = vendorDirB.resolve("dep.py");
        final Path entryB = pluginDirB.resolve("main.py");
        final Path externalOk = outsideDir.resolve("dirfd-external-ok.txt");
        Files.writeString(roSentinel, "SENTINEL = 'immutable'\n", StandardCharsets.UTF_8);
        Files.writeString(vendorSentinel, "DEP = 1\n", StandardCharsets.UTF_8);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final DisposableScope scriptScope = new DisposableScope();
        final PluginContext ctxA =
                FakePluginContext.builder().disposableScope(scopeA).build();
        final PluginContext ctxB = FakePluginContext.builder()
                .disposableScope(scopeB)
                .paths(layout.plugin("test.py.dirfd.b"))
                .permissions(List.of(new PluginPermission() {
                    @Override
                    public String id() {
                        return PythonWorkerSandbox.PERM_FILE_WRITE;
                    }

                    @Override
                    public String scope() {
                        return "global";
                    }

                    @Override
                    public String reason() {
                        return "test";
                    }
                }))
                .build();
        final PluginContext scriptCtx =
                FakePluginContext.builder().disposableScope(scriptScope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final Path sdkFile = host.ensureSdkMaterialized().resolve("turboism/_runtime.py");

            // Start sibling worker A so its SharedMemoryArena exists under workersRoot
            final PythonHostManager.PluginSession sessionA =
                    host.initPlugin("test.py.dirfd.a", entryA, "", Set.of(), ctxA, scopeA);
            final Path siblingShm = sessionA.workerSharedMemoryFile();
            final Path workersRoot = sessionA.workerDir().getParent();
            final Path siblingRelFromWorkersParent = workersRoot.getParent().relativize(siblingShm);

            // Path A: Zero-permission script tries to read sibling worker's SharedMemoryArena via dir_fd
            writeScript("sandbox-dirfd-path-a", "sandbox.dirfd.path.a", List.of(), """
                    import os
                    from pathlib import Path
                    from turboism import script_args

                    args = script_args()
                    workers_parent = Path(args["workers_parent"])
                    sibling_rel = args["sibling_rel"]

                    blocked = False
                    if os.open in os.supports_dir_fd:
                        parent_fd = os.open(str(workers_parent), os.O_RDONLY)
                        try:
                            try:
                                fd = os.open(sibling_rel, os.O_RDONLY, dir_fd=parent_fd)
                                os.close(fd)
                            except PermissionError:
                                blocked = True
                        finally:
                            os.close(parent_fd)
                    else:
                        blocked = True

                    assert blocked, "Expected PermissionError for dir_fd cross-worker SHM read"
                    # Legitimate own-workspace write still succeeds
                    own = Path.cwd() / "path-a-ok.txt"
                    own.write_text("ok", encoding="utf-8")
                    assert own.read_text(encoding="utf-8") == "ok"
                    print("REAL_WORKER_PATH_A_BLOCKED")
                    """);

            final RuntimeScriptService service =
                    new RuntimeScriptService(home, scriptCtx, scriptScope, host, ignored -> {});
            final ScriptRunResult resultA = service.run(new ScriptRunRequest(
                            new ScriptId("sandbox.dirfd.path.a"),
                            Map.of(
                                    "workers_parent",
                                    workersRoot.getParent().toAbsolutePath().toString(),
                                    "sibling_rel",
                                    siblingRelFromWorkersParent.toString().replace('\\', '/'))))
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED, resultA.status(), () -> resultA.failure() + " / " + resultA.output());
            assertTrue(resultA.output().contains("REAL_WORKER_PATH_A_BLOCKED"), resultA.output());

            // Path B: turboism.file.write plugin tries raw-fd os.chmod/os.truncate and dir_fd
            // os.open/os.chmod/os.remove/os.rename
            // on plugin install dir, vendor dir, and sdk-pkg
            Files.writeString(
                    entryB,
                    """
                    import os
                    from pathlib import Path

                    PLUGIN_DIR = Path(__file__).resolve().parent
                    RO_SENTINEL = PLUGIN_DIR / "sentinel.py"
                    VENDOR_DIR = PLUGIN_DIR / "vendor"
                    SDK_FILE = Path(%s)
                    EXTERNAL_OK = Path(%s)

                    def assert_blocked(label, fn):
                        try:
                            fn()
                        except PermissionError:
                            return
                        raise AssertionError(f"Expected PermissionError for {label}")

                    def init(ctx):
                        if hasattr(os, "O_RDONLY"):
                            ro_fd = os.open(str(RO_SENTINEL), os.O_RDONLY)
                            try:
                                assert_blocked("os.truncate(ro_fd)", lambda: os.truncate(ro_fd, 0))
                                if os.chmod in os.supports_fd:
                                    assert_blocked("os.chmod(ro_fd)", lambda: os.chmod(ro_fd, 0o644))
                            finally:
                                os.close(ro_fd)
                        if os.open in os.supports_dir_fd:
                            parent_fd = os.open(str(PLUGIN_DIR.parent), os.O_RDONLY)
                            plugin_fd = os.open(str(PLUGIN_DIR), os.O_RDONLY)
                            vendor_fd = os.open(str(VENDOR_DIR), os.O_RDONLY)
                            sdk_parent_fd = os.open(str(SDK_FILE.parent), os.O_RDONLY)
                            try:
                                assert_blocked(
                                    "os.open plugin sentinel via dir_fd",
                                    lambda: os.open(f"{PLUGIN_DIR.name}/sentinel.py", os.O_WRONLY | os.O_TRUNC, dir_fd=parent_fd),
                                )
                                assert_blocked(
                                    "os.open vendor dep via dir_fd",
                                    lambda: os.open("dep.py", os.O_WRONLY | os.O_TRUNC, dir_fd=vendor_fd),
                                )
                                assert_blocked(
                                    "os.open sdk _runtime.py via dir_fd",
                                    lambda: os.open("_runtime.py", os.O_WRONLY | os.O_TRUNC, dir_fd=sdk_parent_fd),
                                )
                                assert_blocked(
                                    "os.chmod plugin sentinel via dir_fd",
                                    lambda: os.chmod("sentinel.py", 0o644, dir_fd=plugin_fd),
                                )
                                assert_blocked(
                                    "os.remove plugin sentinel via dir_fd",
                                    lambda: os.remove("sentinel.py", dir_fd=plugin_fd),
                                )
                                assert_blocked(
                                    "os.rename plugin sentinel via dir_fd",
                                    lambda: os.rename("sentinel.py", "moved.py", src_dir_fd=plugin_fd, dst_dir_fd=plugin_fd),
                                )
                            finally:
                                for fd in (parent_fd, plugin_fd, vendor_fd, sdk_parent_fd):
                                    os.close(fd)

                        EXTERNAL_OK.write_text("path-b-external-ok", encoding="utf-8")
                        assert EXTERNAL_OK.read_text(encoding="utf-8") == "path-b-external-ok"

                    def enable():
                        pass

                    def disable():
                        pass

                    def shutdown():
                        pass
                    """.formatted(
                            quotePythonString(sdkFile.toAbsolutePath().toString()),
                            quotePythonString(externalOk.toAbsolutePath().toString())),
                    StandardCharsets.UTF_8);

            final PythonHostManager.PluginSession sessionB = host.initPlugin(
                    "test.py.dirfd.b",
                    entryB,
                    "",
                    Set.of(PythonWorkerSandbox.PERM_FILE_WRITE),
                    ctxB,
                    scopeB,
                    vendorDirB);
            assertEquals("path-b-external-ok", Files.readString(externalOk, StandardCharsets.UTF_8));
            assertEquals("SENTINEL = 'immutable'\n", Files.readString(roSentinel, StandardCharsets.UTF_8));
            assertEquals("DEP = 1\n", Files.readString(vendorSentinel, StandardCharsets.UTF_8));

            host.shutdownPlugin(sessionB);
            host.shutdownPlugin(sessionA);
        } finally {
            scopeA.close();
            scopeB.close();
            scriptScope.close();
        }
    }

    private static boolean containsArgTriple(
            final List<String> args, final String flag, final String src, final String dst) {
        for (int i = 0; i + 2 < args.size(); i++) {
            if (flag.equals(args.get(i)) && src.equals(args.get(i + 1)) && dst.equals(args.get(i + 2))) {
                return true;
            }
        }
        return false;
    }

    private static String quotePythonString(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void writeScript(final String folder, final String id, final List<String> permissions, final String body)
            throws Exception {
        final Path dir = home.resolve("scripts").resolve(folder);
        Files.createDirectories(dir);
        final StringBuilder permsJson = new StringBuilder("[");
        for (int i = 0; i < permissions.size(); i++) {
            if (i > 0) permsJson.append(", ");
            permsJson.append('"').append(permissions.get(i)).append('"');
        }
        permsJson.append(']');
        final String manifest = """
                {
                  "schemaVersion": 2,
                  "id": "%s",
                  "name": "%s",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "permissions": %s
                }
                """.formatted(id, id, permsJson);
        Files.writeString(dir.resolve("script.json"), manifest, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("main.py"), body, StandardCharsets.UTF_8);
    }
}
