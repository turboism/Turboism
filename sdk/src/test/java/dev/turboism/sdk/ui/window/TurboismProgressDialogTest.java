package dev.turboism.sdk.ui.window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("swing-ui")
class TurboismProgressDialogTest {
    private static final int EDITOR_WIDTH = 800;
    private static final int EDITOR_HEIGHT = 600;
    private static final int EDITOR_INSET_X = 90;
    private static final int EDITOR_INSET_Y = 80;
    // Allows X11 window manager decoration inset offsets (for example Openbox) while verifying centering.
    private static final int CENTER_TOLERANCE_PIXELS = 24;
    private static final int BARRIER_WIDTH = 100;
    private static final int BARRIER_HEIGHT = 50;
    private static final long PLACEMENT_SETTLE_TIMEOUT_MILLIS = 2_000L;

    @Test
    void rejectsInvalidProgress() {
        try (var progress = new TurboismProgressDialog("Progress", "Preparing")) {
            assertThrows(IllegalArgumentException.class, () -> progress.setProgress(0, 0));
            assertThrows(IllegalArgumentException.class, () -> progress.setProgress(-1, 10));
            assertThrows(IllegalArgumentException.class, () -> progress.setProgress(11, 10));
        }
    }

    @Test
    void flushIsSafeBeforeShowAndAfterClose() {
        var progress = new TurboismProgressDialog("Shared progress flush test", "Preparing");
        progress.flush();
        progress.close();
        progress.flush();
    }

    @Test
    void flushPaintsARealizedWindowWithoutQueuingWork() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var progress = new TurboismProgressDialog("Shared progress flush test", "Preparing");
        try {
            progress.show();
            // The caller keeps the event thread busy here, exactly like a synchronous authoring
            // transaction. flush must paint inside this call instead of waiting for the loop.
            SwingUtilities.invokeAndWait(() -> {
                JDialog dialog = visibleProgress("Shared progress flush test");
                progress.setMessage("Applying");
                progress.setProgress(2, 4);
                progress.flush();
                assertEquals(2, bar(dialog).getValue());
                assertEquals(4, bar(dialog).getMaximum());
                assertFalse(bar(dialog).isIndeterminate());
                assertEquals("Applying", ((JLabel) dialog.getContentPane().getComponent(0)).getText());
            });
        } finally {
            progress.close();
        }
    }

    @Test
    void centersOnEditorAndSupportsWorkerUpdatesAndTerminalClose() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        final Rectangle display = displayBounds();
        final Rectangle editorBounds = editorBounds(display);
        JFrame[] editor = new JFrame[1];
        var progress = new TurboismProgressDialog("Shared progress test", "Preparing");
        try {
            SwingUtilities.invokeAndWait(() -> {
                editor[0] = new JFrame("Live2D Cubism Editor - progress test");
                editor[0].setBounds(editorBounds);
                editor[0].setVisible(true);
            });
            awaitWindowActivated(editor[0]);
            progress.show();
            final JDialog progressDialog = progressDialog();
            awaitWindowActivated(progressDialog);
            awaitWindowManagerRoundTrip();
            final Rectangle dialogBounds = progressDialogBounds();
            assumeTrue(
                    display.contains(editorBounds) && display.contains(dialogBounds),
                    "exact centering requires both windows inside the display " + display);
            SwingUtilities.invokeAndWait(() -> {
                JDialog dialog = visibleProgress();
                assertSame(editor[0], dialog.getOwner());
                assertEquals(
                        centerX(editor[0]),
                        centerX(dialog),
                        CENTER_TOLERANCE_PIXELS,
                        () -> "progress dialog centerX mismatch: editor="
                                + editor[0].getBounds()
                                + ", dialog="
                                + dialog.getBounds());
                assertEquals(
                        centerY(editor[0]),
                        centerY(dialog),
                        CENTER_TOLERANCE_PIXELS,
                        () -> "progress dialog centerY mismatch: editor="
                                + editor[0].getBounds()
                                + ", dialog="
                                + dialog.getBounds());
                assertTrue(bar(dialog).isIndeterminate());
            });
            progress.setMessage("Applying");
            progress.setProgress(3, 5);
            progress.show();
            progress.focus();
            SwingUtilities.invokeAndWait(() -> {
                JDialog dialog = visibleProgress();
                assertEquals(3, bar(dialog).getValue());
                assertEquals(5, bar(dialog).getMaximum());
                assertFalse(bar(dialog).isIndeterminate());
                JLabel label = (JLabel) dialog.getContentPane().getComponent(0);
                assertEquals("Applying", label.getText());
                assertEquals(
                        1,
                        Arrays.stream(Window.getWindows())
                                .filter(w -> w instanceof JDialog d
                                        && d.isShowing()
                                        && d.getTitle().equals("Shared progress test"))
                                .count());
            });
            progress.close();
            progress.show();
            SwingUtilities.invokeAndWait(() -> assertTrue(Arrays.stream(Window.getWindows())
                    .noneMatch(w -> w instanceof JDialog d
                            && d.isDisplayable()
                            && d.getTitle().equals("Shared progress test"))));
        } finally {
            progress.close();
            SwingUtilities.invokeAndWait(() -> {
                if (editor[0] != null) editor[0].dispose();
            });
        }
    }

    private static final String MODAL_TITLE = "Modal import";

    @Test
    void modalCloseRespectsTheCancellationButton() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final var owner = new JDialog();
            final var cancel = new JButton();
            final var window = new TurboismProgressDialog(MODAL_TITLE, MODAL_TITLE);
            cancel.addActionListener(event -> window.close());
            final var check = new FutureTask<Void>(() -> {
                try (window) {
                    final var dialog = visibleProgress(MODAL_TITLE);
                    assertSame(owner, dialog.getOwner());
                    assertTrue(dialog.isModal());
                    assertTrue(bar(dialog).isStringPainted());
                    cancel.setEnabled(false);
                    dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                    assertTrue(dialog.isShowing());
                    cancel.setEnabled(true);
                    dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
                    assertFalse(dialog.isDisplayable());
                }
                return null;
            });
            try {
                SwingUtilities.invokeLater(check);
                window.showModal(owner, cancel);
                assertTrue(check.isDone());
                check.get();
            } catch (Exception failure) {
                throw new AssertionError(failure);
            } finally {
                owner.dispose();
            }
        });
    }

    private static Rectangle displayBounds() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    }

    /**
     * Fits the simulated editor inside the display. AWT clamps a centered top-level
     * location to the display, so an oversized editor hides the real centering result.
     */
    private static Rectangle editorBounds(final Rectangle display) {
        return new Rectangle(
                display.x + EDITOR_INSET_X,
                display.y + EDITOR_INSET_Y,
                Math.min(EDITOR_WIDTH, Math.max(0, display.width - 2 * EDITOR_INSET_X)),
                Math.min(EDITOR_HEIGHT, Math.max(0, display.height - 2 * EDITOR_INSET_Y)));
    }

    private static JDialog progressDialog() throws Exception {
        final JDialog[] dialog = new JDialog[1];
        SwingUtilities.invokeAndWait(() -> dialog[0] = visibleProgress());
        return dialog[0];
    }

    private static Rectangle progressDialogBounds() throws Exception {
        final Rectangle[] bounds = new Rectangle[1];
        SwingUtilities.invokeAndWait(() -> bounds[0] = visibleProgress().getBounds());
        return bounds[0];
    }

    private static void awaitWindowActivated(final Window window) throws Exception {
        final CountDownLatch activated = new CountDownLatch(1);
        final WindowAdapter listener = new WindowAdapter() {
            @Override
            public void windowActivated(final WindowEvent event) {
                activated.countDown();
            }
        };
        try {
            SwingUtilities.invokeAndWait(() -> {
                window.addWindowListener(listener);
                if (window.isActive()) {
                    activated.countDown();
                }
            });
            Toolkit.getDefaultToolkit().sync();
            activated.await(PLACEMENT_SETTLE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } finally {
            SwingUtilities.invokeAndWait(() -> window.removeWindowListener(listener));
        }
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void disposeAndAwaitClosed(final Window window) throws Exception {
        final CountDownLatch closed = new CountDownLatch(1);
        final WindowAdapter listener = new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                closed.countDown();
            }
        };
        try {
            SwingUtilities.invokeAndWait(() -> {
                window.addWindowListener(listener);
                window.dispose();
                if (!window.isDisplayable()) {
                    closed.countDown();
                }
            });
            Toolkit.getDefaultToolkit().sync();
            closed.await(PLACEMENT_SETTLE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } finally {
            SwingUtilities.invokeAndWait(() -> window.removeWindowListener(listener));
        }
        SwingUtilities.invokeAndWait(() -> {});
    }

    /**
     * Forces a FIFO round-trip through the window manager (for example Openbox) by activating and
     * disposing a transient ownerless dialog so any prior asynchronous X11 reparenting or
     * {@code _NET_FRAME_EXTENTS} resize restoration on the progress dialog has settled before
     * bounds assertions run.
     */
    private static void awaitWindowManagerRoundTrip() throws Exception {
        Toolkit.getDefaultToolkit().sync();
        final JDialog[] barrier = new JDialog[1];
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = new JDialog((Frame) null, "wm-sync-barrier", false);
            dialog.setBounds(0, 0, BARRIER_WIDTH, BARRIER_HEIGHT);
            dialog.setVisible(true);
            barrier[0] = dialog;
        });
        try {
            awaitWindowActivated(barrier[0]);
        } finally {
            disposeAndAwaitClosed(barrier[0]);
        }
    }

    private static int centerX(final Window window) {
        return window.getX() + window.getWidth() / 2;
    }

    private static int centerY(final Window window) {
        return window.getY() + window.getHeight() / 2;
    }

    private static JDialog visibleProgress() {
        return visibleProgress("Shared progress test");
    }

    private static JDialog visibleProgress(final String title) {
        return (JDialog) Arrays.stream(Window.getWindows())
                .filter(w ->
                        w instanceof JDialog d && d.isShowing() && d.getTitle().equals(title))
                .findFirst()
                .orElseThrow();
    }

    private static JProgressBar bar(JDialog dialog) {
        return (JProgressBar) dialog.getContentPane().getComponent(1);
    }
}
