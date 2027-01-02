package dev.turboism.delivery.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.time.Duration;
import java.util.Objects;

/**
 * Shared safe default configuration and cleanup helpers for {@link HttpURLConnection}.
 *
 * <p>Always disables implicit JDK redirect following ({@code setInstanceFollowRedirects(false)})
 * and response caching ({@code setUseCaches(false)}) so every delivery client enforces explicit
 * host/protocol policy.</p>
 */
public final class HttpSecurityDefaults {

    private HttpSecurityDefaults() {}

    /**
     * Applies safe defaults, HTTP method, and explicit connect/read millisecond timeouts.
     *
     * @param connection HTTP connection to configure
     * @param method HTTP request method (for example {@code "GET"} or {@code "POST"})
     * @param connectTimeoutMs connect timeout in milliseconds
     * @param readTimeoutMs read timeout in milliseconds
     * @throws IOException if {@link HttpURLConnection#setRequestMethod(String)} fails
     */
    public static void configure(
            final HttpURLConnection connection,
            final String method,
            final int connectTimeoutMs,
            final int readTimeoutMs)
            throws IOException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(method, "method");
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(connectTimeoutMs);
        connection.setReadTimeout(readTimeoutMs);
        connection.setRequestMethod(method);
    }

    /**
     * Applies safe defaults, HTTP method, and connect/read timeouts derived from {@code deadlineNanos}.
     *
     * @param connection HTTP connection to configure
     * @param method HTTP request method
     * @param connectCap maximum connect timeout duration
     * @param deadlineNanos absolute monotonic deadline in nanoseconds
     * @throws IOException if {@link HttpURLConnection#setRequestMethod(String)} fails
     */
    public static void configureWithDeadline(
            final HttpURLConnection connection,
            final String method,
            final Duration connectCap,
            final long deadlineNanos)
            throws IOException {
        final long remaining = HttpDeadlines.remainingNanos(deadlineNanos);
        configure(
                connection,
                method,
                HttpDeadlines.boundedTimeoutMillis(connectCap, remaining),
                HttpDeadlines.timeoutMillis(remaining));
    }

    /**
     * Applies safe defaults, HTTP method, and bounded connect/read timeouts with an explicit idle read cap.
     *
     * @param connection HTTP connection to configure
     * @param method HTTP request method
     * @param connectCap maximum connect timeout duration
     * @param readIdleCap maximum per-read idle timeout duration
     * @param deadlineNanos absolute monotonic deadline in nanoseconds
     * @throws IOException if {@link HttpURLConnection#setRequestMethod(String)} fails
     */
    public static void configureWithIdleReadCap(
            final HttpURLConnection connection,
            final String method,
            final Duration connectCap,
            final Duration readIdleCap,
            final long deadlineNanos)
            throws IOException {
        final long remaining = HttpDeadlines.remainingNanos(deadlineNanos);
        configure(
                connection,
                method,
                HttpDeadlines.boundedTimeoutMillis(connectCap, remaining),
                HttpDeadlines.boundedTimeoutMillis(readIdleCap, remaining));
    }

    /**
     * Rejects any response carrying a non-identity {@code Content-Encoding} header.
     *
     * @param connection HTTP connection whose response headers have been received
     * @throws IOException if {@code Content-Encoding} is present and not {@code identity}
     */
    public static void rejectCompressedContentEncoding(final HttpURLConnection connection) throws IOException {
        Objects.requireNonNull(connection, "connection");
        final String encoding = connection.getHeaderField("Content-Encoding");
        if (encoding != null && !encoding.isBlank() && !"identity".equalsIgnoreCase(encoding.trim())) {
            throw new IOException("unexpected Content-Encoding header: " + encoding);
        }
    }

    /**
     * Disconnects {@code connection} without propagating runtime cleanup failures.
     *
     * @param connection nullable HTTP connection
     */
    public static void disconnectQuietly(final HttpURLConnection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.disconnect();
        } catch (RuntimeException ignored) {
            // Best-effort connection cleanup.
        }
    }

    /**
     * Closes {@code stream} without propagating I/O or runtime cleanup failures.
     *
     * @param stream nullable input stream
     */
    public static void closeQuietly(final InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException | RuntimeException ignored) {
            // Best-effort stream cleanup.
        }
    }
}
