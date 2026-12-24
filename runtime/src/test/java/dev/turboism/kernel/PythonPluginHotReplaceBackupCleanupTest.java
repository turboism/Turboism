package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.script.host.PythonHostConfiguration;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that {@link PluginHotReloadCoordinator#hotReplace} deletes its temporary
 * {@code .backup-*} directory when {@code hotUnload} fails.
 */
final class PythonPluginHotReplaceBackupCleanupTest {

    @TempDir
    Path temporary;

    @Test
    void hotReplaceDeletesBackupDirectoryWhenHotUnloadFails() throws Exception {
        final String pluginId = "dev.turboism.py.unloadfail";
        final Path home = temporary.resolve("home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path pluginsDir = home.resolve("plugins");
        final Path installedDir = pluginsDir.resolve("custom-python-dir");
        final Path stagingDir = home.resolve("staging");
        final Path stagedDir = stagingDir.resolve("candidate-v2");
        writePythonPlugin(installedDir, pluginId, "1.0.0", "v1");
        writePythonPlugin(stagedDir, pluginId, "2.0.0", "v2");

        final PluginWorkExecutorRegistry work = new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC());
        final RuntimeScheduler scheduler = new RuntimeScheduler(new DefaultWorkBudgetPolicy(), work, ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        final LocalPluginRuntime runtime =
                new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, (id, phase) -> {
                    if (pluginId.equals(id) && "close".equals(phase)) {
                        throw new IllegalStateException("Deliberate close failure during hotReplace");
                    }
                });
        try {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded(pluginId));

            final var result = runtime.hotReloadCoordinator().hotReplace(pluginId, stagedDir, installedDir);
            assertFalse(result.succeeded());
            assertEquals("UNLOAD_FAILED", result.code());
            assertEquals("v1", Files.readString(installedDir.resolve("payload.txt"), StandardCharsets.UTF_8));

            // Verify zero .backup-* directories remain in stagingDir
            try (var entries = Files.list(stagingDir)) {
                final List<String> backups = entries.map(p -> p.getFileName().toString())
                        .filter(name -> name.startsWith(".backup-"))
                        .toList();
                assertTrue(backups.isEmpty(), "Orphaned .backup-* directories found: " + backups);
            }
        } finally {
            runtime.close();
            scheduler.shutdown();
            work.shutdownAll();
        }
    }

    private static void writePythonPlugin(
            final Path dir, final String pluginId, final String version, final String payload) throws IOException {
        Files.createDirectories(dir);
        final String manifest = """
                {
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Unload Fail Test",
                  "version": "%s",
                  "category": "integration",
                  "tags": ["official"],
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "lifecycle": {"hotReload": true},
                  "permissions": [],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(pluginId, version);
        Files.writeString(dir.resolve("plugin.json"), manifest, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("main.py"), "def init(ctx):\n    pass\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("payload.txt"), payload, StandardCharsets.UTF_8);
    }
}
