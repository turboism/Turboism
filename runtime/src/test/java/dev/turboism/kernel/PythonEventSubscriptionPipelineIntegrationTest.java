package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.failure.RuntimeFailure;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.test.concurrent.Await;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests verifying that Python {@code @subscribe_event} handlers run through
 * the unified kernel pre-init subscription pipeline ({@link PluginGenerationContent#start}) with
 * permission gating, atomic rollback, {@code deliverWhileEnabling}, failure interception, custom
 * topic routing, and strict validation.
 */
final class PythonEventSubscriptionPipelineIntegrationTest {

    @TempDir
    Path temporary;

    @Test
    void missingEventSubscribePermissionFailsBeforeInitRuns() throws Exception {
        final Path home = temporary.resolve("missing-base-perm");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path initMarker = temporary.resolve("missing-base-perm-init.txt");
        final Path pluginDir = home.resolve("plugins").resolve("py-no-sub-perm");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py.nosubperm",
                  "name": "Missing Subscribe Permission",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "permissions": [
                    {"id": "turboism.cubism.selection.observe", "scope": "application", "reason": "Observe selection"},
                    {"id": "turboism.file.write", "scope": "application", "reason": "Write test marker"}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("main.py"), """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.cubism.event import SelectionChangedEvent

                @subscribe_event(SelectionChangedEvent)
                def on_selection(event):
                    pass

                def init(ctx):
                    Path(%s).write_text("INIT_RAN", encoding="utf-8")
                """.formatted(quote(initMarker)), StandardCharsets.UTF_8);

        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        try (LocalPluginRuntime runtime = createRuntime(home, failureCollector)) {
            runtime.loadAll();
            assertFalse(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.nosubperm"),
                    "Plugin without turboism.event.subscribe must fail to load");
            assertFalse(
                    Files.exists(initMarker),
                    "Python init(ctx) must NOT execute when pre-init event permission check fails");
        }
    }

    @Test
    void missingDomainPermissionFailsBeforeInitAndLeavesZeroLeakedSubscriptions() throws Exception {
        final Path home = temporary.resolve("missing-domain-perm");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path initMarker = temporary.resolve("missing-domain-init.txt");
        final Path eventMarker = temporary.resolve("missing-domain-event.txt");
        final Path pluginDir = home.resolve("plugins").resolve("py-missing-domain");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py.missingdomain",
                  "name": "Missing Domain Permission",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "permissions": [
                    {"id": "turboism.event.subscribe", "scope": "application", "reason": "Subscribe to events"},
                    {"id": "turboism.plugin.lifecycle.observe", "scope": "application", "reason": "Observe lifecycle"},
                    {"id": "turboism.file.write", "scope": "application", "reason": "Write test marker"}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("main.py"),
                """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.runtime import PluginLifecycleEvent
                from turboism.cubism.event import SelectionChangedEvent

                @subscribe_event(PluginLifecycleEvent)
                def on_lifecycle(event):
                    Path(%s).write_text("LEAKED", encoding="utf-8")

                @subscribe_event(SelectionChangedEvent)
                def on_selection(event):
                    Path(%s).write_text("LEAKED_SEL", encoding="utf-8")

                def init(ctx):
                    Path(%s).write_text("INIT_RAN", encoding="utf-8")
                """.formatted(quote(eventMarker), quote(eventMarker), quote(initMarker)),
                StandardCharsets.UTF_8);

        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        try (LocalPluginRuntime runtime = createRuntime(home, failureCollector)) {
            runtime.loadAll();
            assertFalse(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.missingdomain"),
                    "Plugin missing SelectionChangedEvent domain permission must fail to load");
            assertFalse(Files.exists(initMarker), "Python init(ctx) must NOT execute on domain permission denial");
            runtime.eventBroker()
                    .publishRuntime(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            assertFalse(Files.exists(eventMarker), "No leaked subscriptions may fire after failed pre-init load");
        }
    }

    @Test
    void deliverWhileEnablingDeliversDuringInitAndDoesNotDuplicateAfterEnable() throws Exception {
        final Path home = temporary.resolve("deliver-while-enabling");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path readyFile = temporary.resolve("in-init-ready.txt");
        final Path logFile = temporary.resolve("delivery-log.txt");

        final Path providerDir = home.resolve("plugins").resolve("py-provider");
        Files.createDirectories(providerDir);
        Files.writeString(
                providerDir.resolve("plugin.json"),
                """
                {
                  "schemaVersion": 5,
                  "id": "dev.example.py.provider",
                  "name": "Custom Event Provider",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "permissions": [
                    {"id": "turboism.event.publish", "scope": "application", "reason": "Publish custom events"}
                  ],
                  "eventExports": [
                    {"id": "boot.ping", "contractVersion": "1.0.0", "eventType": "%s"}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(PluginCustomEvent.class.getName()),
                StandardCharsets.UTF_8);
        Files.writeString(providerDir.resolve("main.py"), """
                _CTX = None

                def init(ctx):
                    global _CTX
                    _CTX = ctx

                def enable():
                    pass
                """, StandardCharsets.UTF_8);

        final Path consumerDir = home.resolve("plugins").resolve("py-consumer");
        Files.createDirectories(consumerDir);
        Files.writeString(
                consumerDir.resolve("plugin.json"),
                """
                {
                  "schemaVersion": 5,
                  "id": "dev.example.py.consumer",
                  "name": "Deliver While Enabling Consumer",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "dependencies": [
                    {"id": "dev.example.py.provider", "type": "required", "version": "[1.0.0,2.0.0)", "ordering": "after"}
                  ],
                  "permissions": [
                    {"id": "turboism.event.subscribe", "scope": "application", "reason": "Subscribe to events"},
                    {"id": "turboism.cubism.selection.observe", "scope": "application", "reason": "Observe selection"},
                    {"id": "turboism.file.write", "scope": "application", "reason": "Write delivery log"}
                  ],
                  "eventImports": [
                    {"provider": "dev.example.py.provider", "eventId": "boot.ping", "contractVersion": "[1.0.0,2.0.0)", "eventType": "%s", "required": true}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """.formatted(PluginCustomEvent.class.getName()),
                StandardCharsets.UTF_8);
        Files.writeString(
                consumerDir.resolve("main.py"),
                """
                import threading
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.cubism.event import SelectionChangedEvent

                READY_PATH = Path(%s)
                LOG_PATH = Path(%s)
                LOCK = threading.Lock()
                FIRST_SELECTION = threading.Event()
                COUNT = 0

                def _append(line):
                    with LOCK:
                        existing = LOG_PATH.read_text(encoding="utf-8") if LOG_PATH.exists() else ""
                        LOG_PATH.write_text(existing + line + "\\n", encoding="utf-8")

                @subscribe_event(provider_id="dev.example.py.provider", event_id="boot.ping")
                def on_boot_ping(event):
                    _append("custom:" + str(event.payload.get("phase", "")))

                @subscribe_event(SelectionChangedEvent)
                def on_selection(event):
                    global COUNT
                    with LOCK:
                        COUNT += 1
                        c = COUNT
                    _append("selection:" + str(c))
                    FIRST_SELECTION.set()

                def init(ctx):
                    READY_PATH.write_text("READY", encoding="utf-8")
                    if not FIRST_SELECTION.wait(timeout=5.0):
                        raise RuntimeError("deliverWhileEnabling event did not arrive during init")
                    _append("init:done")

                def enable():
                    _append("enable:done")
                """.formatted(quote(readyFile), quote(logFile)),
                StandardCharsets.UTF_8);

        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        try (LocalPluginRuntime runtime = createRuntime(home, failureCollector)) {
            final Thread publisher = new Thread(
                    () -> {
                        Await.condition("consumer entered init", () -> Files.exists(readyFile), Duration.ofSeconds(10));
                        runtime.eventBroker()
                                .publishRuntime(
                                        new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
                    },
                    "test-init-event-publisher");
            publisher.setDaemon(true);
            publisher.start();

            final var report = runtime.loadAll();
            publisher.join(5_000L);
            assertTrue(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.provider"),
                    () -> "Provider plugin must load cleanly, failures=" + report.failures());
            assertTrue(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.consumer"),
                    () -> "Consumer plugin must load cleanly with deliverWhileEnabling, failures=" + report.failures());

            // Publish a second SelectionChangedEvent after enable() has run to verify no duplicate subscription
            runtime.eventBroker()
                    .publishRuntime(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

            // Also publish a contracted custom event from the provider plugin
            final var providerLoaded = runtime.hotReloadCoordinator()
                    .findLoaded("dev.example.py.provider")
                    .orElseThrow();
            providerLoaded
                    .runtime()
                    .context()
                    .eventBus()
                    .publishCustom("boot.ping", java.util.Map.of("phase", "post-enable"));

            Await.condition(
                    "second selection and custom event delivered",
                    () -> {
                        try {
                            if (!Files.exists(logFile)) {
                                return false;
                            }
                            final String text = Files.readString(logFile, StandardCharsets.UTF_8);
                            return text.contains("selection:2") && text.contains("custom:post-enable");
                        } catch (IOException ignored) {
                            return false;
                        }
                    },
                    Duration.ofSeconds(5));

            final List<String> lines = Files.readAllLines(logFile, StandardCharsets.UTF_8);
            assertEquals(
                    2L,
                    lines.stream().filter(l -> l.startsWith("selection:")).count(),
                    "Exactly 2 selection deliveries expected (1 during init, 1 after enable; no duplicate): " + lines);
            assertEquals(
                    1L,
                    lines.stream().filter("custom:post-enable"::equals).count(),
                    "Exactly 1 custom topic delivery expected: " + lines);
            assertTrue(
                    lines.indexOf("selection:1") < lines.indexOf("init:done"),
                    "First selection event must be delivered BEFORE init(ctx) returns: " + lines);
        }
    }

    @Test
    void subscriberExceptionRoutesThroughEventFailureInterceptorAndRecordsSubscriberFailure() throws Exception {
        final Path home = temporary.resolve("subscriber-failure");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path pluginDir = home.resolve("plugins").resolve("py-failing-sub");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py.failingsub",
                  "name": "Failing Subscriber Plugin",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "permissions": [
                    {"id": "turboism.event.subscribe", "scope": "application", "reason": "Subscribe to events"},
                    {"id": "turboism.config.plugin.write", "scope": "application", "reason": "Intercept config changes"}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("main.py"), """
                from turboism import subscribe_event
                from turboism.config import PluginConfigChangedEvent

                @subscribe_event(PluginConfigChangedEvent.Before, failure_boundary="py.config.boundary")
                def on_config_before(event):
                    raise RuntimeError("intentional python subscriber boom")

                def init(ctx):
                    pass
                """, StandardCharsets.UTF_8);

        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        try (LocalPluginRuntime runtime = createRuntime(home, failureCollector)) {
            final var report = runtime.loadAll();
            assertTrue(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.failingsub"),
                    () -> "Failing subscriber plugin must load cleanly, failures=" + report.failures());

            runtime.eventBroker()
                    .publishRuntimeCancellable(
                            PluginConfigChangedEvent.Before.class,
                            () -> new PluginConfigChangedEvent.Before(
                                    "dev.example.py.failingsub", "config.json", Optional.empty()));

            Await.condition(
                    "Python subscriber failure recorded in RuntimeFailureCollector",
                    () -> !failureCollector.snapshot().eventFailures().isEmpty(),
                    Duration.ofSeconds(5));

            final List<RuntimeFailure> eventFailures =
                    failureCollector.snapshot().eventFailures();
            assertEquals(1, eventFailures.size());
            assertEquals("dev.example.py.failingsub", eventFailures.get(0).pluginId());
            assertEquals("py.config.boundary", eventFailures.get(0).operationId());
        }
    }

    @Test
    void invalidAsyncSubscriberIsRejectedBeforeInitRuns() throws Exception {
        final Path home = temporary.resolve("invalid-async-sub");
        assertTrue(PythonHostConfiguration.resolve(home).enabled(), "Python 3.10+ interpreter is required");

        final Path initMarker = temporary.resolve("invalid-async-init.txt");
        final Path pluginDir = home.resolve("plugins").resolve("py-async-sub");
        Files.createDirectories(pluginDir);
        Files.writeString(pluginDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py.asyncsub",
                  "name": "Async Subscriber Plugin",
                  "version": "1.0.0",
                  "language": "python",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "tools",
                  "permissions": [
                    {"id": "turboism.event.subscribe", "scope": "application", "reason": "Subscribe to events"},
                    {"id": "turboism.cubism.selection.observe", "scope": "application", "reason": "Observe selection"},
                    {"id": "turboism.file.write", "scope": "application", "reason": "Write test marker"}
                  ],
                  "environment": {"requiresCubism": false, "ui": "none"}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("main.py"), """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.cubism.event import SelectionChangedEvent

                @subscribe_event(SelectionChangedEvent)
                async def on_selection(event):
                    pass

                def init(ctx):
                    Path(%s).write_text("INIT_RAN", encoding="utf-8")
                """.formatted(quote(initMarker)), StandardCharsets.UTF_8);

        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        try (LocalPluginRuntime runtime = createRuntime(home, failureCollector)) {
            runtime.loadAll();
            assertFalse(
                    runtime.hotReloadCoordinator().isLoaded("dev.example.py.asyncsub"),
                    "Plugin with async def @subscribe_event handler must fail to load");
            assertFalse(Files.exists(initMarker), "init(ctx) must not run when @subscribe_event validation fails");
        }
    }

    private LocalPluginRuntime createRuntime(final Path home, final RuntimeFailureCollector failureCollector)
            throws IOException {
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(2, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        final KernelLog log = new KernelLog(home.resolve("logs/turboism.log"));
        return new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, failureCollector);
    }

    private static String quote(final Path path) {
        final String value = path.toAbsolutePath().toString();
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
