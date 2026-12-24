package dev.turboism.sdk.ui;

import dev.turboism.sdk.plugin.Registration;

/**
 * Live handle for a host-rendered progress dialog opened via
 * {@link UiHostCapabilityService#openProgressDialog(ProgressDialogRequest)}.
 *
 * <p>All mutating methods are thread-safe and degrade cleanly in headless environments.
 * After {@link #close()} (or {@link #dismiss()}), the handle is spent: subsequent updates
 * and focus calls are no-ops, and {@link #close()} remains idempotent.</p>
 */
public interface ProgressDialogHandle extends Registration {

    /**
     * Updates the localized status message displayed above the progress bar.
     *
     * @param message localized status text; must not be {@code null}
     */
    void setMessage(String message);

    /**
     * Switches the progress bar to determinate mode and updates its value and maximum.
     *
     * @param value completed amount, between {@code 0} and {@code maximum} inclusive
     * @param maximum total amount, strictly positive
     * @throws IllegalArgumentException when {@code maximum <= 0}, {@code value < 0}, or {@code value > maximum}
     */
    void setProgress(int value, int maximum);

    /**
     * Switches the progress bar to indeterminate mode.
     */
    void setIndeterminate();

    /**
     * Brings an already open progress dialog to the front without moving it.
     */
    void focus();

    /**
     * Reports whether the user has triggered cancellation on this dialog.
     *
     * @return {@code true} once the user clicks the cancel button or closes a cancellable dialog
     */
    boolean isCancelled();

    /**
     * Disposes the progress dialog; equivalent to {@link #close()}.
     */
    default void dismiss() {
        close();
    }
}
