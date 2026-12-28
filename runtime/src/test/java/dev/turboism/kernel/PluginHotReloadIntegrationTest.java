package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.plugin.PluginContext;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests for plugin hot lifecycle:
 * - Load, unload, and reload generation cycle with classloader close;
 * - Stale-reference fencing after hot reload;
 * - Rollback to the previous generation on reload failure;
 * - Gating a hook-contributing plugin to restart-required;
 * - Handling Windows-style file locks via fallback to staging.
 */
class PluginHotReloadIntegrationTest {

    private static final String PLUGIN_ID = "dev.example.hotreloadable";
    private static final String PROP_ACTIVE_VERSION = "dev.turboism.test.active.version";

    @TempDir
    Path temporary;

    @Test
    void hotReloadCycleUnloadsOldGenerationAndClosesClassLoader() throws Exception {
        final Path home = temporary.resolve("hot-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    public static PluginContext LAST_CONTEXT;
                    @Override public void init(PluginContext context) {
                        LAST_CONTEXT = context;
                        System.setProperty("dev.turboism.test.active.version", "0.1.0");
                    }
                }
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            assertEquals("0.1.0", System.getProperty(PROP_ACTIVE_VERSION));
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));

            final LocalPluginRuntime.LoadedPlugin v1Loaded =
                    coordinator.findLoaded(PLUGIN_ID).orElseThrow();
            final URLClassLoader v1ClassLoader = v1Loaded.classLoader();

            // Prepare replacement v2 JAR
            final Path v2Jar = temporary.resolve("v2-replacement.jar");
            writeJar(v2Jar, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        System.setProperty("dev.turboism.test.active.version", "0.2.0");
                    }
                }
                """);

            // Execute hot reload
            final var result = coordinator.hotReload(PLUGIN_ID, v2Jar, v1Jar);
            assertTrue(result.succeeded(), "hot reload must succeed: " + result.message());
            assertEquals("0.2.0", System.getProperty(PROP_ACTIVE_VERSION));

            // Prove old generation was unloaded and classloader closed
            assertEquals(
                    dev.turboism.core.lifecycle.PluginLifecycleState.UNLOADED,
                    v1Loaded.runtime().state());
            assertFalse(runtime.loadedPlugins().stream()
                    .anyMatch(p -> p.id().equals(PLUGIN_ID) && "0.1.0".equals(p.version())));
            // Jar file handle released: file can be deleted or replaced cleanly
            Files.delete(v1Jar);
            assertFalse(Files.exists(v1Jar));

            final LocalPluginRuntime.LoadedPlugin v2Loaded =
                    coordinator.findLoaded(PLUGIN_ID).orElseThrow();
            assertNotNull(v2Loaded);
            assertEquals("0.2.0", v2Loaded.runtime().descriptor().version());
        }
    }

    @Test
    void installedJarCanBeReplacedWhileItsGenerationIsLoaded() throws Exception {
        final Path home = temporary.resolve("installed-home");
        final Path installed = home.resolve("plugins/" + PLUGIN_ID + ".jar");
        writeJar(installed, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final Path replacement = temporary.resolve("installed-v2.jar");
        writeJar(replacement, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final var result = runtime.hotReloadCoordinator().hotReplace(PLUGIN_ID, replacement, installed);
            assertTrue(result.succeeded(), result.toString());
            assertEquals(
                    "0.2.0",
                    runtime.loadedPlugins().stream()
                            .filter(plugin -> PLUGIN_ID.equals(plugin.id()))
                            .findFirst()
                            .orElseThrow()
                            .version());
        }
    }

    @Test
    void failedInstalledReplacementRestoresBytesBeforeReloadingPreviousGeneration() throws Exception {
        final Path home = temporary.resolve("installed-rollback-home");
        final Path installed = home.resolve("plugins/" + PLUGIN_ID + ".jar");
        writeJar(installed, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final byte[] original = Files.readAllBytes(installed);
        final Path replacement = temporary.resolve("installed-broken.jar");
        writeJar(replacement, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    public void init(PluginContext context) { throw new IllegalStateException("broken update"); }
                }
                """);
        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final var result = runtime.hotReloadCoordinator().hotReplace(PLUGIN_ID, replacement, installed);
            assertTrue(result.rolledBack(), result.toString());
            org.junit.jupiter.api.Assertions.assertArrayEquals(original, Files.readAllBytes(installed));
            final var restored =
                    runtime.hotReloadCoordinator().findLoaded(PLUGIN_ID).orElseThrow();
            assertEquals(installed, restored.jar());
            assertEquals("0.1.0", restored.runtime().descriptor().version());
            try (var files = Files.list(temporary)) {
                assertFalse(
                        files.anyMatch(file -> file.getFileName().toString().startsWith(".backup-")),
                        "Rollback must release and delete the backup, including on Windows");
            }
        }
    }

    @Test
    void staleReferenceFencedAfterHotReload() throws Exception {
        final Path home = temporary.resolve("fence-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    public static PluginContext LAST_CONTEXT;
                    @Override public void init(PluginContext context) {
                        LAST_CONTEXT = context;
                    }
                }
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final LocalPluginRuntime.LoadedPlugin v1Loaded =
                    runtime.hotReloadCoordinator().findLoaded(PLUGIN_ID).orElseThrow();
            final Class<?> v1Class = v1Loaded.classLoader().loadClass("dev.example.hotreloadable.TestEntrypoint");
            final PluginContext staleContext =
                    (PluginContext) v1Class.getField("LAST_CONTEXT").get(null);
            assertNotNull(staleContext);

            // Access works before reload
            assertNotNull(staleContext.paths().dataDir());

            final Path v2Jar = temporary.resolve("v2.jar");
            writeJar(v2Jar, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

            final var result = runtime.hotReloadCoordinator().hotReload(PLUGIN_ID, v2Jar, v1Jar);
            assertTrue(result.succeeded());

            // Stale context calls are strictly fenced by PluginGenerationGuard
            final IllegalStateException failure = assertThrows(
                    IllegalStateException.class, () -> staleContext.paths().dataDir());
            assertTrue(
                    failure.getMessage().contains("closed"), "Expected closed message, got: " + failure.getMessage());
        }
    }

    @Test
    void failureRollsBackToPreviousGeneration() throws Exception {
        final Path home = temporary.resolve("rollback-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        System.setProperty("dev.turboism.test.active.version", "0.1.0");
                    }
                }
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            assertEquals("0.1.0", System.getProperty(PROP_ACTIVE_VERSION));

            // Broken v2 JAR that fails during init
            final Path brokenJar = temporary.resolve("v2-broken.jar");
            writeJar(brokenJar, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        throw new RuntimeException("Deliberate failure in v2 init");
                    }
                }
                """);

            final var reloadResult = runtime.hotReloadCoordinator().hotReload(PLUGIN_ID, brokenJar, v1Jar);
            assertTrue(reloadResult.rolledBack(), "Should report rolledBack on failure: " + reloadResult.message());

            // Prove previous generation is active
            final LocalPluginRuntime.LoadedPlugin rolledBackLoaded =
                    runtime.hotReloadCoordinator().findLoaded(PLUGIN_ID).orElseThrow();
            assertEquals("0.1.0", rolledBackLoaded.runtime().descriptor().version());
            assertEquals("0.1.0", System.getProperty(PROP_ACTIVE_VERSION));
        }
    }

    /**
     * A rollback whose reload of the previous generation fails must report a failure. The old
     * code discarded the {@code loader.load} result and answered {@code rolledBack} anyway, which
     * told the caller a plugin was running again when nothing was.
     */
    @Test
    void rollbackLoadFailureReportsFailureInsteadOfRolledBack() throws Exception {
        final Path home = temporary.resolve("rollback-load-failure-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded(PLUGIN_ID));

            final Path brokenReplacement = temporary.resolve("v2-broken-again.jar");
            writeJar(brokenReplacement, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        throw new RuntimeException("Deliberate replacement failure");
                    }
                }
                """);
            final Path brokenRollback = temporary.resolve("rollback-broken.jar");
            writeJar(brokenRollback, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        throw new RuntimeException("Deliberate rollback failure");
                    }
                }
                """);

            final var result = runtime.hotReloadCoordinator().hotReload(PLUGIN_ID, brokenReplacement, brokenRollback);

            assertFalse(result.succeeded(), "a failed rollback is not a success");
            assertFalse(result.rolledBack(), "nothing was restored, so the result must not claim a rollback");
            assertEquals("ROLLBACK_FAILED", result.code());
            assertFalse(
                    runtime.hotReloadCoordinator().isLoaded(PLUGIN_ID),
                    "no generation is live after a failed rollback");
        }
    }

    /** An unreadable rollback candidate must fail the reload instead of reporting a rollback. */
    @Test
    void unreadableRollbackCandidateReportsFailureInsteadOfRolledBack() throws Exception {
        final Path home = temporary.resolve("rollback-candidate-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();

            final Path brokenReplacement = temporary.resolve("v2-broken-candidate.jar");
            writeJar(brokenReplacement, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        throw new RuntimeException("Deliberate replacement failure");
                    }
                }
                """);
            final Path unreadableRollback = temporary.resolve("rollback-without-descriptor.jar");
            writeJarWithoutPluginDescriptor(unreadableRollback);

            final var result =
                    runtime.hotReloadCoordinator().hotReload(PLUGIN_ID, brokenReplacement, unreadableRollback);

            assertFalse(result.succeeded());
            assertFalse(result.rolledBack(), "an unreadable candidate cannot roll anything back");
            assertEquals("ROLLBACK_FAILED", result.code());
        }
    }

    /**
     * A failed unload hands the fenced generation to the shutdown retention watcher. The reload
     * reports {@code UNLOAD_FAILED}, the generation leaves the live list, and a later runtime close
     * does not close it a second time.
     */
    @Test
    void failedUnloadDuringReloadLeavesTheGenerationToRetentionAndClosesItOnce() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger closes = new java.util.concurrent.atomic.AtomicInteger();
        final Path home = temporary.resolve("unload-failure-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path v1Jar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(v1Jar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final Path v2Jar = temporary.resolve("v2-unload-failure.jar");
        writeJar(v2Jar, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        final LocalPluginRuntime runtime = createRuntime(home, (pluginId, phase) -> {
            if (PLUGIN_ID.equals(pluginId) && "close".equals(phase)) {
                closes.incrementAndGet();
                throw new IllegalStateException("Deliberate close failure");
            }
        });
        try {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded(PLUGIN_ID));

            final var result = runtime.hotReloadCoordinator().hotReload(PLUGIN_ID, v2Jar, v1Jar);

            assertFalse(result.succeeded());
            assertEquals("UNLOAD_FAILED", result.code());
            assertFalse(
                    runtime.hotReloadCoordinator().isLoaded(PLUGIN_ID),
                    "the retained generation must not stay registered as live");
            assertEquals(1, closes.get(), "the failed unload ran the close once");
        } finally {
            runtime.close();
        }
        assertEquals(1, closes.get(), "the runtime close must not close the retained generation again");
    }

    /** {@code hotUnload} follows the same ownership rule as the reload path. */
    @Test
    void failedHotUnloadDoesNotReturnTheGenerationToTheLiveList() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger closes = new java.util.concurrent.atomic.AtomicInteger();
        final Path home = temporary.resolve("hot-unload-failure-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);
        writeJar(plugins.resolve(PLUGIN_ID + ".jar"), PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        final LocalPluginRuntime runtime = createRuntime(home, (pluginId, phase) -> {
            if (PLUGIN_ID.equals(pluginId) && "close".equals(phase)) {
                closes.incrementAndGet();
                throw new IllegalStateException("Deliberate close failure");
            }
        });
        try {
            runtime.loadAll();

            final var result = runtime.hotReloadCoordinator().hotUnload(PLUGIN_ID);

            assertEquals("UNLOAD_FAILED", result.code());
            assertFalse(runtime.hotReloadCoordinator().isLoaded(PLUGIN_ID));
            assertEquals(1, closes.get());
        } finally {
            runtime.close();
        }
        assertEquals(1, closes.get(), "the runtime close must not close the retained generation again");
    }

    @Test
    void hookContributingPluginForcedToRestartRequired() throws Exception {
        final Path home = temporary.resolve("hook-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        final Path hookJar = plugins.resolve("dev.example.hookplugin.jar");
        writeJar(
                hookJar,
                "dev.example.hookplugin",
                "0.1.0",
                true,
                true, // contains META-INF/turboism/hooks
                """
                package dev.example.hookplugin;
                import dev.turboism.sdk.plugin.*;
                public final class HookEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();

            // isHotReloadSafe must reject because of META-INF/turboism/hooks
            assertFalse(coordinator.isHotReloadSafe(hookJar), "Hook contributing JAR must NOT be hot reload safe");

            final var loadResult = coordinator.hotLoad(hookJar);
            assertFalse(loadResult.succeeded(), "Hot load must fail closed for hook plugin");
            assertEquals("HOT_RELOAD_UNSAFE", loadResult.code());
        }
    }

    @Test
    void hotLoadedDependentReceivesReplayedPreviewEventsFromAlreadyRunningProvider() throws Exception {
        final String replayProp = "dev.turboism.test.hotload.replayed.id";
        System.clearProperty(replayProp);
        try {
            final Path home = temporary.resolve("hot-replay-home");
            final Path plugins = home.resolve("plugins");
            Files.createDirectories(plugins);

            final String providerId = "dev.example.previewprovider";
            final Path providerJar = plugins.resolve(providerId + ".jar");
            final String providerDescriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 4,
                  "id": "%s",
                  "name": "Preview Provider",
                  "version": "0.1.0",
                  "description": "Test",
                  "entrypoints": ["dev.example.previewprovider.TestEntrypoint"],
                  "turboismApi": "[0.70.0,)",
                  "authors": [{"name": "Test"}],
                  "license": "Test",
                  "website": "https://turboism.dev",
                  "resources": [],
                  "i18n": {"baseName": "META-INF/turboism/i18n/messages", "locales": []},
                  "eventExports": [{
                    "id": "thumbnail.captured",
                    "contractVersion": "1.0.0",
                    "eventType": "dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent"
                  }],
                  "dependencies": [],
                  "permissions": [
                    {"id": "turboism.ui.recent-preview.contribute", "scope": "application", "reason": "Test"},
                    {"id": "turboism.event.publish", "scope": "application", "reason": "Test"}
                  ],
                  "capabilities": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "lifecycle": {"hotReload": true},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """.formatted(providerId);
            writeJarWithDescriptor(providerJar, providerId, providerDescriptor, """
                    package dev.example.previewprovider;
                    import dev.turboism.sdk.cubism.recentfile.RecentFileId;
                    import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
                    import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
                    import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
                    import dev.turboism.sdk.plugin.*;
                    import java.util.Base64;
                    import java.util.concurrent.CompletableFuture;
                    public final class TestEntrypoint implements TurboismPlugin {
                        private static final byte[] PNG = Base64.getDecoder()
                                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
                        private PluginContext context;
                        @Override public void init(PluginContext context) {
                            this.context = context;
                        }
                        @Override public void enable() {
                            RecentPreviewCacheService cache = context.services().require(RecentPreviewCacheService.class);
                            context.disposableScope().register(cache.provide(
                                    id -> CompletableFuture.completedStage(false),
                                    () -> {
                                        context.eventBus().publish(new RecentPreviewCapturedEvent(
                                                new RecentFileId("model-1"),
                                                "Model.cmo3",
                                                new ScreenshotImage(1, 1, PNG)));
                                        return CompletableFuture.completedStage(null);
                                    }));
                        }
                    }
                    """);

            final String consumerId = "dev.example.previewconsumer";
            final Path consumerJar = temporary.resolve(consumerId + ".jar");
            final String consumerDescriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 4,
                  "id": "%s",
                  "name": "Preview Consumer",
                  "version": "0.1.0",
                  "description": "Test",
                  "entrypoints": ["dev.example.previewconsumer.TestEntrypoint"],
                  "turboismApi": "[0.70.0,)",
                  "authors": [{"name": "Test"}],
                  "license": "Test",
                  "website": "https://turboism.dev",
                  "resources": [],
                  "i18n": {"baseName": "META-INF/turboism/i18n/messages", "locales": []},
                  "eventImports": [{
                    "provider": "dev.example.previewprovider",
                    "eventId": "thumbnail.captured",
                    "contractVersion": "[1.0.0,2.0.0)",
                    "eventType": "dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent",
                    "required": true
                  }],
                  "dependencies": [{
                    "id": "dev.example.previewprovider",
                    "version": "[0.1.0,1.0.0)",
                    "type": "required",
                    "ordering": "after"
                  }],
                  "permissions": [
                    {"id": "turboism.event.subscribe", "scope": "application", "reason": "Test"},
                    {"id": "turboism.ui.recent-preview.manage", "scope": "application", "reason": "Test"}
                  ],
                  "capabilities": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "lifecycle": {"hotReload": true},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """.formatted(consumerId);
            writeJarWithDescriptor(consumerJar, consumerId, consumerDescriptor, """
                    package dev.example.previewconsumer;
                    import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
                    import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
                    import dev.turboism.sdk.event.SubscribeEvent;
                    import dev.turboism.sdk.plugin.*;
                    public final class TestEntrypoint implements TurboismPlugin {
                        private PluginContext context;
                        @Override public void init(PluginContext context) {
                            this.context = context;
                        }
                        @Override public void enable() {
                            context.services().require(RecentPreviewCacheService.class).requestReplay();
                        }
                        @SubscribeEvent
                        public void onPreview(RecentPreviewCapturedEvent event) {
                            System.setProperty("dev.turboism.test.hotload.replayed.id", event.id().value());
                        }
                    }
                    """);

            try (LocalPluginRuntime runtime = createRuntime(home)) {
                runtime.loadAll();
                assertTrue(runtime.hotReloadCoordinator().isLoaded(providerId));
                final Path installedConsumer = plugins.resolve(consumerId + ".jar");
                Files.copy(consumerJar, installedConsumer);
                final var result = runtime.hotReloadCoordinator().hotLoad(installedConsumer);
                assertTrue(result.succeeded(), "hot load must succeed: " + result.message());

                final long deadline = System.nanoTime() + 5_000_000_000L;
                while (!"model-1".equals(System.getProperty(replayProp)) && System.nanoTime() < deadline) {
                    Thread.yield();
                }
                assertEquals("model-1", System.getProperty(replayProp));
            }
        } finally {
            System.clearProperty(replayProp);
        }
    }

    @Test
    void hotUnloadRejectsActiveGenerationThatIsNotHotReloadable() throws Exception {
        final Path home = temporary.resolve("unsafe-unload-home");
        final Path installed = home.resolve("plugins/" + PLUGIN_ID + ".jar");
        writeJar(installed, PLUGIN_ID, "0.1.0", false, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));

            final var result = coordinator.hotUnload(PLUGIN_ID);

            assertFalse(result.succeeded());
            assertEquals("ACTIVE_GENERATION_UNSAFE", result.code());
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            assertEquals(
                    dev.turboism.core.lifecycle.PluginLifecycleState.ENABLED,
                    coordinator.findLoaded(PLUGIN_ID).orElseThrow().runtime().state());
        }
    }

    @Test
    void hotLoadRejectsRequiredDependencyVersionMismatch() throws Exception {
        final Path home = temporary.resolve("version-mismatch-home");
        final String providerId = "dev.example.provider";
        final String consumerId = "dev.example.consumer";
        writeJar(home.resolve("plugins/" + providerId + ".jar"), providerId, "0.1.0", true, false, """
                package dev.example.provider;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final Path consumerJar = temporary.resolve("consumer.jar");
        final String descriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Consumer",
                  "version": "0.1.0",
                  "description": "Test",
                  "entrypoints": ["dev.example.consumer.TestEntrypoint"],
                  "turboismApi": "[0.67.0,1.0.0)",
                  "authors": [{"name": "Test"}],
                  "license": "Test",
                  "website": "https://turboism.dev",
                  "resources": [],
                  "i18n": {"baseName": "META-INF/turboism/i18n/messages", "locales": []},
                  "dependencies": [{
                    "id": "%s",
                    "version": "[0.2.0,1.0.0)",
                    "type": "required",
                    "ordering": "after"
                  }],
                  "permissions": [],
                  "capabilities": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "lifecycle": {"hotReload": true},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """.formatted(consumerId, providerId);
        writeJarWithDescriptor(consumerJar, consumerId, descriptor, """
                package dev.example.consumer;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(providerId));

            final var result = coordinator.hotLoad(consumerJar);

            assertFalse(result.succeeded());
            assertEquals("DEPENDENCIES_UNSATISFIED", result.code());
            assertFalse(coordinator.isLoaded(consumerId));
        }
    }

    @Test
    void hotReplaceRequiresEnabledActiveGeneration() throws Exception {
        final Path home = temporary.resolve("replace-active-home");
        final Path installed = home.resolve("plugins/" + PLUGIN_ID + ".jar");
        writeJar(installed, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final byte[] original = Files.readAllBytes(installed);
        final Path replacement = temporary.resolve("replace-v2.jar");
        writeJar(replacement, PLUGIN_ID, "0.2.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            final var unloaded = coordinator.hotReplace(PLUGIN_ID, replacement, installed);
            assertFalse(unloaded.succeeded());
            assertEquals("PLUGIN_NOT_LOADED", unloaded.code());
            assertArrayEquals(original, Files.readAllBytes(installed));

            runtime.loadAll();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            new dev.turboism.config.RuntimeConfigRepository(home, ignored -> {}).setPluginEnabled(PLUGIN_ID, false);

            final var disabled = coordinator.hotReplace(PLUGIN_ID, replacement, installed);
            assertFalse(disabled.succeeded());
            assertEquals("PLUGIN_DISABLED", disabled.code());
            assertEquals(
                    "0.1.0",
                    coordinator
                            .findLoaded(PLUGIN_ID)
                            .orElseThrow()
                            .runtime()
                            .descriptor()
                            .version());
            assertArrayEquals(original, Files.readAllBytes(installed));
        }
    }

    @Test
    void uninstallWithPendingUpdateUsesRestartTransaction() throws Exception {
        final Path home = temporary.resolve("uninstall-pending-home");
        final Path installed = home.resolve("plugins/" + PLUGIN_ID + ".jar");
        writeJar(installed, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final Path updateSource = temporary.resolve("update-source.jar");
        writeJar(updateSource, PLUGIN_ID, "0.2.0", false, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            assertTrue(coordinator.isLoaded(PLUGIN_ID));
            try (RuntimePluginManagementService service =
                    new RuntimePluginManagementService(home, () -> Optional.of(updateSource), List::of)) {
                service.bindHotReloadCoordinator(coordinator);
                assertEquals("PLUGIN_INSTALL_PENDING", service.install().code());
                assertEquals(
                        "INSTALL", service.pendingChanges().changes().get(0).operation());

                final var result = service.uninstall(PLUGIN_ID);

                assertEquals("PLUGIN_UNINSTALL_PENDING", result.code());
                assertTrue(Files.exists(installed));
                assertEquals(1, service.pendingChanges().changes().size());
                assertEquals(
                        "UNINSTALL", service.pendingChanges().changes().get(0).operation());
                assertTrue(coordinator.isLoaded(PLUGIN_ID));
            }
        }
        assertTrue(RuntimePluginManagementService.applyPending(home).applied());
        assertFalse(Files.exists(installed));
    }

    private LocalPluginRuntime createRuntime(final Path home) throws IOException {
        return createRuntime(home, (pluginId, phase) -> {});
    }

    private LocalPluginRuntime createRuntime(final Path home, final LocalPluginRuntime.PluginCloseHook closeHook)
            throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, closeHook);
    }

    /** A syntactically valid archive that carries no plugin descriptor, so discovery rejects it. */
    private static void writeJarWithoutPluginDescriptor(final Path destination) throws Exception {
        Files.createDirectories(destination.getParent());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(destination))) {
            addEntry(out, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void writeJar(
            final Path destination,
            final String pluginId,
            final String version,
            final boolean hotReload,
            final boolean includeHooks,
            final String source)
            throws Exception {
        final Path sourceDir = temporary.resolve("src-" + destination.getFileName());
        final Path classesDir = temporary.resolve("classes-" + destination.getFileName());
        final String className = source.contains("class TestEntrypoint") ? "TestEntrypoint" : "HookEntrypoint";
        final Path javaFile = sourceDir.resolve(
                "dev/example/" + pluginId.substring(pluginId.lastIndexOf('.') + 1) + "/" + className + ".java");
        Files.createDirectories(javaFile.getParent());
        Files.writeString(javaFile, source, StandardCharsets.UTF_8);
        Files.createDirectories(classesDir);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int res = compiler.run(
                null,
                null,
                err,
                "-classpath",
                System.getProperty("java.class.path"),
                "-d",
                classesDir.toString(),
                javaFile.toString());
        assertEquals(0, res, "compilation failed: " + err.toString(StandardCharsets.UTF_8));

        Files.createDirectories(destination.getParent());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(destination))) {
            try (var stream = Files.walk(classesDir)) {
                for (Path p : stream.filter(Files::isRegularFile).sorted().toList()) {
                    addEntry(out, classesDir.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
                }
            }
            final String entrypoint = "dev.example." + pluginId.substring(pluginId.lastIndexOf('.') + 1)
                    + (source.contains("TestEntrypoint") ? ".TestEntrypoint" : ".HookEntrypoint");
            final String descriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Test Plugin",
                  "version": "%s",
                  "description": "Test",
                  "entrypoints": ["%s"],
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
                """.formatted(pluginId, version, entrypoint, hotReload);

            addEntry(out, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            addEntry(out, "META-INF/turboism/i18n/messages.properties", new byte[0]);
            if (includeHooks) {
                addEntry(
                        out,
                        "META-INF/turboism/hooks",
                        "dev.turboism.bootstrap.TestHookContributor\n".getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private void writeJarWithDescriptor(
            final Path destination, final String pluginId, final String descriptor, final String source)
            throws Exception {
        final Path sourceDir = temporary.resolve("src-" + destination.getFileName());
        final Path classesDir = temporary.resolve("classes-" + destination.getFileName());
        final Path javaFile = sourceDir.resolve(
                "dev/example/" + pluginId.substring(pluginId.lastIndexOf('.') + 1) + "/TestEntrypoint.java");
        Files.createDirectories(javaFile.getParent());
        Files.writeString(javaFile, source, StandardCharsets.UTF_8);
        Files.createDirectories(classesDir);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final int res = compiler.run(
                null,
                null,
                err,
                "-classpath",
                System.getProperty("java.class.path"),
                "-d",
                classesDir.toString(),
                javaFile.toString());
        assertEquals(0, res, "compilation failed: " + err.toString(StandardCharsets.UTF_8));

        Files.createDirectories(destination.getParent());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(destination))) {
            try (var stream = Files.walk(classesDir)) {
                for (Path p : stream.filter(Files::isRegularFile).sorted().toList()) {
                    addEntry(out, classesDir.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
                }
            }
            addEntry(out, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            addEntry(out, "META-INF/turboism/i18n/messages.properties", new byte[0]);
        }
    }

    @Test
    void isHotReloadSafeFailsClosedOnCorruptJarAndReleasesValidHandle() throws Exception {
        final Path home = temporary.resolve("hot-safe-corrupt");
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        final Path validJar = plugins.resolve(PLUGIN_ID + ".jar");
        writeJar(validJar, PLUGIN_ID, "0.1.0", true, false, """
                package dev.example.hotreloadable;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final Path corruptJar = plugins.resolve("corrupt.jar");
        Files.writeString(corruptJar, "not a jar archive", StandardCharsets.UTF_8);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            final PluginHotReloadCoordinator coordinator = runtime.hotReloadCoordinator();
            final var loaded = coordinator.findLoaded(PLUGIN_ID).orElseThrow();
            assertFalse(
                    coordinator.isHotReloadSafe(loaded.runtime().descriptor(), corruptJar),
                    "corrupt JAR must fail closed in isHotReloadSafe");
            assertTrue(
                    coordinator.isHotReloadSafe(loaded.runtime().descriptor(), validJar),
                    "valid hot-reloadable JAR must remain admitted");
        }
        Files.delete(validJar);
        assertTrue(Files.notExists(validJar), "isHotReloadSafe must not retain open JAR handles");
    }

    @Test
    void restrictedModeHotUnloadsInReverseDependencyOrderAndHotLoadsInForwardDependencyOrder() throws Exception {
        final Path home = temporary.resolve("restricted-topo-home");
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        final Path eventLog = home.resolve("lifecycle-events.txt");

        final String logProp = eventLog.toAbsolutePath().toString().replace("\\", "\\\\");
        final String baseDescriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "dev.example.depbase",
                  "name": "Dep Base",
                  "version": "1.0.0",
                  "description": "Base dependency plugin",
                  "entrypoints": ["dev.example.depbase.TestEntrypoint"],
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
                  "lifecycle": {"hotReload": true},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """;
        final String childDescriptor = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "dev.example.depchild",
                  "name": "Dep Child",
                  "version": "1.0.0",
                  "description": "Child plugin depending on base",
                  "entrypoints": ["dev.example.depchild.TestEntrypoint"],
                  "turboismApi": "[0.67.0,1.0.0)",
                  "authors": [{"name": "Test"}],
                  "license": "Test",
                  "website": "https://turboism.dev",
                  "resources": [],
                  "i18n": {"baseName": "META-INF/turboism/i18n/messages", "locales": []},
                  "dependencies": [{"id": "dev.example.depbase", "version": "[1.0.0,2.0.0)"}],
                  "permissions": [],
                  "capabilities": [],
                  "environment": {"requiresCubism": false, "ui": "none"},
                  "lifecycle": {"hotReload": true},
                  "category": "workflow",
                  "tags": ["test"]
                }
                """;

        writeJarWithDescriptor(
                plugins.resolve("dev.example.depbase.jar"), "dev.example.depbase", baseDescriptor, """
                package dev.example.depbase;
                import dev.turboism.sdk.plugin.*;
                import java.nio.file.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        record("init:depbase");
                    }
                    @Override public void shutdown() {
                        record("stop:depbase");
                    }
                    private static void record(String line) {
                        try {
                            Files.writeString(Path.of("%s"), line + "\\n",
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                        } catch (Exception ignored) {}
                    }
                }
                """.formatted(
                                logProp));
        writeJarWithDescriptor(
                plugins.resolve("dev.example.depchild.jar"), "dev.example.depchild", childDescriptor, """
                package dev.example.depchild;
                import dev.turboism.sdk.plugin.*;
                import java.nio.file.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    @Override public void init(PluginContext context) {
                        record("init:depchild");
                    }
                    @Override public void shutdown() {
                        record("stop:depchild");
                    }
                    private static void record(String line) {
                        try {
                            Files.writeString(Path.of("%s"), line + "\\n",
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                        } catch (Exception ignored) {}
                    }
                }
                """.formatted(
                                logProp));
        writeJar(plugins.resolve("dev.example.depdisabled.jar"), "dev.example.depdisabled", "1.0.0", true, false, """
                package dev.example.depdisabled;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);

        final dev.turboism.config.RuntimeConfigRepository configRepo =
                new dev.turboism.config.RuntimeConfigRepository(home, ignored -> {});
        configRepo.setPluginEnabled("dev.example.depdisabled", false);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.depbase"));
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.depchild"));
            assertFalse(runtime.hotReloadCoordinator().isLoaded("dev.example.depdisabled"));

            final RuntimePluginManagementService management = new RuntimePluginManagementService(
                    home,
                    Optional::empty,
                    () -> runtime.loadedPlugins().stream()
                            .map(p -> new dev.turboism.internal.core.CorePluginManagement.PluginInfo(
                                    p.id(),
                                    p.name(),
                                    p.version(),
                                    "",
                                    "ENABLED",
                                    "ENABLED",
                                    false,
                                    Optional.empty(),
                                    "workflow",
                                    List.of()))
                            .toList());
            management.bindHotReloadCoordinator(runtime.hotReloadCoordinator());

            Files.deleteIfExists(eventLog);
            final var enterResult = management.setRestrictedMode(true);
            assertTrue(enterResult.accepted(), enterResult.message());
            assertEquals("PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED", enterResult.code());
            assertFalse(runtime.hotReloadCoordinator().isLoaded("dev.example.depbase"));
            assertFalse(runtime.hotReloadCoordinator().isLoaded("dev.example.depchild"));
            assertEquals(List.of("stop:depchild", "stop:depbase"), Files.readAllLines(eventLog));
            assertTrue(configRepo.safeMode());
            assertEquals(java.util.Set.of("dev.example.depdisabled"), configRepo.disabledPlugins());

            final var status = management.restrictedModeStatus();
            assertTrue(status.active());
            assertTrue(status.persistedSafeMode());
            assertEquals(2, status.pausedCount());
            assertEquals(0, status.restartRequiredCount());

            Files.deleteIfExists(eventLog);
            final var exitResult = management.setRestrictedMode(false);
            assertTrue(exitResult.accepted(), exitResult.message());
            assertEquals("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", exitResult.code());
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.depbase"));
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.depchild"));
            assertFalse(runtime.hotReloadCoordinator().isLoaded("dev.example.depdisabled"));
            assertEquals(List.of("init:depbase", "init:depchild"), Files.readAllLines(eventLog));
            assertFalse(configRepo.safeMode());
            assertEquals(java.util.Set.of("dev.example.depdisabled"), configRepo.disabledPlugins());
        }
    }

    @Test
    void restrictedModeGracefullyDegradesNonHotReloadableHookPluginToRestartRequired() throws Exception {
        final Path home = temporary.resolve("restricted-partial-home");
        final Path plugins = Files.createDirectories(home.resolve("plugins"));

        writeJar(plugins.resolve("dev.example.hotok.jar"), "dev.example.hotok", "1.0.0", true, false, """
                package dev.example.hotok;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        writeJar(plugins.resolve("dev.example.hookonly.jar"), "dev.example.hookonly", "1.0.0", false, true, """
                package dev.example.hookonly;
                import dev.turboism.sdk.plugin.*;
                public final class HookEntrypoint implements TurboismPlugin {}
                """);

        try (LocalPluginRuntime runtime = createRuntime(home)) {
            runtime.loadAll();
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.hotok"));
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.hookonly"));

            final RuntimePluginManagementService management = new RuntimePluginManagementService(
                    home,
                    Optional::empty,
                    () -> runtime.loadedPlugins().stream()
                            .map(p -> new dev.turboism.internal.core.CorePluginManagement.PluginInfo(
                                    p.id(),
                                    p.name(),
                                    p.version(),
                                    "",
                                    "ENABLED",
                                    "ENABLED",
                                    false,
                                    Optional.empty(),
                                    "workflow",
                                    List.of()))
                            .toList());
            management.bindHotReloadCoordinator(runtime.hotReloadCoordinator());

            final var enterResult = management.setRestrictedMode(true);
            assertTrue(enterResult.accepted(), enterResult.message());
            assertEquals("PLUGIN_RESTRICTED_MODE_ENABLED_PARTIAL", enterResult.code());
            assertFalse(runtime.hotReloadCoordinator().isLoaded("dev.example.hotok"));
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.hookonly"));
            assertTrue(management.plugins().stream()
                    .allMatch(p -> p.pendingOperation().isEmpty()));

            final var status = management.restrictedModeStatus();
            assertTrue(status.active());
            assertEquals(1, status.pausedCount());
            assertEquals(1, status.restartRequiredCount());

            final var exitResult = management.setRestrictedMode(false);
            assertTrue(exitResult.accepted(), exitResult.message());
            assertEquals("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", exitResult.code());
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.hotok"));
            assertTrue(runtime.hotReloadCoordinator().isLoaded("dev.example.hookonly"));
            assertFalse(management.restrictedModeStatus().active());
        }
    }

    private static void addEntry(final JarOutputStream out, final String path, final byte[] data) throws Exception {
        out.putNextEntry(new JarEntry(path));
        out.write(data);
        out.closeEntry();
    }
}
