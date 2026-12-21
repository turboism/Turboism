package dev.turboism.shell;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.update.UpdateManifestVerifier;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.file.AccessDeniedException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;

/** Translates raw update exceptions into concise, localized failure reasons for the updates window. */
final class UpdateFailureFormatter {

    private static final String ERROR_TIMEOUT_KEY = "updates.error.timeout";
    private static final String ERROR_NETWORK_KEY = "updates.error.network";
    private static final String ERROR_SERVER_KEY = "updates.error.server";
    private static final String ERROR_BUSY_KEY = "updates.error.busy";
    private static final String ERROR_DISK_SPACE_KEY = "updates.error.disk_space";
    private static final String ERROR_PERMISSION_KEY = "updates.error.permission";
    private static final String ERROR_CACHE_KEY = "updates.error.cache";
    private static final String ERROR_VERIFICATION_KEY = "updates.error.verification";
    private static final String ERROR_UNKNOWN_KEY = "updates.error.unknown";

    private static final Pattern EXCEPTION_PREFIX =
            Pattern.compile("^(?:[a-z][a-z0-9_]*\\.)+[A-Za-z0-9_$]+(?:Exception|Error)\\s*:\\s*");

    private static final List<String> TIMEOUT_MARKERS =
            List.of("exceeded deadline", "timed out", "timeout", "deadline");
    private static final List<String> NETWORK_MARKERS = List.of(
            "connection refused",
            "connection reset",
            "unable to resolve",
            "unknown host",
            "no route to host",
            "network is unreachable",
            "failed to connect");
    private static final List<String> SERVER_MARKERS =
            List.of("http 5", "http 4", "status 5", "status 4", "bad gateway", "service unavailable");
    private static final List<String> BUSY_MARKERS =
            List.of("another plugin update batch owns", "cache writer already active");
    private static final List<String> DISK_SPACE_MARKERS = List.of(
            "quota or disk space exhausted",
            "no space left on device",
            "not enough space",
            "disk full",
            "insufficient disk space");
    private static final List<String> PERMISSION_MARKERS = List.of(
            "cache is not private",
            "receipt state is not private",
            "access is denied",
            "access denied",
            "permission denied");
    private static final List<String> CACHE_MARKERS = List.of(
            "unsafe cache",
            "unrecognized cache ownership",
            "hard-linked cache",
            "cache file owner mismatch",
            "too many cache entries",
            "cache entry limit",
            "cache record missing",
            "oversized cache validator",
            "private cache requires");
    private static final List<String> VERIFICATION_MARKERS = List.of(
            "signature",
            "digest",
            "checksum",
            "trusted old installation evidence",
            "object closure mismatch",
            "changed during commit",
            "changed before staging",
            "disappeared before");
    private static final List<String> WRAPPER_PREFIXES = List.of("failed to fetch plugin catalog:");

    private UpdateFailureFormatter() {}

    /** Returns a concise, user-facing failure reason extracted from a thrown update exception. */
    static String format(final PluginLocalization i18n, final Throwable failure) {
        if (failure == null) {
            return i18n.text(ERROR_UNKNOWN_KEY);
        }
        final Throwable cause = unwrap(failure);
        if (hasCause(cause, SocketTimeoutException.class)
                || hasCause(cause, HttpTimeoutException.class)
                || hasCause(cause, TimeoutException.class)) {
            return i18n.text(ERROR_TIMEOUT_KEY);
        }
        if (hasCause(cause, UnknownHostException.class)
                || hasCause(cause, ConnectException.class)
                || hasCause(cause, NoRouteToHostException.class)
                || hasCause(cause, SSLException.class)) {
            return i18n.text(ERROR_NETWORK_KEY);
        }
        if (hasCause(cause, AccessDeniedException.class)) {
            return i18n.text(ERROR_PERMISSION_KEY);
        }
        if (hasCause(cause, UpdateManifestVerifier.UpdateManifestVerificationException.class)) {
            return i18n.text(ERROR_VERIFICATION_KEY);
        }
        return formatMessage(i18n, cause.getMessage());
    }

    /** Returns a concise, user-facing failure reason extracted from a raw diagnostic message. */
    static String formatMessage(final PluginLocalization i18n, final String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) {
            return i18n.text(ERROR_UNKNOWN_KEY);
        }
        final String cleaned = stripTechnicalPrefixes(rawMessage);
        if (cleaned.isBlank()) {
            return i18n.text(ERROR_UNKNOWN_KEY);
        }
        final String lower = cleaned.toLowerCase(Locale.ROOT);
        if (containsAny(lower, TIMEOUT_MARKERS)) {
            return i18n.text(ERROR_TIMEOUT_KEY);
        }
        if (containsAny(lower, BUSY_MARKERS)) {
            return i18n.text(ERROR_BUSY_KEY);
        }
        if (containsAny(lower, DISK_SPACE_MARKERS)) {
            return i18n.text(ERROR_DISK_SPACE_KEY);
        }
        if (containsAny(lower, PERMISSION_MARKERS)) {
            return i18n.text(ERROR_PERMISSION_KEY);
        }
        if (containsAny(lower, CACHE_MARKERS)) {
            return i18n.text(ERROR_CACHE_KEY);
        }
        if (containsAny(lower, VERIFICATION_MARKERS)) {
            return i18n.text(ERROR_VERIFICATION_KEY);
        }
        if (containsAny(lower, SERVER_MARKERS)) {
            return i18n.text(ERROR_SERVER_KEY);
        }
        if (containsAny(lower, NETWORK_MARKERS)) {
            return i18n.text(ERROR_NETWORK_KEY);
        }
        return cleaned;
    }

    private static Throwable unwrap(final Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException
                        || current instanceof ExecutionException
                        || current instanceof UncheckedIOException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static boolean hasCause(final Throwable failure, final Class<? extends Throwable> type) {
        Throwable current = failure;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String stripTechnicalPrefixes(final String rawMessage) {
        String current = rawMessage.trim();
        boolean stripped;
        do {
            stripped = false;
            final String withoutClass =
                    EXCEPTION_PREFIX.matcher(current).replaceFirst("").trim();
            if (!withoutClass.equals(current)) {
                current = withoutClass;
                stripped = true;
            }
            final String lower = current.toLowerCase(Locale.ROOT);
            for (final String prefix : WRAPPER_PREFIXES) {
                if (lower.startsWith(prefix)) {
                    current = current.substring(prefix.length()).trim();
                    stripped = true;
                    break;
                }
            }
        } while (stripped);
        return current;
    }

    private static boolean containsAny(final String lower, final List<String> markers) {
        for (final String marker : markers) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
