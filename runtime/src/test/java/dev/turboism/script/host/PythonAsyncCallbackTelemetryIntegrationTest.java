package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests verifying that Python one-way asynchronous event callbacks report
 * {@link RuntimeEventBroker.DeliveryDiagnostic.Code#SUBSCRIBER_FAILED} and
 * {@link RuntimeEventBroker.DeliveryDiagnostic.Code#SUBSCRIBER_SLOW} (with per-route deduplication)
 * to {@link RuntimeEventBroker}, while normal fast callbacks emit no diagnostic frames and
 * immutable {@code Before} observations never trigger Swing EDT reentrancy failures.
 */
final class PythonAsyncCallbackTelemetryIntegrationTest {

    @TempDir
    Path home;

    @Test
    void pythonAsyncSubscriberFailureSlowOverrunDeduplicationAndFastPathWorkEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> receivedDiagnostics = new CopyOnWriteArrayList<>();
        final CountDownLatch failedDiagLatch = new CountDownLatch(1);
        final CountDownLatch slowDiagLatch = new CountDownLatch(1);

        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                64,
                diag -> {
                    receivedDiagnostics.add(diag);
                    if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED) {
                        failedDiagLatch.countDown();
                    } else if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW) {
                        slowDiagLatch.countDown();
                    }
                },
                ignored -> {},
                Duration.ofMillis(80));

        final RuntimeEventBroker.Owner owner = broker.admit("test.async.telemetry");
        final PluginEventOwnerKey ownerKey = owner.key();
        final DisposableScope scope = new DisposableScope();

        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);
        final List<PluginPermission> granted = permIds.stream()
                .map(PythonAsyncCallbackTelemetryIntegrationTest::perm)
                .toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, ownerKey, PermissionChecker.from(granted));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/async-telemetry");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                import time
                from turboism import subscribe_event
                from turboism.cubism.backup import BackupLifecycleEvent
                from turboism.cubism.event import CubismOperationLifecycleEvent
                from turboism.runtime import PluginLifecycleEvent

                fast_calls = []
                slow_calls = []

                @subscribe_event(CubismOperationLifecycleEvent.Before)
                def on_op_before_fast(event):
                    fast_calls.append(event.operation.sequence)

                @subscribe_event(BackupLifecycleEvent.Before)
                def on_backup_before_fail(event):
                    raise RuntimeError("boom in python async subscriber")

                @subscribe_event(PluginLifecycleEvent.Before)
                def on_plugin_lifecycle_slow(event):
                    time.sleep(0.12)
                    slow_calls.append(event.plugin_id)

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.async.telemetry", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            // 1. Fast immutable Before observation on Swing EDT must succeed asynchronously with no diagnostics.
            final CubismOperationEvent op = new CubismOperationEvent(
                    42L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(op));
                } catch (Throwable failure) {
                    edtErr.set(failure);
                }
            });
            assertNull(edtErr.get(), "Immutable Before observation on Swing EDT must not throw");

            // 2. Async Python subscriber throwing an exception must report SUBSCRIBER_FAILED with exact owner & event
            // type.
            broker.publishRuntimeSync(new BackupLifecycleEvent.Before("manual-trigger"));
            assertTrue(
                    failedDiagLatch.await(5, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_FAILED diagnostic, got: " + receivedDiagnostics);
            assertTrue(
                    receivedDiagnostics.stream()
                            .anyMatch(d -> d.owner().equals(ownerKey)
                                    && d.eventType().equals(BackupLifecycleEvent.Before.class.getName())
                                    && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED),
                    () -> "Missing expected SUBSCRIBER_FAILED diagnostic in " + receivedDiagnostics);

            // 3. Slow async Python subscriber must report SUBSCRIBER_SLOW once per (owner, eventType) route.
            broker.publishRuntimeSync(
                    new PluginLifecycleEvent.Before("slow.p1", 1L, PluginLifecycleEvent.Phase.ENABLE));
            assertTrue(
                    slowDiagLatch.await(5, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_SLOW diagnostic, got: " + receivedDiagnostics);

            // Trigger a second slow delivery on the exact same route and wait briefly to confirm deduplication.
            broker.publishRuntimeSync(
                    new PluginLifecycleEvent.Before("slow.p2", 2L, PluginLifecycleEvent.Phase.ENABLE));
            Thread.sleep(250L);

            final long slowCount = receivedDiagnostics.stream()
                    .filter(d -> d.owner().equals(ownerKey)
                            && d.eventType().equals(PluginLifecycleEvent.Before.class.getName())
                            && d.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW)
                    .count();
            assertEquals(1L, slowCount, () -> "SUBSCRIBER_SLOW must be deduplicated per route: " + receivedDiagnostics);

            // Fast CubismOperationLifecycleEvent.Before must never have produced any diagnostic.
            final long fastDiagCount = receivedDiagnostics.stream()
                    .filter(d -> d.eventType().equals(CubismOperationLifecycleEvent.Before.class.getName()))
                    .count();
            assertEquals(0L, fastDiagCount, () -> "Fast callback must emit no diagnostics: " + receivedDiagnostics);

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void pythonAsyncBurstPreservesPerOwnerFifoAndSurvivesSystemExitBaseException() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> receivedDiagnostics = new CopyOnWriteArrayList<>();
        final CountDownLatch systemExitDiagLatch = new CountDownLatch(1);
        final CountDownLatch burstCompleteLatch = new CountDownLatch(1);

        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                256,
                diag -> {
                    receivedDiagnostics.add(diag);
                    if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED) {
                        if (diag.eventType().equals(BackupLifecycleEvent.Before.class.getName())) {
                            systemExitDiagLatch.countDown();
                        } else if (diag.eventType().equals(CubismOperationLifecycleEvent.Before.class.getName())) {
                            burstCompleteLatch.countDown();
                        }
                    }
                },
                ignored -> {},
                Duration.ofSeconds(2));

        final RuntimeEventBroker.Owner owner = broker.admit("test.async.fifo.baseexception");
        final PluginEventOwnerKey ownerKey = owner.key();
        final DisposableScope scope = new DisposableScope();

        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        final List<PluginPermission> granted = permIds.stream()
                .map(PythonAsyncCallbackTelemetryIntegrationTest::perm)
                .toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, ownerKey, PermissionChecker.from(granted));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/async-fifo-baseexception");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        final int burstCount = 120;
        Files.writeString(entry, """
                import time
                from turboism import subscribe_event
                from turboism.cubism.backup import BackupLifecycleEvent
                from turboism.cubism.event import CubismOperationLifecycleEvent

                seen = []

                @subscribe_event(CubismOperationLifecycleEvent.Before)
                def on_op(event):
                    seq = event.operation.sequence
                    if seq %% 30 == 0:
                        time.sleep(0.004)
                    seen.append(seq)
                    if len(seen) == %d:
                        raise RuntimeError("BURST_DONE_SIGNAL")

                @subscribe_event(BackupLifecycleEvent.Before)
                def on_backup_sys_exit(event):
                    raise SystemExit(1)

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    expected = list(range(1, %d))
                    assert seen == expected, f"FIFO violation: len={len(seen)}, first10={seen[:10]}, last5={seen[-5:]}"

                def shutdown():
                    pass
                """.formatted(burstCount + 1, burstCount + 2));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.async.fifo.baseexception", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            // 1. Send 120 mixed slow/fast async events to the same owner.
            for (int i = 1; i <= burstCount; i++) {
                final CubismOperationEvent op = new CubismOperationEvent(
                        i, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
                broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(op));
            }

            // 2. Trigger SystemExit(1) inside an async subscriber for the same owner.
            broker.publishRuntimeSync(new BackupLifecycleEvent.Before("trigger-system-exit"));
            assertTrue(
                    systemExitDiagLatch.await(10, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_FAILED diagnostic for SystemExit, got: " + receivedDiagnostics);

            // 3. Send one more event after SystemExit(1) to prove the worker thread survived.
            final CubismOperationEvent finalOp = new CubismOperationEvent(
                    burstCount + 1,
                    CubismOperation.UNDO,
                    CubismOperationOrigin.UNDO,
                    Optional.empty(),
                    Optional.empty());
            broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(finalOp));

            assertTrue(
                    burstCompleteLatch.await(15, TimeUnit.SECONDS),
                    "Expected all 121 async events to be delivered after SystemExit");

            // disable() asserts seen == [1, 2, ..., 121] strictly in FIFO order.
            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private static PluginPermission perm(final String id) {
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
