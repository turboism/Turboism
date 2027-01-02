package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.ui.SwingUiTest;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelListener;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

@SwingUiTest
class MeshCanvasOverlayControllerTest {
    private static final String ACTION_KEY = "turboism:test-overlay-deactivate";
    private static final KeyStroke ESCAPE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);

    @Test
    void installFailureRollsBackListenersBindingsDispatcherAndOverlay() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final KeyboardFocusManager previous = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            final InspectableKeyboard keyboard = new InspectableKeyboard();
            KeyboardFocusManager.setCurrentKeyboardFocusManager(keyboard);
            final JPanel target = new JPanel(null);
            target.setSize(300, 200);
            final JPanel overlay = new JPanel(null);
            final Action priorAction = new NoOpAction();
            overlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ESCAPE, "prior-escape");
            overlay.getActionMap().put(ACTION_KEY, priorAction);
            final AtomicInteger cleanups = new AtomicInteger();
            final MeshCanvasOverlayController controller = defaultBuilder(overlay)
                    .onCleanupState(cleanups::incrementAndGet)
                    .verifyEscapeBindingOwnership(true)
                    .build();
            try {
                final IllegalStateException failure = assertThrows(
                        IllegalStateException.class,
                        () -> controller.install(() -> target, () -> {
                            throw new IllegalStateException("attach boom");
                        }));
                assertEquals("attach boom", failure.getMessage());
                assertFalse(controller.isInstalled());
                assertNull(controller.component());
                assertEquals(1, cleanups.get());
                assertEquals(List.of(), keyboard.dispatchers());
                assertNull(overlay.getParent());
                assertEquals(0, target.getComponentCount());
                assertEquals(0, target.getComponentListeners().length);
                assertEquals(0, target.getContainerListeners().length);
                assertEquals(0, overlay.getMouseListeners().length);
                assertEquals(0, overlay.getMouseMotionListeners().length);
                assertEquals(0, overlay.getMouseWheelListeners().length);
                assertEquals(
                        "prior-escape",
                        overlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE));
                assertSame(priorAction, overlay.getActionMap().get(ACTION_KEY));
            } finally {
                controller.cleanupOnEdt();
                KeyboardFocusManager.setCurrentKeyboardFocusManager(previous);
            }
        });
    }

    @Test
    void zeroSizedTargetStopsRetryingAtTwentyAndPositionsOnceSized() throws Exception {
        final JPanel target = new JPanel(null);
        final JPanel overlay = new JPanel(null);
        final AtomicInteger positioned = new AtomicInteger();
        final AtomicInteger boundsChanged = new AtomicInteger();
        final MeshCanvasOverlayController controller = defaultBuilder(overlay)
                .onPositioned(positioned::incrementAndGet)
                .onBoundsChanged(boundsChanged::incrementAndGet)
                .build();
        try {
            controller.install(() -> target);
            for (int index = 0; index < MeshCanvasOverlayController.MAX_POSITION_RETRIES + 5; index++) {
                SwingUtilities.invokeAndWait(() -> {});
            }
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(MeshCanvasOverlayController.MAX_POSITION_RETRIES, controller.positionRetriesForTests());
                assertEquals(0, positioned.get());

                target.setSize(420, 310);
                target.dispatchEvent(new ComponentEvent(target, ComponentEvent.COMPONENT_RESIZED));
                assertEquals(new Rectangle(0, 0, 420, 310), overlay.getBounds());
                assertEquals(1, positioned.get());
                assertEquals(1, boundsChanged.get());

                // Calling positionOverlay again with unchanged bounds must not re-fire onPositioned.
                controller.positionOverlay();
                assertEquals(1, positioned.get());
            });
        } finally {
            SwingUtilities.invokeAndWait(controller::cleanupOnEdt);
        }
    }

    @Test
    void addingChildRestoresOverlayToTopmostZOrder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JPanel target = new JPanel(null);
            target.setSize(320, 240);
            final JPanel overlay = new JPanel(null);
            final MeshCanvasOverlayController controller =
                    defaultBuilder(overlay).build();
            try {
                controller.install(() -> target);
                assertEquals(0, target.getComponentZOrder(overlay));

                final JPanel lateChild = new JPanel();
                target.add(lateChild, 0);
                assertEquals(0, target.getComponentZOrder(overlay));
            } finally {
                controller.cleanupOnEdt();
            }
        });
    }

    @Test
    void spaceKeyPassesThroughForNavigationAndResetsWhenUnfocusedOrNonOperational() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final KeyboardFocusManager previous = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            final InspectableKeyboard keyboard = new InspectableKeyboard();
            KeyboardFocusManager.setCurrentKeyboardFocusManager(keyboard);
            final JFrame frame = new JFrame();
            final JPanel target = new JPanel(null);
            target.setSize(300, 200);
            frame.add(target);
            final ShowingOverlayPanel overlay = new ShowingOverlayPanel();
            final AtomicBoolean operational = new AtomicBoolean(true);
            final MeshCanvasOverlayController controller =
                    defaultBuilder(overlay).operational(operational::get).build();
            try {
                controller.install(() -> target);
                final KeyEventDispatcher dispatcher = keyboard.dispatchers().get(0);
                keyboard.setFocusedWindowForTest(frame);

                final KeyEvent press = keyEvent(overlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_SPACE);
                assertFalse(dispatcher.dispatchKeyEvent(press));
                assertFalse(press.isConsumed());
                assertTrue(controller.isNavigationPressed());

                final KeyEvent release = keyEvent(overlay, KeyEvent.KEY_RELEASED, KeyEvent.VK_SPACE);
                assertFalse(dispatcher.dispatchKeyEvent(release));
                assertFalse(release.isConsumed());
                assertFalse(controller.isNavigationPressed());

                dispatcher.dispatchKeyEvent(keyEvent(overlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_SPACE));
                assertTrue(controller.isNavigationPressed());
                operational.set(false);
                dispatcher.dispatchKeyEvent(keyEvent(overlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_SPACE));
                assertFalse(controller.isNavigationPressed());
            } finally {
                controller.cleanupOnEdt();
                frame.dispose();
                KeyboardFocusManager.setCurrentKeyboardFocusManager(previous);
            }
        });
    }

    @Test
    void escapePressAndReleaseOrderAndOwnedWindowPolicy() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final KeyboardFocusManager previous = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            final InspectableKeyboard keyboard = new InspectableKeyboard();
            KeyboardFocusManager.setCurrentKeyboardFocusManager(keyboard);
            final JFrame frame = new JFrame();
            final JDialog ownedDialog = new JDialog(frame);
            final JPanel target = new JPanel(null);
            target.setSize(300, 200);
            frame.add(target);

            final ShowingOverlayPanel strictOverlay = new ShowingOverlayPanel();
            final AtomicInteger strictPressed = new AtomicInteger();
            final AtomicInteger strictDeactivated = new AtomicInteger();
            final MeshCanvasOverlayController strictController = defaultBuilder(strictOverlay)
                    .allowOwnedFocusedWindow(false)
                    .onEscapePressed(strictPressed::incrementAndGet)
                    .onEscapeDeactivate(strictDeactivated::incrementAndGet)
                    .build();
            try {
                strictController.install(() -> target);
                final KeyEventDispatcher dispatcher = keyboard.dispatchers().get(0);

                // Release without prior press is ignored.
                keyboard.setFocusedWindowForTest(frame);
                final KeyEvent strayRelease = keyEvent(strictOverlay, KeyEvent.KEY_RELEASED, KeyEvent.VK_ESCAPE);
                assertFalse(dispatcher.dispatchKeyEvent(strayRelease));
                assertEquals(0, strictDeactivated.get());

                // Owned child window is ignored when allowOwnedFocusedWindow=false.
                keyboard.setFocusedWindowForTest(ownedDialog);
                final KeyEvent dialogPress = keyEvent(strictOverlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE);
                assertFalse(dispatcher.dispatchKeyEvent(dialogPress));
                assertEquals(0, strictPressed.get());

                // Focused host window consumes press (invoking onEscapePressed once) and deactivates on release.
                keyboard.setFocusedWindowForTest(frame);
                final KeyEvent firstPress = keyEvent(strictOverlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE);
                final KeyEvent repeatPress = keyEvent(strictOverlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE);
                assertTrue(dispatcher.dispatchKeyEvent(firstPress));
                assertTrue(firstPress.isConsumed());
                assertTrue(dispatcher.dispatchKeyEvent(repeatPress));
                assertTrue(repeatPress.isConsumed());
                assertEquals(1, strictPressed.get());
                assertEquals(0, strictDeactivated.get());

                final KeyEvent release = keyEvent(strictOverlay, KeyEvent.KEY_RELEASED, KeyEvent.VK_ESCAPE);
                assertTrue(dispatcher.dispatchKeyEvent(release));
                assertTrue(release.isConsumed());
                assertEquals(1, strictDeactivated.get());
            } finally {
                strictController.cleanupOnEdt();
            }

            // Owned child window is accepted when allowOwnedFocusedWindow=true.
            final ShowingOverlayPanel ownedOverlay = new ShowingOverlayPanel();
            final AtomicInteger ownedDeactivated = new AtomicInteger();
            final MeshCanvasOverlayController ownedController = defaultBuilder(ownedOverlay)
                    .allowOwnedFocusedWindow(true)
                    .onEscapeDeactivate(ownedDeactivated::incrementAndGet)
                    .build();
            try {
                ownedController.install(() -> target);
                final KeyEventDispatcher dispatcher = keyboard.dispatchers().get(0);
                keyboard.setFocusedWindowForTest(ownedDialog);
                assertTrue(
                        dispatcher.dispatchKeyEvent(keyEvent(ownedOverlay, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)));
                assertTrue(
                        dispatcher.dispatchKeyEvent(keyEvent(ownedOverlay, KeyEvent.KEY_RELEASED, KeyEvent.VK_ESCAPE)));
                assertEquals(1, ownedDeactivated.get());
            } finally {
                ownedController.cleanupOnEdt();
                ownedDialog.dispose();
                frame.dispose();
                KeyboardFocusManager.setCurrentKeyboardFocusManager(previous);
            }
        });
    }

    @Test
    void cleanupIsIdempotentAndRespectsOwnershipAndRevalidateFlags() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final RecordingPanel verifiedTarget = new RecordingPanel();
            verifiedTarget.revalidations = 0;
            final JPanel verifiedOverlay = new JPanel(null);
            final AtomicInteger verifiedCleanups = new AtomicInteger();
            final MeshCanvasOverlayController verifiedController = defaultBuilder(verifiedOverlay)
                    .onCleanupState(verifiedCleanups::incrementAndGet)
                    .verifyEscapeBindingOwnership(true)
                    .revalidateOnCleanup(true)
                    .build();
            verifiedController.install(() -> verifiedTarget);
            assertEquals(0, verifiedTarget.revalidations, "install must not revalidate the host container");

            // Another owner replaces the Escape binding before cleanup.
            final InputMap verifiedInputMap = verifiedOverlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
            final Action replacementAction = new NoOpAction();
            verifiedInputMap.put(ESCAPE, "other-owner");
            verifiedOverlay.getActionMap().put(ACTION_KEY, replacementAction);

            verifiedController.cleanupOnEdt();
            verifiedController.cleanupOnEdt();
            assertEquals(1, verifiedCleanups.get());
            assertEquals("other-owner", verifiedInputMap.get(ESCAPE));
            assertSame(replacementAction, verifiedOverlay.getActionMap().get(ACTION_KEY));
            assertEquals(1, verifiedTarget.revalidations);

            final RecordingPanel directTarget = new RecordingPanel();
            directTarget.revalidations = 0;
            final JPanel directOverlay = new JPanel(null);
            directOverlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ESCAPE, "original-binding");
            final Action originalAction = new NoOpAction();
            directOverlay.getActionMap().put(ACTION_KEY, originalAction);
            final MeshCanvasOverlayController directController = defaultBuilder(directOverlay)
                    .verifyEscapeBindingOwnership(false)
                    .revalidateOnCleanup(false)
                    .build();
            directController.install(() -> directTarget);
            directOverlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ESCAPE, "overwritten");
            directOverlay.getActionMap().put(ACTION_KEY, new NoOpAction());

            directController.cleanupOnEdt();
            assertEquals(
                    "original-binding",
                    directOverlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ESCAPE));
            assertSame(originalAction, directOverlay.getActionMap().get(ACTION_KEY));
            assertEquals(0, directTarget.revalidations);
        });
    }

    private static MeshCanvasOverlayController.Builder defaultBuilder(final JComponent overlay) {
        final MouseAdapter mouse = new MouseAdapter() {};
        final MouseMotionAdapter motion = new MouseMotionAdapter() {};
        final MouseWheelListener wheel = event -> {};
        return MeshCanvasOverlayController.builder(overlay, ACTION_KEY)
                .installOperationName("test overlay EDT install")
                .cleanupOperationName("test overlay EDT cleanup")
                .mouseListeners(mouse, motion, wheel)
                .operational(() -> true)
                .onEscapeDeactivate(() -> {});
    }

    private static KeyEvent keyEvent(final JComponent source, final int id, final int keyCode) {
        return new KeyEvent(source, id, 1L, 0, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    private static final class ShowingOverlayPanel extends JPanel {
        ShowingOverlayPanel() {
            super(null);
        }

        @Override
        public boolean isShowing() {
            return getParent() != null;
        }
    }

    private static final class RecordingPanel extends JPanel {
        int revalidations;

        RecordingPanel() {
            super(null);
            setSize(200, 150);
        }

        @Override
        public void revalidate() {
            revalidations++;
            super.revalidate();
        }
    }

    private static final class NoOpAction extends AbstractAction {
        @Override
        public void actionPerformed(final ActionEvent event) {}
    }

    private static final class InspectableKeyboard extends DefaultKeyboardFocusManager {
        private Window focusedWindow;

        void setFocusedWindowForTest(final Window window) {
            this.focusedWindow = window;
        }

        @Override
        public Window getFocusedWindow() {
            return focusedWindow;
        }

        List<KeyEventDispatcher> dispatchers() {
            final List<KeyEventDispatcher> current = getKeyEventDispatchers();
            return current == null ? List.of() : List.copyOf(current);
        }
    }
}
