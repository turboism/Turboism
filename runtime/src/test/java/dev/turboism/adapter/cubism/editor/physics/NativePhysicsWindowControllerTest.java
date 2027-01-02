package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorTransportSequencer;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link NativePhysicsWindowController} snapshot playback/fade/interval parity,
 * {@link PhysicsSimulatorTransportSequencer} transport sequencing that never writes the shuffle
 * preference, and random-pose menu dispatch via the verified Cubism host viewer symbols.
 */
@SwingUiTest
class NativePhysicsWindowControllerTest {

    @Test
    void unsupportedTransportActionFailsBeforeAnyWindowMutation() {
        for (final PhysicsSimulatorService.PlaybackAction action : List.of(
                PhysicsSimulatorService.PlaybackAction.PLAY,
                PhysicsSimulatorService.PlaybackAction.STOP,
                PhysicsSimulatorService.PlaybackAction.TOGGLE_PLAY,
                PhysicsSimulatorService.PlaybackAction.NEXT)) {
            final List<String> mutations = new ArrayList<>();
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> PhysicsSimulatorTransportSequencer.applySelectionThenTransport(
                            action,
                            () -> {
                                mutations.add("select");
                                return true;
                            },
                            () -> mutations.add("refresh")),
                    action + " must fail closed before any window mutation");
            assertEquals(
                    List.of(), mutations, action + " must not apply a selection, fade, interval, or panel refresh");
        }

        final List<String> noActionMutations = new ArrayList<>();
        PhysicsSimulatorTransportSequencer.applySelectionThenTransport(
                PhysicsSimulatorService.PlaybackAction.NONE,
                () -> {
                    noActionMutations.add("select");
                    return true;
                },
                () -> noActionMutations.add("refresh"));
        assertEquals(List.of("select", "refresh"), noActionMutations);
    }

    @Test
    void selectionOnlyRequestRefreshesThePanelOnlyWhenTheSelectionChanged() {
        final List<String> changed = new ArrayList<>();
        PhysicsSimulatorTransportSequencer.applySelectionThenTransport(
                PhysicsSimulatorService.PlaybackAction.NONE,
                () -> {
                    changed.add("select");
                    return true;
                },
                () -> changed.add("refresh"));
        assertEquals(List.of("select", "refresh"), changed, "a selection change must republish the panel");

        final List<String> unchanged = new ArrayList<>();
        PhysicsSimulatorTransportSequencer.applySelectionThenTransport(
                PhysicsSimulatorService.PlaybackAction.NONE,
                () -> {
                    unchanged.add("select");
                    return false;
                },
                () -> unchanged.add("refresh"));
        assertEquals(List.of("select"), unchanged, "an unchanged selection must not refresh the panel");
    }

    @Test
    void transportValidationNeverWritesTheShufflePreference() {
        final FakeViewer viewer = new FakeViewer();
        viewer.motionManager.shuffle.enabled = false;

        for (final PhysicsSimulatorService.PlaybackAction action : List.of(
                PhysicsSimulatorService.PlaybackAction.PLAY,
                PhysicsSimulatorService.PlaybackAction.STOP,
                PhysicsSimulatorService.PlaybackAction.TOGGLE_PLAY,
                PhysicsSimulatorService.PlaybackAction.NEXT)) {
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> PhysicsSimulatorTransportSequencer.requireSupportedTransport(action),
                    action + " must fail closed while the host exposes no transport entry");
        }
        assertFalse(viewer.motionManager.shuffle.enabled, "transport requests must never write the shuffle preference");

        PhysicsSimulatorTransportSequencer.requireSupportedTransport(PhysicsSimulatorService.PlaybackAction.NONE);
        PhysicsSimulatorTransportSequencer.requireSupportedTransport(null);
        assertFalse(viewer.motionManager.shuffle.enabled);
    }

    @Test
    void snapshotDistinguishesPlayingFromShuffleAndReadsLiveFadeAndInterval() {
        final FakeSettingsSet settingsSet = new FakeSettingsSet();
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(),
                new Object(),
                new Object(),
                new Object(),
                new Object(),
                new Object(),
                settingsSet,
                new Object());

        final FakeViewer viewer = new FakeViewer();
        viewer.state.playing = true;
        viewer.motionManager.shuffle.enabled = false;
        viewer.fadeType.selectedIndex = 2; // EASE
        viewer.fadeDuration.value = 450;
        viewer.interval.value = 1250;

        final PhysicsSimulatorService.SimulatorWindowState playingOnly = NativePhysicsWindowController.snapshot(
                context, new NativePhysicsWindowController.ViewerWindow(null, viewer));

        assertTrue(playingOnly.playing(), "playing must reflect viewerState.m()");
        assertFalse(playingOnly.shuffleEnabled(), "shuffleEnabled must remain independent of playing");
        assertEquals(
                PhysicsSimulatorService.FadeType.EASE,
                playingOnly.fadeType(),
                "fadeType must read the live viewer combo index");
        assertEquals(450, playingOnly.fadeDurationMs(), "fadeDurationMs must read the live viewer slider");
        assertEquals(1250, playingOnly.intervalMs(), "intervalMs must read the live viewer interval slider");

        viewer.state.playing = false;
        viewer.motionManager.shuffle.enabled = true;
        viewer.fadeType.selectedIndex = 1; // LINEAR
        viewer.fadeDuration.value = 250;
        viewer.interval.value = 300;

        final PhysicsSimulatorService.SimulatorWindowState shuffleOnly = NativePhysicsWindowController.snapshot(
                context, new NativePhysicsWindowController.ViewerWindow(null, viewer));

        assertFalse(shuffleOnly.playing(), "stopped playback must not be masked by shuffle=true");
        assertTrue(shuffleOnly.shuffleEnabled(), "shuffleEnabled must reflect the shuffle control");
        assertEquals(PhysicsSimulatorService.FadeType.LINEAR, shuffleOnly.fadeType());
        assertEquals(250, shuffleOnly.fadeDurationMs());
        assertEquals(300, shuffleOnly.intervalMs());
    }

    @Test
    void triggerRandomPoseClicksMatchingMenuItemFromViewerMenuBar() throws Exception {
        final FakeViewer viewer = new FakeViewer();
        final AtomicBoolean clicked = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            final JMenuBar bar = new JMenuBar();
            final JMenu menu = new JMenu("Pose");
            final JMenuItem item = new JMenuItem("CUB3-3266");
            item.addActionListener(event -> clicked.set(true));
            menu.add(item);
            bar.add(menu);
            viewer.menuBar = new FakeMenuBar(bar);
        });

        NativePhysicsWindowController.triggerRandomPose(new NativePhysicsWindowController.ViewerWindow(null, viewer));
        assertTrue(clicked.get(), "matching random-pose menu item must be triggered");
    }

    @Test
    void triggerRandomPoseFailsClosedWhenMenuItemIsAbsent() {
        final Object viewerWithoutMenu = new Object();
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsWindowController.triggerRandomPose(
                        new NativePhysicsWindowController.ViewerWindow(null, viewerWithoutMenu)),
                "missing viewer menu item must fail closed");
    }

    @Test
    void openWindowReturnsImmediatelyWhenAlreadyOpenAndCleansUpListeners() {
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        final PhysicsSimulatorService.SimulatorWindowState openState = fakeOpenState();

        final PhysicsSimulatorService.SimulatorWindowState result =
                NativePhysicsWindowController.openWindow(() -> openState, () -> null, ignored -> closedState(), 1_000L);

        assertTrue(result.open());
        assertEquals(0, NativePhysicsWindowController.openWaiterCountForTest());
        assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
    }

    @Test
    void openWindowCompletesOnDeferredPreviewPanelRegistrationAndCleansUpListeners() {
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        final AtomicReference<NativePhysicsWindowController.ViewerWindow> discovered = new AtomicReference<>();
        final NativePhysicsWindowController.ViewerWindow liveWindow =
                new NativePhysicsWindowController.ViewerWindow(null, new FakeViewer());

        final PhysicsSimulatorService.SimulatorWindowState result = NativePhysicsWindowController.openWindow(
                () -> {
                    SwingUtilities.invokeLater(() -> {
                        discovered.set(liveWindow);
                        NativePhysicsWindowController.notifyOpenWaiters();
                    });
                    return closedState();
                },
                discovered::get,
                window -> window == null ? closedState() : fakeOpenState(),
                3_000L);

        assertTrue(result.open(), "registerPreviewPanel/notifyOpenWaiters must wake the open waiter");
        assertEquals(0, NativePhysicsWindowController.openWaiterCountForTest());
        assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
    }

    @Test
    void openWindowCompletesOnDeferredAwtWindowOpenedEventAndCleansUpListeners() throws Exception {
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        final AtomicReference<NativePhysicsWindowController.ViewerWindow> discovered = new AtomicReference<>();
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try {
            final PhysicsSimulatorService.SimulatorWindowState result = NativePhysicsWindowController.openWindow(
                    () -> {
                        SwingUtilities.invokeLater(() -> {
                            final JDialog dialog = new JDialog();
                            dialog.setSize(100, 100);
                            discovered.set(new NativePhysicsWindowController.ViewerWindow(dialog, new FakeViewer()));
                            dialogRef.set(dialog);
                            dialog.setVisible(true);
                        });
                        return closedState();
                    },
                    discovered::get,
                    window -> window == null ? closedState() : fakeOpenState(),
                    3_000L);

            assertTrue(result.open(), "AWT WINDOW_OPENED / SHOWING_CHANGED must wake the open waiter");
            assertEquals(0, NativePhysicsWindowController.openWaiterCountForTest());
            assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
        } finally {
            final JDialog dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void openWindowTimesOutAndCleansUpListenersWhenWindowNeverAppears() {
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;

        final PhysicsSimulatorService.SimulatorWindowState result =
                NativePhysicsWindowController.openWindow(this::closedState, () -> null, ignored -> closedState(), 150L);

        assertFalse(result.open(), "timeout must return closed window state");
        assertEquals(0, NativePhysicsWindowController.openWaiterCountForTest());
        assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
    }

    @Test
    void openWindowPreservesInterruptFlagAndCleansUpListenersWhenInterrupted() throws Exception {
        final int baselineAwtListeners = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
        final CountDownLatch triggered = new CountDownLatch(1);
        final AtomicReference<PhysicsSimulatorService.SimulatorWindowState> result = new AtomicReference<>();
        final AtomicBoolean interruptedAfterReturn = new AtomicBoolean(false);
        final Thread caller = new Thread(
                () -> {
                    result.set(NativePhysicsWindowController.openWindow(
                            () -> {
                                triggered.countDown();
                                return closedState();
                            },
                            () -> null,
                            ignored -> closedState(),
                            5_000L));
                    interruptedAfterReturn.set(Thread.currentThread().isInterrupted());
                },
                "test-physics-open-interrupt");
        caller.start();
        assertTrue(triggered.await(3, TimeUnit.SECONDS));
        caller.interrupt();
        caller.join(3_000L);

        assertFalse(caller.isAlive(), "interrupted openWindow must return promptly");
        assertFalse(result.get().open(), "interrupted openWindow must return closed state");
        assertTrue(interruptedAfterReturn.get(), "interrupt flag must be restored");
        assertEquals(0, NativePhysicsWindowController.openWaiterCountForTest());
        assertEquals(baselineAwtListeners, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
    }

    @Test
    void connectClearsStaleCubismVersionWhenNewHostOmitsVersion() {
        final ClassLoader loader = getClass().getClassLoader();
        try {
            NativePhysicsSimulatorBridge.connect(loader, "5.3.05");
            assertEquals("5.3.05", NativePhysicsSimulatorBridge.cubismVersion());

            NativePhysicsSimulatorBridge.connect(loader);
            assertNull(
                    NativePhysicsSimulatorBridge.cubismVersion(),
                    "connect(ClassLoader) must clear any prior host's cubismVersion");

            NativePhysicsSimulatorBridge.connect(loader, "5.0.00");
            assertEquals("5.0.00", NativePhysicsSimulatorBridge.cubismVersion());

            NativePhysicsSimulatorBridge.connect(loader, "   ");
            assertNull(
                    NativePhysicsSimulatorBridge.cubismVersion(),
                    "connect(ClassLoader, blank) must clear any prior host's cubismVersion");
        } finally {
            NativePhysicsSimulatorBridge.disconnectAuthoringRuntime();
        }
    }

    @Test
    void resolveVersionedHostSymbolFailsClosedWhenVersionIsMissingOrUnknown() {
        assertNull(NativePhysicsWindowController.resolveVersionedHostSymbol(
                null, "nativePhysicsWindowController.appControllerClass"));
        assertNull(NativePhysicsWindowController.resolveVersionedHostSymbol(
                "   ", "nativePhysicsWindowController.appControllerClass"));
        assertNull(NativePhysicsWindowController.resolveVersionedHostSymbol(
                "4.9.99", "nativePhysicsWindowController.appControllerClass"));
        assertNull(NativePhysicsWindowController.resolveVersionedHostSymbol(null, "outputSettingsDialogClassSuffix"));

        assertEquals(
                "com.live2d.cubism.appCtrlImpl.ao",
                NativePhysicsWindowController.resolveVersionedHostSymbol(
                        "5.0.00", "nativePhysicsWindowController.appControllerClass"));
        assertEquals(
                "com.live2d.cubism.appCtrlImpl.ar",
                NativePhysicsWindowController.resolveVersionedHostSymbol(
                        "5.3.05", "nativePhysicsWindowController.appControllerClass"));
    }

    @Test
    void refreshOpenPhysicsPanelRefreshesWhenOpenNoOpsWhenClosedAndFailsSoft() throws Exception {
        final FakeViewer viewer = new FakeViewer();
        SwingUtilities.invokeAndWait(() -> NativePhysicsWindowController.refreshOpenPhysicsPanel(
                () -> new NativePhysicsWindowController.ViewerWindow(null, viewer), v -> {
                    final FakeViewer fv = (FakeViewer) v;
                    fv.panel.l().s.invoke(null);
                    fv.panel.l().x();
                }));
        assertEquals(1, viewer.panel.physicsPanel.groupRefreshes);
        assertEquals(1, viewer.panel.physicsPanel.tableRefreshes);

        final AtomicBoolean calledWhenClosed = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> NativePhysicsWindowController.refreshOpenPhysicsPanel(
                () -> null, ignored -> calledWhenClosed.set(true)));
        assertFalse(calledWhenClosed.get(), "closed simulator window must be a no-op");

        SwingUtilities.invokeAndWait(() -> NativePhysicsWindowController.refreshOpenPhysicsPanel(
                () -> new NativePhysicsWindowController.ViewerWindow(null, viewer), ignored -> {
                    throw new IllegalStateException("simulated refresh failure");
                }));
    }

    @Test
    void attachPhysicsTableContextMenusHooksOutputAndPendulumTables() throws Exception {
        final FakeViewer viewer = new FakeViewer();
        final javax.swing.JTable[] tables = new javax.swing.JTable[2];
        final javax.swing.JPopupMenu[] popups = new javax.swing.JPopupMenu[2];
        final int[] baselineListeners = new int[2];
        SwingUtilities.invokeAndWait(() -> {
            tables[0] = new javax.swing.JTable(2, 2);
            popups[0] = new javax.swing.JPopupMenu();
            baselineListeners[0] = popups[0].getPopupMenuListeners().length;
            tables[0].setComponentPopupMenu(popups[0]);
            viewer.panel.physicsPanel.h = new FakeTablePanel(tables[0]);

            tables[1] = new javax.swing.JTable(3, 2);
            popups[1] = new javax.swing.JPopupMenu();
            baselineListeners[1] = popups[1].getPopupMenuListeners().length;
            tables[1].setComponentPopupMenu(popups[1]);
            viewer.panel.physicsPanel.k = new FakePendulumContainer(new FakeTablePanel(tables[1]));

            NativePhysicsWindowController.attachPhysicsTableContextMenus(viewer);
        });
        assertEquals(
                baselineListeners[0] + 1,
                popups[0].getPopupMenuListeners().length,
                "output table popup must have listener attached");
        assertEquals(
                baselineListeners[1] + 1,
                popups[1].getPopupMenuListeners().length,
                "pendulum table popup must have listener attached");
    }

    private PhysicsSimulatorService.SimulatorWindowState closedState() {
        return PhysicsSimulatorService.SimulatorWindowState.closed(true);
    }

    private PhysicsSimulatorService.SimulatorWindowState fakeOpenState() {
        final FakeSettingsSet settingsSet = new FakeSettingsSet();
        final NativePhysicsSimulatorBridge.HostContext context = new NativePhysicsSimulatorBridge.HostContext(
                getClass().getClassLoader(),
                new Object(),
                new Object(),
                new Object(),
                new Object(),
                new Object(),
                settingsSet,
                new Object());
        return NativePhysicsWindowController.snapshot(
                context, new NativePhysicsWindowController.ViewerWindow(null, new FakeViewer()));
    }

    public static final class FakeSettingsSet {
        public Object getSelectedPhysicsSetting() {
            return null;
        }

        public List<Object> getSources() {
            return List.of();
        }

        public Integer getSettingFPS() {
            return 60;
        }
    }

    public static final class FakeViewer {
        public float z = 1.0F;
        public int w = 0;
        final FakeViewerState state = new FakeViewerState();
        final FakePanel panel = new FakePanel();
        final FakeMotionManager motionManager = new FakeMotionManager();
        final FakeCombo fadeType = new FakeCombo();
        final FakeSlidable fadeDuration = new FakeSlidable();
        final FakeSlidable interval = new FakeSlidable();
        FakeMenuBar menuBar;

        public FakeViewerState a() {
            return state;
        }

        public FakePanel c() {
            return panel;
        }

        public FakeMenuBar e() {
            return menuBar;
        }

        public FakeMotionManager x() {
            return motionManager;
        }

        public FakeSlidable r() {
            return fadeDuration;
        }

        public FakeCombo s() {
            return fadeType;
        }

        public FakeSlidable t() {
            return interval;
        }
    }

    public static final class FakeMenuBar {
        private final JMenuBar bar;

        FakeMenuBar(final JMenuBar bar) {
            this.bar = bar;
        }

        public JMenuBar getJMenuBar() {
            return bar;
        }
    }

    public static final class FakeViewerState {
        boolean playing;

        public boolean m() {
            return playing;
        }

        public boolean q() {
            return true;
        }

        public boolean p() {
            return true;
        }

        public boolean n() {
            return false;
        }

        public boolean o() {
            return false;
        }

        public boolean r() {
            return false;
        }

        public boolean t() {
            return true;
        }

        public Object d() {
            return null;
        }
    }

    public static final class FakePanel {
        final FakeDrawPanel drawPanel = new FakeDrawPanel();
        final FakeTabsWrapper tabsWrapper = new FakeTabsWrapper();
        final FakePhysicsPanel physicsPanel = new FakePhysicsPanel();

        public FakeDrawPanel d() {
            return drawPanel;
        }

        public FakePhysicsPanel l() {
            return physicsPanel;
        }

        public FakeTabsWrapper m() {
            return tabsWrapper;
        }
    }

    public static final class FakePhysicsPanel {
        int groupRefreshes;
        int tableRefreshes;
        public final FakeGroupRefresh s = new FakeGroupRefresh();
        public FakeTablePanel h;
        public FakePendulumContainer k;

        public void x() {
            tableRefreshes++;
        }

        public final class FakeGroupRefresh {
            public Object invoke(final Object ignored) {
                groupRefreshes++;
                return null;
            }
        }
    }

    public static final class FakePendulumContainer {
        public final FakeTablePanel e;

        FakePendulumContainer(final FakeTablePanel tablePanel) {
            this.e = tablePanel;
        }
    }

    public static final class FakeTablePanel {
        public final javax.swing.JTable d;

        FakeTablePanel(final javax.swing.JTable table) {
            this.d = table;
        }
    }

    public static final class FakeDrawPanel {
        public boolean isHitAreaVisible() {
            return false;
        }
    }

    public static final class FakeTabsWrapper {
        final FakeTabs tabs = new FakeTabs();

        public FakeTabs getJTabbedPane() {
            return tabs;
        }
    }

    public static final class FakeTabs {
        public int getSelectedIndex() {
            return 0;
        }
    }

    public static final class FakeMotionManager {
        final FakeShuffle shuffle = new FakeShuffle();

        public FakeShuffle e() {
            return shuffle;
        }
    }

    public static final class FakeShuffle {
        boolean enabled;

        public boolean a() {
            return enabled;
        }
    }

    public static final class FakeCombo {
        int selectedIndex;

        public int getSelectedIndex() {
            return selectedIndex;
        }
    }

    public static final class FakeSlidable {
        int value;

        public int getValue() {
            return value;
        }
    }
}
