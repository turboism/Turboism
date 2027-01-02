package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.function.Function;

/**
 * Formats {@link ShapeCopyPasteResult} failure statuses and runtime exceptions into actionable
 * localized inline status messages.
 */
public final class ShapePasteErrorFormatter {

    private ShapePasteErrorFormatter() {}

    /**
     * Formats a non-executed {@link ShapeCopyPasteResult} into an actionable localized message.
     *
     * @param result non-executed paste result
     * @param text localization function
     * @return formatted inline error text
     */
    public static String formatResultError(final ShapeCopyPasteResult result, final Function<String, String> text) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(text, "text");
        final String detail = result.message().isBlank() ? result.status().name() : result.message();
        return formatStatus(result.status(), detail, text);
    }

    /**
     * Formats a {@link Status} code and optional detail into an actionable localized message.
     *
     * @param status service status code
     * @param detail diagnostic detail text
     * @param text localization function
     * @return formatted inline error text
     */
    public static String formatStatus(final Status status, final String detail, final Function<String, String> text) {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(text, "text");
        final String safeDetail = (detail == null || detail.isBlank()) ? status.name() : detail.trim();
        final String key =
                switch (status) {
                    case INVALID_STATE -> "error.status.invalidState";
                    case UNSUPPORTED_VERSION -> "error.status.unsupportedVersion";
                    case TYPE_MISMATCH -> "error.status.typeMismatch";
                    case NOT_FOUND -> "error.status.notFound";
                    case INVALID_ARGUMENT -> "error.status.invalidArgument";
                    case UNAVAILABLE -> "error.status.unavailable";
                    case EXECUTED -> "status.pasteSuccess";
                };
        return MessageFormat.format(text.apply(key), safeDetail);
    }

    /**
     * Formats a runtime exception thrown by {@code copyShapes}, {@code pasteBlendSettings}, or
     * {@code updatePasteBlendSettings} into a localized inline error message.
     *
     * @param ex thrown runtime exception
     * @param text localization function
     * @return formatted inline error text
     */
    public static String formatException(final Throwable ex, final Function<String, String> text) {
        return formatException(ex, null, text);
    }

    /**
     * Formats a runtime exception thrown by {@code copyShapes}, {@code pasteBlendSettings}, or
     * {@code updatePasteBlendSettings} into a localized inline error message using structured host
     * capability metadata when available.
     *
     * @param ex thrown runtime exception
     * @param capabilities structured host capabilities resolved from the active Cubism runtime, or {@code null}
     * @param text localization function
     * @return formatted inline error text
     */
    public static String formatException(
            final Throwable ex, final ShapePasteCapabilities capabilities, final Function<String, String> text) {
        Objects.requireNonNull(ex, "ex");
        Objects.requireNonNull(text, "text");
        final String raw = ex.getMessage() == null
                ? ex.getClass().getSimpleName()
                : ex.getMessage().trim();
        final String lower = raw.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("unavailable") || lower.contains("no active")) {
            return formatStatus(Status.UNAVAILABLE, raw, text);
        }
        if (ex instanceof UnsupportedOperationException
                || (capabilities != null && !capabilities.supportsCoreBlendPaste())) {
            return formatStatus(Status.UNSUPPORTED_VERSION, withStructuredVersion(raw, capabilities), text);
        }
        if (lower.contains("editing") || lower.contains("invalid_state") || lower.contains("invalid state")) {
            return formatStatus(Status.INVALID_STATE, raw, text);
        }
        if (lower.contains("unsupported")) {
            return formatStatus(Status.UNSUPPORTED_VERSION, withStructuredVersion(raw, capabilities), text);
        }
        if (lower.contains("not found") || lower.contains("unknown") || lower.contains("absent")) {
            return formatStatus(Status.NOT_FOUND, raw, text);
        }
        if (lower.contains("mismatch") || lower.contains("topology") || lower.contains("vertex")) {
            return formatStatus(Status.TYPE_MISMATCH, raw, text);
        }
        return MessageFormat.format(text.apply("error.operationFailed"), raw);
    }

    private static String withStructuredVersion(final String raw, final ShapePasteCapabilities capabilities) {
        if (capabilities == null || capabilities.cubismVersion().isBlank()) {
            return raw;
        }
        final String version = capabilities.cubismVersion();
        if (raw.contains(version)) {
            return raw;
        }
        return raw + " (Cubism " + version + ")";
    }
}
