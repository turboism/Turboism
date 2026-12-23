package dev.turboism.ui;

import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.ProgressDialogRequest;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.awt.GraphicsEnvironment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.SwingUtilities;

/**
 * Runtime bridge backing {@link ProgressDialogHandle} with {@link TurboismProgressDialog} on the Swing EDT.
 *
 * <p>Degrades cleanly in headless JVMs without throwing {@link java.awt.HeadlessException}.</p>
 */
final class RuntimeProgressDialog implements ProgressDialogHandle {

    private final TurboismProgressDialog dialog;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean cancelled = new AtomicBoolean();

    private RuntimeProgressDialog(final ProgressDialogRequest request) {
        Objects.requireNonNull(request, "request");
        if (GraphicsEnvironment.isHeadless()) {
            this.dialog = null;
            return;
        }
        this.dialog = new TurboismProgressDialog(request.title(), request.initialMessage());
        onEdt(() -> {
            if (closed.get()) {
                return;
            }
            if (request.cancellable()) {
                final JButton cancelButton = new JButton(request.cancelLabel());
                cancelButton.addActionListener(event -> {
                    if (!cancelled.compareAndSet(false, true)) {
                        return;
                    }
                    cancelButton.setEnabled(false);
                    if (request.onCancel() != null) {
                        request.onCancel().run();
                    }
                });
                dialog.show(cancelButton);
            } else {
                dialog.show();
            }
        });
    }

    static ProgressDialogHandle open(final ProgressDialogRequest request) {
        return new RuntimeProgressDialog(request);
    }

    @Override
    public void setMessage(final String message) {
        Objects.requireNonNull(message, "message");
        if (closed.get() || dialog == null) {
            return;
        }
        dialog.setMessage(message);
    }

    @Override
    public void setProgress(final int value, final int maximum) {
        if (maximum <= 0 || value < 0 || value > maximum) {
            throw new IllegalArgumentException("progress must be between zero and a positive maximum");
        }
        if (closed.get() || dialog == null) {
            return;
        }
        dialog.setProgress(value, maximum);
    }

    @Override
    public void setIndeterminate() {
        if (closed.get() || dialog == null) {
            return;
        }
        dialog.setIndeterminate();
    }

    @Override
    public void focus() {
        if (closed.get() || dialog == null) {
            return;
        }
        dialog.focus();
    }

    @Override
    public boolean isCancelled() {
        return cancelled.get();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        if (dialog != null) {
            dialog.close();
        }
    }

    private static void onEdt(final Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }
}
