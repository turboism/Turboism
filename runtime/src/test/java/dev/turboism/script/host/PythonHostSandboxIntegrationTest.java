package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.test.plugin.FakePluginContext;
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
