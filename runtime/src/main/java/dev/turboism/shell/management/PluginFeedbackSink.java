package dev.turboism.shell.management;

/**
 * Shared UI feedback and busy-state callbacks used by {@code dev.turboism.shell.management}
 * coordinators to report progress and outcomes to the plugins dialog.
 */
public interface PluginFeedbackSink {

    boolean isClosed();

    boolean isBusy();

    void onEdt(Runnable task);

    void setOperationBusy(boolean busy, String statusText);

    void showError(String message, Runnable retryAction);

    void showFailure(String fallbackKey, Throwable failure, Runnable retryAction);

    void showSuccess(String message);

    void showIdle(String message);

    void showBusy(String message, Runnable cancelAction);

    void showProgress(String message, int percent, Runnable cancelAction);

    void refreshPluginsPreservingFeedback();
}
