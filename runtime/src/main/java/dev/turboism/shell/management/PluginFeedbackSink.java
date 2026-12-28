package dev.turboism.shell.management;

/**
 * Shared UI feedback and busy-state callbacks used by {@code dev.turboism.shell.management}
 * coordinators to report progress and outcomes to the plugins dialog.
 */
public interface PluginFeedbackSink {

    /**
     * Returns whether the owning dialog has been closed or disposed.
     *
     * @return {@code true} if the dialog is closed
     */
    boolean isClosed();

    /**
     * Returns whether an asynchronous plugin operation is currently running.
     *
     * @return {@code true} if an operation is in progress
     */
    boolean isBusy();

    /**
     * Schedules a UI task to run on the Swing Event Dispatch Thread.
     *
     * @param task action to execute on the EDT
     */
    void onEdt(Runnable task);

    /**
     * Updates the dialog busy state and optional status message.
     *
     * @param busy {@code true} while an operation is active
     * @param statusText optional status message to display, or {@code null} to preserve existing text
     */
    void setOperationBusy(boolean busy, String statusText);

    /**
     * Displays an error banner with an optional retry action.
     *
     * @param message localized error message
     * @param retryAction optional callback invoked when the user clicks retry
     */
    void showError(String message, Runnable retryAction);

    /**
     * Displays an error derived from a thrown failure with a localized fallback key.
     *
     * @param fallbackKey localization key used when the failure has no user-facing message
     * @param failure underlying failure
     * @param retryAction optional callback invoked when the user clicks retry
     */
    void showFailure(String fallbackKey, Throwable failure, Runnable retryAction);

    /**
     * Displays a success status message.
     *
     * @param message localized success message
     */
    void showSuccess(String message);

    /**
     * Displays a neutral idle status message.
     *
     * @param message localized status message
     */
    void showIdle(String message);

    /**
     * Displays an indeterminate busy indicator with an optional cancel action.
     *
     * @param message localized progress message
     * @param cancelAction optional callback invoked when the user cancels
     */
    void showBusy(String message, Runnable cancelAction);

    /**
     * Displays a determinate progress indicator with an optional cancel action.
     *
     * @param message localized progress message
     * @param percent completion percentage from 0 to 100
     * @param cancelAction optional callback invoked when the user cancels
     */
    void showProgress(String message, int percent, Runnable cancelAction);

    /** Triggers a background plugin list refresh without clearing the current feedback banner. */
    void refreshPluginsPreservingFeedback();
}
