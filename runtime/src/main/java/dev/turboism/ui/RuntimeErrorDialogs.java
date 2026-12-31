package dev.turboism.ui;

import dev.turboism.ui.host.EdtDispatch;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Objects;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Presents one reusable non-modal error dialog on the Editor UI thread.
 *
 * <p>Host funnels must return to the Editor immediately, so this helper queues the dialog with
 * {@link SwingUtilities#invokeLater} instead of waiting for the user. An existing visible error
 * dialog receives the latest title and message instead of opening another window, because stacked
 * modal dialogs block unattended Editor shutdown. A headless runtime skips the dialog.</p>
 */
public final class RuntimeErrorDialogs {

    /** Stable window name probes use to find the Auto Mesh error dialog without host internals. */
    public static final String DIALOG_NAME = "turboism.automesh.error-dialog";

    private static JDialog activeDialog;
    private static JOptionPane activePane;

    private RuntimeErrorDialogs() {}

    /**
     * Queues one error dialog on the Editor UI thread.
     *
     * @param title the already-localized dialog title
     * @param message the already-localized error text
     */
    public static void showAsync(final String title, final String message) {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(message, "message");
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        EdtDispatch.postDeferred("runtime-error-dialogs", () -> show(title, message));
    }

    private static void show(final String title, final String message) {
        if (activeDialog != null && activeDialog.isShowing()) {
            activePane.setMessage(message);
            activeDialog.setTitle(title);
            activeDialog.pack();
            activeDialog.toFront();
            activeDialog.requestFocus();
            return;
        }
        discardActive();
        final Window owner = SwingDialogSupport.activeOwner();
        final JOptionPane pane = new JOptionPane(message, JOptionPane.ERROR_MESSAGE);
        final JDialog dialog = pane.createDialog(owner, title);
        if (dialog == null) {
            return;
        }
        dialog.setName(DIALOG_NAME);
        dialog.setModalityType(Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                release(dialog);
            }
        });
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
            if (event.getNewValue() != null) {
                dialog.dispose();
            }
        });
        activeDialog = dialog;
        activePane = pane;
        dialog.setVisible(true);
    }

    private static void discardActive() {
        final JDialog dialog = activeDialog;
        activeDialog = null;
        activePane = null;
        if (dialog != null) {
            dialog.dispose();
        }
    }

    private static void release(final JDialog dialog) {
        if (activeDialog == dialog) {
            activeDialog = null;
            activePane = null;
        }
    }
}
