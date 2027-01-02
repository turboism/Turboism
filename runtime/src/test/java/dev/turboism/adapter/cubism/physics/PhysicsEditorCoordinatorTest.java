package dev.turboism.adapter.cubism.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterOverview;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterPanelSurface;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableModel;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

@SwingUiTest
class PhysicsEditorCoordinatorTest {

    @Test
    void brokerBackedCoordinatorCleansUpModelOnCloseEventAndDetachesListenersOnClose() {
        final dev.turboism.core.event.RuntimeEventBroker broker =
                dev.turboism.core.event.RuntimeEventBroker.synchronousOnly();
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.attachEventBroker(broker);
        final AtomicInteger tableEvents = new AtomicInteger();
        final AtomicInteger panelEvents = new AtomicInteger();
        coordinator.subscribeTables(
                HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, ignored -> tableEvents.incrementAndGet());
        coordinator.subscribeSurfaces(
                HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID,
                ignored -> panelEvents.incrementAndGet());

        // Publish a model close event through the broker to verify self-subscribed cleanup executes cleanly.
        final var operation = new dev.turboism.sdk.cubism.ProjectFileOperation(
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE,
                java.util.Optional.of("model-close-test"),
                "Model",
                java.util.Optional.empty());
        final var snapshot = new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model-close-test",
                "Model",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of(),
                List.of());
        final var result = new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                operation, java.util.Optional.of(snapshot), true, java.util.Optional.empty());
        broker.publishRuntimeSync(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(result));

        coordinator.close();
        assertFalse(
                broker.hasObserversFor(dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After.class),
                "PhysicsEditorCoordinator must unsubscribe from ProjectFileLifecycleEvent.After on close");
    }

    @Test
    void pluginScopedHostSurfacesIsolateOwnersDispatchRowAndParameterStateAsyncAndPreserveOwnersOnMigration()
            throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final List<dev.turboism.core.event.RuntimeEventBroker.SubscriberFailure> failures =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, failures::add);
        final dev.turboism.core.event.RuntimeEventBroker.Owner ownerA = broker.admit("physics-plugin-a");
        final dev.turboism.core.event.RuntimeEventBroker.Owner ownerB = broker.admit("physics-plugin-b");
        ownerA.activate();
        ownerB.activate();

        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        try {
            final HostTableSurfaceService tableServiceA =
                    dev.turboism.kernel.context.PluginScopedHostSurfaceServices.tableService(
                            coordinator, ownerA.key(), scopeA);
            final HostTableSurfaceService tableServiceB =
                    dev.turboism.kernel.context.PluginScopedHostSurfaceServices.tableService(
                            coordinator, ownerB.key(), scopeB);
            final HostPanelSurfaceService panelServiceA =
                    dev.turboism.kernel.context.PluginScopedHostSurfaceServices.panelService(
                            coordinator, ownerA.key(), scopeA);
            final HostPanelSurfaceService panelServiceB =
                    dev.turboism.kernel.context.PluginScopedHostSurfaceServices.panelService(
                            coordinator, ownerB.key(), scopeB);

            final AtomicReference<HostTableSurface> tableA = new AtomicReference<>();
            final AtomicReference<HostTableSurface> tableB = new AtomicReference<>();
            final AtomicBoolean tableLifecycleRanOnEdt = new AtomicBoolean();
            final AtomicInteger tableACalls = new AtomicInteger();
            final AtomicReference<HostPanelSurface> panelSurfaceA = new AtomicReference<>();
            final AtomicReference<HostPanelSurface> panelSurfaceB = new AtomicReference<>();
            final AtomicBoolean panelLifecycleRanOnEdt = new AtomicBoolean();
            final AtomicInteger panelACalls = new AtomicInteger();

            // Subscribe BEFORE attaching the scheduled broker to verify attachEventBroker preserves exact owner keys.
            tableServiceA.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
                tableACalls.incrementAndGet();
                if (event.kind() == HostTableEvent.Kind.OPENED) {
                    tableA.set(event.surface());
                    throw new RuntimeException("plugin-a table lifecycle failure");
                }
            });
            tableServiceB.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
                if (event.kind() == HostTableEvent.Kind.OPENED) {
                    tableLifecycleRanOnEdt.set(SwingUtilities.isEventDispatchThread());
                    tableB.set(event.surface());
                }
            });
            panelServiceA.subscribeSurfaces(HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, event -> {
                panelACalls.incrementAndGet();
                if (event.kind() == HostPanelSurfaceEvent.Kind.OPENED) {
                    panelSurfaceA.set(event.surface());
                    throw new RuntimeException("plugin-a panel lifecycle failure");
                }
            });
            panelServiceB.subscribeSurfaces(HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, event -> {
                if (event.kind() == HostPanelSurfaceEvent.Kind.OPENED) {
                    panelLifecycleRanOnEdt.set(SwingUtilities.isEventDispatchThread());
                    panelSurfaceB.set(event.surface());
                }
            });

            coordinator.attachEventBroker(broker);

            // 1. Table lifecycle stays synchronous on EDT while isolating plugin A's failure.
            final Outer outer = new Outer(false, true);
            final Panel tablePanel = onEdt(() -> new Panel(outer));
            onEdt(() -> coordinator.onPanelConstructed(tablePanel, PROFILE));
            flushEdt();

            assertNotNull(tableA.get());
            assertNotNull(tableB.get());
            assertTrue(tableLifecycleRanOnEdt.get(), "table OPENED lifecycle event must run synchronously on EDT");
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> ownerA.key().equals(f.owner())
                                    && PhysicsEditorCoordinator.TABLE_LIFECYCLE_OPERATION_ID.equals(f.operationId())),
                    "table lifecycle failure must be attributed to ownerA with exact operationId");

            // 2. Table row changes dispatch asynchronously without blocking EDT, isolating ownerA failure.
            final java.util.concurrent.CountDownLatch rowABlocked = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch releaseRowA = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch rowBDelivered = new java.util.concurrent.CountDownLatch(1);
            tableA.get().subscribeRowChanges(rows -> {
                rowABlocked.countDown();
                try {
                    releaseRowA.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                throw new RuntimeException("plugin-a row listener failure");
            });
            tableB.get().subscribeRowChanges(rows -> {
                if (rows.size() == 2 && rows.get(0).enabled()) {
                    rowBDelivered.countDown();
                }
            });

            onEdt(() -> {
                outer.sources.get(0).setEnable(true);
                tablePanel.table.getModel().setValueAt(true, 0, 0);
            });
            // EDT returned immediately while plugin A is blocked on releaseRowA.
            assertTrue(rowABlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(
                    rowBDelivered.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "plugin B must receive table row changes while plugin A is blocked");
            releaseRowA.countDown();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> ownerA.key().equals(f.owner())
                                    && PhysicsEditorCoordinator.TABLE_ROWS_OPERATION_ID.equals(f.operationId())),
                    "table row failure must be attributed to ownerA with exact operationId");

            // 3. Panel lifecycle stays synchronous on EDT while isolating plugin A's failure.
            final SimulatorPanelFixture fixture = SimulatorPanelFixture.create();
            onEdt(() -> coordinator.onParameterPanelConstructed(fixture.parameterPanel));
            flushEdt();

            assertNotNull(panelSurfaceA.get());
            assertNotNull(panelSurfaceB.get());
            assertTrue(panelLifecycleRanOnEdt.get(), "panel OPENED lifecycle event must run synchronously on EDT");
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> ownerA.key().equals(f.owner())
                                    && PhysicsEditorCoordinator.PANEL_LIFECYCLE_OPERATION_ID.equals(f.operationId())),
                    "panel lifecycle failure must be attributed to ownerA with exact operationId");

            // 4. Parameter state updates dispatch asynchronously without blocking EDT, isolating ownerA failure.
            final java.util.concurrent.CountDownLatch paramABlocked = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch releaseParamA = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch paramBGroupB = new java.util.concurrent.CountDownLatch(1);
            final AtomicInteger paramACalls = new AtomicInteger();
            panelSurfaceA.get().subscribePhysicsParameterState(state -> {
                if ("Group B".equals(state.selectedGroupName())) {
                    paramACalls.incrementAndGet();
                    paramABlocked.countDown();
                    try {
                        releaseParamA.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    throw new RuntimeException("plugin-a parameter state failure");
                }
            });
            panelSurfaceB.get().subscribePhysicsParameterState(state -> {
                if ("Group B".equals(state.selectedGroupName())) {
                    paramBGroupB.countDown();
                }
            });
            flushEdt();

            fixture.settingsSet.select("group-b");
            onEdt(() -> fixture.borderComponent.add(new JLabel("trigger-async-refresh")));
            // EDT returned immediately while plugin A is blocked on releaseParamA.
            assertTrue(paramABlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(
                    paramBGroupB.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "plugin B must receive parameter state while plugin A is blocked");
            releaseParamA.countDown();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertTrue(
                    failures.stream()
                            .anyMatch(f -> ownerA.key().equals(f.owner())
                                    && NativePhysicsParameterPanelSurface.PARAMETER_STATE_OPERATION_ID.equals(
                                            f.operationId())),
                    "parameter state failure must be attributed to ownerA with exact operationId");

            // 5. Closing scopeA stops plugin A from receiving further updates while plugin B remains active.
            final int tableCallsBeforeClose = tableACalls.get();
            final int paramCallsBeforeClose = paramACalls.get();
            scopeA.close();
            ownerA.beginClosing();
            final java.util.concurrent.CountDownLatch paramBGroupA = new java.util.concurrent.CountDownLatch(1);
            panelSurfaceB.get().subscribePhysicsParameterState(state -> {
                if ("Group A".equals(state.selectedGroupName())) {
                    paramBGroupA.countDown();
                }
            });
            fixture.settingsSet.select("group-a");
            onEdt(() -> fixture.borderComponent.add(new JLabel("trigger-after-scopeA-close")));
            assertTrue(paramBGroupA.await(2, java.util.concurrent.TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(paramCallsBeforeClose, paramACalls.get(), "closed scopeA must not receive parameter updates");
            assertEquals(tableCallsBeforeClose, tableACalls.get());
        } finally {
            scopeA.close();
            scopeB.close();
            coordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void eventBusReplaysConcurrentTablesEvictsDisposedTableAndAllowsGcOfClosedPanel() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);

            final AtomicReference<Panel> panel1Holder =
                    new AtomicReference<>(onEdt(() -> new Panel(new Outer(true, false))));
            final AtomicReference<Panel> panel2Holder =
                    new AtomicReference<>(onEdt(() -> new Panel(new Outer(false, true))));
            final java.lang.ref.WeakReference<Panel> panel1Ref = new java.lang.ref.WeakReference<>(panel1Holder.get());
            final java.lang.ref.WeakReference<Panel> panel2Ref = new java.lang.ref.WeakReference<>(panel2Holder.get());

            onEdt(() -> {
                coordinator.onPanelConstructed(panel1Holder.get(), PROFILE);
                coordinator.onPanelConstructed(panel2Holder.get(), PROFILE);
            });
            flushEdt();

            // Late subscriber receives OPENED for both concurrent tables in publication order.
            final dev.turboism.core.event.RuntimeEventBroker.Owner activeOwner =
                    broker.admit("dev.example.physics-table-active");
            final List<HostTableEvent> activeEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch openedBoth = new java.util.concurrent.CountDownLatch(2);
            final java.util.concurrent.CountDownLatch closedFirst = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(activeOwner.key(), HostTableEvent.class, event -> {
                activeEvents.add(event);
                if (event.kind() == HostTableEvent.Kind.OPENED) {
                    openedBoth.countDown();
                } else if (event.kind() == HostTableEvent.Kind.CLOSED) {
                    closedFirst.countDown();
                }
            });
            activeOwner.activate();
            assertTrue(openedBoth.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, activeEvents.size());
            final AtomicReference<HostTableSurface> surface1Holder =
                    new AtomicReference<>(activeEvents.get(0).surface());
            final AtomicReference<HostTableSurface> surface2Holder =
                    new AtomicReference<>(activeEvents.get(1).surface());
            assertEquals(
                    HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID,
                    surface1Holder.get().tableId());
            assertEquals(
                    HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID,
                    surface2Holder.get().tableId());
            assertNotEquals(surface1Holder.get(), surface2Holder.get());

            // Mount and dispose panel1 to trigger CLOSED for table 1.
            final AtomicReference<JFrame> frame1Holder = new AtomicReference<>(onEdt(() -> {
                final JFrame frame = new JFrame("physics-table-1");
                frame.getContentPane().add(new JScrollPane(panel1Holder.get().table));
                frame.pack();
                return frame;
            }));
            flushEdt();
            onEdt(() -> {
                final JFrame frame = frame1Holder.getAndSet(null);
                frame.getContentPane().removeAll();
                frame.dispose();
            });
            flushEdt();

            assertTrue(closedFirst.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(3, activeEvents.size());
            assertEquals(HostTableEvent.Kind.CLOSED, activeEvents.get(2).kind());
            assertEquals(surface1Holder.get(), activeEvents.get(2).surface());

            // A new late subscriber receives only table 2 OPENED and zero CLOSED events.
            final dev.turboism.core.event.RuntimeEventBroker.Owner lateAfterOneClosed =
                    broker.admit("dev.example.physics-table-partial");
            final List<HostTableEvent> partialReplay = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch partialLatch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(lateAfterOneClosed.key(), HostTableEvent.class, event -> {
                partialReplay.add(event);
                partialLatch.countDown();
            });
            lateAfterOneClosed.activate();
            assertTrue(partialLatch.await(2, java.util.concurrent.TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(1, partialReplay.size());
            assertEquals(HostTableEvent.Kind.OPENED, partialReplay.get(0).kind());
            assertEquals(surface2Holder.get(), partialReplay.get(0).surface());

            // Clear strong references and close coordinator so panel2 is also evicted.
            activeEvents.clear();
            partialReplay.clear();
            surface1Holder.set(null);
            surface2Holder.set(null);
            activeOwner.beginClosing();
            lateAfterOneClosed.beginClosing();
            coordinator.close();
            flushEdt();

            // Late subscriber after coordinator close receives zero replayed events.
            final dev.turboism.core.event.RuntimeEventBroker.Owner lateAfterShutdown =
                    broker.admit("dev.example.physics-table-shutdown");
            final List<HostTableEvent> shutdownReplay = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(lateAfterShutdown.key(), HostTableEvent.class, shutdownReplay::add);
            lateAfterShutdown.activate();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertTrue(shutdownReplay.isEmpty(), "coordinator.close() must evict all retained table events");

            // Drop local references and confirm closed UI panels can be garbage collected.
            panel1Holder.set(null);
            panel2Holder.set(null);
            assertTrue(
                    awaitGarbageCollection(panel1Ref, panel2Ref),
                    "closed physics table panels must not be pinned in retained event storage");
        } finally {
            coordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void eventBusReplaysConcurrentParameterPanelsEvictsClosedPanelAndEvictsAllOnShutdown() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);

            final AtomicReference<SimulatorPanelFixture> fixture1Holder =
                    new AtomicReference<>(SimulatorPanelFixture.create());
            final AtomicReference<SimulatorPanelFixture> fixture2Holder =
                    new AtomicReference<>(SimulatorPanelFixture.create());
            final java.lang.ref.WeakReference<Object> panel1Ref =
                    new java.lang.ref.WeakReference<>(fixture1Holder.get().parameterPanel);
            final java.lang.ref.WeakReference<Object> panel2Ref =
                    new java.lang.ref.WeakReference<>(fixture2Holder.get().parameterPanel);

            onEdt(() -> {
                coordinator.onParameterPanelConstructed(fixture1Holder.get().parameterPanel);
                coordinator.onParameterPanelConstructed(fixture2Holder.get().parameterPanel);
            });
            flushEdt();

            // Late subscriber receives OPENED for both parameter panels in publication order.
            final dev.turboism.core.event.RuntimeEventBroker.Owner activeOwner =
                    broker.admit("dev.example.physics-panel-active");
            final List<HostPanelSurfaceEvent> activeEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch openedBoth = new java.util.concurrent.CountDownLatch(2);
            final java.util.concurrent.CountDownLatch closedFirst = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(activeOwner.key(), HostPanelSurfaceEvent.class, event -> {
                activeEvents.add(event);
                if (event.kind() == HostPanelSurfaceEvent.Kind.OPENED) {
                    openedBoth.countDown();
                } else if (event.kind() == HostPanelSurfaceEvent.Kind.CLOSED) {
                    closedFirst.countDown();
                }
            });
            activeOwner.activate();
            assertTrue(openedBoth.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, activeEvents.size());
            final AtomicReference<NativePhysicsParameterPanelSurface> surface1Holder = new AtomicReference<>(
                    (NativePhysicsParameterPanelSurface) activeEvents.get(0).surface());
            final AtomicReference<NativePhysicsParameterPanelSurface> surface2Holder = new AtomicReference<>(
                    (NativePhysicsParameterPanelSurface) activeEvents.get(1).surface());
            assertNotEquals(surface1Holder.get(), surface2Holder.get());

            // Close surface1: active subscriber sees live CLOSED; new late subscriber sees only surface2 OPENED.
            onEdt(() -> surface1Holder.get().close());
            flushEdt();
            assertTrue(closedFirst.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(3, activeEvents.size());
            assertEquals(HostPanelSurfaceEvent.Kind.CLOSED, activeEvents.get(2).kind());
            assertEquals(surface1Holder.get(), activeEvents.get(2).surface());

            final dev.turboism.core.event.RuntimeEventBroker.Owner latePartial =
                    broker.admit("dev.example.physics-panel-partial");
            final List<HostPanelSurfaceEvent> partialReplay = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch partialLatch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(latePartial.key(), HostPanelSurfaceEvent.class, event -> {
                partialReplay.add(event);
                partialLatch.countDown();
            });
            latePartial.activate();
            assertTrue(partialLatch.await(2, java.util.concurrent.TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(1, partialReplay.size());
            assertEquals(HostPanelSurfaceEvent.Kind.OPENED, partialReplay.get(0).kind());
            assertEquals(surface2Holder.get(), partialReplay.get(0).surface());

            // Shut down coordinator: late subscriber receives zero events and closed panels are GC-eligible.
            activeEvents.clear();
            partialReplay.clear();
            surface1Holder.set(null);
            surface2Holder.set(null);
            activeOwner.beginClosing();
            latePartial.beginClosing();
            coordinator.close();
            flushEdt();

            final dev.turboism.core.event.RuntimeEventBroker.Owner lateShutdown =
                    broker.admit("dev.example.physics-panel-shutdown");
            final List<HostPanelSurfaceEvent> shutdownReplay = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(lateShutdown.key(), HostPanelSurfaceEvent.class, shutdownReplay::add);
            lateShutdown.activate();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertTrue(shutdownReplay.isEmpty(), "coordinator.close() must evict all retained panel events");

            fixture1Holder.set(null);
            fixture2Holder.set(null);
            assertTrue(
                    awaitGarbageCollection(panel1Ref, panel2Ref),
                    "closed physics parameter panels must not be pinned in retained event storage");
        } finally {
            coordinator.close();
            scheduler.shutdown();
        }
    }

    private static boolean awaitGarbageCollection(final java.lang.ref.WeakReference<?>... references) throws Exception {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            boolean allCleared = true;
            for (final java.lang.ref.WeakReference<?> reference : references) {
                if (reference.get() != null) {
                    allCleared = false;
                    break;
                }
            }
            if (allCleared) {
                return true;
            }
            flushEdt();
            System.gc();
            System.runFinalization();
            try {
                Thread.sleep(25L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        for (final java.lang.ref.WeakReference<?> reference : references) {
            if (reference.get() != null) {
                return false;
            }
        }
        return true;
    }

    @Test
    void pluginScopedServiceForwardsDelegateAvailability() {
        final PhysicsEditorService unavailable =
                scoped(PhysicsEditorService.unavailable(), new DisposableScope(), () -> true);
        assertFalse(unavailable.isAvailable(), "a scoped view of the sentinel reports unavailable");

        final PhysicsEditorService available =
                scoped(new PhysicsEditorCoordinator(), new DisposableScope(), () -> true);
        assertTrue(available.isAvailable(), "a scoped view of the live coordinator reports available");
    }

    /**
     * The gated view of a physics editor service, exactly as the capability factory installs it:
     * fenced by the owning scope's liveness, delegating to {@code delegate}.
     */
    private static PhysicsEditorService scoped(
            final PhysicsEditorCoordinator delegate,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier scopeActive) {
        return scoped(delegate.asPhysicsEditorService(), scope, scopeActive);
    }

    private static PhysicsEditorService scoped(
            final PhysicsEditorService delegate,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier scopeActive) {
        return ServiceGateInstaller.install(
                PhysicsEditorService.class,
                delegate,
                dev.turboism.permissions.PermissionChecker.allowAll(),
                scope,
                scopeActive,
                ServiceGateInstaller.rowsFor(PhysicsEditorService.class));
    }

    @Test
    void coordinatorReportsUnavailableAfterClose() {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        assertTrue(coordinator.isAvailable());
        coordinator.close();
        assertFalse(coordinator.isAvailable(), "a closed coordinator must report unavailable");
    }

    @Test
    void parameterPanelHookIgnoresForeignPanelsAndClosesCleanly() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));
        onEdt(() -> {
            coordinator.onParameterPanelConstructed(new Object());
            return null;
        });
        assertNull(
                NativePhysicsParameterOverview.attach(new Object(), java.util.Locale.ENGLISH),
                "an unreviewed panel is refused without touching the host layout");
        registration.close();
        coordinator.close();
    }

    private static final PhysicsEditorHostProfile PROFILE = new PhysicsEditorHostProfile(
            Panel.class.getName().replace('.', '/'),
            "getTableArea",
            "this$0",
            "l",
            "getSources",
            "getEnable",
            "setEnable",
            "getGuid",
            "b",
            "n",
            "d");

    @Test
    void headerToggleUsesOneHostTransactionAndRestoresFlagsWhenThePanelReopens() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, true, false);

        final Panel first = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(first, PROFILE));
        flushEdt();

        assertEquals("indeterminate", first.table.getTableHeader().getClientProperty("turboism.physics.state"));
        clickEnableHeader(first.table);
        assertEquals(List.of(true, true, true), outer.values());
        assertEquals(List.of("begin", "commit"), outer.transactions);

        outer.sources.forEach(source -> source.setEnable(false));
        final Panel reopened = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(reopened, PROFILE));
        flushEdt();

        assertEquals(List.of(true, true, true), outer.values());
        assertEquals(List.of("begin", "commit", "begin", "commit"), outer.transactions);
        assertEquals("selected", reopened.table.getTableHeader().getClientProperty("turboism.physics.state"));
    }

    @Test
    void headerIconReflectsTheCurrentAggregateSelectionState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, false)));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final int unselectedPixels = onEdt(() -> headerIconPixels(panel.table, false));
        clickEnableHeader(panel.table);
        final int selectedPixels = onEdt(() -> headerIconPixels(panel.table, false));

        assertNotEquals(unselectedPixels, selectedPixels);
    }

    @Test
    void hoveredButtonHeaderKeepsTheAggregateSelectionState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, false)));
        onEdt(() -> panel.table
                .getTableHeader()
                .setDefaultRenderer((table, value, selected, focused, row, column) ->
                        focused ? new JButton(value.toString()) : new JLabel(value.toString())));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final int unselectedHoverPixels = onEdt(() -> headerIconPixels(panel.table, true));
        clickEnableHeader(panel.table);
        final int selectedHoverPixels = onEdt(() -> headerIconPixels(panel.table, true));

        assertNotEquals(unselectedHoverPixels, selectedHoverPixels);
    }

    @Test
    void hostPublishedRowStateIsNotWrittenIntoTheModelTwice() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, true, false)));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();
        panel.model.writes = 0;

        clickEnableHeader(panel.table);

        assertEquals(3, panel.model.writes);
    }

    @Test
    void ordinaryRowEditsAreAlsoRetainedWhenThePanelReopens() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel first = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(first, PROFILE));
        flushEdt();

        onEdt(() -> {
            outer.sources.get(1).setEnable(true);
            first.table.getModel().setValueAt(true, 1, 0);
        });
        flushEdt();
        outer.sources.forEach(source -> source.setEnable(false));

        final Panel reopened = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(reopened, PROFILE));
        flushEdt();

        assertEquals(List.of(false, true), outer.values());
        assertEquals(List.of("begin", "commit"), outer.transactions);
    }

    @Test
    void failedBulkMutationRollsBackAndDoesNotReplaceTheRetainedState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();
        outer.failAt = 1;

        clickEnableHeader(panel.table);

        assertEquals(List.of(false, false), outer.values());
        assertEquals(List.of("begin", "rollback"), outer.transactions);
        assertFalse(panel.table.getTableHeader().isEnabled());
    }

    @Test
    void closingTheContributionRemovesTheHeaderBehavior() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        registration.close();
        clickEnableHeader(panel.table);

        assertEquals(List.of(false, false), outer.values());
        assertTrue(outer.transactions.isEmpty());
    }

    @Test
    void pluginScopeCloseRevokesContributionAndInstalledBehavior() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        service.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        scope.close();
        flushEdt();

        clickEnableHeader(panel.table);
        assertEquals(List.of(false, false), outer.values());
        assertTrue(outer.transactions.isEmpty());
        // The contribution slot is released for the next contributor on the shared coordinator.
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
    }

    @Test
    void retainedStateIsScopedPerModelIdentity() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> activeModel =
                new java.util.concurrent.atomic.AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        coordinator.contribute(new PhysicsEditorContribution(true, true));

        final Outer modelA = new Outer(true, true);
        final Panel panelA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(panelA, PROFILE));
        flushEdt();

        // Disable g0 on model A via ordinary row edit.
        onEdt(() -> {
            modelA.sources.get(0).setEnable(false);
            panelA.table.getModel().setValueAt(false, 0, 0);
        });
        flushEdt();

        // Switch to model B which shares the same group GUIDs ("g0", "g1") and starts enabled.
        activeModel.set("model-B");
        final Outer modelB = new Outer(true, true);
        final Panel panelB = onEdt(() -> new Panel(modelB));
        onEdt(() -> coordinator.onPanelConstructed(panelB, PROFILE));
        flushEdt();

        assertEquals(List.of(true, true), modelB.values(), "model A's disabled g0 must not bleed into model B");
        assertTrue(modelB.transactions.isEmpty(), "model B needs no restore transaction");

        // Reopen model A with reset host flags: model A's retained state still restores.
        activeModel.set("model-A");
        modelA.sources.forEach(source -> source.setEnable(true));
        final Panel reopenedA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedA, PROFILE));
        flushEdt();

        assertEquals(List.of(false, true), modelA.values(), "model A restores its own retained enable flags");
    }

    @Test
    void removeModelAndContributionUnregisterClearRetainedState() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> activeModel =
                new java.util.concurrent.atomic.AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));

        final Outer modelA = new Outer(true, true);
        final Panel panelA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(panelA, PROFILE));
        flushEdt();
        clickEnableHeader(panelA.table); // all false
        assertEquals(List.of(false, false), modelA.values());

        // Closing model A clears its retained map so reopening does not re-apply old state.
        coordinator.removeModel("model-A");
        modelA.sources.forEach(source -> source.setEnable(true));
        modelA.transactions.clear();
        final Panel reopenedAfterRemove = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedAfterRemove, PROFILE));
        flushEdt();
        assertEquals(List.of(true, true), modelA.values(), "removed model must not restore stale flags");
        assertTrue(modelA.transactions.isEmpty());

        // Re-record retained state, then unregister contribution: retained state is cleared.
        clickEnableHeader(reopenedAfterRemove.table); // all false
        assertEquals(List.of(false, false), modelA.values());
        registration.close();

        coordinator.contribute(new PhysicsEditorContribution(true, true));
        modelA.sources.forEach(source -> source.setEnable(true));
        modelA.transactions.clear();
        final Panel reopenedAfterUnregister = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedAfterUnregister, PROFILE));
        flushEdt();
        assertEquals(
                List.of(true, true), modelA.values(), "unregistering a contribution must clear retained enable flags");
        assertTrue(modelA.transactions.isEmpty());
    }

    @Test
    void contributeOnClosedScopeIsRejectedWithoutClaimingTheSharedSlot() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        scope.close();

        assertThrows(IllegalStateException.class, () -> service.contribute(new PhysicsEditorContribution(true, false)));

        coordinator.contribute(new PhysicsEditorContribution(false, true)).close();
    }

    @Test
    void scopedRegistrationCloseIsIdempotentAcrossScopeClose() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        final var registration = service.contribute(new PhysicsEditorContribution(true, false));

        registration.close();
        registration.close();
        scope.close();
        registration.close();

        coordinator.contribute(new PhysicsEditorContribution(false, true)).close();
    }

    @Test
    void contributionAttemptedWhileScopeClosesLeavesNoLiveRegistration() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        final AtomicBoolean contributed = new AtomicBoolean();
        scope.register(() -> {
            try {
                service.contribute(new PhysicsEditorContribution(false, true));
                contributed.set(true);
            } catch (IllegalStateException expected) {
                // stale service or a scope-closed race must reject the contribution
            }
        });

        scope.close();

        assertFalse(contributed.get());
        // Whatever interleaving occurred, the shared coordinator slot is free.
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
    }

    @Test
    void closingOneScopeLeavesSharedCoordinatorUsableForOtherPlugins() throws Exception {
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final AtomicBoolean activeA = new AtomicBoolean(true);
        final AtomicBoolean activeB = new AtomicBoolean(true);
        scopeA.register(() -> {
            activeA.set(false);
        });
        scopeB.register(() -> {
            activeB.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService serviceA = scoped(coordinator, scopeA, activeA::get);
        final PhysicsEditorService serviceB = scoped(coordinator, scopeB, activeB::get);

        serviceA.contribute(new PhysicsEditorContribution(true, false));
        scopeA.close();

        // Plugin B still owns the shared coordinator after plugin A leaves.
        serviceB.contribute(new PhysicsEditorContribution(false, true)).close();
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
        scopeB.close();
    }

    @Test
    void hostTableSurfaceExposesHeaderCheckBoxAndBulkMutationWithoutLegacyContribution() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final java.util.concurrent.atomic.AtomicReference<dev.turboism.sdk.ui.table.HostTableSurface> opened =
                new java.util.concurrent.atomic.AtomicReference<>();
        final var subscription = coordinator.subscribeTables(
                dev.turboism.sdk.ui.table.HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID,
                event -> opened.set(event.surface()));

        final Outer outer = new Outer(true, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final var surface = opened.get();
        org.junit.jupiter.api.Assertions.assertNotNull(surface);
        assertEquals(2, surface.rows().size());
        final AtomicBoolean clicked = new AtomicBoolean();
        final var headerReg = surface.setColumnHeaderCheckBox(
                0, dev.turboism.sdk.ui.table.HeaderCheckState.INDETERMINATE, () -> clicked.set(true));
        flushEdt();

        clickEnableHeader(panel.table);
        assertTrue(clicked.get(), "left-clicking the decorated column header must invoke the plugin callback");

        surface.applyRowEnabledStates(java.util.Map.of("g0", true, "g1", true));
        flushEdt();
        assertEquals(List.of(true, true), outer.values());

        headerReg.close();
        subscription.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceEmitsClosedOncePerDisposedDialogBeforeDroppingAndReplaysOnlyLiveSurfaces() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final List<HostTableEvent> events = new ArrayList<>();
        final AtomicBoolean surfacePresentDuringClosed = new AtomicBoolean();
        final Field tableSurfacesField = PhysicsEditorCoordinator.class.getDeclaredField("tableSurfaces");
        tableSurfacesField.setAccessible(true);

        final var subscription = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            events.add(event);
            if (event.kind() == HostTableEvent.Kind.CLOSED) {
                try {
                    final List<?> raw = (List<?>) tableSurfacesField.get(coordinator);
                    final boolean found = raw.stream()
                            .anyMatch(ref -> ref instanceof java.lang.ref.WeakReference<?> weak
                                    && weak.get() == event.surface());
                    surfacePresentDuringClosed.set(found);
                } catch (IllegalAccessException failure) {
                    throw new RuntimeException(failure);
                }
            }
        });

        final int rounds = 4;
        for (int round = 0; round < rounds; round++) {
            final int roundIndex = round;
            surfacePresentDuringClosed.set(false);
            final Outer outer = new Outer(true, false);
            final Panel panel = onEdt(() -> new Panel(outer));
            final var originalRenderer =
                    onEdt(() -> panel.table.getTableHeader().getDefaultRenderer());

            // Mimic Cubism: constructor hook fires before the panel is mounted into the dialog and shown.
            onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
            flushEdt();

            final HostTableSurface opened = events.get(events.size() - 1).surface();
            assertEquals(
                    HostTableEvent.Kind.OPENED, events.get(events.size() - 1).kind());
            opened.setColumnHeaderCheckBox(0, HeaderCheckState.INDETERMINATE, () -> {});
            flushEdt();

            // Verify a new subscriber sees at most one live surface while this dialog is open.
            final List<HostTableEvent> midReplay = new ArrayList<>();
            final var midSub =
                    coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, midReplay::add);
            assertEquals(1, midReplay.size(), "only the single currently open dialog surface should be replayed");
            assertEquals(HostTableEvent.Kind.OPENED, midReplay.get(0).kind());
            assertEquals(opened, midReplay.get(0).surface());
            midSub.close();

            final JFrame dialog = onEdt(() -> {
                final JFrame frame = new JFrame("physics-dialog-" + roundIndex);
                frame.getContentPane().add(new JScrollPane(panel.table));
                frame.pack();
                return frame;
            });
            flushEdt();

            try {
                onEdt(dialog::dispose);
                flushEdt();
                // Disposing again must be a no-op (at-most-once CLOSED).
                onEdt(dialog::dispose);
                flushEdt();
            } finally {
                onEdt(dialog::dispose);
            }

            assertTrue(
                    surfacePresentDuringClosed.get(),
                    "Kind.CLOSED must be delivered before the surface is dropped from tableSurfaces");
            assertEquals(
                    HostTableEvent.Kind.CLOSED, events.get(events.size() - 1).kind());
            assertEquals(opened, events.get(events.size() - 1).surface());
            assertEquals((round + 1) * 2, events.size(), "each open/close round must emit exactly OPENED then CLOSED");

            // After close, listeners, markers, renderer, and live set are all cleaned up.
            assertEquals(0, panel.table.getHierarchyListeners().length, "HierarchyListener must be removed on close");
            assertNull(
                    panel.table.getClientProperty("turboism.physics.tableSurface"),
                    "SURFACE_MARKER must be cleared on close");
            assertEquals(
                    originalRenderer,
                    panel.table.getTableHeader().getDefaultRenderer(),
                    "native header renderer must be restored on close");
            assertTrue(
                    ((List<?>) tableSurfacesField.get(coordinator)).isEmpty(),
                    "disposed surface must be removed from tableSurfaces");

            // A subscriber registered after disposal must receive zero OPENED replays.
            final List<HostTableEvent> lateReplay = new ArrayList<>();
            final var lateSub =
                    coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, lateReplay::add);
            assertTrue(lateReplay.isEmpty(), "late subscriber must not receive OPENED for closed dialogs");
            lateSub.close();
        }

        subscription.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceDetectsDirectParentDetachmentWithoutWindow() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final List<HostTableEvent.Kind> kinds = new ArrayList<>();
        final var subscription = coordinator.subscribeTables(
                HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> kinds.add(event.kind()));

        final Outer outer = new Outer(true, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        final JPanel container = onEdt(() -> {
            final JPanel host = new JPanel();
            host.add(panel.table);
            return host;
        });

        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();
        assertEquals(List.of(HostTableEvent.Kind.OPENED), kinds);

        onEdt(() -> container.remove(panel.table));
        flushEdt();

        assertEquals(List.of(HostTableEvent.Kind.OPENED, HostTableEvent.Kind.CLOSED), kinds);
        assertEquals(0, panel.table.getHierarchyListeners().length);
        assertNull(panel.table.getClientProperty("turboism.physics.tableSurface"));

        subscription.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceIgnoresTransientReparentingInSameEdtTurn() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final List<HostTableEvent.Kind> kinds = new ArrayList<>();
        final var subscription = coordinator.subscribeTables(
                HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> kinds.add(event.kind()));

        final Outer outer = new Outer(true, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        final JFrame frame1 = onEdt(() -> {
            final JFrame frame = new JFrame("reparent-1");
            frame.getContentPane().add(panel.table);
            frame.pack();
            return frame;
        });
        final JFrame frame2 = onEdt(() -> {
            final JFrame frame = new JFrame("reparent-2");
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
            flushEdt();
            assertEquals(List.of(HostTableEvent.Kind.OPENED), kinds);

            // Move the JTable between displayable frames in a single EDT turn.
            onEdt(() -> {
                frame1.getContentPane().remove(panel.table);
                frame2.getContentPane().add(panel.table);
                frame2.pack();
            });
            flushEdt();
            assertEquals(
                    List.of(HostTableEvent.Kind.OPENED),
                    kinds,
                    "transient reparenting within the same EDT turn must not emit a spurious CLOSED");

            // Disposing the original (now empty) frame must not close the reparented table's surface.
            onEdt(frame1::dispose);
            flushEdt();
            assertEquals(List.of(HostTableEvent.Kind.OPENED), kinds);

            // Disposing the new host frame closes the surface cleanly.
            onEdt(frame2::dispose);
            flushEdt();
            assertEquals(List.of(HostTableEvent.Kind.OPENED, HostTableEvent.Kind.CLOSED), kinds);
        } finally {
            onEdt(() -> {
                frame1.dispose();
                frame2.dispose();
            });
        }

        subscription.close();
        coordinator.close();
    }

    @Test
    void reattachingSameJTableAfterDisposalEmitsFreshOpened() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final List<HostTableEvent> events = new ArrayList<>();
        final var subscription =
                coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, events::add);

        final Outer outer = new Outer(true, false);
        final Panel reusedPanel = onEdt(() -> new Panel(outer));

        final JFrame firstDialog = onEdt(() -> {
            final JFrame frame = new JFrame("reused-1");
            frame.getContentPane().add(new JScrollPane(reusedPanel.table));
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(reusedPanel, PROFILE));
            flushEdt();
            assertEquals(1, events.size());
            assertEquals(HostTableEvent.Kind.OPENED, events.get(0).kind());

            onEdt(firstDialog::dispose);
            flushEdt();
            assertEquals(2, events.size());
            assertEquals(HostTableEvent.Kind.CLOSED, events.get(1).kind());
            assertEquals(events.get(0).surface(), events.get(1).surface());
        } finally {
            onEdt(firstDialog::dispose);
        }

        final JFrame secondDialog = onEdt(() -> {
            final JFrame frame = new JFrame("reused-2");
            frame.getContentPane().add(new JScrollPane(reusedPanel.table));
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(reusedPanel, PROFILE));
            flushEdt();
            assertEquals(3, events.size(), "re-attaching the same JTable must emit a fresh OPENED");
            assertEquals(HostTableEvent.Kind.OPENED, events.get(2).kind());
            assertNotEquals(events.get(0).surface(), events.get(2).surface());

            onEdt(secondDialog::dispose);
            flushEdt();
            assertEquals(4, events.size());
            assertEquals(HostTableEvent.Kind.CLOSED, events.get(3).kind());
            assertEquals(events.get(2).surface(), events.get(3).surface());
        } finally {
            onEdt(secondDialog::dispose);
        }

        subscription.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceDisposalDoesNotDisturbLegacyRetainedByModel() throws Exception {
        final AtomicReference<String> activeModel = new AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        coordinator.contribute(new PhysicsEditorContribution(true, true));

        final AtomicInteger closedCount = new AtomicInteger();
        final var subscription = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.CLOSED) {
                closedCount.incrementAndGet();
            }
        });

        final Outer modelA = new Outer(true, true);
        final Panel firstPanel = onEdt(() -> new Panel(modelA));
        final JFrame firstDialog = onEdt(() -> {
            final JFrame frame = new JFrame("retained-1");
            frame.getContentPane().add(new JScrollPane(firstPanel.table));
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(firstPanel, PROFILE));
            flushEdt();

            onEdt(() -> {
                modelA.sources.get(0).setEnable(false);
                firstPanel.table.getModel().setValueAt(false, 0, 0);
            });
            flushEdt();

            onEdt(firstDialog::dispose);
            flushEdt();
            assertEquals(1, closedCount.get(), "disposing dialog must emit CLOSED for table surface");
        } finally {
            onEdt(firstDialog::dispose);
        }

        // Reopen with host flags reset: retainedByModel must still restore model A's disabled group.
        modelA.sources.forEach(source -> source.setEnable(true));
        final Panel reopenedPanel = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedPanel, PROFILE));
        flushEdt();

        assertEquals(
                List.of(false, true),
                modelA.values(),
                "table surface disposal must not disturb legacy retainedByModel state");

        subscription.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceCloseListenerFailureDoesNotBlockOtherSubscribersOrCleanup() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final AtomicInteger secondSubscriberClosed = new AtomicInteger();
        final var failingSub = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.CLOSED) {
                throw new IllegalStateException("simulated plugin failure on CLOSED");
            }
        });
        final var healthySub = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.CLOSED) {
                secondSubscriberClosed.incrementAndGet();
            }
        });

        final Outer outer = new Outer(true, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        final JFrame dialog = onEdt(() -> {
            final JFrame frame = new JFrame("failing-listener");
            frame.getContentPane().add(new JScrollPane(panel.table));
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
            flushEdt();
            onEdt(dialog::dispose);
            flushEdt();
        } finally {
            onEdt(dialog::dispose);
        }

        assertEquals(1, secondSubscriberClosed.get(), "healthy subscriber must still receive CLOSED");
        assertEquals(0, panel.table.getHierarchyListeners().length, "HierarchyListener must still be detached");
        assertNull(panel.table.getClientProperty("turboism.physics.tableSurface"), "SURFACE_MARKER must be cleared");

        failingSub.close();
        healthySub.close();
        coordinator.close();
    }

    @Test
    void parameterPanelClassesDeclareZeroSwingTimers() throws ClassNotFoundException {
        assertNoTimerFields(PhysicsEditorCoordinator.class);
        assertNoTimerFields(NativePhysicsParameterPanelSurface.class);
        assertNoTimerFields(NativePhysicsParameterOverview.class);
        assertNoTimerFields(
                Class.forName("dev.turboism.adapter.cubism.editor.physics.NativePhysicsParameterSurfaceSupport"));
        assertNoTimerFields(
                Class.forName("dev.turboism.adapter.cubism.editor.physics.PhysicsParameterPanelSurfaceSupport"));
    }

    private static void assertNoTimerFields(final Class<?> type) {
        for (final Field field : type.getDeclaredFields()) {
            assertNotEquals(
                    Timer.class,
                    field.getType(),
                    type.getName() + " must not hold a javax.swing.Timer field: " + field.getName());
            assertNotEquals(
                    java.util.Timer.class,
                    field.getType(),
                    type.getName() + " must not hold a java.util.Timer field: " + field.getName());
            assertNotEquals(
                    java.util.concurrent.ScheduledExecutorService.class,
                    field.getType(),
                    type.getName() + " must not hold a ScheduledExecutorService field: " + field.getName());
        }
        for (final Class<?> nested : type.getDeclaredClasses()) {
            assertNoTimerFields(nested);
        }
    }

    @Test
    void panelSurfaceSkipsIdleScansRefreshesOnEventsCoalescesBurstsAndCleansUpOnDisposal() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final AtomicReference<HostPanelSurface> openedSurface = new AtomicReference<>();
        final AtomicInteger closedEvents = new AtomicInteger();
        final var surfaceSub = coordinator.subscribeSurfaces(
                HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, event -> {
                    if (event.kind() == HostPanelSurfaceEvent.Kind.OPENED) {
                        openedSurface.set(event.surface());
                    } else if (event.kind() == HostPanelSurfaceEvent.Kind.CLOSED) {
                        closedEvents.incrementAndGet();
                    }
                });

        final Outer outer = new Outer(true, false);
        final Panel tablePanel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(tablePanel, PROFILE));
        flushEdt();

        final SimulatorPanelFixture fixture = SimulatorPanelFixture.create();
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        onEdt(() -> coordinator.onParameterPanelConstructed(fixture.parameterPanel));
        flushEdt();

        final HostPanelSurface surface = openedSurface.get();
        assertNotNull(surface, "parameter panel surface should open for a matching native panel");
        assertEquals(
                0,
                fixture.settingsSet.scanCount.get(),
                "idle surface with no attachment and no state listeners must skip reflective scans");

        // Trigger table selection, model change, container change, and direct commit while idle: still zero scans.
        onEdt(() -> {
            tablePanel.table.setRowSelectionInterval(0, 0);
            tablePanel.table.getModel().setValueAt(false, 0, 0);
            fixture.borderComponent.add(new JLabel("row"));
            coordinator.notifyPhysicsStateChanged();
        });
        flushEdt();
        assertEquals(
                0,
                fixture.settingsSet.scanCount.get(),
                "events while surface is idle must not execute reflective scans");

        // Subscribing triggers a refresh and delivers the live state.
        final AtomicReference<PhysicsSimulatorParameterState> latest = new AtomicReference<>();
        final var stateSub = surface.subscribePhysicsParameterState(latest::set);
        flushEdt();
        assertEquals("Group A", latest.get().selectedGroupName());
        assertEquals(List.of("ParamInA"), latest.get().selectedGroupInputParameterIds());
        assertEquals(List.of("ParamOutA", "ParamOutB"), latest.get().allOutputParameterIds());
        final int scansAfterSubscribe = fixture.settingsSet.scanCount.get();
        assertTrue(scansAfterSubscribe >= 1);

        // Attach sectioned content and verify selection, model swap, container rebuild, and commit refresh it.
        final var slotHandle = surface.attachSectionedContent(
                SlotPosition.TOP,
                List.of(new HostPanelSection("g", "Group", null, SectionTone.NEUTRAL, false, List.of())),
                null);
        flushEdt();

        // 1. Table selection change refreshes state.
        fixture.settingsSet.select("group-b");
        onEdt(() -> tablePanel.table.setRowSelectionInterval(1, 1));
        flushEdt();
        assertEquals("Group B", latest.get().selectedGroupName());
        assertEquals(List.of("ParamInB"), latest.get().selectedGroupInputParameterIds());

        // 2. Table model edit refreshes state.
        fixture.settingsSet.select("group-a");
        onEdt(() -> tablePanel.table.getModel().setValueAt(true, 1, 0));
        flushEdt();
        assertEquals("Group A", latest.get().selectedGroupName());

        // 3. Container rebuild refreshes state.
        fixture.settingsSet.select("group-b");
        onEdt(() -> fixture.borderComponent.add(new JLabel("rebuilt-row")));
        flushEdt();
        assertEquals("Group B", latest.get().selectedGroupName());

        // 4. Direct commit notification refreshes state and coalesces a burst into a single EDT pass.
        fixture.settingsSet.select("group-a");
        final int beforeBurst = fixture.settingsSet.scanCount.get();
        onEdt(() -> {
            for (int i = 0; i < 20; i++) {
                coordinator.notifyPhysicsStateChanged();
            }
        });
        flushEdt();
        assertEquals("Group A", latest.get().selectedGroupName());
        assertEquals(
                beforeBurst + 1,
                fixture.settingsSet.scanCount.get(),
                "a burst of notifications on the EDT must coalesce into exactly one refresh pass");

        // 5. Window-scoped AWTEventListener: mount in frame1, verify unrelated frame2 events are ignored,
        //    and rebinding to frame2 moves the WindowListener cleanly.
        final JFrame frame1 = onEdt(() -> {
            final JFrame frame = new JFrame("physics-panel-1");
            frame.getContentPane().add(fixture.borderComponent);
            frame.pack();
            return frame;
        });
        final JFrame frame2 = onEdt(() -> {
            final JFrame frame = new JFrame("physics-panel-2");
            frame.getContentPane().add(new JButton("other"));
            frame.pack();
            return frame;
        });
        flushEdt();
        try {
            assertTrue(frame1.getWindowListeners().length >= 1, "ancestor window should have a bound WindowListener");

            // Event from unrelated frame2 must NOT trigger a scan.
            final int beforeOtherWindowEvent = fixture.settingsSet.scanCount.get();
            onEdt(() -> {
                final Component otherButton = frame2.getContentPane().getComponent(0);
                final MouseEvent foreign = new MouseEvent(
                        otherButton,
                        MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        0,
                        1,
                        1,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final AWTEventListener listener :
                        Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                    listener.eventDispatched(foreign);
                }
            });
            flushEdt();
            assertEquals(
                    beforeOtherWindowEvent,
                    fixture.settingsSet.scanCount.get(),
                    "AWT events from an unrelated window must be ignored");

            // Event from panel's own ancestor window triggers a scan.
            final int beforeOwnWindowEvent = fixture.settingsSet.scanCount.get();
            onEdt(() -> {
                final MouseEvent local = new MouseEvent(
                        fixture.borderComponent,
                        MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        0,
                        1,
                        1,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final AWTEventListener listener :
                        Toolkit.getDefaultToolkit().getAWTEventListeners()) {
                    listener.eventDispatched(local);
                }
            });
            flushEdt();
            assertEquals(
                    beforeOwnWindowEvent + 1,
                    fixture.settingsSet.scanCount.get(),
                    "in-window interaction should trigger one coalesced refresh");

            // Dispose frame1 -> hierarchy becomes undisplayable -> surface closes and detaches all listeners.
            onEdt(frame1::dispose);
            flushEdt();
            assertEquals(1, closedEvents.get(), "disposing the ancestor frame must close the surface");
            assertEquals(
                    0,
                    fixture.borderComponent.getHierarchyListeners().length,
                    "HierarchyListener must be detached on close");
            assertEquals(
                    0,
                    fixture.borderComponent.getContainerListeners().length,
                    "ContainerListener must be detached on close");
            assertEquals(0, frame1.getWindowListeners().length, "WindowListener must be detached on close");
            assertEquals(
                    baselineAwtListeners,
                    Toolkit.getDefaultToolkit().getAWTEventListeners().length,
                    "AWTEventListener must be detached on close");
        } finally {
            onEdt(() -> {
                frame1.dispose();
                frame2.dispose();
            });
        }
        slotHandle.close();
        stateSub.close();
        surfaceSub.close();
        coordinator.close();
    }

    @Test
    void panelSurfaceUpdatesColorsOnLiveLookAndFeelChangeAndDetachesUIManagerListenerOnClose() throws Exception {
        final LookAndFeel previous = UIManager.getLookAndFeel();
        final int baselineUIManagerListeners = UIManager.getPropertyChangeListeners().length;
        try {
            onEdt(() -> UIManager.setLookAndFeel(themedLookAndFeel("PhysicsLight", new Color(0xFFFFFF))));

            final SimulatorPanelFixture fixture = SimulatorPanelFixture.create();
            final AtomicBoolean closedFlag = new AtomicBoolean();
            final NativePhysicsParameterPanelSurface surface = onEdt(() ->
                    NativePhysicsParameterPanelSurface.tryCreate(fixture.parameterPanel, () -> closedFlag.set(true)));
            assertNotNull(surface);

            final var slot = surface.attachSectionedContent(
                    SlotPosition.TOP,
                    List.of(
                            new HostPanelSection(
                                    "neutral",
                                    "Neutral",
                                    null,
                                    SectionTone.NEUTRAL,
                                    false,
                                    List.of(new HostPanelItem.Text("n", null))),
                            new HostPanelSection(
                                    "warm",
                                    "Warm",
                                    null,
                                    SectionTone.ACCENT_WARM,
                                    false,
                                    List.of(new HostPanelItem.Text("w", null))),
                            new HostPanelSection(
                                    "cool",
                                    "Cool",
                                    null,
                                    SectionTone.ACCENT_COOL,
                                    false,
                                    List.of(new HostPanelItem.Text("c", null))),
                            new HostPanelSection(
                                    "positive",
                                    "Positive",
                                    null,
                                    SectionTone.ACCENT_POSITIVE,
                                    false,
                                    List.of(new HostPanelItem.Text("p", null)))),
                    null);
            flushEdt();

            // Verify light palette applied to slotRoot and section containers/labels
            final Object slotRoot = fixture.borderPaneTop();
            assertNotNull(slotRoot);
            assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), fixture.boxBackground(slotRoot));
            final List<Object> lightSections = fixture.boxChildren(slotRoot);
            assertEquals(4, lightSections.size());
            assertEquals(TurboismThemeTokens.cardBackground(false), fixture.boxBackground(lightSections.get(0)));
            assertEquals(
                    TurboismThemeTokens.textPrimary(false),
                    fixture.labelColor(fixture.boxChildren(lightSections.get(0)).get(0)));
            assertEquals(
                    TurboismThemeTokens.warningBanner(false).background(), fixture.boxBackground(lightSections.get(1)));
            assertEquals(
                    TurboismThemeTokens.infoBanner(false).background(), fixture.boxBackground(lightSections.get(2)));
            assertEquals(
                    TurboismThemeTokens.successBanner(false).background(), fixture.boxBackground(lightSections.get(3)));

            // Switch live Look and Feel to dark without recreating the surface
            onEdt(() -> UIManager.setLookAndFeel(themedLookAndFeel("PhysicsDark", new Color(0x202020))));
            flushEdt();

            assertEquals(TurboismThemeTokens.surfaceSubtleBackground(true), fixture.boxBackground(slotRoot));
            final List<Object> darkSections = fixture.boxChildren(slotRoot);
            assertEquals(4, darkSections.size());
            assertEquals(TurboismThemeTokens.cardBackground(true), fixture.boxBackground(darkSections.get(0)));
            assertEquals(
                    TurboismThemeTokens.textPrimary(true),
                    fixture.labelColor(fixture.boxChildren(darkSections.get(0)).get(0)));
            assertEquals(
                    TurboismThemeTokens.warningBanner(true).background(), fixture.boxBackground(darkSections.get(1)));
            assertEquals(TurboismThemeTokens.infoBanner(true).background(), fixture.boxBackground(darkSections.get(2)));
            assertEquals(
                    TurboismThemeTokens.successBanner(true).background(), fixture.boxBackground(darkSections.get(3)));

            slot.close();
            surface.close();
            flushEdt();
            assertTrue(closedFlag.get());
            assertEquals(
                    baselineUIManagerListeners,
                    UIManager.getPropertyChangeListeners().length,
                    "UIManager lookAndFeel listener must be removed on close()");
        } finally {
            onEdt(() -> {
                if (previous != null) {
                    UIManager.setLookAndFeel(previous);
                }
            });
        }
    }

    private static LookAndFeel themedLookAndFeel(final String id, final Color panelBackground) {
        return new MetalLookAndFeel() {
            @Override
            public String getID() {
                return id;
            }

            @Override
            public String getName() {
                return id;
            }

            @Override
            protected void initComponentDefaults(final UIDefaults table) {
                super.initComponentDefaults(table);
                table.put("Panel.background", new ColorUIResource(panelBackground));
            }
        };
    }

    @Test
    void legacyOverviewRefreshesOnEventsCoalescesBurstsAndDetachesListenersWhenClosedBeforeDisplayable()
            throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final var contributionReg = coordinator.contribute(new PhysicsEditorContribution(true, false));

        final Outer outer = new Outer(true, false);
        final Panel tablePanel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(tablePanel, PROFILE));
        flushEdt();

        final SimulatorPanelFixture fixture = SimulatorPanelFixture.create();
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        onEdt(() -> coordinator.onParameterPanelConstructed(fixture.parameterPanel));
        flushEdt();

        // Initial attach ran one scan for the legacy overview (panel surface stays idle).
        assertEquals(1, fixture.settingsSet.scanCount.get());

        // Table selection triggers overview refresh.
        fixture.settingsSet.select("group-b");
        onEdt(() -> tablePanel.table.setRowSelectionInterval(1, 1));
        flushEdt();
        assertEquals(2, fixture.settingsSet.scanCount.get());

        // Table model edit triggers overview refresh.
        fixture.settingsSet.select("group-a");
        onEdt(() -> tablePanel.table.getModel().setValueAt(false, 0, 0));
        flushEdt();
        assertEquals(3, fixture.settingsSet.scanCount.get());

        // Container change triggers overview refresh.
        fixture.settingsSet.select("group-b");
        onEdt(() -> fixture.borderComponent.add(new JLabel("overview-row")));
        flushEdt();
        assertEquals(4, fixture.settingsSet.scanCount.get());

        // Burst of commit notifications coalesces into one EDT scan.
        onEdt(() -> {
            for (int i = 0; i < 15; i++) {
                coordinator.notifyPhysicsStateChanged();
            }
        });
        flushEdt();
        assertEquals(5, fixture.settingsSet.scanCount.get(), "overview refresh bursts must coalesce on the EDT");

        // Closing before ever becoming displayable must detach all listeners cleanly without leaking.
        contributionReg.close();
        coordinator.close();
        flushEdt();
        assertEquals(
                0,
                fixture.borderComponent.getHierarchyListeners().length,
                "closing before ever displayable must detach HierarchyListener");
        assertEquals(
                0,
                fixture.borderComponent.getContainerListeners().length,
                "closing before ever displayable must detach ContainerListener");
        assertEquals(
                baselineAwtListeners,
                Toolkit.getDefaultToolkit().getAWTEventListeners().length,
                "closing before ever displayable must detach AWTEventListener");
    }

    @Test
    void tableSurfaceDetectsSilentTableModelClicksDragsAndModelSwaps() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final AtomicReference<HostTableSurface> opened = new AtomicReference<>();
        final var tableSub = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.OPENED) {
                opened.set(event.surface());
            }
        });

        final Outer outer = new Outer(true, true, true);
        final SilentPanel panel = onEdt(() -> new SilentPanel(outer));
        final int baselineMouseListeners = onEdt(() -> panel.table.getMouseListeners().length);
        final int baselineMotionListeners = onEdt(() -> panel.table.getMouseMotionListeners().length);
        final JFrame dialog = onEdt(() -> {
            final JFrame frame = new JFrame("silent-table-clicks");
            frame.getContentPane().add(new JScrollPane(panel.table));
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
            flushEdt();

            final HostTableSurface surface = opened.get();
            assertNotNull(surface);
            final List<List<dev.turboism.sdk.ui.table.HostTableRow>> changes = new ArrayList<>();
            final var rowSub = surface.subscribeRowChanges(changes::add);

            // Simulate Cubism's fk/fm/fl handlers mutating CSimpleTableModel without firing TableModelEvent.
            onEdt(() -> {
                final java.awt.Rectangle row0 = panel.table.getCellRect(0, 0, true);
                final java.awt.Rectangle row1 = panel.table.getCellRect(1, 0, true);
                final MouseEvent press = new MouseEvent(
                        panel.table,
                        MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(),
                        0,
                        row0.x + 2,
                        row0.y + 2,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final var listener : panel.table.getMouseListeners()) {
                    listener.mousePressed(press);
                }
                final MouseEvent drag = new MouseEvent(
                        panel.table,
                        MouseEvent.MOUSE_DRAGGED,
                        System.currentTimeMillis(),
                        0,
                        row1.x + 2,
                        row1.y + 2,
                        0,
                        false,
                        MouseEvent.BUTTON1);
                for (final var listener : panel.table.getMouseMotionListeners()) {
                    listener.mouseDragged(drag);
                }
                final MouseEvent release = new MouseEvent(
                        panel.table,
                        MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(),
                        0,
                        row1.x + 2,
                        row1.y + 2,
                        1,
                        false,
                        MouseEvent.BUTTON1);
                for (final var listener : panel.table.getMouseListeners()) {
                    listener.mouseReleased(release);
                }
            });
            flushEdt();

            assertFalse(changes.isEmpty(), "silent CSimpleTableModel clicks and drags must emit row-change events");
            assertEquals(
                    List.of(false, false, true),
                    changes.get(changes.size() - 1).stream()
                            .map(dev.turboism.sdk.ui.table.HostTableRow::enabled)
                            .toList());

            // Simulate ViewerPhysics_GroupList.n() swapping a fresh CSimpleTableModel (Add / Delete / Undo / Redo).
            final int beforeSwap = changes.size();
            onEdt(() -> {
                outer.sources.get(2).setEnable(false);
                panel.table.setModel(SilentTableModel.from(outer.sources));
            });
            flushEdt();

            assertTrue(changes.size() > beforeSwap, "replacing the table model must notify row-change subscribers");
            assertEquals(
                    List.of(false, false, false),
                    changes.get(changes.size() - 1).stream()
                            .map(dev.turboism.sdk.ui.table.HostTableRow::enabled)
                            .toList());

            rowSub.close();
            onEdt(dialog::dispose);
            flushEdt();
            assertEquals(
                    baselineMouseListeners,
                    onEdt(() -> panel.table.getMouseListeners().length),
                    "table mouse listener must detach on surface close");
            assertEquals(
                    baselineMotionListeners,
                    onEdt(() -> panel.table.getMouseMotionListeners().length),
                    "table mouse-motion listener must detach on surface close");
        } finally {
            onEdt(dialog::dispose);
        }

        tableSub.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceAppliesInitialRowStatesDuringOpenedWithoutCallingUninitializedOuterTransactions()
            throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final AtomicReference<HostTableSurface> opened = new AtomicReference<>();
        final var tableSub = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.OPENED) {
                opened.set(event.surface());
                event.surface().applyRowEnabledStates(Map.of("g0", false, "g2", false));
            }
        });

        final Outer outer = new Outer(true, true, true);
        outer.rejectTransactionsBeforeInit = true;
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        assertEquals(List.of(false, true, false), outer.values(), "OPENED mutation must update sources safely");
        assertEquals(Boolean.FALSE, onEdt(() -> panel.table.getModel().getValueAt(0, 0)));
        assertEquals(Boolean.TRUE, onEdt(() -> panel.table.getModel().getValueAt(1, 0)));
        assertEquals(Boolean.FALSE, onEdt(() -> panel.table.getModel().getValueAt(2, 0)));
        assertTrue(
                outer.transactions.isEmpty(),
                "OPENED mutation must not invoke uninitialized outer checkpoint/commit methods");

        // Once construction completes, interactive batch toggles still execute one atomic host transaction.
        outer.rejectTransactionsBeforeInit = false;
        opened.get().applyRowEnabledStates(Map.of("g0", true, "g2", true));
        flushEdt();
        assertEquals(List.of(true, true, true), outer.values());
        assertEquals(List.of("begin", "commit"), outer.transactions);

        tableSub.close();
        coordinator.close();
    }

    @Test
    void tableSurfaceUsesStableGuidUuidStringAcrossDebugNumberChanges() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final AtomicReference<HostTableSurface> opened = new AtomicReference<>();
        final var tableSub = coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, event -> {
            if (event.kind() == HostTableEvent.Kind.OPENED) {
                opened.set(event.surface());
            }
        });

        final Outer outer = new Outer(true, false);
        outer.sources.get(0).guidObject = new DebugNumberedGuid(10, "uuid-group-0");
        outer.sources.get(1).guidObject = new DebugNumberedGuid(11, "uuid-group-1");
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        assertEquals(
                List.of("uuid-group-0", "uuid-group-1"),
                opened.get().rows().stream()
                        .map(dev.turboism.sdk.ui.table.HostTableRow::id)
                        .toList());

        // Simulate ICopyable deepCopy assigning new monotonic debug numbers to the same UUIDs.
        outer.sources.get(0).guidObject = new DebugNumberedGuid(99, "uuid-group-0");
        outer.sources.get(1).guidObject = new DebugNumberedGuid(100, "uuid-group-1");
        opened.get().applyRowEnabledStates(Map.of("uuid-group-0", false, "uuid-group-1", true));
        flushEdt();
        assertEquals(List.of(false, true), outer.values());

        tableSub.close();
        coordinator.close();
    }

    @Test
    void simulatorReopenRetainsGroupEnabledFlagsWhenTableSubscriberActiveAndRespectsResetModelScopeAndDisable()
            throws Exception {
        final AtomicReference<String> activeModel = new AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        final var tableSub =
                coordinator.subscribeTables(HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID, ignored -> {});

        final FakePhysicsSettingsSet modelASettings = new FakePhysicsSettingsSet();
        // Open Simulator #1 for model-A, disable group-a, close Simulator #1, then mimic Cubism's finally reset.
        final SimulatorPanelFixture sim1 = SimulatorPanelFixture.create(modelASettings);
        final JFrame frame1 = onEdt(() -> {
            final JFrame frame = new JFrame("sim-retain-1");
            frame.getContentPane().add(sim1.borderComponent);
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onParameterPanelConstructed(sim1.parameterPanel));
            flushEdt();
            modelASettings.groups.get(0).setEnable(false);
            onEdt(frame1::dispose);
            flushEdt();
        } finally {
            onEdt(frame1::dispose);
        }
        // Mimic ViewerUI_Main.a(Frame)'s finally block resetting every group to enabled=true on close.
        modelASettings.groups.forEach(group -> group.setEnable(true));

        // Reopen Simulator #2 for model-A: group-a must be restored to false immediately on open.
        final SimulatorPanelFixture sim2 = SimulatorPanelFixture.create(modelASettings);
        final JFrame frame2 = onEdt(() -> {
            final JFrame frame = new JFrame("sim-retain-2");
            frame.getContentPane().add(sim2.borderComponent);
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onParameterPanelConstructed(sim2.parameterPanel));
            flushEdt();
            assertFalse(
                    modelASettings.groups.get(0).getEnable(),
                    "reopening Physics Settings must restore previously disabled groups");
            assertTrue(modelASettings.groups.get(1).getEnable());

            // Re-enable group-a before closing (also covers Undo / Cancel rollback prior to window close).
            modelASettings.groups.get(0).setEnable(true);
            onEdt(frame2::dispose);
            flushEdt();
        } finally {
            onEdt(frame2::dispose);
        }
        modelASettings.groups.forEach(group -> group.setEnable(true));

        // Reopen Simulator #3 for model-A: must reflect the re-enabled state (all true), not stale disabled flags.
        final SimulatorPanelFixture sim3 = SimulatorPanelFixture.create(modelASettings);
        final JFrame frame3 = onEdt(() -> {
            final JFrame frame = new JFrame("sim-retain-3");
            frame.getContentPane().add(sim3.borderComponent);
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onParameterPanelConstructed(sim3.parameterPanel));
            flushEdt();
            assertTrue(modelASettings.groups.get(0).getEnable());
            assertTrue(modelASettings.groups.get(1).getEnable());

            // Disable group-b for model isolation, removeModel, and plugin-disable checks.
            modelASettings.groups.get(1).setEnable(false);
            onEdt(frame3::dispose);
            flushEdt();
        } finally {
            onEdt(frame3::dispose);
        }
        modelASettings.groups.forEach(group -> group.setEnable(true));

        // Switch to model-B with identical group GUIDs: model-A's retained flags must not bleed into model-B.
        activeModel.set("model-B");
        final FakePhysicsSettingsSet modelBSettings = new FakePhysicsSettingsSet();
        final SimulatorPanelFixture simB = SimulatorPanelFixture.create(modelBSettings);
        onEdt(() -> coordinator.onParameterPanelConstructed(simB.parameterPanel));
        flushEdt();
        assertTrue(modelBSettings.groups.get(0).getEnable());
        assertTrue(modelBSettings.groups.get(1).getEnable());

        // Closing model-A clears its retained state.
        activeModel.set("model-A");
        coordinator.removeModel("model-A");
        final SimulatorPanelFixture simAfterRemove = SimulatorPanelFixture.create(modelASettings);
        final JFrame frameAfterRemove = onEdt(() -> {
            final JFrame frame = new JFrame("sim-retain-after-remove");
            frame.getContentPane().add(simAfterRemove.borderComponent);
            frame.pack();
            return frame;
        });
        try {
            onEdt(() -> coordinator.onParameterPanelConstructed(simAfterRemove.parameterPanel));
            flushEdt();
            assertTrue(modelASettings.groups.get(1).getEnable(), "removeModel must clear retained flags");

            // Record disabled group-b again, close window, then unsubscribe (plugin disabled).
            modelASettings.groups.get(1).setEnable(false);
            onEdt(frameAfterRemove::dispose);
            flushEdt();
        } finally {
            onEdt(frameAfterRemove::dispose);
        }
        modelASettings.groups.forEach(group -> group.setEnable(true));

        tableSub.close();
        final SimulatorPanelFixture simDisabled = SimulatorPanelFixture.create(modelASettings);
        onEdt(() -> coordinator.onParameterPanelConstructed(simDisabled.parameterPanel));
        flushEdt();
        assertTrue(
                modelASettings.groups.get(1).getEnable(),
                "disabling the table subscriber must stop retaining and restoring group flags");

        coordinator.close();
    }

    @Test
    void legacyOverviewClosesAndDetachesListenersOnHierarchyDisposal() throws Exception {
        final SimulatorPanelFixture fixture = SimulatorPanelFixture.create();
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        final NativePhysicsParameterOverview overview =
                onEdt(() -> NativePhysicsParameterOverview.attach(fixture.parameterPanel, java.util.Locale.ENGLISH));
        assertNotNull(overview);
        assertTrue(overview.isOpen());

        final JFrame frame = onEdt(() -> {
            final JFrame window = new JFrame("overview-disposal");
            window.getContentPane().add(fixture.borderComponent);
            window.pack();
            return window;
        });
        flushEdt();
        try {
            assertTrue(overview.isOpen());
            onEdt(frame::dispose);
            flushEdt();
            assertFalse(overview.isOpen(), "disposing ancestor frame must close the legacy overview");
            assertEquals(0, fixture.borderComponent.getHierarchyListeners().length);
            assertEquals(0, fixture.borderComponent.getContainerListeners().length);
            assertEquals(0, frame.getWindowListeners().length);
            assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
        } finally {
            onEdt(frame::dispose);
        }
    }

    private static void clickEnableHeader(final JTable table) throws Exception {
        onEdt(() -> {
            final int x = table.getTableHeader().getHeaderRect(0).x + 2;
            final MouseEvent event = new MouseEvent(
                    table.getTableHeader(),
                    MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(),
                    0,
                    x,
                    2,
                    1,
                    false,
                    MouseEvent.BUTTON1);
            for (var listener : table.getTableHeader().getMouseListeners()) listener.mouseClicked(event);
        });
        flushEdt();
    }

    private static int headerIconPixels(final JTable table, final boolean focused) {
        final var renderer = table.getTableHeader().getDefaultRenderer();
        final Component component = renderer.getTableCellRendererComponent(
                table, table.getColumnModel().getColumn(0).getHeaderValue(), false, focused, -1, 0);
        final Icon icon = component instanceof JLabel label ? label.getIcon() : ((AbstractButton) component).getIcon();
        final BufferedImage image =
                new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(component, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        int pixels = 1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) pixels = 31 * pixels + image.getRGB(x, y);
        }
        return pixels;
    }

    private static void flushEdt() throws Exception {
        onEdt(() -> {});
    }

    private static <T> T onEdt(final ThrowingSupplier<T> supplier) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return supplier.get();
        final Object[] result = new Object[1];
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = supplier.get();
            } catch (Throwable throwable) {
                failure[0] = throwable;
            }
        });
        if (failure[0] != null) throw new RuntimeException(failure[0]);
        @SuppressWarnings("unchecked")
        final T value = (T) result[0];
        return value;
    }

    private static void onEdt(final ThrowingRunnable runnable) throws Exception {
        onEdt(() -> {
            runnable.run();
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    static final class Panel {
        private final Outer this$0;
        private final CountingTableModel model;
        private final JTable table;

        Panel(final Outer outer) {
            this.this$0 = outer;
            this.model = new CountingTableModel(
                    outer.sources.stream()
                            .map(source -> new Object[] {source.getEnable(), 1, source.getGuid(), "", "", "", ""})
                            .toArray(Object[][]::new),
                    new Object[] {"Enabled", "Priority", "Name", "Input", "Output", "Normalization", "Preview"});
            this.table = new JTable(model);
            outer.model = model;
        }

        public TableArea getTableArea() {
            return new TableArea(table);
        }
    }

    record TableArea(JTable table) {
        public JTable getJTable() {
            return table;
        }
    }

    static final class CountingTableModel extends DefaultTableModel {
        private int writes;

        CountingTableModel(final Object[][] data, final Object[] columns) {
            super(data, columns);
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == 0 ? Boolean.class : columnIndex == 1 ? Integer.class : String.class;
        }

        @Override
        public void setValueAt(final Object value, final int row, final int column) {
            writes++;
            super.setValueAt(value, row, column);
        }
    }

    static final class SilentPanel {
        private final Outer this$0;
        private final JTable table;
        private Boolean dragWriteValue;

        SilentPanel(final Outer outer) {
            this.this$0 = outer;
            this.table = new JTable(SilentTableModel.from(outer.sources));
            final java.awt.event.MouseAdapter nativeHandler = new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent event) {
                    final int row = table.rowAtPoint(event.getPoint());
                    final int column = table.columnAtPoint(event.getPoint());
                    if (row < 0 || column != 0) return;
                    final boolean next = !outer.sources.get(row).getEnable();
                    dragWriteValue = next;
                    table.setValueAt(next, row, 0);
                    outer.sources.get(row).setEnable(next);
                }

                @Override
                public void mouseDragged(final MouseEvent event) {
                    if (dragWriteValue == null) return;
                    final int row = table.rowAtPoint(event.getPoint());
                    if (row < 0) return;
                    table.setValueAt(dragWriteValue, row, 0);
                    outer.sources.get(row).setEnable(dragWriteValue);
                }

                @Override
                public void mouseReleased(final MouseEvent event) {
                    dragWriteValue = null;
                }
            };
            this.table.addMouseListener(nativeHandler);
            this.table.addMouseMotionListener(nativeHandler);
        }

        public TableArea getTableArea() {
            return new TableArea(table);
        }
    }

    static final class SilentTableModel extends AbstractTableModel {
        private static final int COLUMN_COUNT = 7;
        private final List<Object[]> rows;

        SilentTableModel(final List<Object[]> rows) {
            this.rows = rows;
        }

        static SilentTableModel from(final List<Source> sources) {
            final List<Object[]> data = new ArrayList<>(sources.size());
            for (final Source source : sources) {
                data.add(new Object[] {source.getEnable(), 1, source.getGuid(), "", "", "", ""});
            }
            return new SilentTableModel(data);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMN_COUNT;
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == 0 ? Boolean.class : columnIndex == 1 ? Integer.class : String.class;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            return rows.get(rowIndex)[columnIndex];
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            // Mirrors Cubism CSimpleTableModel: mutates backing storage without firing TableModelEvent.
            rows.get(rowIndex)[columnIndex] = aValue;
        }
    }

    static final class DebugNumberedGuid {
        private final int debugNo;
        private final String uuid;

        DebugNumberedGuid(final int debugNo, final String uuid) {
            this.debugNo = debugNo;
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }

        @Override
        public String toString() {
            return "CPhysicsSettingsGuid[" + debugNo + " " + uuid + "]";
        }
    }

    static final class Outer {
        private final List<Source> sources = new ArrayList<>();
        private final List<String> transactions = new ArrayList<>();
        private List<Boolean> checkpoint;
        private int failAt = -1;
        private int writes;
        private CountingTableModel model;
        private boolean rejectTransactionsBeforeInit;

        Outer(final boolean... values) {
            for (int index = 0; index < values.length; index++)
                sources.add(new Source(this, "g" + index, values[index]));
        }

        private SourceSet l() {
            return new SourceSet(sources);
        }

        private Object b() {
            if (rejectTransactionsBeforeInit) {
                throw new NullPointerException("GroupListPanel field is null during outer construction");
            }
            transactions.add("begin");
            checkpoint = values();
            writes = 0;
            return new Object();
        }

        private void n() {
            if (rejectTransactionsBeforeInit) {
                throw new NullPointerException("GroupListPanel field is null during outer construction");
            }
            transactions.add("commit");
            if (model != null) {
                for (int index = 0; index < sources.size(); index++)
                    model.setValueAt(sources.get(index).getEnable(), index, 0);
            }
        }

        private void d() {
            transactions.add("rollback");
            for (int index = 0; index < sources.size(); index++) sources.get(index).enabled = checkpoint.get(index);
        }

        private List<Boolean> values() {
            return sources.stream().map(Source::getEnable).toList();
        }
    }

    record SourceSet(List<Source> sources) {
        public List<Source> getSources() {
            return sources;
        }
    }

    static final class Source {
        private final Outer owner;
        private final String guid;
        private Object guidObject;
        private boolean enabled;

        Source(final Outer owner, final String guid, final boolean enabled) {
            this.owner = owner;
            this.guid = guid;
            this.enabled = enabled;
        }

        public Object getGuid() {
            return guidObject != null ? guidObject : guid;
        }

        public boolean getEnable() {
            return enabled;
        }

        public void setEnable(final boolean value) {
            if (owner.writes++ == owner.failAt) throw new IllegalStateException("fixture failure");
            enabled = value;
        }
    }

    private static final class SimulatorPanelFixture {
        private static volatile ClassLoader hostLoader;

        private final Object parameterPanel;
        private final Object borderPane;
        private final JPanel borderComponent;
        private final FakePhysicsSettingsSet settingsSet;

        private SimulatorPanelFixture(
                final Object parameterPanel,
                final Object borderPane,
                final JPanel borderComponent,
                final FakePhysicsSettingsSet settingsSet) {
            this.parameterPanel = parameterPanel;
            this.borderPane = borderPane;
            this.borderComponent = borderComponent;
            this.settingsSet = settingsSet;
        }

        private Object borderPaneTop() throws Exception {
            return borderPane.getClass().getMethod("getTop").invoke(borderPane);
        }

        private Color boxBackground(final Object box) throws Exception {
            return (Color) box.getClass().getField("backgroundColor").get(box);
        }

        @SuppressWarnings("unchecked")
        private List<Object> boxChildren(final Object box) throws Exception {
            return (List<Object>) box.getClass().getField("children").get(box);
        }

        private Color labelColor(final Object label) throws Exception {
            return (Color) label.getClass().getField("textColor").get(label);
        }

        private static SimulatorPanelFixture create() throws Exception {
            return create(new FakePhysicsSettingsSet());
        }

        private static SimulatorPanelFixture create(final FakePhysicsSettingsSet settingsSet) throws Exception {
            final ClassLoader loader = hostFixtureClassLoader();
            final FakeModelSource modelSource = new FakeModelSource(settingsSet);
            final FakeParameterSet parameterSet = new FakeParameterSet(List.of(
                    new FakeParameter("p-in-a", "ParamInA"),
                    new FakeParameter("p-in-b", "ParamInB"),
                    new FakeParameter("p-out-a", "ParamOutA"),
                    new FakeParameter("p-out-b", "ParamOutB")));
            final Object model = loader.loadClass("com.live2d.cubism.doc.model.CModel")
                    .getConstructor(Object.class, Object.class)
                    .newInstance(modelSource, parameterSet);
            final Object owner = loader.loadClass("com.live2d.cubism.doc.modeling.ui.viewer.ViewerUI_Panel$d")
                    .getConstructor(loader.loadClass("com.live2d.cubism.doc.model.CModel"))
                    .newInstance(model);
            final JPanel borderComponent = new JPanel();
            final Object borderPane = loader.loadClass("com.live2d.ui.container.CBorderPane")
                    .getConstructor(JPanel.class)
                    .newInstance(borderComponent);
            final Object parameterPanel = loader.loadClass(
                            "com.live2d.cubism.view.palette.timeline.insidePanel.attribute.a.c")
                    .getConstructor(
                            loader.loadClass("com.live2d.cubism.doc.modeling.ui.viewer.ViewerUI_Panel$d"),
                            loader.loadClass("com.live2d.ui.container.CBorderPane"))
                    .newInstance(owner, borderPane);
            return new SimulatorPanelFixture(parameterPanel, borderPane, borderComponent, settingsSet);
        }

        private static ClassLoader hostFixtureClassLoader() throws Exception {
            ClassLoader loader = hostLoader;
            if (loader != null) {
                return loader;
            }
            synchronized (SimulatorPanelFixture.class) {
                if (hostLoader != null) {
                    return hostLoader;
                }
                hostLoader = compileHostFixtureClasses();
                return hostLoader;
            }
        }

        private static ClassLoader compileHostFixtureClasses() throws Exception {
            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "JDK JavaCompiler is required to compile isolated simulator fixture classes");
            final Map<String, String> sources = Map.of(
                    "com.live2d.type.CColor",
                    """
                    package com.live2d.type;
                    import java.awt.Color;
                    public final class CColor {
                        public final Color color;
                        public CColor(final Color color) { this.color = color; }
                    }
                    """,
                    "com.live2d.type.CInsets",
                    """
                    package com.live2d.type;
                    public final class CInsets {
                        public CInsets(final int top, final int left, final int bottom, final int right) {}
                    }
                    """,
                    "com.live2d.ui.container.CBorderPane",
                    """
                    package com.live2d.ui.container;
                    import javax.swing.JPanel;
                    public final class CBorderPane {
                        private final JPanel component;
                        private Object top;
                        public CBorderPane(final JPanel component) { this.component = component; }
                        public Object getTop() { return top; }
                        public void setTop(final Object top) { this.top = top; }
                        public JPanel getJComponent() { return component; }
                        public void revalidate() { component.revalidate(); }
                        public void repaint() { component.repaint(); }
                    }
                    """,
                    "com.live2d.ui.container.CVBox",
                    """
                    package com.live2d.ui.container;
                    import com.live2d.type.CColor;
                    import com.live2d.type.CInsets;
                    import java.awt.Color;
                    import java.util.ArrayList;
                    import java.util.List;
                    import javax.swing.JPanel;
                    public final class CVBox {
                        private final JPanel component = new JPanel();
                        public final List<Object> children = new ArrayList<>();
                        public Color backgroundColor;
                        public CVBox() {}
                        public void setOpaque(final boolean opaque) {}
                        public void setBackgroundColor(final CColor color) {
                            this.backgroundColor = color == null ? null : color.color;
                        }
                        public void setPadding(final CInsets insets) {}
                        public void setSpacing(final int spacing) {}
                        public void unaryPlus(final Object child) { children.add(child); }
                        public void removeAll() { children.clear(); }
                        public void revalidate() { component.revalidate(); }
                        public void repaint() { component.repaint(); }
                        public JPanel getJComponent() { return component; }
                    }
                    """,
                    "com.live2d.ui.control.CLabel",
                    """
                    package com.live2d.ui.control;
                    import com.live2d.type.CColor;
                    import java.awt.Color;
                    import javax.swing.JLabel;
                    public final class CLabel {
                        private final JLabel label;
                        public Color textColor;
                        public CLabel(final String text) { this.label = new JLabel(text); }
                        public void setTextColor(final CColor color) {
                            this.textColor = color == null ? null : color.color;
                        }
                        public void setToolTipText(final String text) { label.setToolTipText(text); }
                        public void setFontSize(final int size) {}
                        public JLabel getJLabel() { return label; }
                        public JLabel getJComponent() { return label; }
                    }
                    """,
                    "com.live2d.cubism.doc.model.CModel",
                    """
                    package com.live2d.cubism.doc.model;
                    public final class CModel {
                        private final Object source;
                        private final Object parameterSet;
                        public CModel(final Object source, final Object parameterSet) {
                            this.source = source;
                            this.parameterSet = parameterSet;
                        }
                        public Object getSource() { return source; }
                        public Object getParameterSet() { return parameterSet; }
                    }
                    """,
                    "com.live2d.cubism.doc.modeling.ui.viewer.ViewerUI_Panel",
                    """
                    package com.live2d.cubism.doc.modeling.ui.viewer;
                    import com.live2d.cubism.doc.model.CModel;
                    public final class ViewerUI_Panel {
                        public static final class d {
                            private final CModel model;
                            public d(final CModel model) { this.model = model; }
                            public CModel getModel() { return model; }
                        }
                    }
                    """,
                    "com.live2d.cubism.view.palette.timeline.insidePanel.attribute.a.c",
                    """
                    package com.live2d.cubism.view.palette.timeline.insidePanel.attribute.a;
                    import com.live2d.cubism.doc.modeling.ui.viewer.ViewerUI_Panel;
                    import com.live2d.ui.container.CBorderPane;
                    import java.util.ArrayList;
                    import java.util.List;
                    public final class c {
                        private final ViewerUI_Panel.d owner;
                        private final CBorderPane borderPane;
                        public final List<Object> c = new ArrayList<>();
                        public final List<Object> d = new ArrayList<>();
                        public c(final ViewerUI_Panel.d owner, final CBorderPane borderPane) {
                            this.owner = owner;
                            this.borderPane = borderPane;
                        }
                        public CBorderPane getBorderPane() { return borderPane; }
                    }
                    """);
            final Map<String, ByteArrayOutputStream> compiled = new HashMap<>();
            final List<JavaFileObject> units = new ArrayList<>();
            for (final Map.Entry<String, String> entry : sources.entrySet()) {
                units.add(
                        new SimpleJavaFileObject(
                                URI.create("string:///" + entry.getKey().replace('.', '/') + ".java"),
                                JavaFileObject.Kind.SOURCE) {
                            @Override
                            public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
                                return entry.getValue();
                            }
                        });
            }
            try (StandardJavaFileManager std = compiler.getStandardFileManager(null, null, null);
                    ForwardingJavaFileManager<StandardJavaFileManager> manager = new ForwardingJavaFileManager<>(std) {
                        @Override
                        public JavaFileObject getJavaFileForOutput(
                                final Location location,
                                final String className,
                                final JavaFileObject.Kind kind,
                                final FileObject sibling) {
                            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                            compiled.put(className, buffer);
                            return new SimpleJavaFileObject(
                                    URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind) {
                                @Override
                                public OutputStream openOutputStream() {
                                    return buffer;
                                }
                            };
                        }
                    }) {
                final Boolean ok = compiler.getTask(null, manager, null, Arrays.asList("-proc:none"), null, units)
                        .call();
                assertTrue(Boolean.TRUE.equals(ok), "isolated simulator fixture classes must compile");
            }
            return new ClassLoader(PhysicsEditorCoordinatorTest.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            final ByteArrayOutputStream bytes = compiled.get(name);
                            if (bytes != null) {
                                final byte[] raw = bytes.toByteArray();
                                loaded = defineClass(name, raw, 0, raw.length);
                            } else {
                                loaded = super.loadClass(name, false);
                            }
                        }
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }
            };
        }
    }

    public record FakeGuid(String uuid) {
        public String getUuidString() {
            return uuid;
        }
    }

    public record FakeId(String value) {
        public String getIdString() {
            return value;
        }
    }

    public record FakeParameter(String guid, String id) {
        public FakeGuid getGuid() {
            return new FakeGuid(guid);
        }

        public FakeId getId() {
            return new FakeId(id);
        }
    }

    public record FakeParameterSet(List<FakeParameter> parameters) {
        public List<FakeParameter> getParameters() {
            return parameters;
        }
    }

    public record FakeInput(String parameterGuid) {
        public FakeGuid getSource() {
            return new FakeGuid(parameterGuid);
        }
    }

    public record FakeOutput(String parameterGuid) {
        public FakeGuid getDestination() {
            return new FakeGuid(parameterGuid);
        }
    }

    public static final class FakePhysicsGroup {
        private final String guid;
        private final String id;
        private final String name;
        private final List<FakeInput> inputs;
        private final List<FakeOutput> outputs;
        private boolean enabled = true;

        public FakePhysicsGroup(
                final String guid,
                final String id,
                final String name,
                final List<FakeInput> inputs,
                final List<FakeOutput> outputs) {
            this.guid = guid;
            this.id = id;
            this.name = name;
            this.inputs = inputs;
            this.outputs = outputs;
        }

        public FakeGuid getGuid() {
            return new FakeGuid(guid);
        }

        public FakeId getId() {
            return new FakeId(id);
        }

        public String getName() {
            return name;
        }

        public boolean getEnable() {
            return enabled;
        }

        public void setEnable(final boolean enabled) {
            this.enabled = enabled;
        }

        public List<FakeInput> getInputs() {
            return inputs;
        }

        public List<FakeOutput> getOutputs() {
            return outputs;
        }
    }

    public record FakeModelSource(FakePhysicsSettingsSet settingsSet) {
        public FakePhysicsSettingsSet getPhysicsSettingsSourceSet() {
            return settingsSet;
        }
    }

    public static final class FakePhysicsSettingsSet {
        private final AtomicInteger scanCount = new AtomicInteger();
        private final List<FakePhysicsGroup> groups = List.of(
                new FakePhysicsGroup(
                        "group-a",
                        "PhysicsSetting1",
                        "Group A",
                        List.of(new FakeInput("p-in-a")),
                        List.of(new FakeOutput("p-out-a"))),
                new FakePhysicsGroup(
                        "group-b",
                        "PhysicsSetting2",
                        "Group B",
                        List.of(new FakeInput("p-in-b")),
                        List.of(new FakeOutput("p-out-b"))));
        private volatile String selectedGuid = "group-a";

        public void select(final String guid) {
            this.selectedGuid = guid;
        }

        public FakeGuid getSelectedPhysicsSetting() {
            return new FakeGuid(selectedGuid);
        }

        public List<FakePhysicsGroup> getSources() {
            scanCount.incrementAndGet();
            return groups;
        }
    }
}
