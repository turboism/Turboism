package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.test.ui.SwingSync;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class CoreDialogsTest {

    private static final int DIALOG_DRAG_OFFSET_X = 48;
    private static final int DIALOG_DRAG_OFFSET_Y = 52;
    private static final int FRAME_DRAG_OFFSET_X = 64;
    private static final int FRAME_DRAG_OFFSET_Y = 72;
    private static final int WM_REPARENT_TOLERANCE_PX = 24;
    private static final int OFFSCREEN_OFFSET = 500;
    private static final int BARRIER_WIDTH = 100;
    private static final int BARRIER_HEIGHT = 50;

    private static void awaitWindowReady(final Window window) {
        SwingSync.awaitWindowActivated(window, SwingSync.DEFAULT_TIMEOUT);
        SwingSync.awaitShowing(window, SwingSync.DEFAULT_TIMEOUT);
        SwingSync.flushEdt();
    }

    private static void disposeWindow(final Window window) {
        if (window != null) {
            SwingSync.runOnEdt(window::dispose);
            SwingSync.awaitWindowClosed(window, SwingSync.DEFAULT_TIMEOUT);
            SwingSync.flushEdt();
        }
    }

    /**
     * Forces a FIFO round-trip through the window manager (for example Openbox) by activating and
     * disposing a transient ownerless dialog so any prior asynchronous X11 {@code ConfigureRequest}
     * / {@code ConfigureNotify} transitions on other windows have settled before the next mutation
     * or bounds assertion runs.
     */
    private static void awaitWindowManagerRoundTrip() {
        final JDialog barrier = SwingSync.callOnEdt(() -> {
            final JDialog dialog = new JDialog((Frame) null, "wm-sync-barrier", false);
            dialog.setBounds(0, 0, BARRIER_WIDTH, BARRIER_HEIGHT);
            dialog.setVisible(true);
            return dialog;
        });
        try {
            SwingSync.awaitWindowActivated(barrier, SwingSync.DEFAULT_TIMEOUT);
            SwingSync.flushEdt();
        } finally {
            disposeWindow(barrier);
        }
    }

    @Test
    void showingAlreadyVisibleDialogPreservesUserDraggedLocation() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try {
            SwingSync.runOnEdt(() -> {
                final JDialog dialog = CoreDialogs.create("Test Dialog", 480, 320);
                assertNotNull(dialog);
                dialogRef.set(dialog);
                CoreDialogs.show(dialog);
                assertTrue(dialog.isVisible());
            });
            awaitWindowReady(dialogRef.get());

            final AtomicReference<Point> beforeRefocus = new AtomicReference<>();
            SwingSync.runOnEdt(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                dialog.setLocation(new Point(usable.x + DIALOG_DRAG_OFFSET_X, usable.y + DIALOG_DRAG_OFFSET_Y));
            });
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> {
                final JDialog dialog = dialogRef.get();
                beforeRefocus.set(dialog.getLocation());
                CoreDialogs.show(dialog);
            });
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> assertEquals(
                    beforeRefocus.get(),
                    dialogRef.get().getLocation(),
                    () -> "refocusing visible dialog moved it from "
                            + beforeRefocus.get()
                            + " to "
                            + dialogRef.get().getLocation()));
        } finally {
            disposeWindow(dialogRef.get());
        }
    }

    @Test
    void showingAlreadyVisibleFramePreservesUserDraggedLocationAndUniconifies() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing frames requires an AWT display");
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            SwingSync.runOnEdt(() -> {
                final JFrame frame = CoreDialogs.createFrame("Test Frame", 520, 340);
                assertNotNull(frame);
                frameRef.set(frame);
                CoreDialogs.show(frame);
                assertTrue(frame.isVisible());
            });
            awaitWindowReady(frameRef.get());

            SwingSync.runOnEdt(() -> {
                final JFrame frame = frameRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(frame);
                frame.setLocation(new Point(usable.x + FRAME_DRAG_OFFSET_X, usable.y + FRAME_DRAG_OFFSET_Y));
            });
            awaitWindowManagerRoundTrip();

            final JFrame target = frameRef.get();
            final Point beforeRefocus = SwingSync.callOnEdt(target::getLocation);
            final Runnable minimize = () -> target.setExtendedState(target.getExtendedState() | Frame.ICONIFIED);
            SwingSync.awaitIconification(target, Frame.ICONIFIED, minimize);
            SwingSync.awaitIconification(target, Frame.NORMAL, () -> CoreDialogs.show(target));
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> {
                final JFrame frame = frameRef.get();
                assertEquals(
                        beforeRefocus,
                        frame.getLocation(),
                        () -> "refocusing visible frame moved it from " + beforeRefocus + " to " + frame.getLocation());
                assertEquals(0, frame.getExtendedState() & Frame.ICONIFIED);
            });
        } finally {
            disposeWindow(frameRef.get());
        }
    }

    @Test
    void showingIconifiedUnmappedFramePreservesUserDraggedLocationAndUniconifies() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing frames requires an AWT display");
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            SwingSync.runOnEdt(() -> {
                final JFrame frame = CoreDialogs.createFrame("Unmapped Iconified Frame", 520, 340);
                assertNotNull(frame);
                frameRef.set(frame);
                CoreDialogs.show(frame);
                assertTrue(frame.isVisible());
            });
            awaitWindowReady(frameRef.get());

            final AtomicReference<Point> beforeRefocus = new AtomicReference<>();
            SwingSync.runOnEdt(() -> {
                final JFrame frame = frameRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(frame);
                frame.setLocation(new Point(usable.x + FRAME_DRAG_OFFSET_X, usable.y + FRAME_DRAG_OFFSET_Y));
            });
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> {
                final JFrame frame = frameRef.get();
                beforeRefocus.set(frame.getLocation());
                // Simulates X11 unmapping an iconified frame so isVisible() is false while ICONIFIED is set.
                frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
                frame.setVisible(false);
                CoreDialogs.show(frame);
            });
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> {
                final JFrame frame = frameRef.get();
                assertTrue(frame.isVisible());
                final Point expected = beforeRefocus.get();
                final Point actual = frame.getLocation();
                // Tolerates X11 window-manager frame reparenting insets when an unmapped frame remaps.
                assertTrue(
                        Math.abs(expected.x - actual.x) <= WM_REPARENT_TOLERANCE_PX
                                && Math.abs(expected.y - actual.y) <= WM_REPARENT_TOLERANCE_PX,
                        () -> "expected frame near " + expected + " after uniconify, got " + actual);
                assertEquals(0, frame.getExtendedState() & Frame.ICONIFIED);
            });
        } finally {
            disposeWindow(frameRef.get());
        }
    }

    @Test
    void showingOffscreenDialogClampsItBackIntoUsableBounds() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try {
            SwingSync.runOnEdt(() -> {
                final JDialog dialog = CoreDialogs.create("Offscreen Dialog", 400, 300);
                assertNotNull(dialog);
                dialogRef.set(dialog);
                CoreDialogs.show(dialog);
            });
            awaitWindowReady(dialogRef.get());

            SwingSync.runOnEdt(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                dialog.setLocation(
                        usable.x + usable.width + OFFSCREEN_OFFSET, usable.y + usable.height + OFFSCREEN_OFFSET);
            });
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> CoreDialogs.show(dialogRef.get()));
            awaitWindowManagerRoundTrip();

            SwingSync.runOnEdt(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                final Rectangle clamped = dialog.getBounds();
                assertTrue(
                        clamped.x >= usable.x,
                        () -> "clamped left edge outside usable bounds: clamped=" + clamped + ", usable=" + usable);
                assertTrue(
                        clamped.y >= usable.y,
                        () -> "clamped top edge outside usable bounds: clamped=" + clamped + ", usable=" + usable);
                assertTrue(
                        clamped.x + clamped.width <= usable.x + usable.width,
                        () -> "clamped right edge outside usable bounds: clamped=" + clamped + ", usable=" + usable);
                assertTrue(
                        clamped.y + clamped.height <= usable.y + usable.height,
                        () -> "clamped bottom edge outside usable bounds: clamped=" + clamped + ", usable=" + usable);
            });
        } finally {
            disposeWindow(dialogRef.get());
        }
    }

    @Test
    void createModalSetsDisposeOnCloseAndBindsEscapeToCancel() {
        assumeFalse(GraphicsEnvironment.isHeadless(), "creating Swing dialogs requires an AWT display");
        SwingSync.runOnEdt(() -> {
            final AtomicBoolean cancelled = new AtomicBoolean(false);
            final JDialog dialog = CoreDialogs.createModal(null, "Modal Child", () -> cancelled.set(true));
            assertNotNull(dialog);
            try {
                assertTrue(dialog.isModal());
                assertEquals(WindowConstants.DISPOSE_ON_CLOSE, dialog.getDefaultCloseOperation());
                final Object actionKey = dialog.getRootPane()
                        .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertEquals(CoreDialogs.ESCAPE_CANCEL_ACTION_KEY, actionKey);
                final Action escapeAction = dialog.getRootPane().getActionMap().get(actionKey);
                assertNotNull(escapeAction);
                escapeAction.actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, "escape"));
                assertTrue(cancelled.get(), "Escape action must invoke custom cancel handler");
            } finally {
                dialog.dispose();
            }
        });
    }
}
