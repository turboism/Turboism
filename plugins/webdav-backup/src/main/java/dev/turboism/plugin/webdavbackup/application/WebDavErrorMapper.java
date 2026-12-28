package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.security.cert.CertificateException;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;

/**
 * Maps {@code WebDavSyncTarget} and backup exceptions into plain-language,
 * localized recovery guidance. Never exposes credentials, raw URLs with
 * userinfo, or stack traces.
 */
public final class WebDavErrorMapper {

    private static final Pattern HTTP_STATUS_PATTERN = Pattern.compile("\\b([1-5][0-9]{2})\\b");
    private static final Pattern PROPFIND_STATUS_PATTERN = Pattern.compile("propfind=([1-5][0-9]{2})");
    private static final Pattern MKCOL_STATUS_PATTERN = Pattern.compile("mkcol=([1-5][0-9]{2})");
    private static final Pattern REDIRECT_STATUS_PATTERN = Pattern.compile("status=([3][0-9]{2})");

    private WebDavErrorMapper() {}

    /**
     * Maps any connection or upload failure to a plain-language localized
     * message with actionable recovery steps.
     *
     * @param localization the localization
     * @param failure the failure
     * @return the user message representation
     */
    public static String toUserMessage(final PluginLocalization localization, final Throwable failure) {
        Objects.requireNonNull(localization, "localization");
        if (failure == null) {
            return localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again.");
        }

        // Inspect causal chain for specific network/TLS/timeout exceptions first.
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof HttpConnectTimeoutException
                    || cursor instanceof HttpTimeoutException
                    || cursor instanceof SocketTimeoutException) {
                return localization.text(
                        "error.timeout",
                        "Connection timed out. Check your network connection or increase Timeout (seconds), then try again.");
            }
            if (cursor instanceof SSLException || cursor instanceof CertificateException) {
                return localization.text(
                        "error.tls",
                        "TLS certificate verification failed. Check the server certificate or disable 'Verify TLS certificate' only for trusted private servers.");
            }
            if (cursor instanceof ConnectException
                    || cursor instanceof UnknownHostException
                    || cursor instanceof UnresolvedAddressException) {
                return localization.text(
                        "error.network",
                        "Could not reach server. Check the Server URL and network connection, then test again.");
            }
            cursor = cursor.getCause();
        }

        // Check specific structural/integrity/validation errors before HTTP status regexes
        // so byte counts like expected=100 or actual=404 are never misread as HTTP status codes.
        cursor = failure;
        while (cursor != null) {
            final String msg = cursor.getMessage();
            if (msg != null) {
                final String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("invalid xml")) {
                    return localization.text(
                            "error.invalid-xml",
                            "The server returned an unreadable WebDAV directory listing. Verify the Server URL points to a WebDAV endpoint.");
                }
                if (lower.contains("incomplete") || lower.contains("size mismatch")) {
                    return localization.text(
                            "error.restore-incomplete",
                            "The downloaded backup was incomplete and was discarded. Check your connection and try restoring again.");
                }
                if (lower.contains("invalid remote file name") || lower.contains("remote file name is invalid")) {
                    return localization.text(
                            "error.invalid-filename", "The selected remote filename is unsafe and cannot be restored.");
                }
            }
            cursor = cursor.getCause();
        }

        // Inspect message chain for HTTP status codes reported by WebDavSyncTarget.
        final Integer statusCode = extractHttpStatus(failure);
        if (statusCode != null) {
            if (statusCode == 401 || statusCode == 403) {
                return localization.format("error.auth", statusCode);
            }
            if (statusCode == 404 || statusCode == 409) {
                return localization.format("error.path", statusCode);
            }
            if (statusCode >= 300 && statusCode <= 399) {
                return localization.format("error.redirect", statusCode);
            }
            if (statusCode == 429 || (statusCode >= 500 && statusCode <= 599)) {
                return localization.format("error.server", statusCode);
            }
            return localization.format("error.http", statusCode);
        }

        // Check for other IOException or readable-artifact failures in the chain.
        cursor = failure;
        while (cursor != null) {
            final String msg = cursor.getMessage();
            if (msg != null) {
                final String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("timed out") || lower.contains("timeout")) {
                    return localization.text(
                            "error.timeout",
                            "Connection timed out. Check your network connection or increase Timeout (seconds), then try again.");
                }
                if (lower.contains("ssl")
                        || lower.contains("tls")
                        || lower.contains("certificate")
                        || lower.contains("pkix")) {
                    return localization.text(
                            "error.tls",
                            "TLS certificate verification failed. Check the server certificate or disable 'Verify TLS certificate' only for trusted private servers.");
                }
                if (lower.contains("backup artifact is empty") || lower.contains("backup artifact is unreadable")) {
                    return localization.text(
                            "error.artifact-unreadable",
                            "The backup file could not be read. Save the project again and retry.");
                }
                if (lower.contains("invalid xml")) {
                    return localization.text(
                            "error.invalid-xml",
                            "The server returned an unreadable WebDAV directory listing. Verify the Server URL points to a WebDAV endpoint.");
                }
                if (lower.contains("incomplete stream") || lower.contains("size mismatch")) {
                    return localization.text(
                            "error.restore-incomplete",
                            "The downloaded backup was incomplete and was discarded. Check your connection and try restoring again.");
                }
                if (lower.contains("invalid remote file name")) {
                    return localization.text(
                            "error.invalid-filename", "The selected remote filename is unsafe and cannot be restored.");
                }
                if (lower.contains("interrupted")) {
                    return localization.text("error.interrupted", "The operation was interrupted. Please try again.");
                }
            }
            if (cursor instanceof IOException) {
                return localization.text(
                        "error.network",
                        "Could not reach server. Check the Server URL and network connection, then test again.");
            }
            cursor = cursor.getCause();
        }

        return localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again.");
    }

    private static Integer extractHttpStatus(final Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            final String message = cursor.getMessage();
            if (message != null && !message.isBlank()) {
                // Prefer propfind status when both mkcol and propfind are reported.
                final Matcher propfind = PROPFIND_STATUS_PATTERN.matcher(message);
                if (propfind.find()) {
                    return Integer.parseInt(propfind.group(1));
                }
                final Matcher redirect = REDIRECT_STATUS_PATTERN.matcher(message);
                if (redirect.find()) {
                    return Integer.parseInt(redirect.group(1));
                }
                final Matcher mkcol = MKCOL_STATUS_PATTERN.matcher(message);
                if (mkcol.find()) {
                    return Integer.parseInt(mkcol.group(1));
                }
                final String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("webdav") || lower.contains("status")) {
                    final Matcher generic = HTTP_STATUS_PATTERN.matcher(message);
                    if (generic.find()) {
                        return Integer.parseInt(generic.group(1));
                    }
                }
            }
            cursor = cursor.getCause();
        }
        return null;
    }
}
