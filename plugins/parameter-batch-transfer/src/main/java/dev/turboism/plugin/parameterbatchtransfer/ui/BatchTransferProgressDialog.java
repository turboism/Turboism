package dev.turboism.plugin.parameterbatchtransfer.ui;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Lightweight non-modal progress dialog that paints immediately before a long
 * host-thread operation runs.
 */
public final class BatchTransferProgressDialog extends JDialog {

    private static final int DIALOG_WIDTH = 360;
    private static final int PADDING = 14;
    private static final int VERTICAL_GAP = 10;

    private BatchTransferProgressDialog(final String title, final String message) {
        super((Frame) null, title, false);
        TurboismWindowFactory.style(this);

        final JPanel root = new JPanel(new BorderLayout(0, VERTICAL_GAP));
        root.setBorder(BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING));
        root.add(new JLabel(message), BorderLayout.NORTH);

        final JProgressBar progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        progressBar.setPreferredSize(new Dimension(DIALOG_WIDTH, progressBar.getPreferredSize().height));
        root.add(progressBar, BorderLayout.CENTER);

        setContentPane(root);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setResizable(false);
        pack();
        setLocationRelativeTo(null);
    }

    /**
     * Shows and immediately paints a progress dialog on the EDT, or returns {@code null} when headless.
     *
     * @param title the title
     * @param message the message
     * @return the show now
     */
    public static BatchTransferProgressDialog showNow(final String title, final String message) {
        if (GraphicsEnvironment.isHeadless() || !SwingUtilities.isEventDispatchThread()) {
            return null;
        }
        final BatchTransferProgressDialog dialog = new BatchTransferProgressDialog(title, message);
        dialog.setVisible(true);
        final JComponent content = dialog.getRootPane();
        if (content != null) {
            content.paintImmediately(0, 0, content.getWidth(), content.getHeight());
        }
        return dialog;
    }

    /**
     * Disposes the dialog safely when non-null.
     *
     * @param dialog the dialog
     */
    public static void closeQuietly(final BatchTransferProgressDialog dialog) {
        if (dialog == null) {
            return;
        }
        dialog.setVisible(false);
        dialog.dispose();
    }
}
