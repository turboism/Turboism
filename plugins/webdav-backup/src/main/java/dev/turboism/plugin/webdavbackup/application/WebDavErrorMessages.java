package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;

/**
 * Maps {@link dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget} failures into plain-language
 * localized messages with recovery steps. Never surfaces raw exception messages, internal file
 * paths, or credentials.
 */
public final class WebDavErrorMessages {

    private static final int MAX_CAUSE_DEPTH = 16;

    private static final Pattern PROPFIND_STATUS = Pattern.compile("\\bpropfind=(\\d{3})\\b");
    private static final Pattern MKCOL_STATUS = Pattern.compile("\\bwebdav mkcol failed: (\\d{3})\\b");
    private static final Pattern PUT_STATUS = Pattern.compile("\\bwebdav put (?:failed:|status) (\\d{3})\\b");
    private static final Pattern DELETE_STATUS = Pattern.compile("\\bwebdav delete failed: (\\d{3})\\b");
    private static final Pattern REDIRECT_STATUS = Pattern.compile("\\bredirected \\(status=(\\d{3})\\b");

    private WebDavErrorMessages() {}

    /**
     * Returns a localized, plain-language recovery message for {@code failure}.
     *
     * @param localization the plugin message catalog
     * @param failure the failure thrown by WebDAV probing or uploading
     * @return plain-language message with recovery guidance
     */
    public static String describe(final PluginLocalization localization, final Throwable failure) {
        Objects.requireNonNull(localization, "localization");
        return localization.text(messageKey(failure));
    }

    /** Classifies {@code failure} into one of the localized {@code error.*} keys. */
    public static String messageKey(final Throwable failure) {
        if (failure == null) {
            return "error.unknown";
        }
        int statusCode = -1;
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth++ < MAX_CAUSE_DEPTH) {
            if (isTlsFailure(current)) {
                return "error.tls";
            }
            if (isTimeoutFailure(current)) {
                return "error.timeout";
            }
            if (isUnreachableFailure(current)) {
                return "error.unreachable";
            }
            if (statusCode < 0) {
                statusCode = extractHttpStatus(current.getMessage());
            }
            current = current.getCause();
        }
        return keyForStatus(statusCode);
    }

    private static boolean isTlsFailure(final Throwable failure) {
        return failure instanceof SSLException
                || failure instanceof CertificateException
                || failure instanceof CertPathValidatorException;
    }

    private static boolean isTimeoutFailure(final Throwable failure) {
        return failure instanceof HttpTimeoutException || failure instanceof SocketTimeoutException;
    }

    private static boolean isUnreachableFailure(final Throwable failure) {
        return failure instanceof UnknownHostException
                || failure instanceof UnresolvedAddressException
                || failure instanceof ConnectException
                || failure instanceof NoRouteToHostException;
    }

    private static int extractHttpStatus(final String message) {
        if (message == null || message.isBlank()) {
            return -1;
        }
        final int propfind = matchStatus(PROPFIND_STATUS, message);
        if (propfind > 0) {
            return propfind;
        }
        final int mkcol = matchStatus(MKCOL_STATUS, message);
        if (mkcol > 0) {
            return mkcol;
        }
        final int put = matchStatus(PUT_STATUS, message);
        if (put > 0) {
            return put;
        }
        final int delete = matchStatus(DELETE_STATUS, message);
        if (delete > 0) {
            return delete;
        }
        return matchStatus(REDIRECT_STATUS, message);
    }

    private static int matchStatus(final Pattern pattern, final String message) {
        final Matcher matcher = pattern.matcher(message);
        if (!matcher.find()) {
            return -1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String keyForStatus(final int status) {
        if (status == 401) {
            return "error.auth.unauthorized";
        }
        if (status == 403) {
            return "error.auth.forbidden";
        }
        if (status == 404 || status == 409) {
            return "error.path-not-found";
        }
        if (status >= 300 && status <= 399) {
            return "error.redirect";
        }
        if ((status >= 500 && status <= 599) || status == 429) {
            return "error.server-error";
        }
        return "error.unknown";
    }
}
