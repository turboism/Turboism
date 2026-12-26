package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves the host-driven lifecycle paths release programmatic Python {@code Registration} handles:
 * disabling a full-lifecycle plugin releases the subscriptions its {@code enable()} created,
 * re-enabling registers fresh ones without duplicates, shutdown releases the remainder, and a
 * crashed worker leaves no live subscription behind.
 */
final class PythonRegistrationLifecycleIntegrationTest {

    private static final String PLUGIN_ID = "test.py.registration-lifecycle";

    /** Plugin that subscribes programmatically in {@code enable()} and never closes it itself. */
    private static final String PLUGIN_SOURCE = """
            from turboism.runtime import PluginLifecycleEvent

            _ctx = None
            _subscriptions = []

            def _on_lifecycle(event):
                pass

            def init(ctx):
                global _ctx
                _ctx = ctx

            def enable():
                _subscriptions.append(
                    _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_lifecycle)
                )

            def disable():
                pass

            def shutdown():
                pass
            """;

    /** Plugin whose {@code enable()} subscribes and then fails before completing. */
    private static final String FAILING_ENABLE_PLUGIN_SOURCE = """
            from turboism.runtime import PluginLifecycleEvent

            _ctx = None

            def _on_lifecycle(event):
                pass

            def init(ctx):
                global _ctx
                _ctx = ctx

            def enable():
                _ctx.event_bus().subscribe(PluginLifecycleEvent.On, _on_lifecycle)
                raise RuntimeError("enable boom")

            def disable():
                pass

            def shutdown():
                pass
            """;

    @TempDir
    Path home;

    @Test
    void disableReleasesProgrammaticSubscriptionsAndReEnableRegistersFresh() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin();
        final PluginContext context = pluginContext(broker, scope);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session = host.initPlugin(
                    PLUGIN_ID,
                    entry,
                    "",
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE),
                    context,
                    scope);
            host.enablePlugin(session);

            assertTrue(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "enable() must leave a live programmatic subscription");
            assertEquals(1, session.gatewaySession().liveRegistrationCount());

            host.disablePlugin(session);

            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "disablePlugin must release enable-phase registrations deterministically");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());

            host.enablePlugin(session);

            assertTrue(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "re-enabling must be able to subscribe again");
            assertEquals(
                    1,
                    session.gatewaySession().liveRegistrationCount(),
                    "re-enabling must not duplicate the registration released by disable");

            host.shutdownPlugin(session);

            assertFalse(broker.hasObserversFor(PluginLifecycleEvent.On.class));
            assertEquals(0, session.gatewaySession().liveRegistrationCount());
        } finally {
            scope.close();
        }
    }

    @Test
    void crashedWorkerLeavesNoLiveSubscriptionBehind() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin();
        final PluginContext context = pluginContext(broker, scope);
        final CountDownLatch crashLatch = new CountDownLatch(1);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            host.setPluginCrashListener((pluginId, reason) -> crashLatch.countDown());
            final PythonHostManager.PluginSession session = host.initPlugin(
                    PLUGIN_ID,
                    entry,
                    "",
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE),
                    context,
                    scope);
            host.enablePlugin(session);
            assertTrue(broker.hasObserversFor(PluginLifecycleEvent.On.class));
            assertEquals(1, session.gatewaySession().liveRegistrationCount());

            session.workerProcess().destroyForcibly();
            assertTrue(crashLatch.await(15, TimeUnit.SECONDS), "crash cleanup must run for a killed worker");

            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "a crashed worker must not leave a live programmatic subscription behind");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());
        } finally {
            scope.close();
        }
    }

    @Test
    void failedEnableRollsBackProgrammaticSubscriptions() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for registration lifecycle tests");

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final DisposableScope scope = new DisposableScope();
        final Path entry = writePlugin("py-plugin-failing-enable", FAILING_ENABLE_PLUGIN_SOURCE);
        final PluginContext context = pluginContext(broker, scope);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session = host.initPlugin(
                    PLUGIN_ID,
                    entry,
                    "",
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE),
                    context,
                    scope);

            assertThrows(Exception.class, () -> host.enablePlugin(session));
            assertFalse(
                    broker.hasObserversFor(PluginLifecycleEvent.On.class),
                    "a failed enable() must roll back programmatic subscriptions");
            assertEquals(0, session.gatewaySession().liveRegistrationCount());

            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    private Path writePlugin() throws Exception {
        return writePlugin("py-plugin", PLUGIN_SOURCE);
    }

    private Path writePlugin(final String directoryName, final String source) throws Exception {
        final Path pluginDir = Files.createDirectories(home.resolve(directoryName));
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, source, StandardCharsets.UTF_8);
        return entry;
    }

    private static PluginContext pluginContext(final RuntimeEventBroker broker, final DisposableScope scope) {
        final PluginEventBus bus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        return FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(bus)
                .permissions(List.of(
                        permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                        permission(PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE)))
                .build();
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
