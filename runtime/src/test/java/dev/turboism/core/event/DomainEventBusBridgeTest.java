package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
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
                    CubismPermissionException.class,
                    () -> deniedBus.subscribe(MirrorParametersAutoMappedEvent.class, ignored -> {}));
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
            final Registration autoMapReg =
                    modelObserveBus.subscribe(MirrorParametersAutoMappedEvent.class, ignored -> {});
            final Registration tableReg = modelObserveBus.subscribe(HostTableEvent.class, ignored -> {});
            final Registration panelReg = modelObserveBus.subscribe(HostPanelSurfaceEvent.class, ignored -> {});
            conflictReg.close();
            healthReg.close();
            autoMapReg.close();
            tableReg.close();
            panelReg.close();

            final PluginEventBus viewportBus = new PluginEventBus(
                    broker,
                    broker.pluginOwner("dev.example.viewport"),
                    allowOnly(PermissionIds.TURBOISM_UI_VIEWPORT_READ));
            final Registration focusReg = viewportBus.subscribe(PreviewFocusEvent.class, ignored -> {});
            focusReg.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void retainedSurfaceEventsReplayOnceToLateSubscribersAndStopAfterUnload() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final HostTableSurface tableSurface = stubTableSurface("table-retained");
            final HostPanelSurface panelSurface = stubPanelSurface("panel-retained");
            final HostTableEvent tableEvent = new HostTableEvent(HostTableEvent.Kind.OPENED, tableSurface);
            final HostPanelSurfaceEvent panelEvent =
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, panelSurface);

            broker.publishRuntimeRetained(tableEvent);
            broker.publishRuntimeRetained(panelEvent);

            final RuntimeEventBroker.Owner lateOwner = broker.admit("dev.example.late-surface");
            final PluginEventBus lateBus =
                    new PluginEventBus(broker, lateOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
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
            assertEquals(HostPanelSurfaceEvent.Kind.OPENED, observedPanel.get().kind());
            assertEquals("panel-retained", observedPanel.get().surface().surfaceId());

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
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, dev.turboism.ui.host.EdtDispatch::postDeferred);
            final HostTableSurface table1 = stubTableSurface("table-1");
            final HostTableSurface table2 = stubTableSurface("table-2");
            final HostPanelSurface panel1 = stubPanelSurface("panel-1");
            final HostPanelSurface panel2 = stubPanelSurface("panel-2");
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
            final PluginEventBus activeBus = new PluginEventBus(
                    broker, activeOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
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
            assertEquals("table-1", activeTables.get(0).surface().tableId());
            assertEquals("table-2", activeTables.get(1).surface().tableId());
            assertEquals(2, activePanels.size());
            assertEquals("panel-1", activePanels.get(0).surface().surfaceId());
            assertEquals("panel-2", activePanels.get(1).surface().surfaceId());

            // Close table1 and panel1: active subscriber sees live CLOSED; new late subscriber sees only table2/panel2.
            broker.publishRuntimeEvictingRetained(new HostTableEvent(HostTableEvent.Kind.CLOSED, table1), tableKey1);
            broker.publishRuntimeEvictingRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.CLOSED, panel1), panelKey1);
            assertTrue(closedDelivered.await(2, TimeUnit.SECONDS));
            assertEquals(HostTableEvent.Kind.CLOSED, activeTables.get(2).kind());
            assertEquals("table-1", activeTables.get(2).surface().tableId());
            assertEquals(HostPanelSurfaceEvent.Kind.CLOSED, activePanels.get(2).kind());
            assertEquals("panel-1", activePanels.get(2).surface().surfaceId());

            final RuntimeEventBroker.Owner lateAfterPartialClose = broker.admit("dev.example.multi-surface-partial");
            final PluginEventBus partialBus = new PluginEventBus(
                    broker, lateAfterPartialClose.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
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
            assertEquals("table-2", partialTables.get(0).surface().tableId());
            assertEquals(1, partialPanels.size());
            assertEquals(HostPanelSurfaceEvent.Kind.OPENED, partialPanels.get(0).kind());
            assertEquals("panel-2", partialPanels.get(0).surface().surfaceId());

            // Close remaining surfaces: a new late subscriber receives zero events.
            broker.publishRuntimeEvictingRetained(new HostTableEvent(HostTableEvent.Kind.CLOSED, table2), tableKey2);
            broker.publishRuntimeEvictingRetained(
                    new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.CLOSED, panel2), panelKey2);
            final RuntimeEventBroker.Owner lateAfterAllClosed = broker.admit("dev.example.multi-surface-empty");
            final PluginEventBus emptyBus = new PluginEventBus(
                    broker, lateAfterAllClosed.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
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
    void observeOnlySurfaceSubscribersMayReadButMutationsRequireModelWrite() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final AtomicInteger tableWrites = new AtomicInteger();
            final AtomicInteger panelWrites = new AtomicInteger();
            final HostTableSurface tableSurface = recordingTableSurface("physics-groups", tableWrites);
            final HostPanelSurface panelSurface = recordingPanelSurface("physics-sim-params", panelWrites);

            final RuntimeEventBroker.Owner observeOwner = broker.admit("dev.example.surface-observe-only");
            final PluginEventBus observeBus = new PluginEventBus(
                    broker, observeOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
            final AtomicReference<HostTableSurface> observeTableRef = new AtomicReference<>();
            final AtomicReference<HostPanelSurface> observePanelRef = new AtomicReference<>();
            final CountDownLatch observeLatch = new CountDownLatch(2);
            observeBus.subscribe(HostTableEvent.class, event -> {
                observeTableRef.set(event.surface());
                observeLatch.countDown();
            });
            observeBus.subscribe(HostPanelSurfaceEvent.class, event -> {
                observePanelRef.set(event.surface());
                observeLatch.countDown();
            });
            observeOwner.activate();

            final RuntimeEventBroker.Owner writeOwner = broker.admit("dev.example.surface-observe-and-write");
            final PluginEventBus writeBus = new PluginEventBus(
                    broker,
                    writeOwner.key(),
                    allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final AtomicReference<HostTableSurface> writeTableRef = new AtomicReference<>();
            final AtomicReference<HostPanelSurface> writePanelRef = new AtomicReference<>();
            final CountDownLatch writeLatch = new CountDownLatch(2);
            writeBus.subscribe(HostTableEvent.class, event -> {
                writeTableRef.set(event.surface());
                writeLatch.countDown();
            });
            writeBus.subscribe(HostPanelSurfaceEvent.class, event -> {
                writePanelRef.set(event.surface());
                writeLatch.countDown();
            });
            writeOwner.activate();

            final RuntimeEventBroker.Owner internalOwner = broker.admit("runtime.internal.surface-coordinator");
            broker.bindOwnerPermissions(internalOwner.key(), allowOnly(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE));
            final AtomicReference<HostTableSurface> internalTableRef = new AtomicReference<>();
            final CountDownLatch internalLatch = new CountDownLatch(1);
            broker.subscribeInternal(internalOwner.key(), HostTableEvent.class, EventPriority.NORMAL, event -> {
                internalTableRef.set(event.surface());
                internalLatch.countDown();
            });
            internalOwner.activate();

            broker.publishRuntimeRetained(new HostTableEvent(HostTableEvent.Kind.OPENED, tableSurface));
            broker.publishRuntimeRetained(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, panelSurface));

            assertTrue(observeLatch.await(2, TimeUnit.SECONDS));
            assertTrue(writeLatch.await(2, TimeUnit.SECONDS));
            assertTrue(internalLatch.await(2, TimeUnit.SECONDS));

            // Observe-only subscriber may read surface metadata and subscribe to state updates.
            final HostTableSurface observedTable = observeTableRef.get();
            final HostPanelSurface observedPanel = observePanelRef.get();
            assertEquals("physics-groups", observedTable.tableId());
            assertEquals("scope-1", observedTable.scopeId());
            assertEquals(List.of(), observedTable.rows());
            observedTable.subscribeRowChanges(ignored -> {}).close();
            assertEquals("physics-sim-params", observedPanel.surfaceId());
            assertEquals(Optional.empty(), observedPanel.physicsParameterState());
            observedPanel.subscribePhysicsParameterState(ignored -> {}).close();

            // Observe-only subscriber is blocked from mutating host surfaces.
            assertThrows(
                    CubismPermissionException.class,
                    () -> observedTable.applyRowEnabledStates(Map.of("row-1", Boolean.TRUE)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observedTable.setColumnHeaderCheckBox(0, HeaderCheckState.SELECTED, () -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observedTable.updateColumnHeaderCheckBox(0, HeaderCheckState.UNSELECTED));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observedPanel.attachSectionedContent(SlotPosition.TOP, List.of(), null));
            assertThrows(
                    CubismPermissionException.class, () -> observedPanel.updateSectionedContent(() -> {}, List.of()));
            assertEquals(0, tableWrites.get());
            assertEquals(0, panelWrites.get());

            // Subscriber holding both observe and write permissions may execute write methods.
            final HostTableSurface writableTable = writeTableRef.get();
            final HostPanelSurface writablePanel = writePanelRef.get();
            writableTable.applyRowEnabledStates(Map.of("row-1", Boolean.TRUE));
            writableTable
                    .setColumnHeaderCheckBox(0, HeaderCheckState.SELECTED, () -> {})
                    .close();
            writableTable.updateColumnHeaderCheckBox(0, HeaderCheckState.UNSELECTED);
            final Registration attached = writablePanel.attachSectionedContent(SlotPosition.TOP, List.of(), null);
            writablePanel.updateSectionedContent(attached, List.of());
            attached.close();
            assertEquals(3, tableWrites.get());
            assertEquals(2, panelWrites.get());

            // Internal runtime subscriptions without permission filtering receive the unwrapped surface.
            assertTrue(internalTableRef.get() == tableSurface);
            internalTableRef.get().applyRowEnabledStates(Map.of("row-1", Boolean.FALSE));
            assertEquals(4, tableWrites.get());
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

    private static HostTableSurface stubTableSurface(final String tableId) {
        return recordingTableSurface(tableId, new AtomicInteger());
    }

    private static HostPanelSurface stubPanelSurface(final String surfaceId) {
        return recordingPanelSurface(surfaceId, new AtomicInteger());
    }

    private static HostTableSurface recordingTableSurface(final String tableId, final AtomicInteger writeCount) {
        return new HostTableSurface() {
            @Override
            public String tableId() {
                return tableId;
            }

            @Override
            public String scopeId() {
                return "scope-1";
            }

            @Override
            public List<HostTableRow> rows() {
                return List.of();
            }

            @Override
            public Registration setColumnHeaderCheckBox(
                    final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
                writeCount.incrementAndGet();
                return () -> {};
            }

            @Override
            public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
                writeCount.incrementAndGet();
            }

            @Override
            public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
                return () -> {};
            }

            @Override
            public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
                writeCount.incrementAndGet();
            }
        };
    }

    private static HostPanelSurface recordingPanelSurface(final String surfaceId, final AtomicInteger writeCount) {
        return new HostPanelSurface() {
            @Override
            public String surfaceId() {
                return surfaceId;
            }

            @Override
            public Registration attachSectionedContent(
                    final SlotPosition position,
                    final List<HostPanelSection> sections,
                    final Consumer<String> onSectionHeaderClick) {
                writeCount.incrementAndGet();
                return () -> {};
            }

            @Override
            public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
                writeCount.incrementAndGet();
            }

            @Override
            public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
                return Optional.empty();
            }

            @Override
            public Registration subscribePhysicsParameterState(
                    final Consumer<PhysicsSimulatorParameterState> listener) {
                return () -> {};
            }
        };
    }

    private static PermissionChecker denyAllExceptEventSubscribe() {
        return (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                return;
            }
            throw new CubismPermissionException("missing " + permissionId);
        };
    }

    private static PermissionChecker allowOnly(final String... allowedPermissions) {
        final Set<String> allowed = Set.of(allowedPermissions);
        return (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId) || allowed.contains(permissionId)) {
                return;
            }
            throw new CubismPermissionException("missing " + permissionId);
        };
    }
}
