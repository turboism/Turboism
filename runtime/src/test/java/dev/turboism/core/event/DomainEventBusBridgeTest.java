package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for Requirement 4: verifies that the 5 bridged domain events enforce their domain
 * permissions on {@link PluginEventBus}, support retained replay where applicable, and honor the
 * plugin unload barrier.
 */
class DomainEventBusBridgeTest {

    @Test
    void bridgedDomainEventsEnforceDomainPermissionsOnPluginEventBus() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PluginEventBus deniedBus =
                    new PluginEventBus(broker, broker.pluginOwner("dev.example.denied"), denyAllExceptEventSubscribe());

            assertThrows(
                    CubismPermissionException.class,
                    () -> deniedBus.subscribe(MirrorConflictEvent.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> deniedBus.subscribe(MirrorRelationHealthEvent.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class, () -> deniedBus.subscribe(PreviewFocusEvent.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class, () -> deniedBus.subscribe(HostTableEvent.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> deniedBus.subscribe(HostPanelSurfaceEvent.class, ignored -> {}));

            final PluginEventBus modelObserveBus = new PluginEventBus(
                    broker,
                    broker.pluginOwner("dev.example.observe"),
                    allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
            final Registration conflictReg = modelObserveBus.subscribe(MirrorConflictEvent.class, ignored -> {});
            final Registration healthReg = modelObserveBus.subscribe(MirrorRelationHealthEvent.class, ignored -> {});
            conflictReg.close();
            healthReg.close();

            final PluginEventBus viewportBus = new PluginEventBus(
                    broker,
                    broker.pluginOwner("dev.example.viewport"),
                    allowOnly(PermissionIds.TURBOISM_UI_VIEWPORT_READ));
            final Registration focusReg = viewportBus.subscribe(PreviewFocusEvent.class, ignored -> {});
            focusReg.close();

            final PluginEventBus modelWriteBus = new PluginEventBus(
                    broker,
                    broker.pluginOwner("dev.example.write"),
                    allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final Registration tableReg = modelWriteBus.subscribe(HostTableEvent.class, ignored -> {});
            final Registration panelReg = modelWriteBus.subscribe(HostPanelSurfaceEvent.class, ignored -> {});
            tableReg.close();
            panelReg.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void retainedSurfaceEventsReplayOnceToLateSubscribersAndStopAfterUnload() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final HostTableSurface tableSurface = stubProxy(HostTableSurface.class);
            final HostPanelSurface panelSurface = stubProxy(HostPanelSurface.class);
            final HostTableEvent tableEvent = new HostTableEvent(HostTableEvent.Kind.OPENED, tableSurface);
            final HostPanelSurfaceEvent panelEvent =
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, panelSurface);

            broker.publishRuntimeRetained(tableEvent);
            broker.publishRuntimeRetained(panelEvent);

            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.late-surface");
            final PluginEventBus lateBus =
                    new PluginEventBus(broker, lateOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final CountDownLatch replayed = new CountDownLatch(2);
            final AtomicInteger tableCount = new AtomicInteger();
            final AtomicReference<HostPanelSurfaceEvent> observedPanel = new AtomicReference<>();
            lateBus.subscribe(HostTableEvent.class, event -> {
                tableCount.incrementAndGet();
                replayed.countDown();
            });
            lateBus.subscribe(HostPanelSurfaceEvent.class, event -> {
                observedPanel.set(event);
                replayed.countDown();
            });
            lateOwner.activate();

            assertTrue(replayed.await(1, TimeUnit.SECONDS));
            assertEquals(1, tableCount.get());
            assertEquals(panelEvent, observedPanel.get());

            lateOwner.beginClosing();
            broker.publishRuntimeRetained(new HostTableEvent(HostTableEvent.Kind.CLOSED, tableSurface));
            assertEquals(1, tableCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void mirrorEventsHonorUnloadBarrier() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.mirror-unload");
            final AtomicInteger received = new AtomicInteger();
            final CountDownLatch first = new CountDownLatch(1);
            broker.subscribe(owner.key(), MirrorRelationHealthEvent.class, event -> {
                received.incrementAndGet();
                first.countDown();
            });
            owner.activate();

            broker.publishRuntime(new MirrorRelationHealthEvent("r1", "m1", MirrorRelationHealthStatus.HEALTHY, "ok"));
            assertTrue(first.await(1, TimeUnit.SECONDS));
            assertEquals(1, received.get());

            owner.beginClosing();
            broker.publishRuntime(
                    new MirrorRelationHealthEvent("r1", "m1", MirrorRelationHealthStatus.PAUSED, "paused"));
            assertEquals(1, received.get());
        } finally {
            scheduler.shutdown();
        }
    }

    private static <T> T stubProxy(final Class<T> iface) {
        return iface.cast(
                Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> null));
    }

    private static PermissionChecker denyAllExceptEventSubscribe() {
        return (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                return;
            }
            throw new CubismPermissionException("missing " + permissionId);
        };
    }

    private static PermissionChecker allowOnly(final String allowedPermission) {
        return (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId) || allowedPermission.equals(permissionId)) {
                return;
            }
            throw new CubismPermissionException("missing " + permissionId);
        };
    }
}
