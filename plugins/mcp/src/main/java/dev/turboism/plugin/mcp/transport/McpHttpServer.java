package dev.turboism.plugin.mcp.transport;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.plugin.mcp.support.McpServerDefaults;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Loopback-only Streamable HTTP transport for the embedded MCP server. */
public final class McpHttpServer implements AutoCloseable {

    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final Set<String> ACCEPTED_PROTOCOL_VERSIONS = McpProtocol.SUPPORTED_VERSIONS;
    private static final List<String> PREFERRED_PROTOCOL_VERSIONS =
            List.of(McpProtocol.VERSION, "2025-06-18", "2025-03-26");
    /** Cross-package constant or field for default port. */
    public static final int DEFAULT_PORT = 43123;
    /** Cross-package constant or field for min port. */
    public static final int MIN_PORT = 0;
    /** Cross-package constant or field for max port. */
    public static final int MAX_PORT = 65535;

    static final String PORT_PROPERTY = "turboism.mcp.port";
    static final String REQUESTS_PER_MINUTE_PROPERTY = "turboism.mcp.requestsPerMinute";
    static final String REQUIRE_AUTH_FOR_READ_PROPERTY = "turboism.mcp.requireAuthForRead";
    static final String SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY = "turboism.mcp.sessionIdleTimeoutMinutes";
    static final String AUTO_PORT_FALLBACK_PROPERTY = "turboism.mcp.autoPortFallback";
    static final String MAX_PORT_PROBE_COUNT_PROPERTY = "turboism.mcp.maxPortProbeCount";
    /**
     * Request threads. All requests share this pool, so one thread stays reserved for
     * lifecycle and read requests while {@link #HOST_WORK_SLOTS} threads may wait on a
     * stalled host write.
     */
    private static final int HTTP_THREADS = 4;

    private static final int HOST_WORK_SLOTS = HTTP_THREADS - 1;

    /** Maximum concurrent long-polling job-await requests offloaded from {@link #HTTP_THREADS}. */
    static final int MAX_AWAIT_REQUESTS = 16;

    /** Short grace wait before returning 503 so normal concurrent bursts succeed. */
    private static final long HOST_WORK_ACQUIRE_TIMEOUT_MILLIS = 1500L;

    /** Methods whose transport thread waits on host execution unconditionally. */
    private static final String METHOD_TOOLS_CALL = "tools/call";

    private static final String READ_ONLY_HEADER = McpProtocolConstants.READ_ONLY_HEADER;
    private static final int FORBIDDEN_STATUS = 403;

    private static final String METHOD_RESOURCES_READ = "resources/read";
    private static final Set<String> READ_AND_DISCOVERY_METHODS = Set.of(
            METHOD_TOOLS_CALL,
            METHOD_RESOURCES_READ,
            "resources/list",
            "resources/templates/list",
            "resources/subscribe",
            "resources/unsubscribe",
            "tools/list",
            "prompts/list",
            "prompts/get");
    private static final String METHOD_CANCELLED = "notifications/cancelled";
    private static final String METHOD_GET = "GET";
    private static final String METHOD_POST = "POST";
    private static final String METHOD_DELETE = "DELETE";
    private static final String ALLOW_HEADER = "Allow";
    /** Methods this streamable-HTTP endpoint serves. */
    private static final String ALLOWED_METHODS = METHOD_GET + ", " + METHOD_POST + ", " + METHOD_DELETE;

    /** Cross-package constant or field for default requests per minute. */
    public static final int DEFAULT_REQUESTS_PER_MINUTE = 2400;
    /** Cross-package constant or field for min requests per minute. */
    public static final int MIN_REQUESTS_PER_MINUTE = 10;
    /** Cross-package constant or field for max requests per minute. */
    public static final int MAX_REQUESTS_PER_MINUTE = 12000;
    /** Cross-package constant or field for default session idle timeout minutes. */
    public static final int DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES = 30;
    /** Cross-package constant or field for min session idle timeout minutes. */
    public static final int MIN_SESSION_IDLE_TIMEOUT_MINUTES = 1;
    /** Cross-package constant or field for max session idle timeout minutes. */
    public static final int MAX_SESSION_IDLE_TIMEOUT_MINUTES = 240;
    /** Cross-package constant or field for default require auth for read. */
    public static final boolean DEFAULT_REQUIRE_AUTH_FOR_READ = false;
    /** Cross-package constant or field for default auto port fallback. */
    public static final boolean DEFAULT_AUTO_PORT_FALLBACK = McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK;
    /** Cross-package constant or field for default max port probe count. */
    public static final int DEFAULT_MAX_PORT_PROBE_COUNT = McpServerDefaults.DEFAULT_MAX_PORT_PROBE_COUNT;
    /** Cross-package constant or field for min max port probe count. */
    public static final int MIN_MAX_PORT_PROBE_COUNT = McpServerDefaults.MIN_MAX_PORT_PROBE_COUNT;
    /** Cross-package constant or field for max max port probe count. */
    public static final int MAX_MAX_PORT_PROBE_COUNT = McpServerDefaults.MAX_MAX_PORT_PROBE_COUNT;

    private static final long ACTIVITY_TOUCH_INTERVAL_NANOS = 1_000_000_000L;

    private static final long RATE_LIMIT_WINDOW_NANOS = 60_000_000_000L;
    private static final long RATE_LIMIT_WINDOW_SECONDS = RATE_LIMIT_WINDOW_NANOS / 1_000_000_000L;
    /** Lower bound for the advertised wait, so a client never retries inside the same window. */
    private static final long MINIMUM_RETRY_AFTER_SECONDS = 1L;

    private static final String RETRY_AFTER_HEADER = "Retry-After";

    /** A client that connects before the warm-up finishes waits at most this long per request. */
    private static final long GRAPH_READY_TIMEOUT_SECONDS = 30L;

    private final HttpServer server;
    private final ExecutorService executor;
    private final ExecutorService sseExecutor;
    private final ExecutorService awaitExecutor;
    private final PluginLogger logger;
    /**
     * Tool surface, installed by {@link #installGraph} on a warm-up thread after the server is
     * already bound and published. Building it (domains + combined catalog + protocol) is the
     * single largest cost of this plugin's enable, and nothing before the first MCP request needs
     * it, so it stays off the plugin lifecycle path.
     */
    private volatile McpProtocol protocol;

    private volatile McpToolDispatcher tools;
    private final java.util.concurrent.CountDownLatch graphReady = new java.util.concurrent.CountDownLatch(1);
    private volatile String graphFailure = "";
    private final AtomicReference<McpAccessToken> accessToken;
    private final Path stateDir;
    private final Path connectionFile;
    private final Path bridgeFile;
    private final URI endpoint;
    private final String instanceId;
    private final long pid;
    private final String processStartInstant;
    private final int preferredPort;
    private final boolean portFallback;
    private final String startedAt;
    private final Object metadataLock = new Object();
    private volatile McpInstanceRegistry.ActiveDocument activeDocument;
    private volatile String lastActiveAt;
    private volatile long lastActivityWriteNanos;
    private final Optional<McpStdioLaunch> stdioLaunch;
    private final WindowRateLimiter rateLimiter;
    private volatile boolean requireAuthForRead;
    private volatile Duration sessionIdleTimeout;
    private volatile McpSessionRegistry sessions;
    private volatile McpConnectionHistory history;
    private volatile McpEventBroker eventBroker;
    private final McpHostWorkLane hostWork;
    private final McpHostWorkLane awaitLane;
    /**
     * Session-scoped state released when a session closes or idles out. Every stateful domain
     * registers one callback here, so a new session starts with the full retention budget and a
     * client that never sends {@code DELETE} cannot exhaust it.
     */
    private volatile List<Consumer<String>> sessionCleanups;

    private volatile List<AutoCloseable> surfaceCloseables = List.of();
    private final List<AutoCloseable> lifecycleCloseables = new CopyOnWriteArrayList<>();

    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Constructs a transport whose tool surface is installed later by {@link #installSurface}.
     * Everything a client needs before its first tool call — bound socket, endpoint, access
     * token, stdio descriptor — is already in place.
     */
    private McpHttpServer(
            final HttpServer server,
            final ExecutorService executor,
            final ExecutorService sseExecutor,
            final ExecutorService awaitExecutor,
            final PluginLogger logger,
            final McpAccessToken accessToken,
            final Path stateDir,
            final Path connectionFile,
            final Path bridgeFile,
            final URI endpoint,
            final String instanceId,
            final long pid,
            final String processStartInstant,
            final int preferredPort,
            final boolean portFallback,
            final Optional<McpStdioLaunch> stdioLaunch,
            final WindowRateLimiter rateLimiter,
            final boolean requireAuthForRead,
            final Duration sessionIdleTimeout) {
        this.server = server;
        this.executor = executor;
        this.sseExecutor = sseExecutor;
        this.awaitExecutor = awaitExecutor;
        this.logger = logger;
        this.accessToken = new AtomicReference<>(Objects.requireNonNull(accessToken, "accessToken"));
        this.stateDir = Objects.requireNonNull(stateDir, "stateDir");
        this.connectionFile = connectionFile;
        this.bridgeFile = bridgeFile;
        this.endpoint = endpoint;
        this.instanceId = Objects.requireNonNull(instanceId, "instanceId");
        this.pid = pid;
        this.processStartInstant = processStartInstant;
        this.preferredPort = preferredPort;
        this.portFallback = portFallback;
        final String now = Instant.now().toString();
        this.startedAt = now;
        this.lastActiveAt = now;
        this.lastActivityWriteNanos = System.nanoTime();
        this.stdioLaunch = Objects.requireNonNull(stdioLaunch, "stdioLaunch");
        this.rateLimiter = rateLimiter;
        this.requireAuthForRead = requireAuthForRead;
        this.sessionIdleTimeout = Objects.requireNonNull(sessionIdleTimeout, "sessionIdleTimeout");
        this.sessionCleanups = List.of();
        this.hostWork = new McpHostWorkLane(HOST_WORK_SLOTS);
        this.awaitLane = new McpHostWorkLane(MAX_AWAIT_REQUESTS);
    }

    /** Installs the deferred tool surface and releases any handler waiting for it. */
    private void installSurface(final Surface surface) {
        Objects.requireNonNull(surface, "surface");
        if (closed.get()) {
            // The transport closed while the surface was warming: release what was built instead
            // of installing it onto a stopped server.
            closeResources(surface.closeables());
            surface.eventBroker().close();
            graphReady.countDown();
            return;
        }
        this.protocol = surface.protocol();
        this.tools = surface.tools();
        surface.sessions().setIdleTimeout(this.sessionIdleTimeout);
        this.sessions = surface.sessions();
        this.history = surface.history();
        this.eventBroker = surface.eventBroker();
        this.sessionCleanups = List.copyOf(surface.sessionCleanups());
        this.surfaceCloseables = List.copyOf(surface.closeables());
        graphReady.countDown();
    }

    private void failGraph(final Throwable failure) {
        graphFailure = failure.getClass().getSimpleName() + ": " + failure.getMessage();
        graphReady.countDown();
    }

    /**
     * Waits for the warm-up thread to publish the tool surface. A request that arrives before it
     * is ready is served once it is; a failed build answers 503 instead of hanging.
     */
    private void awaitGraph() throws IOException {
        try {
            if (!graphReady.await(GRAPH_READY_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new IOException("MCP tool surface is still initializing");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for the MCP tool surface", interrupted);
        }
        if (protocol == null || tools == null) {
            throw new IOException("MCP tool surface is unavailable: " + graphFailure);
        }
    }

    /** Transport-level bind and limit configuration. */
    public record TransportConfig(
            PluginLogger logger,
            Path stateDir,
            int port,
            int requestsPerMinute,
            boolean requireAuthForRead,
            int sessionIdleTimeoutMinutes,
            boolean autoPortFallback,
            int maxPortProbeCount) {

        /**
         * Creates a transport configuration using default port fallback settings.
         *
         * @param logger plugin logger
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port to bind
         * @param requestsPerMinute per-session rate limit
         * @param requireAuthForRead whether read requests require bearer authentication
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         */
        public TransportConfig(
                final PluginLogger logger,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final int sessionIdleTimeoutMinutes) {
            this(
                    logger,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    sessionIdleTimeoutMinutes,
                    DEFAULT_AUTO_PORT_FALLBACK,
                    DEFAULT_MAX_PORT_PROBE_COUNT);
        }

        /**
         * Validates transport configuration values.
         *
         * @param logger plugin logger
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port to bind
         * @param requestsPerMinute per-session rate limit
         * @param requireAuthForRead whether read requests require bearer authentication
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param autoPortFallback whether consecutive fallback ports are probed on bind conflicts
         * @param maxPortProbeCount maximum number of consecutive fallback ports to probe
         */
        public TransportConfig {
            logger = Objects.requireNonNull(logger, "logger");
            stateDir = Objects.requireNonNull(stateDir, "stateDir")
                    .toAbsolutePath()
                    .normalize();
            if (port < MIN_PORT || port > MAX_PORT) {
                throw new IllegalArgumentException("port must be between " + MIN_PORT + " and " + MAX_PORT);
            }
            if (requestsPerMinute < 1 || requestsPerMinute > MAX_REQUESTS_PER_MINUTE) {
                throw new IllegalArgumentException(
                        "requestsPerMinute must be between 1 and " + MAX_REQUESTS_PER_MINUTE);
            }
            if (sessionIdleTimeoutMinutes < MIN_SESSION_IDLE_TIMEOUT_MINUTES
                    || sessionIdleTimeoutMinutes > MAX_SESSION_IDLE_TIMEOUT_MINUTES) {
                throw new IllegalArgumentException("sessionIdleTimeoutMinutes must be between "
                        + MIN_SESSION_IDLE_TIMEOUT_MINUTES
                        + " and "
                        + MAX_SESSION_IDLE_TIMEOUT_MINUTES);
            }
            if (maxPortProbeCount < MIN_MAX_PORT_PROBE_COUNT || maxPortProbeCount > MAX_MAX_PORT_PROBE_COUNT) {
                throw new IllegalArgumentException("maxPortProbeCount must be between "
                        + MIN_MAX_PORT_PROBE_COUNT
                        + " and "
                        + MAX_MAX_PORT_PROBE_COUNT);
            }
        }
    }

    /** Deferred tool surface: everything a request handler needs once the editor is ready. */
    public record Surface(
            McpProtocol protocol,
            McpToolDispatcher tools,
            McpSessionRegistry sessions,
            McpConnectionHistory history,
            McpEventBroker eventBroker,
            List<Consumer<String>> sessionCleanups,
            List<AutoCloseable> closeables) {
        /**
         * Validates surface components.
         *
         * @param protocol JSON-RPC protocol handler
         * @param tools tool dispatcher port
         * @param sessions active session registry
         * @param history recent connection history log
         * @param eventBroker server-sent event broker
         * @param sessionCleanups callbacks invoked when a session closes
         * @param closeables resources closed on server shutdown
         */
        public Surface {
            protocol = Objects.requireNonNull(protocol, "protocol");
            tools = Objects.requireNonNull(tools, "tools");
            sessions = Objects.requireNonNull(sessions, "sessions");
            history = Objects.requireNonNull(history, "history");
            eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
            sessionCleanups = List.copyOf(Objects.requireNonNull(sessionCleanups, "sessionCleanups"));
            closeables = List.copyOf(Objects.requireNonNull(closeables, "closeables"));
        }
    }

    /**
     * Starts the loopback HTTP transport and warms the supplied tool surface asynchronously.
     *
     * @param config transport bind and limit configuration
     * @param surfaceFactory supplier that builds the deferred tool surface
     * @return the started HTTP server
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final TransportConfig config, final Supplier<Surface> surfaceFactory)
            throws IOException {
        return start(config, surfaceFactory, new StartupStage());
    }

    /**
     * Starts the loopback HTTP transport with an explicit startup-stage tracker.
     *
     * @param config transport bind and limit configuration
     * @param surfaceFactory supplier that builds the deferred tool surface
     * @param stage startup stage tracker
     * @return the started HTTP server
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(
            final TransportConfig config, final Supplier<Surface> surfaceFactory, final StartupStage stage)
            throws IOException {
        final TransportConfig checked = Objects.requireNonNull(config, "config");
        final Supplier<Surface> checkedFactory = Objects.requireNonNull(surfaceFactory, "surfaceFactory");
        final StartupStage checkedStage = Objects.requireNonNull(stage, "stage");
        final PluginLogger logger = checked.logger();
        HttpServer server = null;
        ExecutorService executor = null;
        ExecutorService sseExecutor = null;
        ExecutorService awaitExecutor = null;
        McpHttpServer transport = null;
        try {
            checkedStage.enter("numeric loopback resolution");
            final InetAddress loopback = InetAddress.getByName("127.0.0.1");
            checkedStage.enter("HTTP server create/bind");
            server = bindLoopback(loopback, checked.port(), checked.autoPortFallback(), checked.maxPortProbeCount());

            checkedStage.enter("executor/transport construction");
            executor = Executors.newFixedThreadPool(HTTP_THREADS, new DaemonThreadFactory("turboism-mcp-http-"));
            sseExecutor = Executors.newFixedThreadPool(
                    McpEventBroker.MAX_TOTAL_STREAMS, new DaemonThreadFactory("turboism-mcp-sse-"));
            awaitExecutor =
                    Executors.newFixedThreadPool(MAX_AWAIT_REQUESTS, new DaemonThreadFactory("turboism-mcp-await-"));
            server.setExecutor(executor);
            final int actualPort = server.getAddress().getPort();
            final int preferredPort = checked.port();
            final boolean portFallback = preferredPort > 0 && actualPort != preferredPort;
            final URI endpoint = URI.create("http://127.0.0.1:" + actualPort + "/mcp");
            final String instanceId = McpInstanceRegistry.newInstanceId();
            final long pid = ProcessHandle.current().pid();
            final String processStartInstant = McpInstanceRegistry.currentProcessStartInstant();
            final Path connectionFile = checked.stateDir().resolve("mcp-connection.json");
            checkedStage.enter("access-token publication");
            final McpAccessToken accessToken = McpAccessToken.loadOrCreate(checked.stateDir(), logger::warn);
            checkedStage.enter("stdio bridge publication");
            final Path bridgeFile = McpStdioBridge.publish(checked.stateDir(), logger::warn);
            McpStdioBridge.publishHelpCatalog(checked.stateDir(), logger::warn);
            checkedStage.enter("stdio launch descriptor");
            final Optional<McpStdioLaunch> stdioLaunch = McpStdioBridge.launch(checked.stateDir(), instanceId, logger);
            checkedStage.enter("transport construction");
            transport = new McpHttpServer(
                    server,
                    executor,
                    sseExecutor,
                    awaitExecutor,
                    logger,
                    accessToken,
                    checked.stateDir(),
                    connectionFile,
                    bridgeFile,
                    endpoint,
                    instanceId,
                    pid,
                    processStartInstant,
                    preferredPort,
                    portFallback,
                    stdioLaunch,
                    new WindowRateLimiter(checked.requestsPerMinute()),
                    checked.requireAuthForRead(),
                    Duration.ofMinutes(checked.sessionIdleTimeoutMinutes()));
            checkedStage.enter("context registration");
            server.createContext("/mcp", transport::handle);

            checkedStage.enter("server start");
            server.start();

            checkedStage.enter("connection-file publication");
            transport.writeConnectionFile();
            // "started" stays in this line: the endpoint is live and serving before the tool
            // surface finishes warming, and startup diagnostics key on it.
            final String fallbackNote =
                    portFallback ? " (port fallback: preferred " + preferredPort + " -> bound " + actualPort + ")" : "";
            logger.info("Turboism MCP server started on the local loopback interface" + fallbackNote
                    + " (tool surface warming); startup profile:" + checkedStage.profile());
            startToolSurfaceWarmup(transport, checkedFactory);
            return transport;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            final String profile = checkedStage.profile();
            closeAfterStartupFailure(transport, server, executor, failure);
            if (sseExecutor != null) {
                try {
                    sseExecutor.shutdownNow();
                } catch (RuntimeException cleanup) {
                    if (cleanup != failure) {
                        failure.addSuppressed(cleanup);
                    }
                }
            }
            if (awaitExecutor != null) {
                try {
                    awaitExecutor.shutdownNow();
                } catch (RuntimeException cleanup) {
                    if (cleanup != failure) {
                        failure.addSuppressed(cleanup);
                    }
                }
            }
            throw checkedStage.failure(failure, profile);
        }
    }

    /**
     * Warms the deferred tool surface on a daemon thread.
     *
     * <p>Domains, the combined catalog and the protocol are the largest part of this plugin's
     * startup (hundreds of milliseconds), and nothing before the first MCP request needs them.
     * A client that connects earlier is served once the surface lands; a build failure surfaces
     * as 503 with the recorded cause instead of blocking the editor's plugin load.</p>
     */
    private static void startToolSurfaceWarmup(final McpHttpServer transport, final Supplier<Surface> surfaceFactory) {
        final Thread warmup = new Thread(
                () -> {
                    final long startedNanos = System.nanoTime();
                    try {
                        transport.installSurface(surfaceFactory.get());
                        transport.logger.info("Turboism MCP tool surface ready after "
                                + ((System.nanoTime() - startedNanos) / 1_000_000L) + "ms");
                    } catch (ThreadDeath | VirtualMachineError fatal) {
                        throw fatal;
                    } catch (RuntimeException | Error failure) {
                        transport.failGraph(failure);
                        transport.logger.warn("Turboism MCP tool surface failed to initialize: " + failure);
                    }
                },
                "turboism-mcp-tool-surface");
        warmup.setDaemon(true);
        warmup.start();
    }

    /**
     * Best-effort cleanup of every allocated resource after a failed startup.
     * Every independent cleanup Throwable is added as suppressed to the exact
     * original startup Throwable; the wrapper cause is never replaced. A
     * cleanup that rethrows the original object itself is not self-suppressed
     * (addSuppressed rejects self-suppression).
     * @param transport the transport
     * @param server the server
     * @param executor the executor
     * @param original the original
     */
    public static void closeAfterStartupFailure(
            final McpHttpServer transport,
            final HttpServer server,
            final ExecutorService executor,
            final Throwable original) {
        if (transport != null) {
            try {
                transport.close();
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
        if (server != null) {
            try {
                server.stop(0);
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
        if (executor != null) {
            try {
                executor.shutdownNow();
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable cleanup) {
                if (cleanup != original) {
                    original.addSuppressed(cleanup);
                }
            }
        }
    }

    /**
     * Handles endpoint.
     *
     * @return the result
     */
    public URI endpoint() {
        return endpoint;
    }

    /**
     * Returns the configured preferred port before any fallback.
     *
     * @return preferred loopback port (0 if ephemeral was configured)
     */
    public int preferredPort() {
        return preferredPort;
    }

    /**
     * Reports whether port binding fell back from {@link #preferredPort()} to a different port.
     *
     * @return {@code true} if port fallback occurred
     */
    public boolean portFallback() {
        return portFallback;
    }

    /**
     * Returns the unique discovery identifier assigned to this server instance.
     *
     * @return instance identifier
     */
    public String instanceId() {
        return instanceId;
    }

    /**
     * Updates the active document metadata and activity timestamp in this instance's registry file.
     *
     * @param document active document metadata, or {@code null} when no document is active
     */
    public void updateActiveDocument(final McpInstanceRegistry.ActiveDocument document) {
        if (closed.get()) {
            return;
        }
        synchronized (metadataLock) {
            if (closed.get()) {
                return;
            }
            this.activeDocument = document;
            this.lastActiveAt = Instant.now().toString();
            this.lastActivityWriteNanos = System.nanoTime();
            try {
                publishInstanceRecordLocked();
            } catch (IOException failure) {
                logger.warn("Could not refresh MCP instance metadata after active document update");
            }
        }
    }

    /**
     * Registers a lifecycle resource to be closed when this server stops.
     *
     * @param closeable resource to close on shutdown
     */
    public void registerLifecycleCloseable(final AutoCloseable closeable) {
        Objects.requireNonNull(closeable, "closeable");
        if (closed.get()) {
            closeResources(List.of(closeable));
            return;
        }
        lifecycleCloseables.add(closeable);
    }

    private static HttpServer bindLoopback(
            final InetAddress loopback,
            final int preferredPort,
            final boolean autoPortFallback,
            final int maxPortProbeCount)
            throws IOException {
        if (preferredPort == 0 || !autoPortFallback) {
            return HttpServer.create(new InetSocketAddress(loopback, preferredPort), 0);
        }
        final int maxPort = Math.min(MAX_PORT, preferredPort + maxPortProbeCount);
        for (int candidate = preferredPort; candidate <= maxPort; candidate++) {
            try {
                return HttpServer.create(new InetSocketAddress(loopback, candidate), 0);
            } catch (BindException occupied) {
                if (candidate == maxPort) {
                    throw occupied;
                }
            }
        }
        throw new BindException("No available loopback port found starting at " + preferredPort);
    }

    /**
     * Applies a live rate-limit update without restarting the loopback HTTP server.
     *
     * @param requestsPerMinute the requests per minute
     */
    public void setRequestsPerMinute(final int requestsPerMinute) {
        if (requestsPerMinute < MIN_REQUESTS_PER_MINUTE || requestsPerMinute > MAX_REQUESTS_PER_MINUTE) {
            throw new IllegalArgumentException(
                    "requestsPerMinute must be between " + MIN_REQUESTS_PER_MINUTE + " and " + MAX_REQUESTS_PER_MINUTE);
        }
        rateLimiter.setLimit(requestsPerMinute);
    }

    int requestsPerMinute() {
        return rateLimiter.limit();
    }

    /**
     * Applies a live read-authentication policy change without restarting the server.
     *
     * @param requireAuthForRead the require auth for read
     */
    public void setRequireAuthForRead(final boolean requireAuthForRead) {
        final boolean changed = this.requireAuthForRead != requireAuthForRead;
        this.requireAuthForRead = requireAuthForRead;
        if (changed && !closed.get()) {
            try {
                writeConnectionFile();
            } catch (IOException failure) {
                logger.warn("Could not refresh MCP connection metadata after read-auth change");
            }
        }
    }

    boolean requireAuthForRead() {
        return requireAuthForRead;
    }

    /**
     * Applies a live session idle timeout update and prunes already-expired sessions.
     *
     * @param minutes the minutes
     */
    public void setSessionIdleTimeoutMinutes(final int minutes) {
        if (minutes < MIN_SESSION_IDLE_TIMEOUT_MINUTES || minutes > MAX_SESSION_IDLE_TIMEOUT_MINUTES) {
            throw new IllegalArgumentException("sessionIdleTimeoutMinutes must be between "
                    + MIN_SESSION_IDLE_TIMEOUT_MINUTES
                    + " and "
                    + MAX_SESSION_IDLE_TIMEOUT_MINUTES);
        }
        final Duration updated = Duration.ofMinutes(minutes);
        this.sessionIdleTimeout = updated;
        final McpSessionRegistry current = sessions;
        if (current != null) {
            current.setIdleTimeout(updated);
        }
    }

    int sessionIdleTimeoutMinutes() {
        return Math.toIntExact(sessionIdleTimeout.toMinutes());
    }

    Path connectionFile() {
        return connectionFile;
    }

    /**
     * Returns the persistent MCP state directory containing {@code mcp.token} and the stdio bridge.
     *
     * @return the state directory path
     */
    public Path stateDir() {
        return stateDir;
    }

    /**
     * Returns the active bearer access token value for masked UI display and explicit user copy.
     * Callers must never log or persist this value outside the owner-only {@code mcp.token} file.
     *
     * @return the current 64-character hexadecimal bearer token
     */
    public String accessTokenValue() {
        return accessToken.get().value();
    }

    /**
     * Rotates the bearer access token in place without restarting the HTTP server.
     *
     * <p>The new 256-bit token is atomically published to {@code mcp.token} before replacing the
     * active in-memory token so existing requests never observe an unpersisted credential, and
     * untrusted target files are rejected without modifying the active token.</p>
     *
     * @return the newly active 64-character hexadecimal bearer token
     * @throws IOException if publishing {@code mcp.token} fails or the target path is untrusted
     */
    public String rotateAccessToken() throws IOException {
        if (closed.get()) {
            throw new IllegalStateException("MCP server is closed");
        }
        final McpAccessToken rotated = McpAccessToken.rotate(stateDir, logger::warn);
        accessToken.set(rotated);
        logger.info("Turboism MCP access token rotated by explicit user action");
        return rotated.value();
    }

    /**
     * Handles stdio launch.
     *
     * @return the result
     */
    public Optional<McpStdioLaunch> stdioLaunch() {
        return stdioLaunch;
    }

    /**
     * Handles stdio client config.
     *
     * @return the result
     */
    public String stdioClientConfig() {
        return McpStdioBridge.clientConfigJson(connectionFile.getParent());
    }

    /**
     * Handles connection history.
     *
     * @return the result
     */
    public List<McpConnectionHistory.Entry> connectionHistory() {
        final McpConnectionHistory current = history;
        // Before the warm-up publishes the surface there is no history to report; the window
        // renders an empty list rather than failing on a not-yet-built domain graph.
        return current == null ? List.of() : current.snapshot();
    }

    private void handle(final HttpExchange exchange) throws IOException {
        boolean handedOff = false;
        try {
            final Headers responseHeaders = exchange.getResponseHeaders();
            awaitGraph();
            responseHeaders.set("Cache-Control", "no-store");
            responseHeaders.set("X-Content-Type-Options", "nosniff");

            // DNS-rebinding surface: the socket only binds 127.0.0.1, but a
            // browser sandboxed to a hostile origin can still reach it. The Host
            // header must therefore name the loopback listener itself.
            if (!hostAllowed(exchange.getRequestHeaders().getFirst("Host"))) {
                sendEmpty(exchange, 403);
                return;
            }
            if (!originAllowed(exchange.getRequestHeaders().getFirst("Origin"))) {
                sendEmpty(exchange, 403);
                return;
            }
            final String method = exchange.getRequestMethod();
            if (METHOD_GET.equalsIgnoreCase(method)) {
                handedOff = handleSseGet(exchange);
                return;
            }
            if (METHOD_DELETE.equalsIgnoreCase(method)) {
                // Session close stays outside the window budget: a client that exhausted its
                // budget must still be able to dispose its session state.
                if (!authorized(exchange)) {
                    unauthorized(exchange);
                    return;
                }
                final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
                if (sessionId == null || !sessions.remove(sessionId)) {
                    sendEmpty(exchange, 404);
                } else {
                    releaseSession(sessionId);
                    history.record(McpConnectionHistory.Event.SESSION_CLOSED, "", "client requested session close");
                    sendEmpty(exchange, 200);
                }
                return;
            }
            if (!METHOD_POST.equalsIgnoreCase(method)) {
                responseHeaders.set(ALLOW_HEADER, ALLOWED_METHODS);
                sendEmpty(exchange, 405);
                return;
            }
            if (!acceptsMcp(exchange.getRequestHeaders().getFirst("Accept"))) {
                sendEmpty(exchange, 406);
                return;
            }
            if (!isJson(exchange.getRequestHeaders().getFirst("Content-Type"))) {
                sendEmpty(exchange, 415);
                return;
            }
            final String protocolVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
            final String requestedProtocolVersion = protocolVersion == null ? null : protocolVersion.strip();
            if (requestedProtocolVersion != null
                    && !requestedProtocolVersion.isEmpty()
                    && !ACCEPTED_PROTOCOL_VERSIONS.contains(requestedProtocolVersion)) {
                sendJson(
                        exchange,
                        400,
                        McpProtocol.unsupportedProtocolVersion(requestedProtocolVersion, PREFERRED_PROTOCOL_VERSIONS));
                return;
            }

            final byte[] body;
            try {
                body = readBounded(exchange);
            } catch (BodyTooLarge failure) {
                sendEmpty(exchange, 413);
                return;
            } catch (IllegalArgumentException failure) {
                sendEmpty(exchange, 400);
                return;
            }
            final boolean portable = exchange.getRequestHeaders().containsKey(McpProtocolConstants.PORTABLE_HEADER);
            final boolean readOnly = exchange.getRequestHeaders().containsKey(READ_ONLY_HEADER);
            final Object request;
            try {
                final var parsed = Json.parseObject(body);
                request = protocol.resolveRequest(parsed, portable);
            } catch (IllegalArgumentException failure) {
                if (!rateLimiter.acquire(false)) {
                    rejectRateLimited(exchange);
                    return;
                }
                sendJson(exchange, 200, McpProtocol.parseError(failure.getMessage()));
                return;
            }
            if (!rateLimiter.acquire(METHOD_CANCELLED.equals(requestMethod(request)))) {
                rejectRateLimited(exchange);
                return;
            }
            final boolean initializeRequest = isInitializeRequest(request);
            final boolean initializedNotification = isInitializedNotification(request);
            final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
            if (initializeRequest) {
                final McpSessionToolPolicy toolPolicy;
                try {
                    toolPolicy = McpSessionToolPolicy.parse(
                            exchange.getRequestHeaders().getFirst(McpProtocolConstants.TOOL_SHAPE_HEADER),
                            exchange.getRequestHeaders().getFirst(McpProtocolConstants.TOOL_SCOPE_HEADER),
                            exchange.getRequestHeaders().getFirst(McpProtocolConstants.STRICT_SCOPE_HEADER));
                } catch (IllegalArgumentException invalidHeader) {
                    sendJson(
                            exchange,
                            400,
                            McpProtocol.invalidHeaderParams(requestId(request), invalidHeader.getMessage()));
                    return;
                }
                touchActivity(true);
                final McpProtocol.Outcome outcome = protocol.handle(request);
                if (outcome.body() == null) {
                    sendEmpty(exchange, outcome.status());
                } else {
                    McpProtocol.negotiatedVersion(outcome).ifPresent(version -> {
                        final McpSessionRegistry.Session session = sessions.create(version, toolPolicy);
                        responseHeaders.set("MCP-Session-Id", session.id());
                        history.record(
                                McpConnectionHistory.Event.SESSION_CREATED, clientName(request), "protocol " + version);
                    });
                    sendJson(exchange, outcome.status(), outcome.body());
                }
                return;
            }
            if (requestedProtocolVersion == null || requestedProtocolVersion.isEmpty()) {
                sendEmpty(exchange, 400);
                return;
            }
            final McpSessionRegistry.Session session =
                    sessionId == null ? null : sessions.find(sessionId).orElse(null);
            if (session == null) {
                sendEmpty(exchange, 404);
                return;
            }
            if (!session.protocolVersion().equals(requestedProtocolVersion)) {
                sendEmpty(exchange, 400);
                return;
            }
            if (initializedNotification) {
                touchActivity(true);
                sessions.initialize(session.id());
                history.record(McpConnectionHistory.Event.SESSION_INITIALIZED, "", "client completed initialization");
                sendEmpty(exchange, 202);
                return;
            }
            if (!session.initialized() && !isPingRequest(request)) {
                sendEmpty(exchange, 400);
                return;
            }
            final boolean write = requiresWriteAccess(request);
            if (write && readOnly) {
                sendEmpty(exchange, FORBIDDEN_STATUS);
                return;
            }
            if ((write || (requireAuthForRead && requiresReadAuth(request))) && !authorized(exchange)) {
                unauthorized(exchange);
                return;
            }
            history.record(McpConnectionHistory.Event.REQUEST, "", requestMethod(request));
            touchActivity(false);
            if (awaitsJob(request) || awaitsInFlightIdempotent(request, session.id())) {
                handedOff = handOffJobAwait(exchange, request, session.id(), portable, session.toolPolicy(), readOnly);
                return;
            }
            final boolean hostWork = waitsOnHost(request);
            if (hostWork && !this.hostWork.tryEnter(HOST_WORK_ACQUIRE_TIMEOUT_MILLIS)) {
                // The host-work lane stayed saturated past the grace wait: fail explicitly
                // rather than queueing indefinitely behind a stalled host write.
                responseHeaders.set("Retry-After", "1");
                sendEmpty(exchange, 503);
                return;
            }
            final McpProtocol.Outcome outcome;
            try {
                outcome = protocol.handle(request, session.id(), portable, session.toolPolicy(), readOnly);
            } finally {
                if (hostWork) {
                    this.hostWork.exit();
                }
            }
            if (outcome.body() == null) {
                sendEmpty(exchange, outcome.status());
            } else {
                sendJson(exchange, outcome.status(), outcome.body());
            }
        } catch (IOException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            logger.error("Unhandled Turboism MCP transport failure", failure);
            if (exchange.getResponseCode() < 0) {
                try {
                    sendEmpty(exchange, 500);
                } catch (IOException ignored) {
                    // The client may already have disconnected.
                }
            }
        } finally {
            if (!handedOff) {
                exchange.close();
            }
        }
    }

    /**
     * Opens a session-bound Server-Sent Events stream on {@code GET /mcp} and hands off the
     * {@link HttpExchange} to {@link #sseExecutor} so the bounded {@link #HTTP_THREADS} pool is
     * never occupied by long-lived streams.
     */
    private boolean handleSseGet(final HttpExchange exchange) throws IOException {
        if (!acceptsEventStream(exchange.getRequestHeaders().getFirst("Accept"))) {
            sendEmpty(exchange, 406);
            return false;
        }
        if (!rateLimiter.acquire(false)) {
            rejectRateLimited(exchange);
            return false;
        }
        final String sessionId = exchange.getRequestHeaders().getFirst("MCP-Session-Id");
        final McpSessionRegistry.Session session =
                sessionId == null ? null : sessions.find(sessionId).orElse(null);
        if (session == null) {
            sendEmpty(exchange, 404);
            return false;
        }
        final String protocolVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
        final String requestedProtocolVersion = protocolVersion == null ? null : protocolVersion.strip();
        if (requestedProtocolVersion == null || requestedProtocolVersion.isEmpty()) {
            sendEmpty(exchange, 400);
            return false;
        }
        if (!ACCEPTED_PROTOCOL_VERSIONS.contains(requestedProtocolVersion)) {
            sendJson(
                    exchange,
                    400,
                    McpProtocol.unsupportedProtocolVersion(requestedProtocolVersion, PREFERRED_PROTOCOL_VERSIONS));
            return false;
        }
        if (!session.protocolVersion().equals(requestedProtocolVersion) || !session.initialized()) {
            sendEmpty(exchange, 400);
            return false;
        }
        if (requireAuthForRead && !authorized(exchange)) {
            unauthorized(exchange);
            return false;
        }
        final OptionalLong lastEventId;
        final String rawLastEventId = exchange.getRequestHeaders().getFirst("Last-Event-ID");
        if (rawLastEventId == null || rawLastEventId.isBlank()) {
            lastEventId = OptionalLong.empty();
        } else {
            try {
                final long parsed = Long.parseLong(rawLastEventId.strip());
                if (parsed < 0L) {
                    sendEmpty(exchange, 400);
                    return false;
                }
                lastEventId = OptionalLong.of(parsed);
            } catch (NumberFormatException invalid) {
                sendEmpty(exchange, 400);
                return false;
            }
        }
        final McpEventBroker broker = eventBroker;
        if (broker == null) {
            sendEmpty(exchange, 503);
            return false;
        }
        final McpEventBroker.OpenResult open = broker.openStream(session.id(), lastEventId);
        if (open instanceof McpEventBroker.OpenResult.Gap gap) {
            final Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "EVENT_GAP");
            body.put("requestedLastEventId", gap.requestedLastEventId());
            body.put("earliestAvailableEventId", gap.earliestAvailableEventId());
            body.put("latestEventId", gap.latestEventId());
            body.put(
                    "message",
                    "Requested Last-Event-ID has been evicted from the bounded session buffer; refresh resource snapshots.");
            sendJson(exchange, 409, body);
            return false;
        }
        if (open instanceof McpEventBroker.OpenResult.CapacityExceeded) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
        final McpEventBroker.StreamHandle handle = ((McpEventBroker.OpenResult.Opened) open).handle();
        try {
            final Headers responseHeaders = exchange.getResponseHeaders();
            responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8");
            responseHeaders.set("Cache-Control", "no-cache, no-store");
            responseHeaders.set("X-Accel-Buffering", "no");
            exchange.sendResponseHeaders(200, 0);
            final OutputStream out = exchange.getResponseBody();
            out.write(": connected\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            handle.setOnForceClose(exchange::close);
            sseExecutor.execute(() -> runSseStream(exchange, handle));
            return true;
        } catch (RejectedExecutionException | IOException failure) {
            handle.close();
            if (failure instanceof IOException io) {
                throw io;
            }
            return false;
        }
    }

    private void runSseStream(final HttpExchange exchange, final McpEventBroker.StreamHandle handle) {
        try (exchange;
                handle) {
            final OutputStream out = exchange.getResponseBody();
            for (McpEventBroker.SequencedEvent event : handle.replay()) {
                writeSseEvent(out, event.id(), "message", event.data());
            }
            while (!closed.get() && !Thread.currentThread().isInterrupted()) {
                final McpEventBroker.StreamFrame frame = handle.take();
                if (frame.kind() == McpEventBroker.FrameKind.CLOSE) {
                    break;
                }
                if (frame.kind() == McpEventBroker.FrameKind.GAP) {
                    writeSseEvent(out, frame.id(), "gap", frame.data());
                    break;
                }
                writeSseEvent(out, frame.id(), "message", frame.data());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // Client disconnected or session closed; try-with-resources releases the stream handle.
        }
    }

    private static void writeSseEvent(final OutputStream out, final long id, final String eventType, final String json)
            throws IOException {
        final StringBuilder frame = new StringBuilder(json.length() + 48);
        frame.append("id: ").append(id).append('\n');
        frame.append("event: ").append(eventType).append('\n');
        frame.append("data: ").append(json).append("\n\n");
        out.write(frame.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static boolean acceptsEventStream(final String accept) {
        if (accept == null) return false;
        return accept.toLowerCase(Locale.ROOT).contains("text/event-stream");
    }

    /**
     * Hands off a long-polling {@code DIRECT} + {@code READ} job-status query with a positive
     * {@code awaitTimeoutMs} to {@link #awaitExecutor} so the bounded {@link #HTTP_THREADS} pool
     * stays available for {@code ping}, {@code notifications/cancelled}, {@code DELETE /mcp}, and
     * instant status queries.
     */
    private boolean handOffJobAwait(
            final HttpExchange exchange,
            final Object request,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy toolPolicy,
            final boolean readOnly)
            throws IOException {
        if (closed.get() || !awaitLane.tryEnter()) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
        try {
            awaitExecutor.execute(() -> runJobAwait(exchange, request, sessionId, portable, toolPolicy, readOnly));
            return true;
        } catch (RejectedExecutionException rejected) {
            awaitLane.exit();
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
    }

    private void runJobAwait(
            final HttpExchange exchange,
            final Object request,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy toolPolicy,
            final boolean readOnly) {
        try (exchange) {
            final McpProtocol.Outcome outcome = protocol.handle(request, sessionId, portable, toolPolicy, readOnly);
            if (outcome.body() == null) {
                sendEmpty(exchange, outcome.status());
            } else {
                sendJson(exchange, outcome.status(), outcome.body());
            }
        } catch (IOException ignored) {
            // The client disconnected or the server is shutting down; try-with-resources closes exchange.
        } catch (RuntimeException failure) {
            logger.error("Unhandled Turboism MCP await transport failure", failure);
            if (exchange.getResponseCode() < 0) {
                try {
                    sendEmpty(exchange, 500);
                } catch (IOException ignored) {
                    // The client may already have disconnected.
                }
            }
        } finally {
            awaitLane.exit();
        }
    }

    /**
     * Reports whether this request is a duplicate {@code tools/call} whose {@code (sessionId, id)}
     * already has an idempotent write in flight, so waiting on the shared future can be offloaded
     * to {@link #awaitExecutor} without consuming {@link #HOST_WORK_SLOTS} or {@link #HTTP_THREADS}.
     */
    private boolean awaitsInFlightIdempotent(final Object request, final String sessionId) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!values.containsKey("id")) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object id = values.get("id");
        if (!(id instanceof String || id instanceof Number)) return false;
        final McpProtocol current = protocol;
        return current != null && current.requests().isInFlight(sessionId, id);
    }

    /**
     * Reports whether this request is a {@code DIRECT} + {@code READ} tool call that declares
     * {@link McpJobAwait#PARAM} and supplies a valid positive {@code awaitTimeoutMs}.
     */
    private boolean awaitsJob(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!values.containsKey("id")) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        final Object arguments = paramValues.get("arguments");
        if (!(arguments instanceof Map<?, ?> argValues)) return false;
        if (!McpJobAwait.hasPositiveTimeout(argValues)) return false;
        final McpToolDispatcher current = tools;
        if (current == null) return false;
        try {
            final McpRegisteredTool registration = current.registration(toolName);
            return registration.affinity() == McpExecutionAffinity.DIRECT
                    && registration.effect() == McpOperationEffect.READ
                    && registration.supportsJobAwait();
        } catch (IllegalArgumentException unknownTool) {
            return false;
        }
    }

    /**
     * Reports whether serving this request may block on host execution.
     *
     * <p>Every {@code tools/call} handler may submit work to the host thread through
     * {@link McpExecutionBridge}; a started host write cannot be cancelled, so the serving
     * thread waits for the definitive result. {@code resources/read} handlers submit their
     * read through the same boundary. A {@link McpExecutionAffinity#DIRECT} tool never touches
     * the host, so it keeps its own thread and stays answerable while every host-work slot is
     * busy. Lifecycle, discovery, session, and authorization paths stay outside the lane too.</p>
     */
    private boolean waitsOnHost(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return false;
        final Object method = values.get("method");
        if (METHOD_RESOURCES_READ.equals(method)) return true;
        if (!METHOD_TOOLS_CALL.equals(method)) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        final McpToolDispatcher current = tools;
        if (current == null) return false;
        try {
            final McpRegisteredTool registration = current.registration(toolName);
            // Legacy batch writers register as DIRECT even though their handlers block on the UI
            // bridge; keep EXTERNAL_SIDE_EFFECT tools inside the host-work lane so they cannot
            // exhaust the shared HTTP pool.
            return registration.affinity() != McpExecutionAffinity.DIRECT
                    || registration.effect() == McpOperationEffect.EXTERNAL_SIDE_EFFECT;
        } catch (IllegalArgumentException unknownTool) {
            // An unknown tool is rejected by the protocol on its own thread; it cannot wait on a host.
            return false;
        }
    }

    /**
     * Releases every session-scoped domain retention for a closed or expired session. A domain
     * that throws must not stop the remaining cleanups, and a cleanup failure is never fatal.
     */
    private void releaseSession(final String sessionId) {
        for (Consumer<String> cleanup : sessionCleanups) {
            try {
                cleanup.accept(sessionId);
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (RuntimeException failure) {
                logger.warn("MCP session cleanup failed: " + failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * Rejects a request that exceeded the window budget and advertises the exact remaining wait.
     * A client that cannot retry yet still learns when its next request will succeed.
     */
    private void rejectRateLimited(final HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, Long.toString(rateLimiter.retryAfterSeconds()));
        sendEmpty(exchange, 429);
    }

    /** @return host-work admissions currently held; test and diagnostics support only */
    int hostWorkInFlight() {
        return hostWork.inFlight();
    }

    /** @return session-scoped cleanup callbacks registered by the tool surface; test support only */
    int sessionCleanupCount() {
        return sessionCleanups.size();
    }

    /** @return event broker registered by the tool surface; test and diagnostics support only */
    McpEventBroker eventBroker() {
        return eventBroker;
    }

    /** @return maximum concurrent host-work waits; test and diagnostics support only */
    int hostWorkBound() {
        return hostWork.bound();
    }

    /** @return job-await admissions currently held; test and diagnostics support only */
    int awaitRequestsInFlight() {
        return awaitLane.inFlight();
    }

    /** @return maximum concurrent job-await requests; test and diagnostics support only */
    int awaitRequestBound() {
        return awaitLane.bound();
    }

    /** @return installed tool dispatcher; test support only */
    McpToolDispatcher toolCatalog() {
        return tools;
    }

    /** @return request idempotency and cancellation registry; test support only */
    McpRequestRegistry requestRegistry() {
        return protocol == null ? null : protocol.requests();
    }

    private byte[] readBounded(final HttpExchange exchange) throws IOException {
        final String contentLength = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLength != null) {
            try {
                final long length = Long.parseLong(contentLength);
                if (length < 0 || length > MAX_BODY_BYTES) throw new BodyTooLarge();
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("Invalid Content-Length", failure);
            }
        }
        try (InputStream input = exchange.getRequestBody();
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final byte[] buffer = new byte[8192];
            int total = 0;
            for (int read; (read = input.read(buffer)) >= 0; ) {
                if (read == 0) continue;
                total += read;
                if (total > MAX_BODY_BYTES) throw new BodyTooLarge();
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private void writeConnectionFile() throws IOException {
        synchronized (metadataLock) {
            publishInstanceRecordLocked();
            final LinkedHashMap<String, Object> content = new LinkedHashMap<>();
            content.put("transport", "streamable-http");
            content.put("instanceId", instanceId);
            content.put("endpoint", endpoint.toString());
            content.put("preferredPort", preferredPort);
            content.put("portFallback", portFallback);
            content.put("protocolVersion", McpProtocol.VERSION);
            content.put("authentication", authenticationDescriptor());
            content.put("stdio", McpStdioBridge.clientConfig(stateDir));
            content.put("pid", pid);
            if (processStartInstant != null && !processStartInstant.isBlank()) {
                content.put("processStartInstant", processStartInstant);
            }
            content.put("startedAt", startedAt);
            McpStateFiles.publish(connectionFile, ".mcp-connection-", Json.bytes(content), logger::warn);
        }
    }

    private void publishInstanceRecordLocked() throws IOException {
        final McpInstanceRegistry.InstanceRecord record = new McpInstanceRegistry.InstanceRecord(
                instanceId,
                pid,
                processStartInstant,
                endpoint.toString(),
                preferredPort,
                portFallback,
                McpProtocol.VERSION,
                authenticationDescriptor(),
                McpStdioBridge.clientConfig(stateDir),
                startedAt,
                lastActiveAt,
                activeDocument);
        McpInstanceRegistry.publishInstance(stateDir, record, logger::warn);
    }

    private Map<String, Object> authenticationDescriptor() {
        return Map.of(
                "scheme",
                "bearer",
                "scope",
                requireAuthForRead
                        ? "tools/call, resources/read, discovery methods, and DELETE"
                        : "mutating tools/call methods and DELETE",
                "tokenFile",
                McpAccessToken.FILE_NAME);
    }

    private void touchActivity(final boolean force) {
        if (closed.get()) {
            return;
        }
        final long nowNanos = System.nanoTime();
        if (!force && nowNanos - lastActivityWriteNanos < ACTIVITY_TOUCH_INTERVAL_NANOS) {
            return;
        }
        synchronized (metadataLock) {
            if (closed.get()) {
                return;
            }
            if (!force && System.nanoTime() - lastActivityWriteNanos < ACTIVITY_TOUCH_INTERVAL_NANOS) {
                return;
            }
            this.lastActiveAt = Instant.now().toString();
            this.lastActivityWriteNanos = System.nanoTime();
            try {
                publishInstanceRecordLocked();
            } catch (IOException ignored) {
                // Best-effort on-demand activity update.
            }
        }
    }

    /** Post-initialization read and discovery methods protected when {@code requireAuthForRead} is enabled. */
    private static boolean requiresReadAuth(final Object request) {
        return READ_AND_DISCOVERY_METHODS.contains(requestMethod(request));
    }

    /** The tool registry defines the same write boundary for bearer checks and ACP project access. */
    private boolean requiresWriteAccess(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return false;
        if (!METHOD_TOOLS_CALL.equals(values.get("method"))) return false;
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return false;
        final Object name = paramValues.get("name");
        if (!(name instanceof String toolName)) return false;
        try {
            return tools.registration(toolName).effect() != McpOperationEffect.READ;
        } catch (IllegalArgumentException unknownTool) {
            return false;
        }
    }

    private boolean authorized(final HttpExchange exchange) {
        return accessToken.get().accepts(exchange.getRequestHeaders().getFirst("Authorization"));
    }

    private static void unauthorized(final HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer realm=\"turboism-mcp\"");
        sendEmpty(exchange, 401);
    }

    /**
     * Accepts only {@code 127.0.0.1}, {@code localhost}, and {@code [::1]} — each
     * with an optional {@code :port} suffix — as the {@code Host} header of an
     * incoming request. A missing or foreign value fails closed.
     */
    static boolean hostAllowed(final String host) {
        if (host == null) {
            return false;
        }
        final String value = host.strip();
        if (value.isEmpty()) {
            return false;
        }
        if (value.startsWith("[")) {
            final int close = value.indexOf(']');
            if (close < 0 || !"::1".equals(value.substring(1, close))) {
                return false;
            }
            final String suffix = value.substring(close + 1);
            return suffix.isEmpty() || (suffix.startsWith(":") && isPort(suffix.substring(1)));
        }
        final int colon = value.indexOf(':');
        if (colon >= 0 && !isPort(value.substring(colon + 1))) {
            return false;
        }
        final String name = colon < 0 ? value : value.substring(0, colon);
        return "127.0.0.1".equals(name) || "localhost".equalsIgnoreCase(name);
    }

    private static boolean isPort(final String text) {
        if (text.isEmpty() || text.length() > 5) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (!Character.isDigit(text.charAt(index))) {
                return false;
            }
        }
        try {
            return Integer.parseInt(text) <= 65535;
        } catch (NumberFormatException overflow) {
            return false;
        }
    }

    private static boolean originAllowed(final String origin) {
        if (origin == null || origin.isBlank()) return true;
        try {
            final URI value = URI.create(origin);
            final String scheme = value.getScheme();
            final String host = value.getHost();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && host != null
                    && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host))
                    && value.getRawUserInfo() == null
                    && value.getRawQuery() == null
                    && value.getRawFragment() == null
                    && (value.getRawPath() == null || value.getRawPath().isEmpty() || "/".equals(value.getRawPath()));
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private static boolean acceptsMcp(final String accept) {
        if (accept == null) return false;
        final String normalized = accept.toLowerCase(Locale.ROOT);
        return normalized.contains("application/json") && normalized.contains("text/event-stream");
    }

    private static boolean isJson(final String contentType) {
        if (contentType == null) return false;
        final String normalized = contentType.toLowerCase(Locale.ROOT).strip();
        return normalized.equals("application/json") || normalized.startsWith("application/json;");
    }

    private static boolean isInitializeRequest(final Object request) {
        return methodIs(request, "initialize");
    }

    private static boolean isInitializedNotification(final Object request) {
        return methodIs(request, "notifications/initialized");
    }

    private static boolean isPingRequest(final Object request) {
        return methodIs(request, "ping");
    }

    private static Object requestId(final Object request) {
        if (request instanceof Map<?, ?> values) {
            return values.get("id");
        }
        return null;
    }

    private static boolean methodIs(final Object request, final String method) {
        if (!(request instanceof Map<?, ?> values)) return false;
        return method.equals(values.get("method"));
    }

    private static String requestMethod(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return "unknown request";
        final Object method = values.get("method");
        return method instanceof String text && !text.isBlank() ? text : "unknown request";
    }

    private static String clientName(final Object request) {
        if (!(request instanceof Map<?, ?> values)) return "unknown client";
        final Object params = values.get("params");
        if (!(params instanceof Map<?, ?> paramValues)) return "unknown client";
        final Object clientInfo = paramValues.get("clientInfo");
        if (!(clientInfo instanceof Map<?, ?> clientValues)) return "unknown client";
        final Object name = clientValues.get("name");
        return name instanceof String text && !text.isBlank() ? text : "unknown client";
    }

    private static void sendJson(final HttpExchange exchange, final int status, final Map<String, ?> body)
            throws IOException {
        final byte[] bytes = Json.bytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void sendEmpty(final HttpExchange exchange, final int status) throws IOException {
        exchange.sendResponseHeaders(status, -1);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        final McpEventBroker currentBroker = eventBroker;
        if (currentBroker != null) currentBroker.close();
        server.stop(0);
        // The tool surface may still be warming: every domain resource is released only when it
        // exists, and a warm-up that finishes after this point sees a closed server and exits.
        closeResources(lifecycleCloseables);
        closeResources(surfaceCloseables);
        awaitExecutor.shutdownNow();
        sseExecutor.shutdownNow();
        executor.shutdownNow();
        synchronized (metadataLock) {
            McpInstanceRegistry.deleteInstance(stateDir, instanceId, logger::warn);
            McpInstanceRegistry.deleteLegacyConnectionIfOwned(
                    connectionFile, pid, processStartInstant, endpoint.toString(), logger::warn);
        }
        logger.info("Turboism MCP server stopped");
    }

    private static void closeResources(final List<AutoCloseable> resources) {
        if (resources == null) {
            return;
        }
        for (AutoCloseable resource : resources) {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // Best-effort cleanup during transport shutdown.
                }
            }
        }
    }

    /**
     * Last-entered deterministic startup stage, advanced before every step.
     */
    public static final class StartupStage {
        private String current = "context dependency extraction";
        private final long startedNanos = System.nanoTime();
        private long markNanos = startedNanos;
        private final StringBuilder timings = new StringBuilder();

        /**
         * Advances the active startup stage and records elapsed time for the previous stage.
         *
         * @param name next stage name
         */
        public void enter(final String name) {
            final long now = System.nanoTime();
            timings.append(' ').append(current).append('=').append((now - markNanos) / 1_000_000L);
            markNanos = now;
            this.current = name;
        }

        /**
         * Returns the formatted timing profile for completed and active stages.
         *
         * @return timing profile string
         */
        public String profile() {
            final long now = System.nanoTime();
            return timings + " " + current + "=" + ((now - markNanos) / 1_000_000L) + " totalMs="
                    + ((now - startedNanos) / 1_000_000L);
        }

        /**
         * Wraps {@code original} in a {@link McpStartupFailure} for the current stage.
         *
         * @param original underlying failure
         * @return diagnostic startup failure
         */
        public McpStartupFailure failure(final Throwable original) {
            return failure(original, "");
        }

        /**
         * Wraps {@code original} in a {@link McpStartupFailure} with an optional timing profile.
         *
         * @param original underlying failure
         * @param profile optional timing profile
         * @return diagnostic startup failure
         */
        public McpStartupFailure failure(final Throwable original, final String profile) {
            return new McpStartupFailure(current, frameChain(original), original, profile);
        }

        private static String frameChain(final Throwable original) {
            // Bounded diagnostic frame chain: at most the first six frames in
            // original order, one line, class.method[:line] only, no file paths.
            final StackTraceElement[] trace = original.getStackTrace();
            if (trace.length == 0) {
                return "<empty stack>";
            }
            final StringBuilder chain = new StringBuilder();
            final int limit = Math.min(trace.length, 6);
            for (int index = 0; index < limit; index++) {
                if (index > 0) {
                    chain.append(", ");
                }
                final StackTraceElement frame = trace[index];
                chain.append(frame.getClassName()).append('.').append(frame.getMethodName());
                if (frame.getLineNumber() >= 0) {
                    chain.append(':').append(frame.getLineNumber());
                }
            }
            return chain.toString();
        }
    }

    /**
     * Diagnostic-only wrapper: reports the startup stage where the original
     * failure surfaced and a bounded, ordered frame chain of at most six
     * original frames, keeping the exact original Throwable as cause.
     */
    public static final class McpStartupFailure extends IOException {
        /** Startup stage at which initialization failed. */
        private final String stage;

        private McpStartupFailure(
                final String stage, final String frameChain, final Throwable cause, final String profile) {
            super(
                    "Turboism MCP startup failed at stage '" + stage + "'" + " (original failure at " + frameChain
                            + ")"
                            + (profile == null || profile.isBlank() ? "" : " | start-state profile:" + profile),
                    cause);
            this.stage = stage;
        }

        /**
         * Handles stage.
         *
         * @return the result
         */
        public String stage() {
            return stage;
        }
    }

    private static final class BodyTooLarge extends IOException {}

    private static final class DaemonThreadFactory implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger sequence = new AtomicInteger();

        private DaemonThreadFactory(final String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(final Runnable task) {
            final Thread thread = new Thread(task, prefix + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    private static final class WindowRateLimiter {
        private int limit;
        private long windowStart = System.nanoTime();
        private int count;

        private WindowRateLimiter(final int limit) {
            this.limit = limit;
        }

        private synchronized void setLimit(final int limit) {
            this.limit = limit;
        }

        private synchronized int limit() {
            return limit;
        }

        /**
         * Reports whether this request may proceed. {@code exempt} requests always proceed and stay
         * outside the count, so cancellation and session close keep working after the budget empties.
         */
        private synchronized boolean acquire(final boolean exempt) {
            final long now = System.nanoTime();
            if (now - windowStart >= RATE_LIMIT_WINDOW_NANOS) {
                windowStart = now;
                count = 0;
            }
            if (exempt) return true;
            if (count >= limit) return false;
            count++;
            return true;
        }

        /** @return whole seconds until the current window resets, never below one second */
        private synchronized long retryAfterSeconds() {
            final long remaining = RATE_LIMIT_WINDOW_NANOS - (System.nanoTime() - windowStart);
            final long seconds = (remaining + 1_000_000_000L - 1L) / 1_000_000_000L;
            return Math.max(MINIMUM_RETRY_AFTER_SECONDS, Math.min(seconds, RATE_LIMIT_WINDOW_SECONDS));
        }
    }
}
