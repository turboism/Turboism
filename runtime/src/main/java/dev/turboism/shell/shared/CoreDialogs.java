package dev.turboism.shell.shared;

import dev.turboism.mapping.verification.compat.CubismEditorReleaseDetector;
import dev.turboism.sdk.ui.window.TurboismWindowBounds;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SystemDirectoryOpener;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;

/** Shared window construction and message behavior for Turboism core UI. */
public final class CoreDialogs {
    /** Root-pane action map key used for Escape-to-cancel bindings on modal dialogs. */
    public static final String ESCAPE_CANCEL_ACTION_KEY = "turboism.core.dialog.escape-cancel";

    private CoreDialogs() {}

    /**
     * Handles create.
     *
     * @param title the title
     * @param width the width
     * @param height the height
     * @return the result
     */
    public static JDialog create(final String title, final int width, final int height) {
        final Frame hostOwner = owner();
        final JDialog dialog = TurboismWindowFactory.dialog(hostOwner, title, false);
        if (dialog == null) return null;
        dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        final Rectangle initial = TurboismWindowBounds.center(width, height, usableBounds(hostOwner));
        dialog.setBounds(initial);
        return dialog;
    }
    /**
     * Creates a standard modal sub-dialog with {@link WindowConstants#DISPOSE_ON_CLOSE} and an
     * Escape key binding that disposes the dialog.
     *
     * @param owner the owner window
     * @param title the dialog title
     * @return the created modal dialog, or {@code null} in headless environments
     */
    public static JDialog createModal(final Window owner, final String title) {
        return createModal(owner, title, null);
    }

    /**
     * Creates a standard modal sub-dialog with {@link WindowConstants#DISPOSE_ON_CLOSE} and an
     * Escape key binding that runs {@code onCancel} (or disposes the dialog when {@code null}).
     *
     * @param owner the owner window
     * @param title the dialog title
     * @param onCancel optional cancel callback invoked on Escape
     * @return the created modal dialog, or {@code null} in headless environments
     */
    public static JDialog createModal(final Window owner, final String title, final Runnable onCancel) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) {
            return null;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        installEscapeCancel(dialog, onCancel != null ? onCancel : dialog::dispose);
        return dialog;
    }

    /**
     * Binds {@link KeyEvent#VK_ESCAPE} on {@code dialog}'s root pane ({@link
     * JComponent#WHEN_IN_FOCUSED_WINDOW}) to invoke {@code onCancel} (or {@link JDialog#dispose()}
     * when {@code onCancel} is {@code null}).
     *
     * @param dialog the target dialog
     * @param onCancel optional cancel callback invoked on Escape
     */
    public static void installEscapeCancel(final JDialog dialog, final Runnable onCancel) {
        if (dialog == null || dialog.getRootPane() == null) {
            return;
        }
        final Runnable cancelAction = onCancel != null ? onCancel : dialog::dispose;
        dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_CANCEL_ACTION_KEY);
        dialog.getRootPane().getActionMap().put(ESCAPE_CANCEL_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                cancelAction.run();
            }
        });
    }

    /**
     * Creates an independent top-level frame that never stays forced above the Cubism main window.
     *
     * @param title the title
     * @param width the width
     * @param height the height
     * @return the result
     */
    public static JFrame createFrame(final String title, final int width, final int height) {
        final JFrame frame = TurboismWindowFactory.frame(title);
        if (frame == null) return null;
        frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        final Rectangle initial = TurboismWindowBounds.center(width, height, usableBounds(owner()));
        frame.setBounds(initial);
        return frame;
    }

    /**
     * Shows the dialog.
     *
     * @param dialog the dialog
     */
    public static void show(final JDialog dialog) {
        if (dialog == null) return;
        if (!dialog.isVisible()) {
            dialog.setLocationRelativeTo(dialog.getOwner());
        }
        fitIntoUsableArea(dialog);
        dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
    }
    /**
     * Shows or focuses an independent top-level frame without forcing it to stay always-on-top.
     *
     * @param frame the frame
     */
    public static void show(final JFrame frame) {
        if (frame == null) return;
        final Frame hostOwner = owner();
        final int state = frame.getExtendedState();
        final boolean iconified = (state & Frame.ICONIFIED) != 0;
        if (!frame.isVisible() && !iconified) {
            frame.setLocationRelativeTo(hostOwner);
        }
        TurboismWindowBounds.fitIntoUsableArea(frame, hostOwner);
        if (iconified) {
            frame.setExtendedState(state & ~Frame.ICONIFIED);
        }
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
    }
    /**
     * Keeps a window inside the usable desktop area (screen minus taskbar) of its active display.
     *
     * <p>High display scaling plus a maximized window can push a dialog footer - the install and
     * restart buttons of the update window, for example - behind the taskbar. Windows are resized
     * and repositioned, never re-laid out, so their content keeps its own scrolling behavior.</p>
     * @param window the window
     */
    public static void fitIntoUsableArea(final Window window) {
        if (window == null) return;
        final Window fallback = window.getOwner() != null ? window.getOwner() : owner();
        TurboismWindowBounds.fitIntoUsableArea(window, fallback);
    }
    /**
     * Usable desktop rectangle for the active host owner's screen; falls back to the default screen.
     *
     * @return the result
     */
    public static Rectangle usableBounds() {
        return usableBounds(owner());
    }
    /**
     * Usable desktop rectangle for the screen containing {@code reference}; falls back to the default screen.
     *
     * @param reference the reference
     * @return the result
     */
    public static Rectangle usableBounds(final Component reference) {
        return TurboismWindowBounds.usableBounds(reference);
    }
    /**
     * Opens a directory in the system file manager or reports failure to the user.
     *
     * @param owner the owner
     * @param title the title
     * @param directory the directory
     * @param failureMessage the failure message
     */
    public static void openDirectory(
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

    /**
     * Handles message.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     */
    public static void message(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.INFORMATION_MESSAGE);
    }
    /**
     * Shows a styled error dialog using {@link JOptionPane#ERROR_MESSAGE}.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     */
    public static void error(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.ERROR_MESSAGE);
    }
    /**
     * Shows a styled warning dialog using {@link JOptionPane#WARNING_MESSAGE}.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     */
    public static void warning(final Window owner, final String title, final String message) {
        showStyledMessage(owner, title, message, JOptionPane.WARNING_MESSAGE);
    }
    /**
     * Shows a styled warning option dialog and returns the selected option index, or {@code -1}
     * when the dialog is dismissed without choosing an option.
     * @param owner the owner
     * @param title the title
     * @param message the message
     * @param options the options
     * @param initialValue the initial value
     * @return the result
     */
    public static int warningOptions(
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

    /**
     * Creates message pane.
     *
     * @param message the message
     * @param messageType the message type
     * @return the result
     */
    public static JOptionPane createMessagePane(final String message, final int messageType) {
        return new JOptionPane(message, messageType);
    }

    /**
     * Creates option dialog.
     *
     * @param owner the owner
     * @param title the title
     * @param pane the pane
     * @return the result
     */
    public static JDialog createOptionDialog(final Window owner, final String title, final JOptionPane pane) {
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

    /**
     * Handles confirm.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     * @return the result
     */
    public static boolean confirm(final Window owner, final String title, final String message) {
        final JOptionPane pane = new JOptionPane(message, JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_OPTION);
        final JDialog dialog = pane.createDialog(owner, title);
        TurboismWindowFactory.style(dialog);
        dialog.setVisible(true);
        dialog.dispose();
        return Integer.valueOf(JOptionPane.YES_OPTION).equals(pane.getValue());
    }
    /**
     * Shows an error dialog with Retry and Cancel buttons and returns {@code true} when Retry is chosen.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     * @param retryLabel the retry label
     * @param cancelLabel the cancel label
     * @return the result
     */
    public static boolean retryPrompt(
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

    /**
     * Handles confirm scrollable.
     *
     * @param owner the owner
     * @param title the title
     * @param message the message
     * @param accept the accept
     * @param keep the keep
     * @return the result
     */
    public static boolean confirmScrollable(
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

    /**
     * Handles on edt.
     *
     * @param action the action
     */
    public static void onEdt(final Runnable action) {
        EdtDispatch.post("core shell dialog", action);
    }

    /**
     * Handles owner.
     *
     * @return the result
     */
    public static Frame owner() {
        for (Frame frame : Frame.getFrames()) {
            if (frame.isVisible() && CubismEditorReleaseDetector.matchesHostProductTitle(frame.getTitle()))
                return frame;
        }
        for (Frame frame : Frame.getFrames()) if (frame.isVisible()) return frame;
        return null;
    }
}
