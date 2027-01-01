package dev.turboism.shell.shared;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.Locale;
import java.util.Objects;

/**
 * Translates internal {@code GRAAL_RUNTIME_*} status codes from {@link dev.turboism.graal.ManagedGraalRuntimeService}
 * into plain-language, localized explanations and recovery guidance for settings dialogs.
 *
 * <p>Raw status codes remain in diagnostic logs via {@code ManagedGraalRuntimeService.report(...)}
 * for support debugging while being kept out of primary user-facing dialog copy.</p>
 */
public final class GraalRuntimeFailureFormatter {

    /** Shell UI constant {@code ERROR_TIMEOUT_KEY}. */
    public static final String ERROR_TIMEOUT_KEY = "settings.cubism-jvm.graalvm-error.timeout";
    /** Shell UI constant {@code ERROR_DOWNLOAD_KEY}. */
    public static final String ERROR_DOWNLOAD_KEY = "settings.cubism-jvm.graalvm-error.download";
    /** Shell UI constant {@code ERROR_DOWNLOAD_REJECTED_KEY}. */
    public static final String ERROR_DOWNLOAD_REJECTED_KEY = "settings.cubism-jvm.graalvm-error.download-rejected";
    /** Shell UI constant {@code ERROR_VERIFICATION_KEY}. */
    public static final String ERROR_VERIFICATION_KEY = "settings.cubism-jvm.graalvm-error.verification";
    /** Shell UI constant {@code ERROR_HOST_PROBE_KEY}. */
    public static final String ERROR_HOST_PROBE_KEY = "settings.cubism-jvm.graalvm-error.host-probe";
    /** Shell UI constant {@code ERROR_INVALID_KEY}. */
    public static final String ERROR_INVALID_KEY = "settings.cubism-jvm.graalvm-error.invalid";
    /** Shell UI constant {@code ERROR_PATH_KEY}. */
    public static final String ERROR_PATH_KEY = "settings.cubism-jvm.graalvm-error.path";
    /** Shell UI constant {@code ERROR_BUSY_KEY}. */
    public static final String ERROR_BUSY_KEY = "settings.cubism-jvm.graalvm-error.busy";
    /** Shell UI constant {@code ERROR_RECOVERY_KEY}. */
    public static final String ERROR_RECOVERY_KEY = "settings.cubism-jvm.graalvm-error.recovery";
    /** Shell UI constant {@code ERROR_REMOVE_KEY}. */
    public static final String ERROR_REMOVE_KEY = "settings.cubism-jvm.graalvm-error.remove";
    /** Shell UI constant {@code ERROR_UNKNOWN_KEY}. */
    public static final String ERROR_UNKNOWN_KEY = "settings.cubism-jvm.graalvm-error.unknown";

    private static final String UNSUPPORTED_KEY = "settings.cubism-jvm.graalvm-install-unsupported";
    private static final String CANCELLED_KEY = "settings.cubism-jvm.graalvm-install-cancelled";

    private GraalRuntimeFailureFormatter() {}
    /**
     * Returns a plain-language localized failure explanation and next step for {@code statusCode},
     * never exposing raw uppercase {@code GRAAL_RUNTIME_*} codes in the returned text.
     * @param i18n the i18n
     * @param statusCode the status code
     * @return the result
     */
    public static String format(final PluginLocalization i18n, final String statusCode) {
        Objects.requireNonNull(i18n, "i18n");
        return i18n.text(messageKeyFor(statusCode));
    }
    /**
     * Resolves the localization key for a {@code ManagedGraalRuntimeService} status code.
     *
     * @param statusCode the status code
     * @return the result
     */
    public static String messageKeyFor(final String statusCode) {
        if (statusCode == null || statusCode.isBlank()) {
            return ERROR_UNKNOWN_KEY;
        }
        return switch (statusCode.trim().toUpperCase(Locale.ROOT)) {
            case "GRAAL_RUNTIME_DOWNLOAD_TIMEOUT" -> ERROR_TIMEOUT_KEY;
            case "GRAAL_RUNTIME_DOWNLOAD_FAILED" -> ERROR_DOWNLOAD_KEY;
            case "GRAAL_RUNTIME_REDIRECT_REJECTED", "GRAAL_RUNTIME_DOWNLOAD_URI_REJECTED" ->
                ERROR_DOWNLOAD_REJECTED_KEY;
            case "GRAAL_RUNTIME_ARCHIVE_TOO_LARGE",
                    "GRAAL_RUNTIME_SIZE_MISMATCH",
                    "GRAAL_RUNTIME_HASH_MISMATCH",
                    "GRAAL_RUNTIME_ARCHIVE_REJECTED" -> ERROR_VERIFICATION_KEY;
            case "GRAAL_RUNTIME_HOST_PROBE_FAILED" -> ERROR_HOST_PROBE_KEY;
            case "GRAAL_RUNTIME_INVALID" -> ERROR_INVALID_KEY;
            case "GRAAL_RUNTIME_PATH_REJECTED" -> ERROR_PATH_KEY;
            case "GRAAL_RUNTIME_BUSY" -> ERROR_BUSY_KEY;
            case "GRAAL_RUNTIME_RECOVERY_REQUIRED", "GRAAL_RUNTIME_RECOVERY_FAILED", "GRAAL_RUNTIME_ROLLBACK_FAILED" ->
                ERROR_RECOVERY_KEY;
            case "GRAAL_RUNTIME_REMOVE_FAILED" -> ERROR_REMOVE_KEY;
            case "GRAAL_RUNTIME_PLATFORM_UNSUPPORTED", "GRAAL_RUNTIME_UNAVAILABLE" -> UNSUPPORTED_KEY;
            case "GRAAL_RUNTIME_CANCELLED" -> CANCELLED_KEY;
            case "GRAAL_RUNTIME_INSTALL_FAILED" -> ERROR_UNKNOWN_KEY;
            default -> ERROR_UNKNOWN_KEY;
        };
    }
}
