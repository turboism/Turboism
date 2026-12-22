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
    void auditHookBlocksUnauthorizedFileWriteNetworkAndSubprocessWhilePermittingWorkspaceWrites() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for sandbox verification");

        final Path forbiddenTarget = outsideDir.resolve("escape.txt");
        final Path allowedTarget = config.pythonWorkspaceRoot().resolve("allowed-output.txt");

        writeScript("sandbox-probe", "sandbox.probe", List.of(), """
                import os
                import socket
                import subprocess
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

                with open(allowed, "w", encoding="utf-8") as fh:
                    fh.write("workspace-ok")

                assert blocked_file, "expected outside-workspace write to be blocked"
                assert blocked_net, "expected unauthorized network access to be blocked"
                assert blocked_proc, "expected unauthorized subprocess.Popen to be blocked"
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
    void auditHookPermitsDeclaredFileWritePermission() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled());

        final Path declaredTarget = outsideDir.resolve("declared-ok.txt");
        writeScript("sandbox-declared", "sandbox.declared", List.of("turboism.file.write"), """
                from turboism import script_args
                target = script_args()["target"]
                with open(target, "w", encoding="utf-8") as fh:
                    fh.write("declared-write-ok")
                print("DECLARED_OK")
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
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(
                    new ScriptId("sandbox.declared"),
                    Map.of("target", declaredTarget.toAbsolutePath().toString())));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.SUCCEEDED, result.status(), result.toString());
            assertEquals("declared-write-ok", Files.readString(declaredTarget));
        } finally {
            scope.close();
        }
    }

    @Test
    void macOsSeatbeltProfileRestrictsWritesNetworkAndProcessExec() {
        final Path workspace = home.resolve("python-workspace");
        final Path sdkDir = home.resolve("python-sdk");
        final Path sockDir = home.resolve("python-sock");
        final String profile = PythonWorkerSandbox.buildMacOsSeatbeltProfile(workspace, sdkDir, sockDir);
        assertTrue(profile.contains("(deny file-write*)"));
        assertTrue(profile.contains("(deny network-outbound)"));
        assertTrue(profile.contains("(allow network-outbound (local unix-socket))"));
        assertTrue(profile.contains("(allow file-write* (subpath"));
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
