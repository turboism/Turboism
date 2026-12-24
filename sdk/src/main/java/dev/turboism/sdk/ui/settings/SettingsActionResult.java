package dev.turboism.sdk.ui.settings;

/**
 * Terminal localized result of a user-initiated settings action.
 *
 * @param succeeded the succeeded
 * @param title the title
 * @param message the detail message
 */
public record SettingsActionResult(boolean succeeded, String title, String message) {

    /**
     * Creates a new {@code SettingsActionResult} instance.
     *
     * @param succeeded the succeeded
     * @param title the title
     * @param message the detail message
     */
    public SettingsActionResult {
        title = SettingsContracts.requireText(title, "title", SettingsContracts.MAX_RESULT_TEXT_LENGTH);
        message = SettingsContracts.requireText(message, "message", SettingsContracts.MAX_RESULT_TEXT_LENGTH);
    }

    /**
     * Creates a successful terminal result.
     *
     * @param title localized result title
     * @param message localized result detail
     * @return the successful result
     */
    public static SettingsActionResult succeeded(final String title, final String message) {
        return new SettingsActionResult(true, title, message);
    }

    /**
     * Creates a failed or cancelled terminal result.
     *
     * @param title localized result title
     * @param message localized result detail
     * @return the unsuccessful result
     */
    public static SettingsActionResult failed(final String title, final String message) {
        return new SettingsActionResult(false, title, message);
    }
}
