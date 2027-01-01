package dev.turboism.update;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.delivery.http.HttpBoundedBodies;
import dev.turboism.delivery.http.HttpCancelableExchange;
import dev.turboism.delivery.http.HttpConnectionFactory;
import dev.turboism.delivery.http.HttpSecurityDefaults;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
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

    private final URI endpoint;
    private final Duration requestDeadline;
    private final HttpConnectionFactory connectionFactory;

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
        this(endpointForChannel(channel), REQUEST_DEADLINE, HttpConnectionFactory.defaultFactory());
    }

    /**
     * Creates a transport for the specified release channel wire name.
     *
     * @param channel the channel
     */
    public HttpUpdateTransport(final String channel) {
        this(endpointForChannel(channel), REQUEST_DEADLINE, HttpConnectionFactory.defaultFactory());
    }

    HttpUpdateTransport(final Duration requestDeadline, final HttpConnectionFactory connectionFactory) {
        this(ENDPOINT, requestDeadline, connectionFactory);
    }

    HttpUpdateTransport(
            final String channel, final Duration requestDeadline, final HttpConnectionFactory connectionFactory) {
        this(endpointForChannel(channel), requestDeadline, connectionFactory);
    }

    HttpUpdateTransport(
            final URI endpoint, final Duration requestDeadline, final HttpConnectionFactory connectionFactory) {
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
        return HttpCancelableExchange.start(
                SHARED_IO_EXECUTOR,
                SHARED_DEADLINE_TIMER,
                requestDeadline,
                "update request failed",
                context -> exchange(context, etag));
    }

    private Response exchange(final HttpCancelableExchange.Context context, final Optional<String> etag)
            throws IOException {
        context.checkDeadline();
        final HttpURLConnection opened = connectionFactory.open(endpoint);
        context.registerConnection(opened);
        context.checkDeadline();

        HttpSecurityDefaults.configureWithDeadline(opened, "GET", CONNECT_TIMEOUT, context.deadlineNanos());
        opened.setRequestProperty("Accept", "application/json");
        opened.setRequestProperty("Accept-Encoding", GZIP_ENCODING);
        etag.filter(value -> !value.isBlank())
                .ifPresent(value -> opened.setRequestProperty("If-None-Match", value));

        final int statusCode = opened.getResponseCode();
        context.checkDeadline();
        final long contentLength = opened.getContentLengthLong();
        if (contentLength > UpdateDiscoveryParser.MAX_BYTES) {
            throw new IOException("discovery metadata exceeds the 256 KiB limit");
        }
        final InputStream rawBody = statusCode >= 400 ? opened.getErrorStream() : opened.getInputStream();
        context.registerBody(rawBody);
        final String contentEncoding = opened.getHeaderField("Content-Encoding");
        final InputStream responseBody = rawBody != null && GZIP_ENCODING.equalsIgnoreCase(contentEncoding)
                ? new GZIPInputStream(rawBody)
                : rawBody;
        if (responseBody != rawBody) {
            context.registerBody(responseBody);
        }
        final byte[] bytes = HttpBoundedBodies.readBounded(
                responseBody,
                UpdateDiscoveryParser.MAX_BYTES,
                HttpBoundedBodies.DEFAULT_BUFFER_BYTES,
                context::checkDeadline,
                "discovery metadata exceeds the 256 KiB limit",
                "update request was interrupted");
        return new Response(statusCode, bytes, Optional.ofNullable(opened.getHeaderField("ETag")));
    }
}
