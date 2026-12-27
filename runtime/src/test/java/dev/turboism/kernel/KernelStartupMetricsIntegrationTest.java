package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.internal.core.CorePluginManagement;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies startup timing telemetry flows from kernel load to summaries, LoadReport, and PluginManagement. */
class KernelStartupMetricsIntegrationTest {

    @TempDir
    Path temporary;

    @Test
    void loadAllPopulatesPluginLoadProfilesStartupSummaryAndPreservesUnreloadedMetricsOnHotReload() throws Exception {
        final Path home = temporary.resolve("metrics-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path alphaJar = plugins.resolve("dev.example.alpha.jar");
        final Path betaJar = plugins.resolve("dev.example.beta.jar");
        writeJar(alphaJar, "dev.example.alpha", "1.0.0", true, """
                package dev.example.alpha;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        writeJar(betaJar, "dev.example.beta", "1.0.0", true, """
                package dev.example.beta;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            final LocalPluginRuntime.LoadReport report = runtime.loadAll();
            assertEquals(2, report.loaded().size());
            assertTrue(report.startupSummary().isPresent(), "LoadReport must carry StartupWindowSummary");
            final LocalPluginRuntime.StartupWindowSummary windowSummary =
                    report.startupSummary().orElseThrow();
            assertTrue(windowSummary.loadWindowMillis() >= 0L);
            assertTrue(windowSummary.workerBusyMillis() >= 0L);
            assertTrue(windowSummary.edtWaitMillis() >= 0L);

            for (final LocalPluginRuntime.LoadedPluginSummary summary : report.loaded()) {
                assertTrue(summary.loadProfile().isPresent(), "LoadedPluginSummary must carry LoadProfile");
                final LocalPluginRuntime.LoadProfile profile =
                        summary.loadProfile().orElseThrow();
                assertTrue(profile.loadMillis() >= 0L);
                assertTrue(profile.edtCalls() >= 0L);
                assertTrue(profile.edtWaitMillis() >= 0L);
                assertTrue(profile.phaseTimeline().contains("queue="));
                assertTrue(profile.phaseTimeline().contains("commit="));
            }

            final CorePluginManagement management = runtime.pluginManagement();
            assertTrue(management.startupSummary().isPresent(), "CorePluginManagement must expose startupSummary");
            final CorePluginManagement.StartupSummary exposedSummary =
                    management.startupSummary().orElseThrow();
            assertEquals(windowSummary.loadWindowMillis(), exposedSummary.loadWindowMillis());
            assertEquals(windowSummary.workerBusyMillis(), exposedSummary.workerBusyMillis());
            assertEquals(windowSummary.edtWaitMillis(), exposedSummary.edtWaitMillis());

            final CorePluginManagement.PluginInfo coreInfo = management.plugins().stream()
                    .filter(CorePluginManagement.PluginInfo::core)
                    .findFirst()
                    .orElseThrow();
            assertTrue(coreInfo.startupMetrics().isEmpty(), "Core plugin row must have empty startupMetrics");

            final CorePluginManagement.PluginInfo alphaBefore = management.plugins().stream()
                    .filter(p -> "dev.example.alpha".equals(p.id()))
                    .findFirst()
                    .orElseThrow();
            final CorePluginManagement.PluginInfo betaBefore = management.plugins().stream()
                    .filter(p -> "dev.example.beta".equals(p.id()))
                    .findFirst()
                    .orElseThrow();
            assertTrue(alphaBefore.startupMetrics().isPresent());
            assertTrue(betaBefore.startupMetrics().isPresent());

            // Hot-reload alpha only: beta's original startup metrics must stay intact, alpha gets fresh metrics.
            final Path alphaV2 = temporary.resolve("alpha-v2.jar");
            writeJar(alphaV2, "dev.example.alpha", "1.1.0", true, """
                    package dev.example.alpha;
                    import dev.turboism.sdk.plugin.*;
                    public final class TestEntrypoint implements TurboismPlugin {}
                    """);
            final var reloadResult = runtime.hotReloadCoordinator().hotReload("dev.example.alpha", alphaV2, alphaJar);
            assertTrue(reloadResult.succeeded(), "hotReload must succeed: " + reloadResult.message());

            final CorePluginManagement.PluginInfo alphaAfter = management.plugins().stream()
                    .filter(p -> "dev.example.alpha".equals(p.id()))
                    .findFirst()
                    .orElseThrow();
            final CorePluginManagement.PluginInfo betaAfter = management.plugins().stream()
                    .filter(p -> "dev.example.beta".equals(p.id()))
                    .findFirst()
                    .orElseThrow();
            assertEquals("1.1.0", alphaAfter.version());
            assertTrue(alphaAfter.startupMetrics().isPresent());
            assertFalse(
                    alphaAfter.startupMetrics().orElseThrow().phaseTimeline().isBlank());
            assertEquals(betaBefore.startupMetrics(), betaAfter.startupMetrics());
        }
    }

    private LocalPluginRuntime createRuntime(final Path home) throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(java.util.Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, (pluginId, phase) -> {});
    }

    private void writeJar(
            final Path jarPath,
            final String pluginId,
            final String version,
            final boolean hotReload,
            final String source)
            throws IOException {
        final Path work = Files.createTempDirectory(temporary, "compile-metrics-");
        final Path src = work.resolve("src");
        final Path out = work.resolve("out");
        final String pkg = pluginId.replace('.', '/');
        final Path javaFile = src.resolve(pkg + "/TestEntrypoint.java");
        Files.createDirectories(javaFile.getParent());
        Files.createDirectories(out);
        Files.writeString(javaFile, source, StandardCharsets.UTF_8);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        final int rc = compiler.run(
                null,
                null,
                stderr,
                "-classpath",
                System.getProperty("java.class.path"),
                "-d",
                out.toString(),
                javaFile.toString());
        assertEquals(0, rc, "compile failed: " + stderr.toString(StandardCharsets.UTF_8));

        final String manifest = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "%s",
                  "version": "%s",
                  "description": "Startup metrics test plugin",
                  "entrypoints": ["%s.TestEntrypoint"],
                  "turboismApi": "[0.67.0,1.0.0)",
                  "authors": [{"name": "Test"}],
                  "license": "Test",
                  "website": "https://turboism.dev",
                  "resources": [],
                  "i18n": {"baseName": "META-INF/turboism/i18n/messages", "locales": []},
                  "dependencies": [],
                  "permissions": [],
                  "capabilities": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "lifecycle": {"hotReload": %s},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """.formatted(pluginId, pluginId, version, pluginId, hotReload);

        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            jar.putNextEntry(new JarEntry("META-INF/turboism/plugin.json"));
            jar.write(manifest.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("META-INF/turboism/i18n/messages.properties"));
            jar.closeEntry();
            try (var files = Files.walk(out)) {
                for (final Path file : files.filter(Files::isRegularFile).toList()) {
                    final String rel = out.relativize(file).toString().replace('\\', '/');
                    jar.putNextEntry(new JarEntry(rel));
                    jar.write(Files.readAllBytes(file));
                    jar.closeEntry();
                }
            }
        }
    }
}
