package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class CoreDialogsTest {

    private static final int DIALOG_DRAG_OFFSET_X = 48;
    private static final int DIALOG_DRAG_OFFSET_Y = 52;
    private static final int FRAME_DRAG_OFFSET_X = 64;
    private static final int FRAME_DRAG_OFFSET_Y = 72;
    private static final int OFFSCREEN_OFFSET = 500;

    private static void flushWindowEvents() throws Exception {
        Toolkit.getDefaultToolkit().sync();
        SwingUtilities.invokeAndWait(() -> {});
        Toolkit.getDefaultToolkit().sync();
        SwingUtilities.invokeAndWait(() -> {});
    }

    @Test
    void showingAlreadyVisibleDialogPreservesUserDraggedLocation() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = CoreDialogs.create("Test Dialog", 480, 320);
                assertNotNull(dialog);
                dialogRef.set(dialog);
                CoreDialogs.show(dialog);
                assertTrue(dialog.isVisible());
            });
            flushWindowEvents();

            final AtomicReference<Point> beforeRefocus = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                dialog.setLocation(new Point(usable.x + DIALOG_DRAG_OFFSET_X, usable.y + DIALOG_DRAG_OFFSET_Y));
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = dialogRef.get();
                beforeRefocus.set(dialog.getLocation());
                CoreDialogs.show(dialog);
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(
                    () -> assertEquals(beforeRefocus.get(), dialogRef.get().getLocation()));
        } finally {
            final JDialog dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }

    @Test
    void showingAlreadyVisibleFramePreservesUserDraggedLocationAndUniconifies() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing frames requires an AWT display");
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = CoreDialogs.createFrame("Test Frame", 520, 340);
                assertNotNull(frame);
                frameRef.set(frame);
                CoreDialogs.show(frame);
                assertTrue(frame.isVisible());
            });
            flushWindowEvents();

            final AtomicReference<Point> beforeRefocus = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(frame);
                frame.setLocation(new Point(usable.x + FRAME_DRAG_OFFSET_X, usable.y + FRAME_DRAG_OFFSET_Y));
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                beforeRefocus.set(frame.getLocation());
                frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
                CoreDialogs.show(frame);
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                assertEquals(beforeRefocus.get(), frame.getLocation());
                assertEquals(0, frame.getExtendedState() & Frame.ICONIFIED);
            });
        } finally {
            final JFrame frame = frameRef.get();
            if (frame != null) {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    void showingIconifiedUnmappedFramePreservesUserDraggedLocationAndUniconifies() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing frames requires an AWT display");
        final AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = CoreDialogs.createFrame("Unmapped Iconified Frame", 520, 340);
                assertNotNull(frame);
                frameRef.set(frame);
                CoreDialogs.show(frame);
                assertTrue(frame.isVisible());
            });
            flushWindowEvents();

            final AtomicReference<Point> beforeRefocus = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(frame);
                frame.setLocation(new Point(usable.x + FRAME_DRAG_OFFSET_X, usable.y + FRAME_DRAG_OFFSET_Y));
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                beforeRefocus.set(frame.getLocation());
                // Simulate X11 unmapping an iconified frame so isVisible() is false while ICONIFIED is set.
                frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
                frame.setVisible(false);
                CoreDialogs.show(frame);
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JFrame frame = frameRef.get();
                assertTrue(frame.isVisible());
                assertEquals(beforeRefocus.get(), frame.getLocation());
                assertEquals(0, frame.getExtendedState() & Frame.ICONIFIED);
            });
        } finally {
            final JFrame frame = frameRef.get();
            if (frame != null) {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    void showingOffscreenDialogClampsItBackIntoUsableBounds() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = CoreDialogs.create("Offscreen Dialog", 400, 300);
                assertNotNull(dialog);
                dialogRef.set(dialog);
                CoreDialogs.show(dialog);
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                dialog.setLocation(
                        usable.x + usable.width + OFFSCREEN_OFFSET, usable.y + usable.height + OFFSCREEN_OFFSET);
            });
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> CoreDialogs.show(dialogRef.get()));
            flushWindowEvents();

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = dialogRef.get();
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                final Rectangle clamped = dialog.getBounds();
                assertTrue(clamped.x >= usable.x);
                assertTrue(clamped.y >= usable.y);
                assertTrue(clamped.x + clamped.width <= usable.x + usable.width);
                assertTrue(clamped.y + clamped.height <= usable.y + usable.height);
            });
        } finally {
            final JDialog dialog = dialogRef.get();
            if (dialog != null) {
                SwingUtilities.invokeAndWait(dialog::dispose);
            }
        }
    }
}
