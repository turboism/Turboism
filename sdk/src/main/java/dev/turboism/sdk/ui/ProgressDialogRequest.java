package dev.turboism.sdk.ui;

import java.util.Objects;

/**
 * Declarative descriptor for a live, host-rendered progress dialog.
 *
 * <p>Plugins submit this toolkit-neutral request to
 * {@link UiHostCapabilityService#openProgressDialog(ProgressDialogRequest)} and drive
 * status text, determinate/indeterminate progress, focus, and disposal through the
 * returned {@link ProgressDialogHandle}. The host owns all widgets and UI-thread
 * scheduling.</p>
 *
 * @param id caller-chosen dialog identity, bounded non-blank text
 * @param title localized dialog window title, bounded non-blank text
 * @param initialMessage localized initial status message; may be empty, never {@code null}
 * @param cancelLabel optional localized cancel button label; {@code null} omits the cancel button
 * @param onCancel optional callback invoked at most once when the user cancels; requires a non-null {@code cancelLabel}
 */
public record ProgressDialogRequest(
        String id, String title, String initialMessage, String cancelLabel, Runnable onCancel) {

    /**
     * Validates all descriptor fields.
     *
     * @param id caller-chosen dialog identity, bounded non-blank text
     * @param title localized dialog window title, bounded non-blank text
     * @param initialMessage localized initial status message; may be empty, never {@code null}
     * @param cancelLabel optional localized cancel button label; {@code null} omits the cancel button
     * @param onCancel optional callback invoked at most once when the user cancels; requires a non-null {@code cancelLabel}
     * @throws NullPointerException when {@code id}, {@code title}, or {@code initialMessage} is {@code null}
     * @throws IllegalArgumentException when text bounds are violated or {@code onCancel} is set without {@code cancelLabel}
     */
    public ProgressDialogRequest {
        id = UiContracts.requireBoundedText(id, "id", UiContracts.MAX_ID_LENGTH);
        title = UiContracts.requireBoundedText(title, "title", UiContracts.MAX_TITLE_LENGTH);
        initialMessage =
                UiContracts.requireLengthAtMost(initialMessage, "initialMessage", UiContracts.MAX_TEXT_VALUE_LENGTH);
        if (cancelLabel != null) {
            cancelLabel =
                    UiContracts.requireBoundedText(cancelLabel, "cancelLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
        }
        if (onCancel != null && cancelLabel == null) {
            throw new IllegalArgumentException("cancelLabel must be provided when onCancel is set");
        }
    }

    /**
     * Creates a non-cancellable progress dialog descriptor.
     *
     * @param id caller-chosen dialog identity
     * @param title localized dialog window title
     * @param initialMessage localized initial status message
     */
    public ProgressDialogRequest(final String id, final String title, final String initialMessage) {
        this(id, title, initialMessage, null, null);
    }

    /**
     * Reports whether this progress dialog exposes a user-facing cancel control.
     *
     * @return {@code true} when {@link #cancelLabel()} is non-null
     */
    public boolean cancellable() {
        return cancelLabel != null;
    }

    /**
     * Returns a copy of this request with a localized cancel button and callback.
     *
     * @param cancelLabel localized cancel button label
     * @param onCancel callback invoked at most once when the user cancels
     * @return updated progress dialog request
     */
    public ProgressDialogRequest withCancel(final String cancelLabel, final Runnable onCancel) {
        return new ProgressDialogRequest(
                id,
                title,
                initialMessage,
                UiContracts.requireBoundedText(cancelLabel, "cancelLabel", UiContracts.MAX_ACTION_LABEL_LENGTH),
                Objects.requireNonNull(onCancel, "onCancel"));
    }
}
