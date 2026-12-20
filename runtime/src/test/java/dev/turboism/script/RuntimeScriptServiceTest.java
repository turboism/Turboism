package dev.turboism.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonHostManager;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimeScriptServiceTest {

    @TempDir
    Path temporary;

    @Test
    void maximumLengthMissingScriptIdReturnsRejectedHandle() throws Exception {
        final ScriptId missing = new ScriptId("s".repeat(128));
        try (PythonHostManager host = new PythonHostManager(disabledConfig(), ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(temporary, unusedContext(), new DisposableScope(), host, ignored -> {});

            assertFalse(service.isAvailable());
            final ScriptRunResult result = service.run(new ScriptRunRequest(missing, Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(1, TimeUnit.SECONDS);

            assertEquals(ScriptRunStatus.REJECTED, result.status());
            assertTrue(result.failure().isPresent());
            assertEquals("SCRIPT_NOT_FOUND", result.failure().orElseThrow().code());
            assertTrue(result.executionId().value().length() <= 128);
        }
    }

    @Test
    void sourceChangedAfterDiscoveryReturnsRejectedHandle() throws Exception {
        final Path root = temporary.resolve("scripts/source-change");
        Files.createDirectories(root);
        Files.writeString(root.resolve("main.py"), "print('before')");
        Files.writeString(root.resolve("script.json"), """
            {
              "schemaVersion": 2,
              "id": "source.change",
              "name": "Source change",
              "version": "1.0.0",
              "language": "py",
              "entry": "main.py",
              "permissions": []
            }
            """);
        try (PythonHostManager host = new PythonHostManager(disabledConfig(), ignored -> {})) {
            final Path source = root.resolve("main.py");
            final ScriptRegistry registry = new ScriptRegistry(temporary, ignored -> {});
            final ScriptRegistry.InstalledScript installed =
                    registry.find(new ScriptId("source.change")).orElseThrow();
            Files.writeString(source, "print('after and changed')");
            final ScriptRegistry stableRegistry = new ScriptRegistry(temporary, ignored -> {}) {
                @Override
                Optional<InstalledScript> find(final ScriptId id) {
                    return id.equals(installed.descriptor().id()) ? Optional.of(installed) : Optional.empty();
                }
            };
            final RuntimeScriptService service = new RuntimeScriptService(
                    stableRegistry, unusedContext(), new DisposableScope(), host, ignored -> {});
            final ScriptRunResult result = service.run(new ScriptRunRequest(new ScriptId("source.change"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(1, TimeUnit.SECONDS);

            assertEquals(ScriptRunStatus.REJECTED, result.status());
            assertEquals("SCRIPT_SOURCE_INVALID", result.failure().orElseThrow().code());
        }
    }

    private PythonHostConfiguration disabledConfig() {
        return new PythonHostConfiguration(
                false,
                Optional.empty(),
                Optional.empty(),
                temporary.resolve("state/runtime/python"),
                Duration.ofSeconds(2));
    }

    private static PluginContext unusedContext() {
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, arguments) -> {
                    throw new AssertionError("Plugin context should not be used: " + method.getName());
                });
    }
}
