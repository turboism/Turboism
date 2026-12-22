package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests for Python plugin directory hot-reload, symlink-safe hot-replace,
 * rollback on initialization failure, helper module cache isolation, and kernel crash unloading.
 */
final class PythonPluginHotReloadIntegrationTest {

    private static final String PLUGIN_ID = "dev.example.pyhot";

    @TempDir
    Path temporary;

    @Test
    void hotReloadPythonPluginDirectoryLoadsFreshHelperModuleAndEvictsOldWorker() throws Exception {
        final Path home = temporary.resolve("py-reload-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path stateFile = temporary.resolve("reload-state.txt");
        final Path pidFile = temporary.resolve("reload-pid.txt");
        final Path v1Dir = home.resolve("plugins").resolve("py-hot-v1");
        writePythonPlugin(v1Dir, PLUGIN_ID, "0.1.0", true, "v1-helper", stateFile, pidFile, false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID), "v1 Python plugin must load");
            assertEquals(
                    "v1-helper",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            final long v1Pid = Long.parseLong(
                    Files.readString(pidFile, StandardCharsets.UTF_8).trim());
            assertTrue(ProcessHandle.of(v1Pid).map(ProcessHandle::isAlive).orElse(false));

            final Path v2Dir = temporary.resolve("staged").resolve("py-hot-v2");
            writePythonPlugin(v2Dir, PLUGIN_ID, "0.2.0", true, "v2-helper", stateFile, pidFile, false);

            final var result = coordinator.hotReload(PLUGIN_ID, v2Dir, v1Dir);
            assertTrue(result.succeeded(), "Python plugin hotReload must succeed: " + result.message());
            assertEquals(
                    "v2-helper",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals(
                    "0.2.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());

            final long v2Pid = Long.parseLong(
                    Files.readString(pidFile, StandardCharsets.UTF_8).trim());
            assertNotEquals(v1Pid, v2Pid, "Hot reload must start a fresh dedicated worker process");
            assertFalse(
                    ProcessHandle.of(v1Pid).map(ProcessHandle::isAlive).orElse(false),
                    "Old generation worker process must be terminated on hot reload");
            assertTrue(ProcessHandle.of(v2Pid).map(ProcessHandle::isAlive).orElse(false));
        }
    }

    @Test
    void hotReloadPythonPluginDirectoryRollsBackWhenNewGenerationFailsInit() throws Exception {
        final Path home = temporary.resolve("py-rollback-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path stateFile = temporary.resolve("rollback-state.txt");
        final Path pidFile = temporary.resolve("rollback-pid.txt");
        final Path v1Dir = home.resolve("plugins").resolve("py-rollback-v1");
        writePythonPlugin(v1Dir, PLUGIN_ID, "0.1.0", true, "v1-good", stateFile, pidFile, false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            assertEquals(
                    "v1-good",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());

            final Path brokenV2Dir = temporary.resolve("staged").resolve("py-rollback-v2-broken");
            writePythonPlugin(brokenV2Dir, PLUGIN_ID, "0.2.0", true, "v2-broken", stateFile, pidFile, true);

            final var result = coordinator.hotReload(PLUGIN_ID, brokenV2Dir, v1Dir);
            assertFalse(result.succeeded());
            assertTrue(result.rolledBack(), "Failed Python hotReload must roll back: " + result.message());
            assertTrue(coordinator.isLoaded(PLUGIN_ID), "Previous generation must be loaded after rollback");
            assertEquals(
                    "0.1.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());
            assertEquals(
                    "v1-good",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
        }
    }

    @Test
    void hotReplacePythonPluginDirectorySwapsTreeAndRollsBackOnFailure() throws Exception {
        final Path home = temporary.resolve("py-replace-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path stateFile = temporary.resolve("replace-state.txt");
        final Path pidFile = temporary.resolve("replace-pid.txt");
        final Path installedDir = home.resolve("plugins").resolve("py-replace");
        writePythonPlugin(installedDir, PLUGIN_ID, "0.1.0", true, "v1-installed", stateFile, pidFile, false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            assertEquals(
                    "v1-installed",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());

            // Stage valid v2 directory with an extra nested resource file.
            final Path stagedV2 = temporary.resolve("staging").resolve("py-replace-v2");
            writePythonPlugin(stagedV2, PLUGIN_ID, "0.2.0", true, "v2-replaced", stateFile, pidFile, false);
            Files.createDirectories(stagedV2.resolve("data"));
            Files.writeString(stagedV2.resolve("data/version.txt"), "v2-data", StandardCharsets.UTF_8);

            final var replaceOk = coordinator.hotReplace(PLUGIN_ID, stagedV2, installedDir);
            assertTrue(
                    replaceOk.succeeded(),
                    "hotReplace on Python plugin directory must succeed: " + replaceOk.message());
            assertEquals(
                    "v2-replaced",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals(
                    "0.2.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());
            assertEquals("v2-data", Files.readString(installedDir.resolve("data/version.txt"), StandardCharsets.UTF_8));

            // Stage broken v3 directory and verify hotReplace restores the v2 backup directory on disk and restarts v2.
            final Path stagedBrokenV3 = temporary.resolve("staging").resolve("py-replace-v3-broken");
            writePythonPlugin(stagedBrokenV3, PLUGIN_ID, "0.3.0", true, "v3-broken", stateFile, pidFile, true);

            final var replaceRollback = coordinator.hotReplace(PLUGIN_ID, stagedBrokenV3, installedDir);
            assertFalse(replaceRollback.succeeded());
            assertTrue(
                    replaceRollback.rolledBack(), "Broken v3 hotReplace must roll back: " + replaceRollback.message());
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            assertEquals(
                    "0.2.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());
            assertEquals(
                    "v2-replaced",
                    Files.readString(stateFile, StandardCharsets.UTF_8).trim());
            assertEquals("v2-data", Files.readString(installedDir.resolve("data/version.txt"), StandardCharsets.UTF_8));
        }
    }

    @Test
    void hotReplaceRejectsSymlinkInsideStagedPythonPluginDirectory() throws Exception {
        final Path home = temporary.resolve("py-symlink-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path stateFile = temporary.resolve("symlink-state.txt");
        final Path pidFile = temporary.resolve("symlink-pid.txt");
        final Path installedDir = home.resolve("plugins").resolve("py-symlink");
        writePythonPlugin(installedDir, PLUGIN_ID, "0.1.0", true, "v1-safe", stateFile, pidFile, false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));

            final Path externalSecret = temporary.resolve("outside-secret.txt");
            Files.writeString(externalSecret, "secret", StandardCharsets.UTF_8);
            final Path stagedSymlinkV2 = temporary.resolve("staging").resolve("py-symlink-v2");
            writePythonPlugin(stagedSymlinkV2, PLUGIN_ID, "0.2.0", true, "v2-symlink", stateFile, pidFile, false);
            try {
                Files.createSymbolicLink(stagedSymlinkV2.resolve("escape.txt"), externalSecret);
            } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
                Assumptions.assumeTrue(false, "symbolic links are not creatable on this platform");
            }

            final var rejected = coordinator.hotReplace(PLUGIN_ID, stagedSymlinkV2, installedDir);
            assertFalse(rejected.succeeded());
            assertFalse(rejected.rolledBack());
            assertEquals("HOT_RELOAD_UNSAFE", rejected.code());
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            assertEquals(
                    "0.1.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());
            assertFalse(Files.exists(installedDir.resolve("escape.txt")));
        }
    }

    @Test
    void crashingPythonPluginWorkerUnloadsOnlyCrashedPluginInLocalPluginRuntime() throws Exception {
        final Path home = temporary.resolve("py-crash-runtime-home");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path victimState = temporary.resolve("victim-state.txt");
        final Path victimPidFile = temporary.resolve("victim-pid.txt");
        final Path siblingState = temporary.resolve("sibling-state.txt");
        final Path siblingPidFile = temporary.resolve("sibling-pid.txt");

        final String victimId = "dev.example.pyvictim";
        final String siblingId = "dev.example.pysibling";
        // Victim declares hotReload=false to verify crash unloading still cleans it up.
        writePythonPlugin(
                home.resolve("plugins").resolve("py-victim"),
                victimId,
                "0.1.0",
                false,
                "victim",
                victimState,
                victimPidFile,
                false);
        writePythonPlugin(
                home.resolve("plugins").resolve("py-sibling"),
                siblingId,
                "0.1.0",
                true,
                "sibling",
                siblingState,
                siblingPidFile,
                false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(victimId), "Victim plugin must be loaded");
            assertTrue(coordinator.isLoaded(siblingId), "Sibling plugin must be loaded");

            final long victimPid = Long.parseLong(
                    Files.readString(victimPidFile, StandardCharsets.UTF_8).trim());
            final long siblingPid = Long.parseLong(
                    Files.readString(siblingPidFile, StandardCharsets.UTF_8).trim());
            assertNotEquals(victimPid, siblingPid, "Victim and sibling must run in separate worker processes");

            ProcessHandle.of(victimPid).ifPresent(ProcessHandle::destroyForcibly);

            final long deadline = System.currentTimeMillis() + 10_000L;
            while (coordinator.isLoaded(victimId) && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L);
            }
            assertFalse(coordinator.isLoaded(victimId), "Crashed Python plugin must be unloaded by the kernel");
            assertTrue(coordinator.isLoaded(siblingId), "Sibling Python plugin must remain loaded");
            assertTrue(
                    ProcessHandle.of(siblingPid).map(ProcessHandle::isAlive).orElse(false),
                    "Sibling Python plugin worker must remain alive");
        }
    }

    private LocalPluginRuntime createRuntime(final Path home) throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, (id, phase) -> {});
    }

    private static void writePythonPlugin(
            final Path pluginDir,
            final String pluginId,
            final String version,
            final boolean hotReload,
            final String helperValue,
            final Path stateFile,
            final Path pidFile,
            final boolean failInit)
            throws IOException {
        Files.createDirectories(pluginDir);
        final String manifest = """
                {
                  "schemaVersion": 2,
                  "id": "%s",
                  "name": "Python Hot Reload Test Plugin",
                  "version": "%s",
                  "language": "python",
                  "entry": "main.py",
                  "hotReload": %s,
                  "permissions": [{"id": "turboism.file.write", "scope": "application", "reason": "Write test marker files"}],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(pluginId, version, hotReload);
        Files.writeString(pluginDir.resolve("plugin.json"), manifest, StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("helper.py"),
                "VALUE = " + quotePythonString(helperValue) + "\n",
                StandardCharsets.UTF_8);
        final String mainPy = """
                import os
                from pathlib import Path
                import helper

                def init(ctx):
                    if %s:
                        raise RuntimeError("intentional init failure")
                    Path(%s).write_text(helper.VALUE, encoding="utf-8")
                    Path(%s).write_text(str(os.getpid()), encoding="utf-8")

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(
                        failInit ? "True" : "False",
                        quotePythonString(stateFile.toAbsolutePath().toString()),
                        quotePythonString(pidFile.toAbsolutePath().toString()));
        Files.writeString(pluginDir.resolve("main.py"), mainPy, StandardCharsets.UTF_8);
    }

    private static String quotePythonString(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
