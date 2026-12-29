package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.JDialog;

/** Executes long-running declarative settings actions with progress, cancellation, and retry handling. */
public final class SettingsActionExecutor {

    private static final String TURBOISM_TITLE_KEY = "common.turboism";
    private static final String CANCEL_LABEL_KEY = "common.cancel";
    private static final String ACTION_START_FAILED_KEY = "settings.action.start-failed";
    private static final String ACTION_CANCELLING_KEY = "settings.action.cancelling";
    private static final String ACTION_FAILED_KEY = "settings.action.failed";
    private static final String GRAALVM_CANCELLED_TITLE_KEY = "settings.cubism-jvm.graalvm-install-cancelled-title";
    private static final String GRAALVM_UNSUPPORTED_MESSAGE_KEY = "settings.cubism-jvm.graalvm-install-unsupported";
    private static final int PROGRESS_MAX = 1000;
    private static final long PROGRESS_MAX_LONG = 1000L;

    /** Host callbacks supplied by the owning settings window and renderer. */
    public interface Host {

        /**
         * Returns whether the owning settings window has already been closed.
         *
         * @return {@code true} if the window is closed
         */
        boolean isWindowClosed();

        /**
         * Runs the given task on the Swing EDT.
         *
         * @param task task to execute on the EDT
         */
        void onEdt(Runnable task);

        /**
         * Displays an informational completion dialog.
         *
         * @param owner parent dialog
         * @param title dialog title
         * @param message dialog body
         */
        void showMessage(JDialog owner, String title, String message);

        /**
         * Displays an error dialog for a non-retryable failure.
         *
         * @param owner parent dialog
         * @param title dialog title
         * @param message dialog body
         */
        void showError(JDialog owner, String title, String message);

        /**
         * Prompts the user to retry a failed settings action.
         *
         * @param owner parent dialog
         * @param title dialog title
         * @param message dialog body
         * @return {@code true} if the user chose to retry
         */
        boolean promptFailureRetry(JDialog owner, String title, String message);

        /**
         * Notifies the host after an action completes successfully.
         *
         * @param owner parent dialog
         */
        void onActionSucceeded(JDialog owner);
    }

    private final PluginLocalization i18n;
    private final Host host;
    private ActiveSettingsAction activeSettingsAction;

    /**
     * Creates a new settings action executor.
     *
     * @param i18n localization bundle for progress and failure messages
     * @param host host callbacks for window lifecycle and dialogs
     */
    public SettingsActionExecutor(final PluginLocalization i18n, final Host host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Starts a settings action if the window is still open and no other action is currently active.
     *
     * @param owner parent settings dialog
     * @param label action display label used for the progress dialog title
     * @param action action to execute
     * @param inlineResultConsumer optional consumer for inline result rendering, or {@code null} for modal dialogs
     */
    public void run(
            final JDialog owner,
            final String label,
            final SettingsAction action,
            final Consumer<SettingsActionResult> inlineResultConsumer) {
        final ActiveSettingsAction existing = activeSettingsAction;
        if (host.isWindowClosed() || (existing != null && !existing.finished().get())) {
            return;
        }
        final SettingsActionHandle handle;
        try {
            handle = action.start();
        } catch (RuntimeException failure) {
            if (inlineResultConsumer != null) {
                inlineResultConsumer.accept(SettingsActionResult.failed(label, text(ACTION_START_FAILED_KEY)));
            } else if (host.promptFailureRetry(owner, text(TURBOISM_TITLE_KEY), text(ACTION_START_FAILED_KEY))) {
                run(owner, label, action, null);
            }
            return;
        }
        if (host.isWindowClosed()) {
            handle.cancel();
            return;
        }
        final SettingsActionProgress initial = handle.progress();
        final TurboismProgressDialog progressDialog = new TurboismProgressDialog(label, initial.message());
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        final Registration progressRegistration = handle.onProgress(progress -> host.onEdt(() -> {
            if (finished.get() || cancelRequested.get()) {
                return;
            }
            applyProgress(progressDialog, progress);
        }));
        applyProgress(progressDialog, handle.progress());
        activeSettingsAction = new ActiveSettingsAction(handle, progressDialog, progressRegistration, finished);
        handle.completion()
                .whenComplete((result, failure) -> host.onEdt(() -> finish(
                        owner,
                        label,
                        action,
                        result,
                        failure,
                        finished,
                        cancelRequested,
                        progressRegistration,
                        progressDialog,
                        inlineResultConsumer)));
        if (!finished.get()) {
            progressDialog.show(text(CANCEL_LABEL_KEY), () -> {
                if (handle.cancel()) {
                    cancelRequested.set(true);
                    progressDialog.setMessage(text(ACTION_CANCELLING_KEY));
                    progressDialog.setIndeterminate();
                }
            });
        }
    }

    /** Cancels any active settings action and closes its progress dialog. */
    public void cancelActive() {
        final ActiveSettingsAction active = activeSettingsAction;
        activeSettingsAction = null;
        if (active != null) {
            active.finished().set(true);
            active.progressRegistration().close();
            active.handle().cancel();
            active.dialog().close();
        }
    }

    private static void applyProgress(final TurboismProgressDialog progressDialog, final SettingsActionProgress value) {
        if (value == null) {
            return;
        }
        progressDialog.setMessage(value.message());
        if (value.total() <= 0L) {
            progressDialog.setIndeterminate();
        } else {
            final int scaled =
                    (int) Math.min(PROGRESS_MAX_LONG, (value.completed() * PROGRESS_MAX_LONG) / value.total());
            progressDialog.setProgress(scaled, PROGRESS_MAX);
        }
    }

    private void finish(
            final JDialog owner,
            final String label,
            final SettingsAction action,
            final SettingsActionResult result,
            final Throwable failure,
            final AtomicBoolean finished,
            final AtomicBoolean cancelRequested,
            final Registration progressRegistration,
            final TurboismProgressDialog progressDialog,
            final Consumer<SettingsActionResult> inlineResultConsumer) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        progressRegistration.close();
        progressDialog.close();
        if (activeSettingsAction != null && activeSettingsAction.dialog() == progressDialog) {
            activeSettingsAction = null;
        }
        if (host.isWindowClosed()) {
            return;
        }
        if (failure != null || result == null) {
            if (inlineResultConsumer != null) {
                inlineResultConsumer.accept(SettingsActionResult.failed(label, text(ACTION_FAILED_KEY)));
            } else if (host.promptFailureRetry(owner, text(TURBOISM_TITLE_KEY), text(ACTION_FAILED_KEY))) {
                run(owner, label, action, null);
            }
            return;
        }
        if (inlineResultConsumer != null) {
            inlineResultConsumer.accept(result);
            if (result.succeeded()) {
                host.onActionSucceeded(owner);
            }
            return;
        }
        if (result.succeeded()) {
            host.showMessage(owner, result.title(), result.message());
            host.onActionSucceeded(owner);
            return;
        }
        final boolean nonRetryable = cancelRequested.get()
                || result.title().equals(text(GRAALVM_CANCELLED_TITLE_KEY))
                || result.message().equals(text(GRAALVM_UNSUPPORTED_MESSAGE_KEY));
        if (nonRetryable) {
            host.showError(owner, result.title(), result.message());
            return;
        }
        if (host.promptFailureRetry(owner, result.title(), result.message())) {
            run(owner, label, action, null);
        }
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    private record ActiveSettingsAction(
            SettingsActionHandle handle,
            TurboismProgressDialog dialog,
            Registration progressRegistration,
            AtomicBoolean finished) {}
}
