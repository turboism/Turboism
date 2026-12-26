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
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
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
    void multiSurfaceKeyedRetentionReplaysLiveSurfacesInOrderAndEvictsClosedSurfaces() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final HostTableSurface table1 = stubProxy(HostTableSurface.class);
            final HostTableSurface table2 = stubProxy(HostTableSurface.class);
            final HostPanelSurface panel1 = stubProxy(HostPanelSurface.class);
            final HostPanelSurface panel2 = stubProxy(HostPanelSurface.class);
            final Object tableKey1 = new Object();
            final Object tableKey2 = new Object();
            final Object panelKey1 = new Object();
            final Object panelKey2 = new Object();

            broker.publishRuntimeRetained(new HostTableEvent(HostTableEvent.Kind.OPENED, table1), tableKey1);
            broker.publishRuntimeRetained(new HostTableEvent(HostTableEvent.Kind.OPENED, table2), tableKey2);
            broker.publishRuntimeRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, panel1), panelKey1);
            broker.publishRuntimeRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, panel2), panelKey2);

            // Late subscriber receives both open tables and both open panels in publication order on UI thread.
            final RuntimeEventBroker.Owner activeOwner = broker.admit("dev.example.multi-surface-active");
            final PluginEventBus activeBus =
                    new PluginEventBus(broker, activeOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final List<HostTableEvent> activeTables = new CopyOnWriteArrayList<>();
            final List<HostPanelSurfaceEvent> activePanels = new CopyOnWriteArrayList<>();
            final AtomicBoolean deliveredOnEdt = new AtomicBoolean(true);
            final CountDownLatch initialReplayed = new CountDownLatch(4);
            final CountDownLatch closedDelivered = new CountDownLatch(2);
            activeBus.subscribe(HostTableEvent.class, EventPriority.NORMAL, EventThreadAffinity.UI, event -> {
                if (!SwingUtilities.isEventDispatchThread()) {
                    deliveredOnEdt.set(false);
                }
                activeTables.add(event);
                if (event.kind() == HostTableEvent.Kind.OPENED) {
                    initialReplayed.countDown();
                } else {
                    closedDelivered.countDown();
                }
            });
            activeBus.subscribe(HostPanelSurfaceEvent.class, event -> {
                activePanels.add(event);
                if (event.kind() == HostPanelSurfaceEvent.Kind.OPENED) {
                    initialReplayed.countDown();
                } else {
                    closedDelivered.countDown();
                }
            });
            activeOwner.activate();

            assertTrue(initialReplayed.await(2, TimeUnit.SECONDS));
            assertTrue(deliveredOnEdt.get(), "UI-affinity surface replay must execute on Swing EDT");
            assertEquals(2, activeTables.size());
            assertTrue(activeTables.get(0).surface() == table1
                    && activeTables.get(1).surface() == table2);
            assertEquals(2, activePanels.size());
            assertTrue(activePanels.get(0).surface() == panel1
                    && activePanels.get(1).surface() == panel2);

            // Close table1 and panel1: active subscriber sees live CLOSED; new late subscriber sees only table2/panel2.
            broker.publishRuntimeEvictingRetained(new HostTableEvent(HostTableEvent.Kind.CLOSED, table1), tableKey1);
            broker.publishRuntimeEvictingRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.CLOSED, panel1), panelKey1);
            assertTrue(closedDelivered.await(2, TimeUnit.SECONDS));
            assertEquals(HostTableEvent.Kind.CLOSED, activeTables.get(2).kind());
            assertTrue(activeTables.get(2).surface() == table1);
            assertEquals(HostPanelSurfaceEvent.Kind.CLOSED, activePanels.get(2).kind());
            assertTrue(activePanels.get(2).surface() == panel1);

            final RuntimeEventBroker.Owner lateAfterPartialClose = broker.admit("dev.example.multi-surface-partial");
            final PluginEventBus partialBus = new PluginEventBus(
                    broker, lateAfterPartialClose.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final List<HostTableEvent> partialTables = new CopyOnWriteArrayList<>();
            final List<HostPanelSurfaceEvent> partialPanels = new CopyOnWriteArrayList<>();
            final CountDownLatch partialLatch = new CountDownLatch(2);
            partialBus.subscribe(HostTableEvent.class, event -> {
                partialTables.add(event);
                partialLatch.countDown();
            });
            partialBus.subscribe(HostPanelSurfaceEvent.class, event -> {
                partialPanels.add(event);
                partialLatch.countDown();
            });
            lateAfterPartialClose.activate();

            assertTrue(partialLatch.await(2, TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertEquals(1, partialTables.size());
            assertEquals(HostTableEvent.Kind.OPENED, partialTables.get(0).kind());
            assertTrue(partialTables.get(0).surface() == table2);
            assertEquals(1, partialPanels.size());
            assertEquals(HostPanelSurfaceEvent.Kind.OPENED, partialPanels.get(0).kind());
            assertTrue(partialPanels.get(0).surface() == panel2);

            // Close remaining surfaces: a new late subscriber receives zero events.
            broker.publishRuntimeEvictingRetained(new HostTableEvent(HostTableEvent.Kind.CLOSED, table2), tableKey2);
            broker.publishRuntimeEvictingRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.CLOSED, panel2), panelKey2);
            final RuntimeEventBroker.Owner lateAfterAllClosed = broker.admit("dev.example.multi-surface-empty");
            final PluginEventBus emptyBus = new PluginEventBus(
                    broker, lateAfterAllClosed.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final List<HostTableEvent> emptyTables = new CopyOnWriteArrayList<>();
            final List<HostPanelSurfaceEvent> emptyPanels = new CopyOnWriteArrayList<>();
            emptyBus.subscribe(HostTableEvent.class, emptyTables::add);
            emptyBus.subscribe(HostPanelSurfaceEvent.class, emptyPanels::add);
            lateAfterAllClosed.activate();
            broker.awaitPendingDeliveries(Duration.ofSeconds(1));
            assertTrue(emptyTables.isEmpty(), "late subscriber must receive zero table events after all close");
            assertTrue(emptyPanels.isEmpty(), "late subscriber must receive zero panel events after all close");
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
