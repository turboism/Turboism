package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class CoreDialogsTest {

    @Test
    void showingAlreadyVisibleDialogPreservesUserDraggedLocation() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = CoreDialogs.create("Test Dialog", 480, 320);
            assertNotNull(dialog);
            try {
                CoreDialogs.show(dialog);
                assertTrue(dialog.isVisible());

                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                final Point dragged = new Point(usable.x + 48, usable.y + 52);
                dialog.setLocation(dragged);
                final Point beforeRefocus = dialog.getLocation();

                CoreDialogs.show(dialog);

                assertEquals(beforeRefocus, dialog.getLocation());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void showingAlreadyVisibleFramePreservesUserDraggedLocationAndUniconifies() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing frames requires an AWT display");
        SwingUtilities.invokeAndWait(() -> {
            final JFrame frame = CoreDialogs.createFrame("Test Frame", 520, 340);
            assertNotNull(frame);
            try {
                CoreDialogs.show(frame);
                assertTrue(frame.isVisible());

                final Rectangle usable = CoreDialogs.usableBounds(frame);
                final Point dragged = new Point(usable.x + 64, usable.y + 72);
                frame.setLocation(dragged);
                final Point beforeRefocus = frame.getLocation();

                frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
                CoreDialogs.show(frame);

                assertEquals(beforeRefocus, frame.getLocation());
                assertEquals(0, frame.getExtendedState() & Frame.ICONIFIED);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void showingOffscreenDialogClampsItBackIntoUsableBounds() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "showing Swing dialogs requires an AWT display");
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = CoreDialogs.create("Offscreen Dialog", 400, 300);
            assertNotNull(dialog);
            try {
                CoreDialogs.show(dialog);
                final Rectangle usable = CoreDialogs.usableBounds(dialog);
                dialog.setLocation(usable.x + usable.width + 500, usable.y + usable.height + 500);

                CoreDialogs.show(dialog);

                final Rectangle clamped = dialog.getBounds();
                assertTrue(clamped.x >= usable.x);
                assertTrue(clamped.y >= usable.y);
                assertTrue(clamped.x + clamped.width <= usable.x + usable.width);
                assertTrue(clamped.y + clamped.height <= usable.y + usable.height);
            } finally {
                dialog.dispose();
            }
        });
    }
}
