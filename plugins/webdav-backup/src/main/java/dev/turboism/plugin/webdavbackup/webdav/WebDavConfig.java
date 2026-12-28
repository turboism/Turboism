package dev.turboism.plugin.webdavbackup.webdav;

import java.net.URI;
import java.util.Objects;

/**
 * Immutable WebDAV endpoint configuration. The password is never rendered by
 * {@link #toString()} (redacted) and never written to logs by the client.
 *
 * <p>{@code verifyTls=false} disables server certificate validation; it exists
 * for private self-signed NAS endpoints and should stay {@code true} by
 * default.</p>
 *
 * @param enabled whether enabled is enabled
 * @param url the url
 * @param username the username
 * @param password the password
 * @param remotePath the remote path
 * @param verifyTls whether verify tls is enabled
 * @param retryMax the retry max
 * @param retryBaseDelayMs the retry base delay ms
 * @param timeoutSeconds the timeout seconds
 * @param remoteTrigger the remote trigger
 */
public record WebDavConfig(
        boolean enabled,
        URI url,
        String username,
        String password,
        String remotePath,
        boolean verifyTls,
        int retryMax,
        long retryBaseDelayMs,
        int timeoutSeconds,
        RemoteTrigger remoteTrigger) {

    /** How the remote backup is triggered. */
    public enum RemoteTrigger {
        /** Local save triggers the temp-file upload flow (default). */
        SAVE_TRIGGERED,
        /** The host's own auto-backup artifacts are scanned and uploaded. */
        AUTO_BACKUP_SYNC
    }

    /**
     * Convenience constructor: {@link RemoteTrigger#SAVE_TRIGGERED} default.
     *
     * @param enabled whether enabled is enabled
     * @param url the url
     * @param username the username
     * @param password the password
     * @param remotePath the remote path
     * @param verifyTls whether verify tls is enabled
     * @param retryMax the retry max
     * @param retryBaseDelayMs the retry base delay ms
     * @param timeoutSeconds the timeout seconds
     */
    public WebDavConfig(
            final boolean enabled,
            final URI url,
            final String username,
            final String password,
            final String remotePath,
            final boolean verifyTls,
            final int retryMax,
            final long retryBaseDelayMs,
            final int timeoutSeconds) {
        this(
                enabled,
                url,
                username,
                password,
                remotePath,
                verifyTls,
                retryMax,
                retryBaseDelayMs,
                timeoutSeconds,
                RemoteTrigger.SAVE_TRIGGERED);
    }

    /**
     * Creates a new {@code WebDavConfig} instance.
     *
     * @param enabled whether enabled is enabled
     * @param url the url
     * @param username the username
     * @param password the password
     * @param remotePath the remote path
     * @param verifyTls whether verify tls is enabled
     * @param retryMax the retry max
     * @param retryBaseDelayMs the retry base delay ms
     * @param timeoutSeconds the timeout seconds
     * @param remoteTrigger the remote trigger
     */
    public WebDavConfig {
        Objects.requireNonNull(url, "url");
        remoteTrigger = Objects.requireNonNull(remoteTrigger, "remoteTrigger");
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("url must use http or https");
        }
        if (url.getUserInfo() != null) {
            throw new IllegalArgumentException("url must not embed userinfo");
        }
        if (retryMax < 0 || retryMax > 10) {
            throw new IllegalArgumentException("retryMax must be within [0,10]");
        }
        if (retryBaseDelayMs < 0 || retryBaseDelayMs > 60_000) {
            throw new IllegalArgumentException("retryBaseDelayMs must be within [0,60000]");
        }
        if (timeoutSeconds < 1 || timeoutSeconds > 300) {
            throw new IllegalArgumentException("timeoutSeconds must be within [1,300]");
        }
        String normalizedPath = normalizePath(remotePath == null ? "" : remotePath);
        remotePath = normalizedPath;
    }

    /**
     * Normalizes a remote collection path: single leading slash, no trailing
     * slash (the empty root becomes "/"), collapsed dot segments, and no
     * parent-escape segments.
     *
     * @param raw the raw
     * @return the normalize path
     */
    public static String normalizePath(final String raw) {
        String value = Objects.requireNonNull(raw, "raw").replace('\\', '/');
        String[] segments = value.split("/");
        java.util.ArrayDeque<String> stack = new java.util.ArrayDeque<>();
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (stack.isEmpty()) {
                    throw new IllegalArgumentException("remotePath must not escape the collection root");
                }
                stack.removeLast();
                continue;
            }
            stack.addLast(segment);
        }
        String joined = String.join("/", stack);
        return joined.isEmpty() ? "/" : "/" + joined;
    }

    @Override
    public String toString() {
        return "WebDavConfig[enabled=" + enabled + ", url=" + url
                + ", username=" + username + ", password=<redacted>"
                + ", remotePath=" + remotePath + ", verifyTls=" + verifyTls
                + ", retryMax=" + retryMax + ", retryBaseDelayMs=" + retryBaseDelayMs
                + ", timeoutSeconds=" + timeoutSeconds + "]";
    }
}
