package dev.turboism.plugin.modeltemplateworkbench.domain;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileError;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.function.Function;

/**
 * Translates template service exceptions, file-grant errors, and legacy command statuses into
 * localized, actionable diagnostic messages without exposing filesystem paths.
 */
public final class TemplateWorkbenchErrorFormatter {

    private TemplateWorkbenchErrorFormatter() {}

    /**
     * Formats an exception thrown during template listing, management, preview, or application.
     *
     * @param error thrown exception
     * @param text localization lookup function
     * @return localized user-facing diagnostic message
     */
    public static String formatThrowable(final Throwable error, final Function<String, String> text) {
        Objects.requireNonNull(error, "error");
        Objects.requireNonNull(text, "text");

        final String detail = sanitizeDetail(error);
        if (error instanceof CubismPermissionException || error instanceof SecurityException) {
            return MessageFormat.format(text.apply("error.permissionDenied"), detail);
        }
        if (error instanceof UnsupportedOperationException) {
            return text.apply("error.serviceUnavailable");
        }
        if (error instanceof IllegalArgumentException) {
            return MessageFormat.format(text.apply("error.invalidInput"), detail);
        }
        return MessageFormat.format(text.apply("error.operationFailed"), detail);
    }

    /**
     * Formats a {@link UserFileError} returned by {@code UserFileAccessService}.
     *
     * @param error user file access error
     * @param text localization lookup function
     * @return localized user-facing diagnostic message
     */
    public static String formatUserFileError(final UserFileError error, final Function<String, String> text) {
        Objects.requireNonNull(text, "text");
        if (error == null) {
            return text.apply("error.fileAccessFailed");
        }
        final String detail = error.message() == null || error.message().isBlank()
                ? error.code().name()
                : error.message();
        return MessageFormat.format(text.apply("error.fileAccessDetail"), detail);
    }

    /**
     * Formats a non-executed {@link EditorCommandResult} from the Cubism 5.0 legacy fallback flow.
     *
     * @param result editor command execution result
     * @param text localization lookup function
     * @return localized user-facing status message
     */
    public static String formatLegacyCommandResult(
            final EditorCommandResult result, final Function<String, String> text) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(text, "text");
        return switch (result.status()) {
            case EXECUTED -> text.apply("legacy.status.applied");
            case UNAVAILABLE -> text.apply("legacy.error.unavailable");
            case INVALID_STATE -> text.apply("legacy.error.invalidState");
            case UNSUPPORTED_VERSION -> text.apply("legacy.error.unsupportedVersion");
            case PERMISSION_DENIED -> text.apply("legacy.error.permissionDenied");
            case REJECTED -> text.apply("legacy.error.rejected");
            case FAILED -> text.apply("legacy.error.failed");
        };
    }

    private static String sanitizeDetail(final Throwable error) {
        final String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return message;
    }
}
