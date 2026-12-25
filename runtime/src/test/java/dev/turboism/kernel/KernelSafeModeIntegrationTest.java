package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KernelSafeModeIntegrationTest {

    @TempDir
    Path temporary;

    @Test
    void sessionSafeModeSkipsThirdPartyPluginsKeepsCoreShellAndDoesNotMutateConfig() throws Exception {
        final Path home = temporary.resolve("session-safe-home");
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        Files.write(pluginsDir.resolve("example.alpha.jar"), minimalPluginJar("example.alpha", "1.0.0"));
        final Path configPath = home.resolve("config.json");
        final String originalConfig = """
                {
                  "format": "turboism.runtime.config",
                  "schemaVersion": 1,
                  "worktreeId": "safe-mode-test",
                  "safeMode": false
                }
                """;
        Files.writeString(configPath, originalConfig);

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 16);
        final HostSession host = new HostSession(Optional::empty);
        final AtomicBoolean shellStarted = new AtomicBoolean(false);
        final AtomicBoolean observedSessionSafeMode = new AtomicBoolean(false);

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    home,
                    scheduler,
                    host.adapterAccess(),
                    log,
                    host.adapterAccess().parameterLifecycle(),
                    null,
                    Locale.ENGLISH,
                    services -> {
                        observedSessionSafeMode.set(services.sessionSafeMode());
                        return new dev.turboism.internal.core.ShellHandle() {
                            @Override
                            public void start(final dev.turboism.sdk.plugin.PluginContext context) {
                                shellStarted.set(true);
                            }

                            @Override
                            public void close() {}
                        };
                    },
                    true);
            try {
                final LocalPluginRuntime.LoadReport report = runtime.loadAll();

                assertTrue(shellStarted.get());
                assertTrue(observedSessionSafeMode.get());
                assertTrue(report.loaded().isEmpty());
                assertTrue(report.failures().isEmpty());
                assertFalse(new RuntimeConfigRepository(home, ignored -> {}).safeMode());
                assertEquals(originalConfig, Files.readString(configPath));
            } finally {
                runtime.close();
            }
        } finally {
            scheduler.shutdown();
            host.close();
        }
    }

    @Test
    void persistedSafeModeSkipsThirdPartyPluginsAndKeepsCoreShellRunning() throws Exception {
        final Path home = temporary.resolve("persisted-safe-home");
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        Files.write(pluginsDir.resolve("example.beta.jar"), minimalPluginJar("example.beta", "1.0.0"));
        Files.writeString(home.resolve("config.json"), """
                {
                  "format": "turboism.runtime.config",
                  "schemaVersion": 1,
                  "worktreeId": "safe-mode-test",
                  "safeMode": true
                }
                """);

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 16);
        final HostSession host = new HostSession(Optional::empty);
        final AtomicBoolean shellStarted = new AtomicBoolean(false);
        final AtomicBoolean observedSessionSafeMode = new AtomicBoolean(true);

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final LocalPluginRuntime runtime = new LocalPluginRuntime(
                    home,
                    scheduler,
                    host.adapterAccess(),
                    log,
                    host.adapterAccess().parameterLifecycle(),
                    null,
                    Locale.ENGLISH,
                    services -> {
                        observedSessionSafeMode.set(services.sessionSafeMode());
                        return new dev.turboism.internal.core.ShellHandle() {
                            @Override
                            public void start(final dev.turboism.sdk.plugin.PluginContext context) {
                                shellStarted.set(true);
                            }

                            @Override
                            public void close() {}
                        };
                    },
                    false);
            try {
                final LocalPluginRuntime.LoadReport report = runtime.loadAll();

                assertTrue(shellStarted.get());
                assertFalse(observedSessionSafeMode.get());
                assertTrue(report.loaded().isEmpty());
                assertTrue(report.failures().isEmpty());
            } finally {
                runtime.close();
            }
        } finally {
            scheduler.shutdown();
            host.close();
        }
    }

    private static byte[] minimalPluginJar(final String id, final String version) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new JarEntry("META-INF/turboism/plugin.json"));
            final String descriptor = """
                    {
                      "id": "%s",
                      "name": "%s",
                      "version": "%s",
                      "description": "Safe Mode test fixture",
                      "turboismApi": ">=0.1.0 <1.0.0",
                      "entrypoint": "example.MissingPlugin"
                    }
                    """.formatted(id, id, version);
            jar.write(descriptor.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return out.toByteArray();
    }
}
