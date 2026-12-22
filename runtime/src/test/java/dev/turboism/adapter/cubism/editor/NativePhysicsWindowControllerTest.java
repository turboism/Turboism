package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies {@link NativePhysicsWindowController} snapshot playback/fade/interval parity and
 * locale-independent verified-symbol dispatch for {@code triggerRandomPose}.
 */
class NativePhysicsWindowControllerTest {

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
        viewer.motionManager.playing = true;
        viewer.motionManager.shuffle.enabled = false;
        viewer.fadeType.selectedIndex = 2; // EASE
        viewer.fadeDuration.value = 450;
        viewer.interval.value = 1250;

        final PhysicsSimulatorService.SimulatorWindowState playingOnly = NativePhysicsWindowController.snapshot(
                context, new NativePhysicsWindowController.ViewerWindow(null, viewer));

        assertTrue(playingOnly.playing(), "playing must reflect motionManager.isPlaying()");
        assertFalse(playingOnly.shuffleEnabled(), "shuffleEnabled must remain independent of playing");
        assertEquals(
                PhysicsSimulatorService.FadeType.EASE,
                playingOnly.fadeType(),
                "fadeType must read the live viewer combo index");
        assertEquals(450, playingOnly.fadeDurationMs(), "fadeDurationMs must read the live viewer slider");
        assertEquals(1250, playingOnly.intervalMs(), "intervalMs must read the live viewer interval slider");

        viewer.motionManager.playing = false;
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

    @ParameterizedTest
    @ValueSource(strings = {"en", "ja", "zh-CN", "ko"})
    void triggerRandomPoseDispatchesVerifiedActionAcrossLocalesWithoutInspectingMenus(final String languageTag)
            throws Exception {
        final Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag(languageTag));
        try {
            final FakeViewer viewer = new FakeViewer();
            final AtomicBoolean menuClicked = new AtomicBoolean();
            final JDialog[] dialogHolder = new JDialog[1];
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                final JMenuBar bar = new JMenuBar();
                final JMenu menu = new JMenu("ポーズ");
                final JMenuItem item = new JMenuItem("ランダムポーズ");
                item.addActionListener(event -> menuClicked.set(true));
                menu.add(item);
                bar.add(menu);
                dialog.setJMenuBar(bar);
                dialogHolder[0] = dialog;
            });
            try {
                NativePhysicsWindowController.triggerRandomPose(
                        new NativePhysicsWindowController.ViewerWindow(dialogHolder[0], viewer));
                assertEquals(1, viewer.randomPoseCount.get(), "verified native random-pose action must be invoked");
                assertFalse(menuClicked.get(), "JMenuBar items must never be inspected or clicked");
            } finally {
                SwingUtilities.invokeAndWait(() -> dialogHolder[0].dispose());
            }
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void triggerRandomPoseFailsClosedWhenVerifiedActionIsAbsent() throws Exception {
        final AtomicBoolean menuClicked = new AtomicBoolean();
        final JDialog[] dialogHolder = new JDialog[1];
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = new JDialog();
            final JMenuBar bar = new JMenuBar();
            final JMenu menu = new JMenu("Pose");
            final JMenuItem item = new JMenuItem("Random Pose");
            item.addActionListener(event -> menuClicked.set(true));
            menu.add(item);
            bar.add(menu);
            dialog.setJMenuBar(bar);
            dialogHolder[0] = dialog;
        });
        try {
            final Object viewerWithoutAction = new Object();
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> NativePhysicsWindowController.triggerRandomPose(
                            new NativePhysicsWindowController.ViewerWindow(dialogHolder[0], viewerWithoutAction)),
                    "missing verified native action must fail closed without falling back to JMenuBar");
            assertFalse(menuClicked.get(), "fallback JMenuItem click must never occur");
        } finally {
            SwingUtilities.invokeAndWait(() -> dialogHolder[0].dispose());
        }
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
        final AtomicInteger randomPoseCount = new AtomicInteger();

        public FakeViewerState a() {
            return state;
        }

        public FakePanel c() {
            return panel;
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

        public void triggerRandomPose() {
            randomPoseCount.incrementAndGet();
        }
    }

    public static final class FakeViewerState {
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

        public FakeDrawPanel d() {
            return drawPanel;
        }

        public FakeTabsWrapper m() {
            return tabsWrapper;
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
        boolean playing;
        final FakeShuffle shuffle = new FakeShuffle();

        public boolean isPlaying() {
            return playing;
        }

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
