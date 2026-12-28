package dev.turboism.update;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/** Fixed-origin HTTPS transport for the small channel-aware discovery response. */
public final class HttpUpdateTransport implements UpdateTransport {
    private static final String ENDPOINT_PREFIX = TurboismEndpoints.RELEASES_PREFIX;
    /** Endpoint. */
    public static final URI ENDPOINT = endpointForChannel(UpdateDiscovery.CHANNEL_STABLE);
    /** Request deadline. */
    public static final Duration REQUEST_DEADLINE = Duration.ofSeconds(15);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final String GZIP_ENCODING = "gzip";
    private static final int RESPONSE_READ_BUFFER_BYTES = 8192;
    private static final int SHARED_IO_WORKERS = 4;
    private static final int SHARED_IO_QUEUE_CAPACITY = 64;
    private static final ExecutorService SHARED_IO_EXECUTOR = RuntimeThreads.fixedLane(
            SHARED_IO_WORKERS, SHARED_IO_QUEUE_CAPACITY, RuntimeThreads.daemonThreads("turboism-update-http-io"));
    private static final ScheduledExecutorService SHARED_DEADLINE_TIMER =
            RuntimeThreads.serialTimer(RuntimeThreads.daemonThreadsWithFixedName("turboism-update-http-deadline"));

    /**
     * Resolves the fixed-origin discovery endpoint for the given channel wire name.
     *
     * @param channel the channel
     * @return the endpoint for channel
     */
    public static URI endpointForChannel(final String channel) {
        Objects.requireNonNull(channel, "channel");
        if (!UpdateDiscovery.isSupportedChannel(channel)) {
            throw new IllegalArgumentException("unsupported update channel: " + channel);
        }
        return URI.create(ENDPOINT_PREFIX + channel + ".json");
    }

    /**
     * Resolves the fixed-origin discovery endpoint for the given packaged build channel.
     *
     * @param channel the channel
     * @return the endpoint for channel
     */
    public static URI endpointForChannel(final FrameworkBuildInfo.Channel channel) {
        return endpointForChannel(InstalledBuild.channelFor(channel));
    }

    @FunctionalInterface
    interface ConnectionFactory {
        HttpURLConnection open(URI endpoint) throws IOException;
    }

    private static final ConnectionFactory DEFAULT_CONNECTION_FACTORY = endpoint -> {
        final URLConnection opened = endpoint.toURL().openConnection();
        if (!(opened instanceof HttpURLConnection http)) {
            throw new IOException("update endpoint did not create an HTTP connection");
        }
        return http;
    };

    private final URI endpoint;
    private final Duration requestDeadline;
    private final ConnectionFactory connectionFactory;

    /** Creates a transport for the installed framework's release channel. */
    public HttpUpdateTransport() {
        this(FrameworkBuildInfo.current().channel());
    }

    /**
     * Creates a transport for the specified packaged framework release channel.
     *
     * @param channel the channel
     */
    public HttpUpdateTransport(final FrameworkBuildInfo.Channel channel) {
        this(endpointForChannel(channel), REQUEST_DEADLINE, DEFAULT_CONNECTION_FACTORY);
    }

    /**
     * Creates a transport for the specified release channel wire name.
     *
     * @param channel the channel
     */
    public HttpUpdateTransport(final String channel) {
        this(endpointForChannel(channel), REQUEST_DEADLINE, DEFAULT_CONNECTION_FACTORY);
    }

    HttpUpdateTransport(final Duration requestDeadline, final ConnectionFactory connectionFactory) {
        this(ENDPOINT, requestDeadline, connectionFactory);
    }

    HttpUpdateTransport(
            final String channel, final Duration requestDeadline, final ConnectionFactory connectionFactory) {
        this(endpointForChannel(channel), requestDeadline, connectionFactory);
    }

    HttpUpdateTransport(final URI endpoint, final Duration requestDeadline, final ConnectionFactory connectionFactory) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.requestDeadline = Objects.requireNonNull(requestDeadline, "requestDeadline");
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory");
        if (requestDeadline.isZero() || requestDeadline.isNegative()) {
            throw new IllegalArgumentException("requestDeadline must be positive");
        }
    }

    /**
     * Returns the fixed HTTPS discovery endpoint queried by this transport.
     *
     * @return the endpoint
     */
    public URI endpoint() {
        return endpoint;
    }

    @Override
    public CompletionStage<Response> fetch(final Optional<String> etag) {
        Objects.requireNonNull(etag, "etag");
        return new RequestOperation(etag).start();
    }

    private final class RequestOperation {
        private final Optional<String> etag;
        private final long deadlineNanos;
        private final Object resourceLock = new Object();
        private final RequestFuture result = new RequestFuture(this);
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean finished = new AtomicBoolean();
        private final AtomicBoolean teardownScheduled = new AtomicBoolean();
        private volatile HttpURLConnection connection;
        private volatile InputStream body;
        private volatile Future<?> ioTask;
        private volatile ScheduledFuture<?> deadlineTask;

        private RequestOperation(final Optional<String> etag) {
            this.etag = etag;
            this.deadlineNanos = deadlineNanos(requestDeadline);
        }

        private CompletionStage<Response> start() {
            try {
                // ast-grep-ignore: no-self-rescheduling-timer (single-shot HTTP update request deadline timer)
                registerDeadline(SHARED_DEADLINE_TIMER.schedule(this::timeout, remainingNanos(), TimeUnit.NANOSECONDS));
                registerTask(SHARED_IO_EXECUTOR.submit(this::run));
            } catch (RejectedExecutionException failure) {
                result.completeExceptionally(failure);
                finish();
            }
            return result;
        }

        private void run() {
            try {
                final Response response = exchange();
                if (!cancelled.get()) result.complete(response);
            } catch (IOException failure) {
                if (!cancelled.get()) {
                    result.completeExceptionally(new IllegalStateException("update request failed", failure));
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (!cancelled.get() && !result.isDone()) result.completeExceptionally(failure);
            } finally {
                finish();
            }
        }

        private Response exchange() throws IOException {
            checkDeadline();
            final HttpURLConnection opened = connectionFactory.open(endpoint);
            registerConnection(opened);
            checkDeadline();

            opened.setInstanceFollowRedirects(false);
            opened.setUseCaches(false);
            final long remaining = remainingNanos();
            opened.setConnectTimeout(timeoutMillis(Math.min(CONNECT_TIMEOUT.toNanos(), remaining)));
            opened.setReadTimeout(timeoutMillis(remaining));
            opened.setRequestMethod("GET");
            opened.setRequestProperty("Accept", "application/json");
            opened.setRequestProperty("Accept-Encoding", GZIP_ENCODING);
            etag.filter(value -> !value.isBlank())
                    .ifPresent(value -> opened.setRequestProperty("If-None-Match", value));

            final int statusCode = opened.getResponseCode();
            checkDeadline();
            final long contentLength = opened.getContentLengthLong();
            if (contentLength > UpdateDiscoveryParser.MAX_BYTES) {
                throw new IOException("discovery metadata exceeds the 256 KiB limit");
            }
            final InputStream rawBody = statusCode >= 400 ? opened.getErrorStream() : opened.getInputStream();
            registerBody(rawBody);
            final String contentEncoding = opened.getHeaderField("Content-Encoding");
            final InputStream responseBody = rawBody != null && GZIP_ENCODING.equalsIgnoreCase(contentEncoding)
                    ? new GZIPInputStream(rawBody)
                    : rawBody;
            if (responseBody != rawBody) {
                registerBody(responseBody);
            }
            return new Response(
                    statusCode, readBounded(responseBody), Optional.ofNullable(opened.getHeaderField("ETag")));
        }

        private byte[] readBounded(final InputStream input) throws IOException {
            if (input == null) return new byte[0];
            final ByteArrayOutputStream result = new ByteArrayOutputStream();
            final byte[] buffer = new byte[RESPONSE_READ_BUFFER_BYTES];
            int size = 0;
            for (int read; ; ) {
                checkDeadline();
                try {
                    read = input.read(buffer);
                } catch (RuntimeException failure) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("update request was interrupted", failure);
                    }
                    throw failure;
                }
                if (read == -1) break;
                if (read == 0) continue;
                if (read > UpdateDiscoveryParser.MAX_BYTES - size) {
                    throw new IOException("discovery metadata exceeds the 256 KiB limit");
                }
                result.write(buffer, 0, read);
                size += read;
            }
            checkDeadline();
            return result.toByteArray();
        }

        private void checkDeadline() throws IOException {
            if (cancelled.get()) throw new CancellationException("update request was cancelled");
            if (remainingNanos() <= 0) throw new DeadlineExceededException();
        }

        private long remainingNanos() {
            return deadlineNanos - System.nanoTime();
        }

        private void timeout() {
            if (result.isDone() || finished.get()) return;
            if (!cancelled.compareAndSet(false, true)) return;
            cancelTasks();
            result.completeExceptionally(new DeadlineExceededException());
            finish();
        }

        private void cancelFromCaller() {
            if (!cancelled.compareAndSet(false, true)) return;
            cancelTasks();
            finish();
        }

        private void registerConnection(final HttpURLConnection candidate) {
            Objects.requireNonNull(candidate, "connectionFactory result");
            boolean closeImmediately;
            synchronized (resourceLock) {
                closeImmediately = cancelled.get() || finished.get();
                if (!closeImmediately) connection = candidate;
            }
            if (closeImmediately) disconnect(candidate);
        }

        private void registerBody(final InputStream candidate) {
            if (candidate == null) return;
            boolean closeImmediately;
            synchronized (resourceLock) {
                closeImmediately = cancelled.get() || finished.get();
                if (!closeImmediately) body = candidate;
            }
            if (closeImmediately) close(candidate);
        }

        private void registerTask(final Future<?> candidate) {
            boolean cancelImmediately;
            synchronized (resourceLock) {
                cancelImmediately = cancelled.get() || finished.get();
                if (!cancelImmediately) ioTask = candidate;
            }
            if (cancelImmediately) candidate.cancel(true);
        }

        private void registerDeadline(final ScheduledFuture<?> candidate) {
            boolean cancelImmediately;
            synchronized (resourceLock) {
                cancelImmediately = cancelled.get() || finished.get();
                if (!cancelImmediately) deadlineTask = candidate;
            }
            if (cancelImmediately) candidate.cancel(false);
        }

        private void cancelTasks() {
            final Future<?> task;
            final ScheduledFuture<?> deadline;
            synchronized (resourceLock) {
                task = ioTask;
                deadline = deadlineTask;
                ioTask = null;
                deadlineTask = null;
            }
            if (task != null) task.cancel(true);
            if (deadline != null) deadline.cancel(false);
        }

        private void closeResources() {
            final InputStream registeredBody;
            final HttpURLConnection registeredConnection;
            synchronized (resourceLock) {
                registeredBody = body;
                registeredConnection = connection;
                body = null;
                connection = null;
            }
            disconnect(registeredConnection);
            close(registeredBody);
        }

        private void finish() {
            if (!finished.compareAndSet(false, true)) return;
            scheduleTeardown();
        }

        private void scheduleTeardown() {
            if (!teardownScheduled.compareAndSet(false, true)) return;
            SHARED_IO_EXECUTOR.execute(this::teardown);
        }

        private void teardown() {
            final ScheduledFuture<?> deadline;
            synchronized (resourceLock) {
                deadline = deadlineTask;
                deadlineTask = null;
            }
            if (deadline != null) deadline.cancel(false);
            closeResources();
        }
    }

    private final class RequestFuture extends CompletableFuture<Response> {
        private final RequestOperation operation;

        private RequestFuture(final RequestOperation operation) {
            this.operation = operation;
        }

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            final boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled) operation.cancelFromCaller();
            return cancelled;
        }
    }

    private static long deadlineNanos(final Duration duration) {
        final long durationNanos;
        try {
            durationNanos = duration.toNanos();
        } catch (ArithmeticException tooLarge) {
            return Long.MAX_VALUE;
        }
        final long now = System.nanoTime();
        if (durationNanos >= 0 && now > Long.MAX_VALUE - durationNanos) return Long.MAX_VALUE;
        return now + durationNanos;
    }

    private static int timeoutMillis(final long nanos) {
        final long millis = TimeUnit.NANOSECONDS.toMillis(Math.max(1L, nanos));
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, millis));
    }

    private static void close(final InputStream input) {
        if (input == null) return;
        try {
            input.close();
        } catch (IOException | RuntimeException ignored) {
            // The connection is also disconnected below; cleanup must remain non-blocking.
        }
    }

    private static void disconnect(final HttpURLConnection connection) {
        if (connection == null) return;
        try {
            connection.disconnect();
        } catch (RuntimeException ignored) {
            // Cancellation and timeout are best-effort resource cleanup paths.
        }
    }

    private static final class DeadlineExceededException extends IOException {
        private DeadlineExceededException() {
            super("update request exceeded its absolute deadline");
        }
    }
}
