package dev.turboism.shell;

import dev.turboism.mapping.verification.CubismEditorReleaseDetector;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SystemDirectoryOpener;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.WindowConstants;

/** Shared window construction and message behavior for Turboism core UI. */
final class CoreDialogs {
    private CoreDialogs() {}

    static JDialog create(final String title, final int width, final int height) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner(), title, false);
        if (dialog == null) return null;
        dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        final Rectangle usable = usableBounds();
        final int fittedWidth = Math.min(width, usable.width);
        final int fittedHeight = Math.min(height, usable.height);
        dialog.setSize(fittedWidth, fittedHeight);
        dialog.setLocation(
                usable.x + Math.max(0, (usable.width - fittedWidth) / 2),
                usable.y + Math.max(0, (usable.height - fittedHeight) / 2));
        return dialog;
    }

    /** Creates an independent top-level frame that never stays forced above the Cubism main window. */
    static JFrame createFrame(final String title, final int width, final int height) {
        final JFrame frame = TurboismWindowFactory.frame(title);
        if (frame == null) return null;
        frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        final Rectangle usable = usableBounds();
        final int fittedWidth = Math.min(width, usable.width);
        final int fittedHeight = Math.min(height, usable.height);
        frame.setSize(fittedWidth, fittedHeight);
        frame.setLocation(
                usable.x + Math.max(0, (usable.width - fittedWidth) / 2),
                usable.y + Math.max(0, (usable.height - fittedHeight) / 2));
        return frame;
    }

    static void show(final JDialog dialog) {
        if (dialog == null) return;
        dialog.setLocationRelativeTo(dialog.getOwner());
        fitIntoUsableArea(dialog);
        dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
    }

    /** Shows or focuses an independent top-level frame without forcing it to stay always-on-top. */
    static void show(final JFrame frame) {
        if (frame == null) return;
        if (!frame.isVisible()) {
            frame.setLocationRelativeTo(owner());
        }
        fitIntoUsableArea(frame);
        final int state = frame.getExtendedState();
        if ((state & Frame.ICONIFIED) != 0) {
            frame.setExtendedState(state & ~Frame.ICONIFIED);
        }
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
    }

    /**
     * Keeps a window inside the usable desktop area (screen minus taskbar).
     *
     * <p>High display scaling plus a maximized window can push a dialog footer - the install and
     * restart buttons of the update window, for example - behind the taskbar. Windows are resized
     * and repositioned, never re-laid out, so their content keeps its own scrolling behavior.</p>
     */
    static void fitIntoUsableArea(final Window window) {
        final Rectangle usable = usableBounds();
        final Rectangle bounds = window.getBounds();
        final int width = Math.min(bounds.width, usable.width);
        final int height = Math.min(bounds.height, usable.height);
        final int x = Math.min(Math.max(bounds.x, usable.x), usable.x + usable.width - width);
        final int y = Math.min(Math.max(bounds.y, usable.y), usable.y + usable.height - height);
        if (!bounds.equals(new Rectangle(x, y, width, height))) window.setBounds(x, y, width, height);
    }

    /** Usable desktop rectangle for the default screen; falls back to the full screen when unknown. */
    static Rectangle usableBounds() {
        final Rectangle usable =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (usable == null || usable.width <= 0 || usable.height <= 0) {
            return new Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize());
        }
        return usable;
    }

    /** Opens a directory in the system file manager or reports failure to the user. */
    static void openDirectory(
            final Window owner, final String title, final Path directory, final String failureMessage) {
        try {
            if (directory == null) {
                throw new IOException("directory unavailable");
            }
            SystemDirectoryOpener.open(directory);
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException failure) {
            error(owner, title, failureMessage);
        }
    }

    static void message(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.INFORMATION_MESSAGE);
    }

    /** Shows a styled error dialog using {@link JOptionPane#ERROR_MESSAGE}. */
    static void error(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.ERROR_MESSAGE);
    }

    /** Shows a styled warning dialog using {@link JOptionPane#WARNING_MESSAGE}. */
    static void warning(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.WARNING_MESSAGE);
    }

    /**
     * Shows a styled warning option dialog and returns the selected option index, or {@code -1}
     * when the dialog is dismissed without choosing an option.
     */
    static int warningOptions(
            final Window owner,
            final String title,
            final String message,
            final Object[] options,
            final Object initialValue) {
        final JOptionPane pane = new JOptionPane(
                message, JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, initialValue);
        final JDialog dialog = createOptionDialog(owner, title, pane);
        dialog.setVisible(true);
        dialog.dispose();
        final Object selected = pane.getValue();
        if (selected == null || selected == JOptionPane.UNINITIALIZED_VALUE) {
            return -1;
        }
        for (int i = 0; i < options.length; i++) {
            if (java.util.Objects.equals(options[i], selected)) {
                return i;
            }
        }
        return -1;
    }

    static JOptionPane createMessagePane(final String message, final int messageType) {
        return new JOptionPane(message, messageType);
    }

    static JDialog createOptionDialog(final Window owner, final String title, final JOptionPane pane) {
        final JDialog dialog = pane.createDialog(owner, title);
        TurboismWindowFactory.style(dialog);
        return dialog;
    }

    private static void showStyledMessage(
            final Window owner, final String title, final String message, final int messageType) {
        final JOptionPane pane = createMessagePane(message, messageType);
        final JDialog dialog = createOptionDialog(owner, title, pane);
        dialog.setVisible(true);
        dialog.dispose();
    }

    static boolean confirm(final Window owner, final String title, final String message) {
        final JOptionPane pane = new JOptionPane(message, JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_OPTION);
        final JDialog dialog = pane.createDialog(owner, title);
        TurboismWindowFactory.style(dialog);
        dialog.setVisible(true);
        dialog.dispose();
        return Integer.valueOf(JOptionPane.YES_OPTION).equals(pane.getValue());
    }

    /** Shows an error dialog with Retry and Cancel buttons and returns {@code true} when Retry is chosen. */
    static boolean retryPrompt(
            final Window owner,
            final String title,
            final String message,
            final String retryLabel,
            final String cancelLabel) {
        final JOptionPane pane = new JOptionPane(
                message,
                JOptionPane.ERROR_MESSAGE,
                JOptionPane.DEFAULT_OPTION,
                null,
                new Object[] {retryLabel, cancelLabel},
                retryLabel);
        final JDialog dialog = pane.createDialog(owner, title);
        TurboismWindowFactory.style(dialog);
        dialog.setVisible(true);
        dialog.dispose();
        return retryLabel.equals(pane.getValue());
    }

    static boolean confirmScrollable(
            final Window owner, final String title, final String message, final String accept, final String keep) {
        final javax.swing.JTextArea text = new javax.swing.JTextArea(message, 18, 72);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(0);
        final JOptionPane pane = new JOptionPane(
                new javax.swing.JScrollPane(text),
                JOptionPane.QUESTION_MESSAGE,
                JOptionPane.YES_NO_OPTION,
                null,
                new Object[] {accept, keep},
                keep);
        final JDialog dialog = pane.createDialog(owner, title);
        TurboismWindowFactory.style(dialog);
        dialog.setResizable(true);
        dialog.setVisible(true);
        dialog.dispose();
        return accept.equals(pane.getValue());
    }

    static void onEdt(final Runnable action) {
        EdtDispatch.post("core shell dialog", action);
    }

    static Frame owner() {
        for (Frame frame : Frame.getFrames()) {
            if (frame.isVisible() && CubismEditorReleaseDetector.matchesHostProductTitle(frame.getTitle()))
                return frame;
        }
        for (Frame frame : Frame.getFrames()) if (frame.isVisible()) return frame;
        return null;
    }
}
