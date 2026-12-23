package dev.turboism.sdk.ui.window;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Shows modeless progress by default. A modal caller supplies its own cancellation button.
 * Closing the window ends its lifecycle.
 *
 * <p>A caller that blocks the event thread must call {@link #flush()} after every update. The
 * window is otherwise painted only when the event thread returns to its loop.</p>
 */
public final class TurboismProgressDialog implements AutoCloseable {
    private final String title;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile String message;
    private JDialog dialog;
    private JLabel label;
    private JProgressBar progress;
    private int value;
    private int maximum;

    /**
     * Creates a progress window that automatically selects the Cubism Editor as its owner.
     * Falls back to the active window's root owner, then the screen center.
     * @param title localized window title
     * @param message localized initial message
     */
    public TurboismProgressDialog(final String title, final String message) {
        this.title = Objects.requireNonNull(title, "title");
        this.message = Objects.requireNonNull(message, "message");
    }

    /** Opens the window, or brings an existing window to the front. */
    public void show() {
        open(null, null, false);
    }

    /**
     * Opens the modeless window with a cancellation button, or brings an existing window to the front.
     * @param cancelLabel localized cancellation button label
     * @param onCancel callback invoked on the event thread when cancellation is requested
     */
    public void show(final String cancelLabel, final Runnable onCancel) {
        Objects.requireNonNull(cancelLabel, "cancelLabel");
        Objects.requireNonNull(onCancel, "onCancel");
        onEdt(() -> {
            if (closed.get()) return;
            final JButton cancelButton = new JButton(cancelLabel);
            cancelButton.addActionListener(event -> {
                cancelButton.setEnabled(false);
                onCancel.run();
            });
            open(null, cancelButton, false);
        });
    }

    /**
     * Opens the modeless window centered on {@code owner}, or brings an existing window to the front.
     * @param owner parent window
     */
    public void show(final Window owner) {
        open(Objects.requireNonNull(owner, "owner"), null, false);
    }

    /**
     * Blocks the owner until the caller closes this window. Call this method on the event thread.
     * @param owner parent window
     * @param cancel cancellation button that also controls the window close action
     */
    public void showModal(final Window owner, final JButton cancel) {
        open(Objects.requireNonNull(owner), Objects.requireNonNull(cancel), true);
    }

    private void open(final Window owner, final JButton cancel, final boolean modal) {
        onEdt(() -> {
            if (closed.get()) return;
            if (dialog == null) {
                final Window parent = owner != null ? owner : editorOwner();
                dialog = TurboismWindowFactory.dialog(parent, title, modal);
                if (dialog == null) return;
                dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                dialog.setResizable(false);
                label = new JLabel(message);
                progress = new JProgressBar();
                applyProgress();
                final JPanel content = new JPanel(new BorderLayout(0, 12));
                content.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
                content.add(label, BorderLayout.NORTH);
                content.add(progress, BorderLayout.CENTER);
                if (cancel != null) {
                    progress.setStringPainted(true);
                    content.add(cancel, BorderLayout.SOUTH);
                    dialog.addWindowListener(new java.awt.event.WindowAdapter() {
                        @Override
                        public void windowClosing(java.awt.event.WindowEvent event) {
                            if (cancel.isEnabled()) cancel.doClick();
                        }
                    });
                }
                dialog.setContentPane(content);
                dialog.pack();
                dialog.setSize(new Dimension(Math.max(380, dialog.getWidth()), dialog.getHeight()));
            }
            if (!dialog.isVisible()) dialog.setLocationRelativeTo(dialog.getOwner());
            dialog.setVisible(true);
            if (dialog == null) return;
            dialog.toFront();
            paintNow();
        });
    }

    /**
     * Paints pending message and progress changes immediately.
     *
     * <p>A caller that keeps the event thread busy, such as a synchronous authoring transaction,
     * never lets a queued repaint run. Such a caller must request the paint itself after each
     * update; other callers never need this method.</p>
     */
    public void flush() {
        onEdt(this::paintNow);
    }

    /** Brings an already open window to the front without moving it. */
    public void focus() {
        onEdt(() -> {
            if (dialog == null || closed.get()) return;
            dialog.toFront();
            dialog.requestFocus();
        });
    }

    /** @param text localized progress message */
    public void setMessage(final String text) {
        message = Objects.requireNonNull(text, "text");
        onEdt(() -> {
            if (label != null && !closed.get()) label.setText(message);
        });
    }

    /**
     * Switches to determinate progress. Before this call, progress is indeterminate.
     * @param value completed amount, between zero and maximum
     * @param maximum total amount, strictly positive
     */
    public void setProgress(final int value, final int maximum) {
        if (maximum <= 0 || value < 0 || value > maximum) {
            throw new IllegalArgumentException("progress must be between zero and a positive maximum");
        }
        onEdt(() -> {
            if (closed.get()) return;
            this.value = value;
            this.maximum = maximum;
            if (progress != null) applyProgress();
        });
    }

    /** Switches the progress bar to indeterminate mode. */
    public void setIndeterminate() {
        onEdt(() -> {
            if (closed.get()) return;
            this.value = 0;
            this.maximum = 0;
            if (progress != null) applyProgress();
        });
    }

    /** Disposes the window; subsequent show calls have no effect. */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        onEdt(() -> {
            if (dialog != null) dialog.dispose();
            dialog = null;
            label = null;
            progress = null;
        });
    }

    private void applyProgress() {
        progress.setIndeterminate(maximum == 0);
        if (maximum > 0) {
            progress.setMaximum(maximum);
            progress.setValue(value);
        }
    }

    /** Paints the realized window synchronously; a no-op before the window is showing. */
    private void paintNow() {
        if (dialog == null || closed.get() || !dialog.isShowing()) return;
        dialog.validate();
        final JComponent root = dialog.getRootPane();
        root.paintImmediately(0, 0, root.getWidth(), root.getHeight());
    }

    private static Window editorOwner() {
        for (Frame frame : Frame.getFrames()) {
            if (frame.isShowing() && frame.getTitle().contains("Live2D Cubism Editor")) return frame;
        }
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        while (active != null && active.getOwner() != null) active = active.getOwner();
        return active;
    }

    private static void onEdt(final Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }
}
