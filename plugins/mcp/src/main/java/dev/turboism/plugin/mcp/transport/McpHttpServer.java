package dev.turboism.plugin.mcp.transport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.mcp.support.McpServerDefaults;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Loopback-only Streamable HTTP transport for the embedded MCP server. */
public final class McpHttpServer implements AutoCloseable {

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

    /** A client that connects before the warm-up finishes waits at most this long per request. */
    private static final long GRAPH_READY_TIMEOUT_SECONDS = 30L;

    private final HttpServer server;
    private final ExecutorService executor;
    private final ExecutorService sseExecutor;
    private final ExecutorService awaitExecutor;
    private final PluginLogger logger;
    /**
     * Tool surface, installed by {@link #installSurface} on a warm-up thread after the server is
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
    private final McpWindowRateLimiter rateLimiter;
    private volatile boolean requireAuthForRead;
    private volatile Duration sessionIdleTimeout;
    private volatile McpSessionToolPolicy defaultToolPolicy = McpSessionToolPolicy.DEFAULT;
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
            final McpWindowRateLimiter rateLimiter,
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
    void installSurface(final Surface surface) {
        Objects.requireNonNull(surface, "surface");
        if (closed.get()) {
            // The transport closed while the surface was warming: release what was built instead
            // of installing it onto a stopped server.
            McpHttpSupport.closeResources(surface.closeables());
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

    void failGraph(final Throwable failure) {
        graphFailure = failure.getClass().getSimpleName() + ": " + failure.getMessage();
        graphReady.countDown();
    }

    /**
     * Waits for the warm-up thread to publish the tool surface. A request that arrives before it
     * is ready is served once it is; a failed build answers 503 instead of hanging.
     */
    void awaitGraph() throws IOException {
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
            server = McpHttpSupport.bindLoopback(
                    loopback, checked.port(), checked.autoPortFallback(), checked.maxPortProbeCount());

            checkedStage.enter("executor/transport construction");
            executor = Executors.newFixedThreadPool(
                    HTTP_THREADS, new McpHttpSupport.DaemonThreadFactory("turboism-mcp-http-"));
            sseExecutor = Executors.newFixedThreadPool(
                    McpEventBroker.MAX_TOTAL_STREAMS, new McpHttpSupport.DaemonThreadFactory("turboism-mcp-sse-"));
            awaitExecutor = Executors.newFixedThreadPool(
                    MAX_AWAIT_REQUESTS, new McpHttpSupport.DaemonThreadFactory("turboism-mcp-await-"));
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
            final Path bridgeFile = McpStdioBridge.publishAll(checked.stateDir(), logger::warn);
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
                    new McpWindowRateLimiter(checked.requestsPerMinute()),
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
            McpHttpSupport.startToolSurfaceWarmup(transport, checkedFactory);
            return transport;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            final String profile = checkedStage.profile();
            closeAfterStartupFailure(transport, server, executor, failure);
            McpHttpSupport.shutdownExecutorAfterFailure(sseExecutor, failure);
            McpHttpSupport.shutdownExecutorAfterFailure(awaitExecutor, failure);
            throw checkedStage.failure(failure, profile);
        }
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
        McpHttpSupport.closeAfterStartupFailure(transport, server, executor, original);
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
            McpHttpSupport.closeResources(List.of(closeable));
            return;
        }
        lifecycleCloseables.add(closeable);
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

    /**
     * Updates the fallback session tool policy used when clients omit policy headers.
     *
     * @param policy the fallback session tool policy
     */
    public void setDefaultToolPolicy(final McpSessionToolPolicy policy) {
        this.defaultToolPolicy = Objects.requireNonNull(policy, "policy");
    }

    McpSessionToolPolicy defaultToolPolicy() {
        return defaultToolPolicy;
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
        McpHttpRequestHandler.handle(this, exchange);
    }

    boolean handleSseGet(final HttpExchange exchange) throws IOException {
        return McpHttpSseHandler.handleSseGet(
                exchange,
                rateLimiter,
                sessions,
                requireAuthForRead,
                this::authorized,
                eventBroker,
                sseExecutor,
                closed);
    }

    boolean handOffJobAwait(
            final HttpExchange exchange,
            final Object request,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy toolPolicy,
            final boolean readOnly)
            throws IOException {
        return McpHttpSseHandler.handOffJobAwait(
                exchange,
                request,
                sessionId,
                portable,
                toolPolicy,
                readOnly,
                closed,
                awaitLane,
                awaitExecutor,
                protocol,
                logger);
    }

    /**
     * Releases every session-scoped domain retention for a closed or expired session. A domain
     * that throws must not stop the remaining cleanups, and a cleanup failure is never fatal.
     */
    void releaseSession(final String sessionId) {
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
    void rejectRateLimited(final HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders()
                .set(McpHttpSupport.RETRY_AFTER_HEADER, Long.toString(rateLimiter.retryAfterSeconds()));
        McpHttpSupport.sendEmpty(exchange, 429);
    }

    PluginLogger logger() {
        return logger;
    }

    McpProtocol protocol() {
        return protocol;
    }

    McpSessionRegistry sessions() {
        return sessions;
    }

    McpConnectionHistory history() {
        return history;
    }

    McpWindowRateLimiter rateLimiter() {
        return rateLimiter;
    }

    McpHostWorkLane hostWork() {
        return hostWork;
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

    private void writeConnectionFile() throws IOException {
        synchronized (metadataLock) {
            publishInstanceRecordLocked();
            McpHttpSupport.publishConnectionFile(
                    stateDir,
                    connectionFile,
                    instanceId,
                    endpoint,
                    preferredPort,
                    portFallback,
                    requireAuthForRead,
                    pid,
                    processStartInstant,
                    startedAt,
                    logger::warn);
        }
    }

    private void publishInstanceRecordLocked() throws IOException {
        McpHttpSupport.publishInstanceRecord(
                stateDir,
                instanceId,
                pid,
                processStartInstant,
                endpoint,
                preferredPort,
                portFallback,
                requireAuthForRead,
                startedAt,
                lastActiveAt,
                activeDocument,
                logger::warn);
    }

    void touchActivity(final boolean force) {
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

    boolean authorized(final HttpExchange exchange) {
        return accessToken.get().accepts(exchange.getRequestHeaders().getFirst("Authorization"));
    }

    /**
     * Accepts only {@code 127.0.0.1}, {@code localhost}, and {@code [::1]} — each
     * with an optional {@code :port} suffix — as the {@code Host} header of an
     * incoming request. A missing or foreign value fails closed.
     */
    static boolean hostAllowed(final String host) {
        return McpHttpRequestGuards.hostAllowed(host);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        final McpEventBroker currentBroker = eventBroker;
        if (currentBroker != null) currentBroker.close();
        server.stop(0);
        // The tool surface may still be warming: every domain resource is released only when it
        // exists, and a warm-up that finishes after this point sees a closed server and exits.
        McpHttpSupport.closeResources(lifecycleCloseables);
        McpHttpSupport.closeResources(surfaceCloseables);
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
            return new McpStartupFailure(current, McpHttpSupport.frameChain(original), original, profile);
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
}
