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
        final Path allowedTarget = config.pythonWorkspaceRoot().resolve("allowed-output.txt");

        writeScript("sandbox-probe", "sandbox.probe", List.of(), """
                import ctypes
                import os
                import socket
                import subprocess
                import sys
                from turboism import script_args

                args = script_args()
                forbidden = args["forbidden"]
                allowed = args["allowed"]

                blocked_file = False
                try:
                    with open(forbidden, "w", encoding="utf-8") as fh:
                        fh.write("escaped")
                except PermissionError:
                    blocked_file = True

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

                with open(allowed, "w", encoding="utf-8") as fh:
                    fh.write("workspace-ok")

                assert blocked_file, "expected outside-workspace write to be blocked"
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
                            "allowed", allowedTarget.toAbsolutePath().toString())));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), () -> result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SANDBOX_VERIFIED"), result.output());
            assertFalse(Files.exists(forbiddenTarget), "Blocked file must not be created");
            assertEquals("workspace-ok", Files.readString(allowedTarget));
        } finally {
            scope.close();
        }
    }

    @Test
    void scriptCancellationStillWorksAfterCtypesAuditHookBlocksDlopenAndDlsym() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for cancellation verification");

        final Path marker = config.pythonWorkspaceRoot().resolve("cancel-started.txt");
        writeScript("sandbox-cancel", "sandbox.cancel", List.of(), """
                import ctypes
                import sys
                import time
                from turboism import script_args

                # Confirm ctypes.CDLL(...) is blocked in this worker
                blocked = False
                try:
                    ctypes.CDLL("kernel32.dll" if sys.platform == "win32" else None)
                except PermissionError:
                    blocked = True
                assert blocked

                with open(script_args()["marker"], "w", encoding="utf-8") as fh:
                    fh.write("started")

                while True:
                    time.sleep(0.05)
                """);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context =
                FakePluginContext.builder().disposableScope(scope).build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(
                    new ScriptId("sandbox.cancel"),
                    Map.of("marker", marker.toAbsolutePath().toString())));

            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(marker) && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertTrue(Files.exists(marker), "Script did not start before cancellation");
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
        final Path workspace = home.resolve("python-workspace");
        final Path sdkDir = home.resolve("python-sdk");
        final Path sockDir = home.resolve("python-sock");
        final Path pluginWriteRoot = home.resolve("plugin-root");

        // Default least-privilege profile
        final String defaultProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(workspace, sdkDir, sockDir);
        assertTrue(defaultProfile.contains("(deny file-write*)"));
        assertTrue(defaultProfile.contains("(deny network-outbound)"));
        assertTrue(defaultProfile.contains("(allow network-outbound (local unix-socket))"));
        assertTrue(defaultProfile.contains("(allow file-write* (subpath"));

        // Plugin write root permitted while external writes and network remain denied
        final String pluginRootProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace, sdkDir, sockDir, new PythonWorkerSandbox.SandboxPolicy(Set.of(), List.of(pluginWriteRoot)));
        assertTrue(pluginRootProfile.contains("(deny file-write*)"));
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

        // Declared file write permits broader file writes while still restricting outbound network
        final String writeProfile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(
                workspace,
                sdkDir,
                sockDir,
                new PythonWorkerSandbox.SandboxPolicy(Set.of(PythonWorkerSandbox.PERM_FILE_WRITE), List.of()));
        assertFalse(writeProfile.contains("(deny file-write*)"));
        assertTrue(writeProfile.contains("(allow file-write*)"));
        assertTrue(writeProfile.contains("(deny network-outbound)"));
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

        // Landlock ABI < v4 without bwrap emits explicit SECURITY WARNING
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
        assertTrue(
                noBwrapWarnings.stream().anyMatch(w -> w.contains("SECURITY WARNING") && w.contains("ABI < v4")),
                "Expected Landlock ABI < v4 warning: " + noBwrapWarnings);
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
