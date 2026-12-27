package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailure;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.failure.RuntimeFailureDomain;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests for Python plugin {@code EventThreadAffinity.UI} fail-fast
 * enforcement, standalone {@code @subscribe_event} priority ordering, route-level async slow
 * delivery quarantine & recovery, and structured {@code EVENT_SUBSCRIBER_FAILED} /
 * {@code SUBSCRIBER_QUARANTINED} failure recording.
 */
final class PythonEventAffinityAndGovernanceIntegrationTest {

    @TempDir
    Path home;

    @Test
    void uiAffinityRejectedFailFastAcrossDecoratorAndImperativeSubscriptions() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker.Owner owner = broker.admit("test.ui.affinity.reject");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds =
                List.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        final List<PluginPermission> granted = permIds.stream().map(this::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.from(granted));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .permissions(granted)
                .build();

        final Path decoratorDir = home.resolve("plugins/ui-affinity-decorator");
        Files.createDirectories(decoratorDir);
        final Path decoratorEntry = decoratorDir.resolve("main.py");
        Files.writeString(decoratorEntry, """
                from turboism import subscribe_event
                from turboism.cubism.backup import BackupLifecycleEvent

                @subscribe_event(BackupLifecycleEvent.Before, thread_affinity="UI")
                def on_backup(event):
                    pass

                def init(ctx):
                    pass
                """);

        final Path imperativeDir = home.resolve("plugins/ui-affinity-imperative");
        Files.createDirectories(imperativeDir);
        final Path imperativeEntry = imperativeDir.resolve("main.py");
        Files.writeString(imperativeEntry, """
                from turboism.cubism.backup import BackupLifecycleEvent
                from turboism.event import EventThreadAffinity

                def init(ctx):
                    ctx.event_bus().subscribe(BackupLifecycleEvent.Before, EventThreadAffinity.UI, lambda e: None)
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final UnsupportedOperationException decoratorEx = assertThrows(
                    UnsupportedOperationException.class,
                    () -> host.initPlugin(
                            "test.ui.affinity.reject", decoratorEntry, "", Set.copyOf(permIds), context, scope));
            assertTrue(
                    decoratorEx.getMessage() != null && decoratorEx.getMessage().contains("UI thread affinity"),
                    () -> "Expected UI thread affinity rejection message, got: " + decoratorEx);
            assertFalse(broker.hasObserversFor(BackupLifecycleEvent.Before.class));

            final RuntimeException imperativeEx = assertThrows(
                    RuntimeException.class,
                    () -> host.initPlugin(
                            "test.ui.affinity.imperative", imperativeEntry, "", Set.copyOf(permIds), context, scope));
            assertTrue(
                    imperativeEx.getMessage() != null
                            && imperativeEx.getMessage().contains("UI thread affinity"),
                    () -> "Expected UI thread affinity rejection message, got: " + imperativeEx);
            assertFalse(broker.hasObserversFor(BackupLifecycleEvent.Before.class));
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void standaloneDecoratorHonorsDeclaredPriority() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
        final RuntimeEventBroker.Owner owner = broker.admit("test.standalone.priority");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds =
                List.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        final List<PluginPermission> granted = permIds.stream().map(this::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.from(granted));
        final EventBus remoteBus = eventBus.asRemoteAsync();
        final List<EventPriority> registeredPriorities = new CopyOnWriteArrayList<>();
        final List<String> dispatchOrder = new CopyOnWriteArrayList<>();
        final EventBus recordingBus = new EventBus() {
            @Override
            public <T extends TurboismEvent> dev.turboism.sdk.plugin.Registration subscribe(
                    final Class<T> type, final Consumer<T> listener) {
                return subscribe(type, EventPriority.NORMAL, EventThreadAffinity.ASYNC, listener);
            }

            @Override
            public <T extends TurboismEvent> dev.turboism.sdk.plugin.Registration subscribe(
                    final Class<T> type,
                    final EventPriority priority,
                    final EventThreadAffinity threadAffinity,
                    final Consumer<T> listener) {
                registeredPriorities.add(priority);
                return remoteBus.subscribe(type, priority, threadAffinity, event -> {
                    dispatchOrder.add(priority.name());
                    listener.accept(event);
                });
            }

            @Override
            public <T extends TurboismEvent> void publish(final T event) {
                remoteBus.publish(event);
            }
        };
        final Path dataDir = Files.createDirectories(home.resolve("data/standalone-priority"));
        final Path outFile = dataDir.resolve("priority_order.txt");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(recordingBus)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/standalone-priority");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.cubism.backup import BackupLifecycleEvent

                OUT = Path(%s)

                @subscribe_event(BackupLifecycleEvent.On, priority="LOW")
                def a_low_handler(event):
                    with OUT.open("a", encoding="utf-8") as fh:
                        fh.write("LOW\\n")

                @subscribe_event(BackupLifecycleEvent.On, priority="HIGH")
                def z_high_handler(event):
                    with OUT.open("a", encoding="utf-8") as fh:
                        fh.write("HIGH\\n")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(pythonLiteral(outFile.toString())));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.standalone.priority", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            broker.publishRuntime(new BackupLifecycleEvent.On(List.of()));

            // Wait for both lines to appear via bounded wait on file content.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            List<String> lines = List.of();
            while (System.nanoTime() < deadline) {
                if (Files.exists(outFile)) {
                    lines = Files.readAllLines(outFile);
                    if (lines.size() >= 2) {
                        break;
                    }
                }
                Thread.sleep(20L);
            }
            assertEquals(
                    List.of(EventPriority.LOW, EventPriority.HIGH),
                    registeredPriorities,
                    "Standalone @subscribe_event declarations must preserve their declared priorities");
            assertEquals(
                    List.of("HIGH", "LOW"), dispatchOrder, "Broker must dispatch HIGH priority subscriber before LOW");
            assertEquals(2, lines.size(), "Both Python subscribers must execute end-to-end");
            assertEquals(
                    Set.of("HIGH", "LOW"),
                    Set.copyOf(lines),
                    "Both HIGH and LOW Python subscribers must receive the event");

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void slowOverrunsQuarantineRouteRecordFailurePreserveCriticalEventsAndRecoverAfterReset() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeFailureCollector failureCollector = new RuntimeFailureCollector();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final CountDownLatch slowLatch = new CountDownLatch(1);
        final CountDownLatch quarantinedLatch = new CountDownLatch(1);
        final CountDownLatch failedLatch = new CountDownLatch(1);

        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                64,
                diag -> {
                    diagnostics.add(diag);
                    if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW) {
                        slowLatch.countDown();
                    } else if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED) {
                        failureCollector.record(
                                RuntimeFailureDomain.EVENT,
                                new RuntimeFailure(
                                        "SUBSCRIBER_QUARANTINED",
                                        "WARN",
                                        "event-delivery",
                                        diag.owner().pluginId(),
                                        "event.subscribe",
                                        null,
                                        "Event subscriber quarantined: event=" + diag.eventType(),
                                        null,
                                        1L));
                        quarantinedLatch.countDown();
                    }
                },
                failure -> {
                    failureCollector.record(
                            RuntimeFailureDomain.EVENT,
                            new RuntimeFailure(
                                    "EVENT_SUBSCRIBER_FAILED",
                                    "ERROR",
                                    "event-delivery",
                                    failure.owner().pluginId(),
                                    failure.operationId(),
                                    null,
                                    "Event subscriber failed: event=" + failure.eventType()
                                            + " exception=" + failure.exceptionType()
                                            + " advised=" + failure.advised()
                                            + (failure.message() != null ? " message=" + failure.message() : ""),
                                    null,
                                    1L));
                    failedLatch.countDown();
                },
                Duration.ofMillis(500));

        final RuntimeEventBroker.Owner owner = broker.admit("test.async.governance");
        final PluginEventOwnerKey ownerKey = owner.key();
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);
        final List<PluginPermission> granted = permIds.stream().map(this::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, ownerKey, PermissionChecker.from(granted));
        final Path dataDir = Files.createDirectories(home.resolve("data/async-governance"));
        final Path logFile = dataDir.resolve("governance_log.txt");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/async-governance");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                import time
                from pathlib import Path
                from turboism import subscribe_event
                from turboism.cubism.backup import BackupLifecycleEvent
                from turboism.cubism.event import CubismOperationLifecycleEvent
                from turboism.runtime import PluginLifecycleEvent

                LOG = Path(%s)

                @subscribe_event(BackupLifecycleEvent.On)
                def on_backup_fail(event):
                    raise ValueError("bad payload: fail-1")

                @subscribe_event(CubismOperationLifecycleEvent.On)
                def on_op_non_critical(event):
                    seq = event.operation.sequence
                    # Sequences 100..199 simulate slow callbacks; 200+ are fast.
                    if 100 <= seq < 200:
                        time.sleep(0.65)
                    with LOG.open("a", encoding="utf-8") as fh:
                        fh.write("op:" + str(seq) + "\\n")

                @subscribe_event(PluginLifecycleEvent.On)
                def on_critical_lifecycle(event):
                    if event.plugin_id.startswith("slow"):
                        time.sleep(0.65)
                    with LOG.open("a", encoding="utf-8") as fh:
                        fh.write("lifecycle:" + event.plugin_id + "\\n")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(pythonLiteral(logFile.toString())));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.async.governance", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            // 1. Failing async Python subscriber records EVENT_SUBSCRIBER_FAILED with Python ValueError type.
            broker.publishRuntime(new BackupLifecycleEvent.On(List.of()));
            assertTrue(failedLatch.await(10, TimeUnit.SECONDS), "Expected EVENT_SUBSCRIBER_FAILED record");
            final List<RuntimeFailure> failureSnapshot =
                    failureCollector.snapshot().eventFailures();
            assertTrue(
                    failureSnapshot.stream()
                            .anyMatch(f -> f.code().equals("EVENT_SUBSCRIBER_FAILED")
                                    && f.pluginId().equals("test.async.governance")
                                    && f.operationId().equals("event.subscribe")
                                    && f.message().contains("exception=ValueError")
                                    && f.message().contains("bad payload: fail-1")),
                    () -> "Expected EVENT_SUBSCRIBER_FAILED with ValueError and detail message in " + failureSnapshot);

            // 2. Two slow deliveries followed by fast deliveries must reset the slow streak (no quarantine).
            publishOp(broker, 101L);
            waitForLine(logFile, "op:101");
            assertTrue(
                    slowLatch.await(10, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_SLOW diagnostic after op:101, got: " + diagnostics);
            publishOp(broker, 102L);
            waitForLine(logFile, "op:102");
            // Allow op:102's CB_DIAG(status="slow") frame to flush over IPC before dispatching fast deliveries.
            Thread.sleep(150L);
            publishOp(broker, 201L);
            waitForLine(logFile, "op:201");
            // Allow CB_DIAG(status="ok") to arrive and follow with a second fast delivery so even under
            // CI scheduling jitter the broker has processed the streak reset before op:103.
            Thread.sleep(250L);
            publishOp(broker, 211L);
            waitForLine(logFile, "op:211");
            Thread.sleep(250L);
            publishOp(broker, 103L);
            waitForLine(logFile, "op:103");
            Thread.sleep(150L);
            assertEquals(1, quarantinedLatch.getCount(), "Fast delivery must have reset the slow streak");

            // 3. Two more consecutive slow deliveries reach threshold 3 -> non-critical route is quarantined.
            publishOp(broker, 104L);
            waitForLine(logFile, "op:104");
            publishOp(broker, 105L);
            waitForLine(logFile, "op:105");
            assertTrue(
                    quarantinedLatch.await(10, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_QUARANTINED diagnostic, got: " + diagnostics);

            // Verify SUBSCRIBER_QUARANTINED was recorded in RuntimeFailureCollector.
            final List<RuntimeFailure> afterQuarantine =
                    failureCollector.snapshot().eventFailures();
            assertTrue(
                    afterQuarantine.stream()
                            .anyMatch(f -> f.code().equals("SUBSCRIBER_QUARANTINED")
                                    && f.pluginId().equals("test.async.governance")),
                    () -> "Expected SUBSCRIBER_QUARANTINED in failureCollector: " + afterQuarantine);

            // 4. Subsequent non-critical event is dropped while quarantined.
            publishOp(broker, 202L);
            Thread.sleep(150L);
            assertFalse(
                    Files.readAllLines(logFile).contains("op:202"),
                    "Quarantined non-critical route must drop subsequent events");

            // 5. Critical event (PluginLifecycleEvent.On) is still delivered even after 3 slow deliveries.
            for (int i = 1; i <= 3; i++) {
                broker.publishRuntime(
                        new PluginLifecycleEvent.On("slow-crit-" + i, i, PluginLifecycleEvent.Phase.ENABLE));
                waitForLine(logFile, "lifecycle:slow-crit-" + i);
            }
            broker.publishRuntime(
                    new PluginLifecycleEvent.On("crit-still-delivered", 4L, PluginLifecycleEvent.Phase.ENABLE));
            waitForLine(logFile, "lifecycle:crit-still-delivered");

            // 6. Resetting quarantined routes returns accurate count and restores non-critical delivery.
            final int restored = owner.resetQuarantinedRoutes();
            assertEquals(1, restored, "Expected exactly 1 quarantined route restored");
            assertEquals(0, owner.resetQuarantinedRoutes(), "Second reset should report 0 routes");

            publishOp(broker, 203L);
            waitForLine(logFile, "op:203");

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private static void publishOp(final RuntimeEventBroker broker, final long sequence) {
        final CubismOperationEvent op = new CubismOperationEvent(
                sequence,
                CubismOperation.UNDO,
                CubismOperationOrigin.UNDO,
                java.util.Optional.empty(),
                java.util.Optional.empty());
        broker.publishRuntime(new CubismOperationLifecycleEvent.On(op));
    }

    private static void waitForLine(final Path file, final String expectedLine) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (Files.exists(file) && Files.readAllLines(file).contains(expectedLine)) {
                return;
            }
            Thread.sleep(20L);
        }
        final List<String> actual = Files.exists(file) ? Files.readAllLines(file) : List.of();
        throw new AssertionError("Timed out waiting for line '" + expectedLine + "' in " + actual);
    }

    private static String pythonLiteral(final String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "global";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
