package dev.turboism.plugin.externalpsdedit.ui;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** Status notifications, confirmation/error dialogs, and export progress UI for external PSD editing. */
public final class ExternalPsdEditUiFeedback {

    private static final Duration PROGRESS_DIALOG_CREATE_TIMEOUT = Duration.ofSeconds(30);

    private final PluginContext context;
    private final PluginLocalization localization;
    private volatile JDialog exportProgressDialog;

    /**
     * Creates the UI feedback helper for external PSD editing.
     *
     * @param context plugin context
     * @param localization plugin localization bundle
     */
    public ExternalPsdEditUiFeedback(final PluginContext context, final PluginLocalization localization) {
        this.context = Objects.requireNonNull(context, "context");
        this.localization = Objects.requireNonNull(localization, "localization");
    }

    /**
     * Resolves a localized text string by key.
     *
     * @param key localization key
     * @return localized string
     */
    public String text(final String key) {
        return localization.text(key);
    }

    /**
     * Formats a localized message template with positional arguments.
     *
     * @param key localization key
     * @param arguments format arguments
     * @return formatted localized string
     */
    public String format(final String key, final Object... arguments) {
        return localization.format(key, arguments);
    }

    /**
     * Emits a status bar notification if the UI host capability is available.
     *
     * @param id notification identifier
     * @param severity severity string
     * @param message localized message text
     */
    public void notifyStatus(final String id, final String severity, final String message) {
        try {
            context.services()
                    .find(UiHostCapabilityService.class)
                    .orElse(UiHostCapabilityService.unavailable())
                    .notifyStatus(new StatusNotification(id, severity, message));
        } catch (RuntimeException ignored) {
            context.logger().warn("status notification unavailable: " + message);
        }
    }

    /**
     * Surfaces export and editor-launch failures in a dialog so dismissed progress bars never fail silently.
     *
     * @param id dialog identifier
     * @param message localized error message
     */
    public void showErrorDialog(final String id, final String message) {
        final Runnable openDialog = () -> {
            try {
                context.services()
                        .find(UiHostCapabilityService.class)
                        .orElse(UiHostCapabilityService.unavailable())
                        .openDialog(new DialogRequest(id, text("external-psd-edit.error.dialog-title"), message));
            } catch (RuntimeException ignored) {
                // Status notification and error log already record this failure.
            }
        };
        if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
            openDialog.run();
        } else {
            SwingUtilities.invokeLater(openDialog);
        }
    }

    /**
     * Prompts the user to confirm opening multiple PSD files simultaneously.
     *
     * @param count number of PSD files to open
     * @return {@code true} if the user confirmed
     */
    public boolean confirmMultiple(final int count) {
        try {
            return context.services()
                    .find(UiHostCapabilityService.class)
                    .orElse(UiHostCapabilityService.unavailable())
                    .confirmDialog(new DialogRequest(
                            "external-psd-edit.confirm.open-multiple",
                            text("external-psd-edit.confirm.open-multiple.title"),
                            format("external-psd-edit.confirm.open-multiple.body", count)));
        } catch (RuntimeException unavailable) {
            notifyStatus(
                    "external-psd-edit.error.confirmation-unavailable",
                    "ERROR",
                    text("external-psd-edit.error.confirmation-unavailable"));
            return false;
        }
    }

    /**
     * Displays a modal export progress dialog when running in a non-headless environment.
     *
     * @param count number of PSD targets being exported
     */
    public void beginExportProgress(final int count) {
        final JDialog progress = GraphicsEnvironment.isHeadless() ? null : createExportProgressDialog(count);
        if (progress != null) {
            exportProgressDialog = progress;
            showExportProgress(progress);
        }
    }

    /** Disposes the active export progress dialog on the EDT, if one is open. */
    public void dismissExportProgress() {
        final JDialog dialog = exportProgressDialog;
        exportProgressDialog = null;
        if (dialog != null) {
            SwingUtilities.invokeLater(dialog::dispose);
        }
    }

    /**
     * Creates the progress dialog on the EDT so Swing hierarchy construction stays thread-safe.
     *
     * @param count number of PSD targets being exported
     * @return newly created progress dialog, or {@code null} if creation failed or was interrupted
     */
    public JDialog createExportProgressDialog(final int count) {
        if (SwingUtilities.isEventDispatchThread()) {
            return newExportProgressDialog(count);
        }
        try {
            return context.uiScheduler()
                    .callOnUiThread(() -> newExportProgressDialog(count), PROGRESS_DIALOG_CREATE_TIMEOUT);
        } catch (RuntimeException creationFailure) {
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            context.logger().error("Failed to create external PSD export progress dialog", creationFailure);
            return null;
        }
    }

    /**
     * Shows the modal export dialog without blocking the caller. On the EDT the FIFO event
     * queue already orders this ahead of any export host-thread dispatch queued afterwards;
     * on other threads the caller waits until the window is actually modal so the document
     * stays quiescent before the first export can read it.
     */
    private void showExportProgress(final JDialog progress) {
        final CountDownLatch shown = new CountDownLatch(1);
        progress.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(final WindowEvent event) {
                shown.countDown();
            }
        });
        SwingUtilities.invokeLater(() -> progress.setVisible(true));
        if (SwingUtilities.isEventDispatchThread()) {
            return;
        }
        try {
            if (!shown.await(30, TimeUnit.SECONDS)) {
                context.logger()
                        .warn(
                                "External PSD export progress dialog did not open; exports continue without its input block");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private JDialog newExportProgressDialog(final int count) {
        final Window owner = TurboismWindowFactory.editorOwner();
        final JDialog dialog =
                new JDialog(owner, text("external-psd-edit.progress.title"), Dialog.ModalityType.APPLICATION_MODAL);
        TurboismWindowFactory.style(dialog);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.setResizable(false);
        final JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        content.add(new JLabel(format("external-psd-edit.progress.body", count)), BorderLayout.NORTH);
        final JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        content.add(bar, BorderLayout.CENTER);
        dialog.setContentPane(content);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }
}
