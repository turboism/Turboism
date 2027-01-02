package dev.turboism.update.download;

import dev.turboism.delivery.http.HttpSecurityDefaults;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared HTTP range transfer constants, transient failure classification, ETag validation, and
 * active-transfer teardown tracking for framework update downloads.
 */
public final class RangeTransferSupport {
    /** Connect timeout in milliseconds for framework download HTTP requests. */
    public static final int CONNECT_TIMEOUT_MS = 5000;

    /** Read timeout in milliseconds for framework download HTTP requests. */
    public static final int READ_TIMEOUT_MS = 5000;

    /** Per-request deadline in seconds for framework download HTTP requests. */
    public static final int REQUEST_DEADLINE_SECONDS = 30;

    /** Streaming buffer size in bytes. */
    public static final int STREAM_BUFFER_BYTES = 32768;

    /** Maximum number of transient retries per request. */
    public static final int MAX_TRANSIENT_RETRIES = 2;

    /** Maximum number of fetch attempts sharing retry and restart budgets. */
    public static final int MAX_FETCH_ATTEMPTS = 4;

    /** Maximum number of full-resource restarts when resumable continuation is refused. */
    public static final int MAX_RESOURCE_RESTARTS = 1;

    /** Base exponential backoff delay in milliseconds. */
    public static final long BASE_RETRY_BACKOFF_MILLIS = 100L;

    /** Maximum clamped retry delay in milliseconds. */
    public static final long MAX_RETRY_DELAY_MILLIS = 2000L;

    /** Grace period added when awaiting a scheduled retry timer. */
    public static final long RETRY_WAIT_GRACE_MILLIS = 250L;

    /** HTTP 200 OK status code. */
    public static final int HTTP_OK = 200;

    /** HTTP 206 Partial Content status code. */
    public static final int HTTP_PARTIAL_CONTENT = 206;

    /** HTTP 416 Range Not Satisfiable status code. */
    public static final int HTTP_RANGE_NOT_SATISFIABLE = 416;

    private static final long MILLIS_PER_SECOND = 1000L;
    private static final int MAX_ETAG_LENGTH = 512;
    private static final Pattern STRONG_ETAG_PATTERN = Pattern.compile("\"[\\x21\\x23-\\x7E]*\"");
    private static final int HTTP_REQUEST_TIMEOUT = 408;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;
    private static final int HTTP_BAD_GATEWAY = 502;
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;
    private static final int HTTP_GATEWAY_TIMEOUT = 504;
    private static final Set<Integer> TRANSIENT_HTTP_STATUSES = Set.of(
            HTTP_REQUEST_TIMEOUT,
            HTTP_TOO_MANY_REQUESTS,
            HTTP_INTERNAL_SERVER_ERROR,
            HTTP_BAD_GATEWAY,
            HTTP_SERVICE_UNAVAILABLE,
            HTTP_GATEWAY_TIMEOUT);

    private RangeTransferSupport() {}

    /** Retryable HTTP or transport failure with an optional server-requested delay. */
    public static final class TransientFailure extends IOException {
        /** Suggested retry delay in milliseconds. */
        private final long delayMillis;

        /**
         * Creates a transient failure.
         *
         * @param message diagnostic message
         * @param delayMillis suggested retry delay in milliseconds
         */
        public TransientFailure(final String message, final long delayMillis) {
            super(message);
            this.delayMillis = delayMillis;
        }

        /**
         * Returns the suggested retry delay in milliseconds.
         *
         * @return delay in milliseconds
         */
        public long delayMillis() {
            return delayMillis;
        }
    }

    /** Tracks a single in-flight HTTP connection and optional response body stream. */
    public static final class ActiveTransfer {
        private final HttpURLConnection connection;
        private volatile InputStream responseBody;

        private ActiveTransfer(final HttpURLConnection connection) {
            this.connection = Objects.requireNonNull(connection, "connection");
        }
    }

    /** Thread-safe registry of active HTTP transfers for coordinated cancellation teardown. */
    public static final class ActiveTransferRegistry {
        private final Object lock;
        private final Set<ActiveTransfer> activeTransfers = Collections.newSetFromMap(new IdentityHashMap<>());

        /**
         * Creates a registry synchronized on {@code lock}.
         *
         * @param lock shared control lock
         */
        public ActiveTransferRegistry(final Object lock) {
            this.lock = Objects.requireNonNull(lock, "lock");
        }

        /**
         * Registers an opened connection unless already cancelled.
         *
         * @param opened opened HTTP connection
         * @param cancelled whether the owning operation is cancelled
         * @param onCancelled callback invoked (typically throwing) if cancelled
         * @return registered transfer handle
         */
        public ActiveTransfer register(
                final HttpURLConnection opened, final boolean cancelled, final Runnable onCancelled) {
            final ActiveTransfer transfer = new ActiveTransfer(opened);
            synchronized (lock) {
                if (cancelled) {
                    HttpSecurityDefaults.disconnectQuietly(opened);
                    onCancelled.run();
                }
                activeTransfers.add(transfer);
            }
            return transfer;
        }

        /**
         * Attaches the opened response stream to {@code transfer} unless already cancelled.
         *
         * @param transfer transfer handle
         * @param input opened response input stream
         * @param cancelled whether the owning operation is cancelled
         * @param onCancelled callback invoked (typically throwing) if cancelled
         */
        public void attachResponseBody(
                final ActiveTransfer transfer,
                final InputStream input,
                final boolean cancelled,
                final Runnable onCancelled) {
            synchronized (lock) {
                if (cancelled) {
                    HttpSecurityDefaults.closeQuietly(input);
                    onCancelled.run();
                }
                transfer.responseBody = input;
            }
        }

        /**
         * Releases active tracking without closing a drained keep-alive socket.
         *
         * @param transfer transfer handle
         */
        public void detach(final ActiveTransfer transfer) {
            synchronized (lock) {
                activeTransfers.remove(transfer);
            }
        }

        /**
         * Disconnects and closes a single transfer.
         *
         * @param transfer transfer handle
         */
        public void close(final ActiveTransfer transfer) {
            final InputStream input;
            synchronized (lock) {
                activeTransfers.remove(transfer);
                input = transfer.responseBody;
                transfer.responseBody = null;
            }
            HttpSecurityDefaults.disconnectQuietly(transfer.connection);
            HttpSecurityDefaults.closeQuietly(input);
        }

        /** Disconnects and closes all currently tracked transfers. */
        public void closeAll() {
            final List<ActiveTransfer> snapshot;
            synchronized (lock) {
                snapshot = List.copyOf(activeTransfers);
                activeTransfers.clear();
            }
            for (final ActiveTransfer transfer : snapshot) {
                HttpSecurityDefaults.disconnectQuietly(transfer.connection);
                final InputStream input = transfer.responseBody;
                transfer.responseBody = null;
                HttpSecurityDefaults.closeQuietly(input);
            }
        }
    }

    /**
     * Returns whether {@code status} is a retryable transient HTTP status code.
     *
     * @param status HTTP status code
     * @return {@code true} if retryable
     */
    public static boolean isTransientStatus(final int status) {
        return TRANSIENT_HTTP_STATUSES.contains(status);
    }

    /**
     * Wraps retryable socket/timeout/EOF transport errors as {@link TransientFailure}.
     *
     * @param failure original I/O failure
     * @return wrapped {@link TransientFailure} or the original failure
     */
    public static IOException transientNetwork(final IOException failure) {
        if (failure instanceof SocketException
                || failure instanceof SocketTimeoutException
                || failure instanceof EOFException) {
            return new TransientFailure("Temporary network failure", 0);
        }
        return failure;
    }

    /**
     * Parses an HTTP {@code Retry-After} header (delta-seconds or RFC-1123 HTTP-date) clamped to
     * {@link #MAX_RETRY_DELAY_MILLIS}.
     *
     * @param header raw {@code Retry-After} header value
     * @return clamped delay in milliseconds, or {@code 0} if absent or invalid
     */
    public static long retryAfter(final String header) {
        if (header == null) {
            return 0L;
        }
        try {
            return Math.min(
                    MAX_RETRY_DELAY_MILLIS,
                    Math.max(0L, Math.multiplyExact(Long.parseLong(header), MILLIS_PER_SECOND)));
        } catch (NumberFormatException | ArithmeticException ignored) {
            try {
                final Instant date = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant();
                return Math.min(
                        MAX_RETRY_DELAY_MILLIS,
                        Math.max(0L, Duration.between(Instant.now(), date).toMillis()));
            } catch (DateTimeException failure) {
                return 0L;
            }
        }
    }

    /**
     * Validates that {@code etag} is a bounded, strong (non-weak) HTTP ETag value.
     *
     * @param etag candidate ETag header value
     * @return {@code true} when {@code etag} is a valid strong ETag
     */
    public static boolean isStrongEtag(final String etag) {
        return etag != null
                && etag.length() <= MAX_ETAG_LENGTH
                && STRONG_ETAG_PATTERN.matcher(etag).matches();
    }
}
