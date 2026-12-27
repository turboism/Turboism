package dev.turboism.plugin.mcp.transport;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.turboism.plugin.mcp.TurboismMcpBridge;
import dev.turboism.plugin.mcp.domain.McpAnimationDomain;
import dev.turboism.plugin.mcp.domain.McpAnimationExportDomain;
import dev.turboism.plugin.mcp.domain.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.McpArtPathDomain;
import dev.turboism.plugin.mcp.domain.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.McpAutoFaceDomain;
import dev.turboism.plugin.mcp.domain.McpAutoMeshAlgorithmDomain;
import dev.turboism.plugin.mcp.domain.McpAutoYureDomain;
import dev.turboism.plugin.mcp.domain.McpBlendShapeDomain;
import dev.turboism.plugin.mcp.domain.McpDeformPathDomain;
import dev.turboism.plugin.mcp.domain.McpDeformerLifecycleDomain;
import dev.turboism.plugin.mcp.domain.McpDiagnosticsDomain;
import dev.turboism.plugin.mcp.domain.McpDocumentFileDomain;
import dev.turboism.plugin.mcp.domain.McpDocumentLifecycleDomain;
import dev.turboism.plugin.mcp.domain.McpDraftDomain;
import dev.turboism.plugin.mcp.domain.McpDraftStore;
import dev.turboism.plugin.mcp.domain.McpDrawableDomain;
import dev.turboism.plugin.mcp.domain.McpEffectParameterGroupsDomain;
import dev.turboism.plugin.mcp.domain.McpExportPreflightDomain;
import dev.turboism.plugin.mcp.domain.McpExpressionPoseTools;
import dev.turboism.plugin.mcp.domain.McpExternalAppLinkDomain;
import dev.turboism.plugin.mcp.domain.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.McpGlueDomain;
import dev.turboism.plugin.mcp.domain.McpGuideResources;
import dev.turboism.plugin.mcp.domain.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.domain.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.McpMaskDomain;
import dev.turboism.plugin.mcp.domain.McpMeshEditDomain;
import dev.turboism.plugin.mcp.domain.McpMirrorDomain;
import dev.turboism.plugin.mcp.domain.McpMocExportDomain;
import dev.turboism.plugin.mcp.domain.McpModelTemplateDomain;
import dev.turboism.plugin.mcp.domain.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.domain.McpOwDiagnosticsTools;
import dev.turboism.plugin.mcp.domain.McpOwHitAreaTools;
import dev.turboism.plugin.mcp.domain.McpOwModelSettingsTools;
import dev.turboism.plugin.mcp.domain.McpOwMotionTools;
import dev.turboism.plugin.mcp.domain.McpOwPreviewTools;
import dev.turboism.plugin.mcp.domain.McpOwProjectTools;
import dev.turboism.plugin.mcp.domain.McpOwUserDataTools;
import dev.turboism.plugin.mcp.domain.McpParameterControllerDomain;
import dev.turboism.plugin.mcp.domain.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.McpParameterInterpolationDomain;
import dev.turboism.plugin.mcp.domain.McpParameterStructureDomain;
import dev.turboism.plugin.mcp.domain.McpPhysicsDomain;
import dev.turboism.plugin.mcp.domain.McpPoseGridDomain;
import dev.turboism.plugin.mcp.domain.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.McpPsdRoundTripDomain;
import dev.turboism.plugin.mcp.domain.McpReferenceDomain;
import dev.turboism.plugin.mcp.domain.McpReferenceTransfers;
import dev.turboism.plugin.mcp.domain.McpRenderDomain;
import dev.turboism.plugin.mcp.domain.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.McpRotate3DDomain;
import dev.turboism.plugin.mcp.domain.McpRuntimeDiagnostics;
import dev.turboism.plugin.mcp.domain.McpShapeCopyPasteTools;
import dev.turboism.plugin.mcp.domain.McpSkinningDomain;
import dev.turboism.plugin.mcp.domain.McpSourcePropertiesDomain;
import dev.turboism.plugin.mcp.domain.McpSpatialSummaryDomain;
import dev.turboism.plugin.mcp.domain.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.McpTextureDomain;
import dev.turboism.plugin.mcp.domain.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.McpTools;
import dev.turboism.plugin.mcp.domain.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.McpValidationDomain;
import dev.turboism.plugin.mcp.domain.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.geometry.McpHead3dLibrary;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpPluginSettings;
import dev.turboism.plugin.mcp.ui.McpConnectionHistory;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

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

    private static final String READ_ONLY_HEADER = "X-Turboism-Read-Only";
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

    private volatile McpToolCatalog tools;
    private final java.util.concurrent.CountDownLatch graphReady = new java.util.concurrent.CountDownLatch(1);
    private volatile String graphFailure = "";
    private final McpAccessToken accessToken;
    private final Path connectionFile;
    private final Path bridgeFile;
    private final URI endpoint;
    private final Optional<McpStdioLaunch> stdioLaunch;
    private final WindowRateLimiter rateLimiter;
    private volatile boolean requireAuthForRead;
    private volatile Duration sessionIdleTimeout;
    private volatile McpSessionRegistry sessions;
    private volatile McpFileGrantDomain fileGrants;
    private volatile McpAtlasDomain atlas;
    private volatile McpPsdRoundTripDomain psdRoundTrip;
    private volatile McpMocExportDomain mocExport;
    private volatile McpAnimationExportDomain animationExport;
    private volatile McpLabelStyleSupport labelStyles;
    private volatile McpConnectionHistory history;
    private volatile McpEventBroker eventBroker;
    private volatile McpEventBusBridge eventBusBridge;
    private final McpHostWorkLane hostWork;
    private final McpHostWorkLane awaitLane;
    /**
     * Session-scoped state released when a session closes or idles out. Every stateful domain
     * registers one callback here, so a new session starts with the full retention budget and a
     * client that never sends {@code DELETE} cannot exhaust it.
     */
    private volatile List<Consumer<String>> sessionCleanups;

    private volatile List<Registration> eventRegistrations = List.of();

    private final AtomicBoolean closed = new AtomicBoolean();

    private McpHttpServer(
            final HttpServer server,
            final ExecutorService executor,
            final ExecutorService sseExecutor,
            final ExecutorService awaitExecutor,
            final PluginLogger logger,
            final McpProtocol protocol,
            final McpToolCatalog tools,
            final McpAccessToken accessToken,
            final Path connectionFile,
            final Path bridgeFile,
            final URI endpoint,
            final Optional<McpStdioLaunch> stdioLaunch,
            final WindowRateLimiter rateLimiter,
            final boolean requireAuthForRead,
            final McpSessionRegistry sessions,
            final McpFileGrantDomain fileGrants,
            final McpAtlasDomain atlas,
            final McpMocExportDomain mocExport,
            final McpConnectionHistory history,
            final List<Consumer<String>> sessionCleanups) {
        this.server = server;
        this.executor = executor;
        this.sseExecutor = sseExecutor;
        this.awaitExecutor = awaitExecutor;
        this.logger = logger;
        this.protocol = protocol;
        this.tools = Objects.requireNonNull(tools, "tools");
        this.accessToken = Objects.requireNonNull(accessToken, "accessToken");
        this.connectionFile = connectionFile;
        this.bridgeFile = bridgeFile;
        this.endpoint = endpoint;
        this.stdioLaunch = Objects.requireNonNull(stdioLaunch, "stdioLaunch");
        this.rateLimiter = rateLimiter;
        this.requireAuthForRead = requireAuthForRead;
        this.sessionIdleTimeout = Duration.ofMinutes(DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES);
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.fileGrants = Objects.requireNonNull(fileGrants, "fileGrants");
        this.atlas = Objects.requireNonNull(atlas, "atlas");
        this.mocExport = Objects.requireNonNull(mocExport, "mocExport");
        this.history = Objects.requireNonNull(history, "history");
        this.sessionCleanups = List.copyOf(Objects.requireNonNull(sessionCleanups, "sessionCleanups"));
        this.hostWork = new McpHostWorkLane(HOST_WORK_SLOTS);
        this.awaitLane = new McpHostWorkLane(MAX_AWAIT_REQUESTS);
        graphReady.countDown();
    }

    /**
     * Constructs a transport whose tool surface is installed later by {@link #installGraph}.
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
            final Path connectionFile,
            final Path bridgeFile,
            final URI endpoint,
            final Optional<McpStdioLaunch> stdioLaunch,
            final WindowRateLimiter rateLimiter,
            final boolean requireAuthForRead,
            final Duration sessionIdleTimeout) {
        this.server = server;
        this.executor = executor;
        this.sseExecutor = sseExecutor;
        this.awaitExecutor = awaitExecutor;
        this.logger = logger;
        this.accessToken = Objects.requireNonNull(accessToken, "accessToken");
        this.connectionFile = connectionFile;
        this.bridgeFile = bridgeFile;
        this.endpoint = endpoint;
        this.stdioLaunch = Objects.requireNonNull(stdioLaunch, "stdioLaunch");
        this.rateLimiter = rateLimiter;
        this.requireAuthForRead = requireAuthForRead;
        this.sessionIdleTimeout = Objects.requireNonNull(sessionIdleTimeout, "sessionIdleTimeout");
        this.sessionCleanups = List.of();
        this.hostWork = new McpHostWorkLane(HOST_WORK_SLOTS);
        this.awaitLane = new McpHostWorkLane(MAX_AWAIT_REQUESTS);
    }

    /** Installs the deferred tool surface and releases any handler waiting for it. */
    private void installGraph(
            final McpProtocol protocol,
            final McpToolCatalog tools,
            final McpSessionRegistry sessions,
            final McpFileGrantDomain fileGrants,
            final McpAtlasDomain atlas,
            final McpPsdRoundTripDomain psdRoundTrip,
            final McpMocExportDomain mocExport,
            final McpAnimationExportDomain animationExport,
            final McpLabelStyleSupport labelStyles,
            final McpConnectionHistory history,
            final McpEventBroker eventBroker,
            final McpEventBusBridge eventBusBridge,
            final List<Consumer<String>> sessionCleanups,
            final List<Registration> eventRegistrations) {
        if (closed.get()) {
            // The transport closed while the surface was warming: release what was built instead
            // of installing it onto a stopped server.
            closeRegistrations(eventRegistrations);
            eventBusBridge.close();
            eventBroker.close();
            fileGrants.close();
            atlas.close();
            psdRoundTrip.close();
            mocExport.close();
            animationExport.close();
            labelStyles.close();
            graphReady.countDown();
            return;
        }
        this.protocol = protocol;
        this.tools = tools;
        sessions.setIdleTimeout(this.sessionIdleTimeout);
        this.sessions = sessions;
        this.fileGrants = fileGrants;
        this.atlas = atlas;
        this.psdRoundTrip = psdRoundTrip;
        this.mocExport = mocExport;
        this.animationExport = animationExport;
        this.labelStyles = labelStyles;
        this.history = history;
        this.eventBroker = eventBroker;
        this.eventBusBridge = eventBusBridge;
        this.sessionCleanups = List.copyOf(sessionCleanups);
        this.eventRegistrations = List.copyOf(eventRegistrations);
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

    /**
     * Handles start.
     *
     * @param context the context
     * @return the result
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final PluginContext context) throws IOException {
        return start(context, null);
    }

    /**
     * Handles start.
     *
     * @param context the context
     * @param settings the settings
     * @return the result
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final PluginContext context, final McpPluginSettings settings)
            throws IOException {
        Objects.requireNonNull(context, "context");
        final StartupStage stage = new StartupStage();
        try {
            stage.enter("context.logger()");
            final PluginLogger logger = context.logger();
            stage.enter("context.modelObjects()");
            final ModelObjectService modelObjects = context.modelObjects();
            stage.enter("context.modelHierarchyQuery()");
            final ModelHierarchyQueryService hierarchyQuery = context.modelHierarchyQuery();
            stage.enter("context.selectionQuery()");
            final SelectionQueryService selectionQuery = context.selectionQuery();
            stage.enter("context.cubismRead()");
            final CubismReadCapabilityService read = context.cubismRead();
            stage.enter("context.services().find(CubismClipMaskService.class)");
            final CubismClipMaskService clipMasks =
                    context.services().find(CubismClipMaskService.class).orElseGet(CubismClipMaskService::unavailable);
            stage.enter("context.cubism()");
            final CubismFacade cubism = context.cubism();
            stage.enter("context.cubism().history()");
            final CubismHistory history = optionalHistory(cubism);
            stage.enter("context.services().find(WorkspaceService.class)");
            final WorkspaceService workspace =
                    context.services().find(WorkspaceService.class).orElseGet(WorkspaceService::unavailable);
            stage.enter("context.services().find(WorkspaceLayoutService.class)");
            final WorkspaceLayoutService workspaceLayout = context.services()
                    .find(WorkspaceLayoutService.class)
                    .orElseGet(WorkspaceLayoutService::unavailable);
            stage.enter("context.diagnostics()");
            final DiagnosticReport diagnostics = context.diagnostics();
            stage.enter("context.services().find(EditorCommandService.class)");
            final EditorCommandService editorCommands =
                    context.services().find(EditorCommandService.class).orElseGet(EditorCommandService::unavailable);
            stage.enter("context.services().find(ObjectMirrorRelationService.class)");
            final ObjectMirrorRelationService objectMirror = context.services()
                    .find(ObjectMirrorRelationService.class)
                    .orElseGet(ObjectMirrorRelationService::unavailable);
            stage.enter("context.services().find(ArtMeshMirrorService.class)");
            final ArtMeshMirrorService artMeshMirror =
                    context.services().find(ArtMeshMirrorService.class).orElseGet(ArtMeshMirrorService::unavailable);
            stage.enter("context.services().find(AutoMeshAlgorithmRegistry.class)");
            final AutoMeshAlgorithmRegistry autoMeshAlgorithms = context.services()
                    .find(AutoMeshAlgorithmRegistry.class)
                    .orElseGet(AutoMeshAlgorithmRegistry::unavailable);
            stage.enter("context.services().find(MeshEditService.class)");
            final MeshEditService meshEdit =
                    context.services().find(MeshEditService.class).orElseGet(MeshEditService::unavailable);
            stage.enter("context.uiScheduler()");
            final UiScheduler uiScheduler = context.uiScheduler();
            stage.enter("context.userFiles()");
            final UserFileAccessService userFiles = context.userFiles();
            stage.enter("context.eventBus()");
            final EventBus eventBus = optionalEventBus(context);
            stage.enter("context.paths().stateDir()");
            final Path stateDir = context.paths().stateDir();
            stage.enter("port property");
            final int defaultPort = settings != null ? settings.port() : DEFAULT_PORT;
            final int port = integerProperty(PORT_PROPERTY, defaultPort, MIN_PORT, MAX_PORT);
            stage.enter("requests-per-minute property");
            final int defaultRequestsPerMinute =
                    settings != null ? settings.requestsPerMinute() : DEFAULT_REQUESTS_PER_MINUTE;
            final int requestsPerMinute = integerProperty(
                    REQUESTS_PER_MINUTE_PROPERTY,
                    defaultRequestsPerMinute,
                    MIN_REQUESTS_PER_MINUTE,
                    MAX_REQUESTS_PER_MINUTE);
            stage.enter("require-auth-for-read property");
            final boolean defaultRequireAuth =
                    settings != null ? settings.requireAuthForRead() : DEFAULT_REQUIRE_AUTH_FOR_READ;
            final boolean requireAuthForRead = booleanProperty(REQUIRE_AUTH_FOR_READ_PROPERTY, defaultRequireAuth);
            stage.enter("session-idle-timeout property");
            final int defaultIdleMinutes =
                    settings != null ? settings.sessionIdleTimeoutMinutes() : DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES;
            final int sessionIdleTimeoutMinutes = integerProperty(
                    SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY,
                    defaultIdleMinutes,
                    MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                    MAX_SESSION_IDLE_TIMEOUT_MINUTES);
            stage.enter("context dependency extraction");
            return start(
                    new Dependencies(
                            logger,
                            modelObjects,
                            hierarchyQuery,
                            selectionQuery,
                            read,
                            clipMasks,
                            cubism,
                            history,
                            workspace,
                            workspaceLayout,
                            diagnostics,
                            editorCommands,
                            uiScheduler,
                            stateDir,
                            port,
                            requestsPerMinute,
                            requireAuthForRead,
                            userFiles,
                            sessionIdleTimeoutMinutes,
                            objectMirror,
                            artMeshMirror,
                            autoMeshAlgorithms,
                            meshEdit,
                            eventBus),
                    stage);
        } catch (McpStartupFailure failure) {
            throw failure;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            throw stage.failure(failure);
        }
    }

    /**
     * Handles start.
     *
     * @param dependencies the dependencies
     * @return the result
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final Dependencies dependencies) throws IOException {
        return start(dependencies, new StartupStage());
    }

    private static McpHttpServer start(final Dependencies dependencies, final StartupStage stage) throws IOException {
        final Dependencies checked = Objects.requireNonNull(dependencies, "dependencies");
        final PluginLogger logger = checked.logger();
        HttpServer server = null;
        ExecutorService executor = null;
        ExecutorService sseExecutor = null;
        ExecutorService awaitExecutor = null;
        McpHttpServer transport = null;
        try {
            stage.enter("numeric loopback resolution");
            final InetAddress loopback = InetAddress.getByName("127.0.0.1");
            stage.enter("socket-address construction");
            final InetSocketAddress address = new InetSocketAddress(loopback, checked.port());
            stage.enter("HTTP server create/bind");
            server = HttpServer.create(address, 0);

            stage.enter("executor/transport construction");
            executor = Executors.newFixedThreadPool(HTTP_THREADS, new DaemonThreadFactory("turboism-mcp-http-"));
            sseExecutor = Executors.newFixedThreadPool(
                    McpEventBroker.MAX_TOTAL_STREAMS, new DaemonThreadFactory("turboism-mcp-sse-"));
            awaitExecutor =
                    Executors.newFixedThreadPool(MAX_AWAIT_REQUESTS, new DaemonThreadFactory("turboism-mcp-await-"));
            server.setExecutor(executor);
            final int actualPort = server.getAddress().getPort();
            final URI endpoint = URI.create("http://127.0.0.1:" + actualPort + "/mcp");
            final Path connectionFile = checked.stateDir().resolve("mcp-connection.json");
            stage.enter("access-token publication");
            final McpAccessToken accessToken = McpAccessToken.loadOrCreate(checked.stateDir(), logger::warn);
            stage.enter("stdio bridge publication");
            final Path bridgeFile = McpStdioBridge.publish(checked.stateDir(), logger::warn);
            stage.enter("stdio launch descriptor");
            final Optional<McpStdioLaunch> stdioLaunch = McpStdioBridge.launch(checked.stateDir(), logger);
            stage.enter("transport construction");
            transport = new McpHttpServer(
                    server,
                    executor,
                    sseExecutor,
                    awaitExecutor,
                    logger,
                    accessToken,
                    connectionFile,
                    bridgeFile,
                    endpoint,
                    stdioLaunch,
                    new WindowRateLimiter(checked.requestsPerMinute()),
                    checked.requireAuthForRead(),
                    Duration.ofMinutes(checked.sessionIdleTimeoutMinutes()));
            stage.enter("context registration");
            server.createContext("/mcp", transport::handle);

            stage.enter("server start");
            server.start();

            stage.enter("connection-file publication");
            transport.writeConnectionFile();
            // "started" stays in this line: the endpoint is live and serving before the tool
            // surface finishes warming, and startup diagnostics key on it.
            logger.info("Turboism MCP server started on the local loopback interface (tool surface warming);"
                    + " startup profile:" + stage.profile());
            startToolSurfaceWarmup(transport, checked);
            return transport;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            final String profile = stage.profile();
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
            final McpStartupFailure reported = stage.failure(failure, profile);
            throw reported;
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
    private static void startToolSurfaceWarmup(final McpHttpServer transport, final Dependencies checked) {
        final Thread warmup = new Thread(
                () -> {
                    final long startedNanos = System.nanoTime();
                    try {
                        final GraphParts parts = buildGraph(checked);
                        transport.installGraph(
                                parts.protocol(),
                                parts.tools(),
                                parts.sessions(),
                                parts.fileGrants(),
                                parts.atlas(),
                                parts.psdRoundTrip(),
                                parts.mocExport(),
                                parts.animationExport(),
                                parts.labelStyles(),
                                parts.history(),
                                parts.eventBroker(),
                                parts.eventBusBridge(),
                                parts.sessionCleanups(),
                                parts.eventRegistrations());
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

    /** Deferred tool surface: everything a request handler needs once the editor is ready. */
    private record GraphParts(
            McpProtocol protocol,
            McpToolCatalog tools,
            McpSessionRegistry sessions,
            McpFileGrantDomain fileGrants,
            McpAtlasDomain atlas,
            McpPsdRoundTripDomain psdRoundTrip,
            McpMocExportDomain mocExport,
            McpAnimationExportDomain animationExport,
            McpLabelStyleSupport labelStyles,
            McpConnectionHistory history,
            McpEventBroker eventBroker,
            McpEventBusBridge eventBusBridge,
            List<Consumer<String>> sessionCleanups,
            List<Registration> eventRegistrations) {}

    /**
     * Builds the production MCP tool catalog for the supplied server dependencies.
     *
     * @param dependencies server dependencies used to assemble the tool graph
     * @return the assembled production tool catalog
     */
    public static McpToolCatalog productionToolCatalog(final Dependencies dependencies) {
        return buildGraph(Objects.requireNonNull(dependencies, "dependencies")).tools();
    }

    private static GraphParts buildGraph(final Dependencies checked) {
        final PluginLogger logger = checked.logger();
        final McpExecutionBridge execution = new McpExecutionBridge(checked.uiScheduler());
        final McpEventBroker eventBroker = new McpEventBroker();
        final McpEventBusBridge eventBusBridge = McpEventBusBridge.attach(checked.eventBus(), eventBroker);
        final McpLabelStyleSupport labelStyles = new McpLabelStyleSupport();
        final McpTools legacyTools = new McpTools(
                checked.modelObjects(),
                checked.cubism(),
                checked.hierarchyQuery(),
                checked.selectionQuery(),
                checked.read(),
                checked.clipMasks(),
                logger,
                execution);
        final McpProductionDomainCatalog production = new McpProductionDomainCatalog(legacyTools);
        final McpParameterDomain parameters = new McpParameterDomain(checked.cubism(), execution, labelStyles);
        final McpResourceCatalog parameterResources = parameters.resourceCatalog();
        final McpGlueDomain glues = new McpGlueDomain(checked.cubism(), execution);
        final McpArtPathDomain artPaths = new McpArtPathDomain(checked.cubism(), execution);
        final McpTextureDomain textures = new McpTextureDomain(checked.cubism());
        final McpPsdRoundTripDomain psdRoundTrip =
                new McpPsdRoundTripDomain(checked.cubism(), execution, eventBroker::publishJobCompleted);
        final McpDrawableDomain drawables = new McpDrawableDomain(checked.cubism(), execution);
        final McpFileGrantDomain fileGrants =
                new McpFileGrantDomain(checked.userFiles(), execution, eventBroker::publishJobCompleted);
        final McpHead3dLibrary head3d = new McpHead3dLibrary(checked.userFiles(), fileGrants, execution);
        final McpRenderDomain render = new McpRenderDomain(checked.cubism(), execution);
        final McpVisualInspectDomain visualInspect = new McpVisualInspectDomain(checked.cubism(), execution, render);
        final McpPoseGridDomain poses =
                new McpPoseGridDomain(checked.cubism(), execution, render, head3d, eventBroker::publishJobCompleted);
        final McpAuthoringSnapshotStore authoringSnapshots = new McpAuthoringSnapshotStore();
        final McpStoredAuthoringDomain storedAuthoring =
                new McpStoredAuthoringDomain(checked.cubism(), execution, authoringSnapshots);
        final McpSpatialSummaryDomain spatialSummary = new McpSpatialSummaryDomain(execution, storedAuthoring::context);
        final McpPhysicsDomain physics = new McpPhysicsDomain(
                checked.cubism(), checked.userFiles(), fileGrants, execution, storedAuthoring::context);
        final McpExpressionPoseTools expressionPose =
                new McpExpressionPoseTools(checked.cubism(), fileGrants, execution);
        final McpOwHitAreaTools owHitAreas = new McpOwHitAreaTools(checked.cubism(), execution);
        final McpShapeCopyPasteTools shapeCopyPaste = new McpShapeCopyPasteTools(checked.cubism(), execution);
        final McpOwMotionTools owMotions = new McpOwMotionTools(checked.cubism(), fileGrants, execution);
        final McpOwUserDataTools owUserData = new McpOwUserDataTools(checked.cubism(), fileGrants, execution);
        final McpOwModelSettingsTools owModelSettings =
                new McpOwModelSettingsTools(checked.cubism(), fileGrants, execution);
        final McpOwPreviewTools owPreview = new McpOwPreviewTools(checked.cubism(), execution);
        final McpOwProjectTools owProject = new McpOwProjectTools(checked.cubism(), fileGrants, execution);
        final McpOwDiagnosticsTools owDiagnostics = new McpOwDiagnosticsTools(checked.cubism(), execution);
        final McpAutoYureDomain autoYure = new McpAutoYureDomain(execution, storedAuthoring::context);
        final McpDeformerLifecycleDomain deformerLifecycle =
                new McpDeformerLifecycleDomain(execution, storedAuthoring::context);
        final McpRotate3DDomain rotate3d = new McpRotate3DDomain(execution, storedAuthoring::context);
        final McpParameterControllerDomain parameterControllers =
                new McpParameterControllerDomain(execution, storedAuthoring::context);
        final McpAutoFaceDomain autoFace = new McpAutoFaceDomain(execution, storedAuthoring::context);
        final McpEffectParameterGroupsDomain effectParameterGroups =
                new McpEffectParameterGroupsDomain(execution, storedAuthoring::context);
        final McpMotionSyncDomain motionSync = new McpMotionSyncDomain(
                checked.userFiles(), fileGrants, execution, storedAuthoring::context, checked.cubism()::motionSync);
        final McpValidationDomain validation = new McpValidationDomain(execution, storedAuthoring::context);
        final McpDocumentLifecycleDomain documents = new McpDocumentLifecycleDomain(
                checked.cubism(),
                checked.editorCommands(),
                execution,
                () -> storedAuthoring.context().binding());
        final McpDocumentFileDomain documentFiles = new McpDocumentFileDomain(
                checked.editorCommands(),
                fileGrants,
                execution,
                () -> storedAuthoring.context().binding(),
                documents,
                checked.cubism()::partPackages);
        final McpSourcePropertiesDomain properties = new McpSourcePropertiesDomain(
                checked.cubism(), execution, authoringSnapshots, storedAuthoring::context, labelStyles);
        final McpAtlasDomain atlas = new McpAtlasDomain(
                checked.cubism(), execution, storedAuthoring::context, eventBroker::publishJobCompleted);
        final McpMocExportDomain mocExport = new McpMocExportDomain(
                checked.cubism(),
                checked.userFiles(),
                fileGrants,
                execution,
                storedAuthoring::context,
                eventBroker::publishJobCompleted);
        final McpAnimationDomain animations = new McpAnimationDomain(checked.cubism(), execution, fileGrants);
        final McpAnimationExportDomain animationExport = new McpAnimationExportDomain(
                checked.cubism(),
                checked.userFiles(),
                fileGrants,
                execution,
                checked.editorCommands(),
                eventBroker::publishJobCompleted);
        final McpExportPreflightDomain exportPreflight = new McpExportPreflightDomain(checked.cubism(), execution);
        final McpParameterStructureDomain parameterStructure =
                new McpParameterStructureDomain(execution, storedAuthoring::context);
        final McpArtMeshGeometryDomain meshGeometry = new McpArtMeshGeometryDomain(
                checked.cubism(),
                checked.selectionQuery(),
                checked.autoMeshAlgorithms(),
                execution,
                storedAuthoring::context);
        final McpAutoMeshAlgorithmDomain autoMeshAlgorithms =
                new McpAutoMeshAlgorithmDomain(checked.autoMeshAlgorithms(), execution);
        final McpMeshEditDomain meshEdit =
                new McpMeshEditDomain(checked.meshEdit(), execution, storedAuthoring::context);
        final McpBlendShapeDomain blendShapes =
                new McpBlendShapeDomain(checked.cubism(), execution, storedAuthoring::context);
        final McpParameterInterpolationDomain parameterInterpolation =
                new McpParameterInterpolationDomain(checked.cubism(), execution, storedAuthoring::context);
        final McpSkinningDomain skinning = new McpSkinningDomain(checked.cubism(), execution);
        final McpDeformPathDomain deformPaths =
                new McpDeformPathDomain(checked.cubism(), execution, storedAuthoring::context);
        final McpModelTemplateDomain templates =
                new McpModelTemplateDomain(checked.cubism(), checked.userFiles(), fileGrants, execution);
        final McpMaskDomain masks =
                new McpMaskDomain(checked.cubism(), execution, storedAuthoring::context, System::nanoTime, fileGrants);
        final McpMirrorDomain mirror = new McpMirrorDomain(
                checked.cubism(), checked.objectMirror(), checked.artMeshMirror(), execution, storedAuthoring::context);
        final McpKeyformWriteDomain keyforms = new McpKeyformWriteDomain(
                checked.cubism(), execution, authoringSnapshots, storedAuthoring::context, head3d);
        final McpHistoryCommandDomain historyCommands =
                new McpHistoryCommandDomain(checked.history(), checked.editorCommands(), execution);
        final McpExternalAppLinkDomain externalAppLink = new McpExternalAppLinkDomain(checked.cubism(), execution);
        final McpRuntimeDiagnostics runtimeDiagnostics = new McpRuntimeDiagnostics();
        final McpDiagnosticsDomain diagnostics = new McpDiagnosticsDomain(
                checked.cubism(),
                checked.workspace(),
                checked.workspaceLayout(),
                checked.diagnostics(),
                runtimeDiagnostics,
                parameterResources,
                execution);
        final McpReferenceDomain references = new McpReferenceDomain(
                checked.cubism(),
                execution,
                documents,
                McpToolCatalog.combine(spatialSummary.tools(), parameterStructure.tools()));
        final McpDraftStore drafts = new McpDraftStore();
        final List<Registration> eventRegistrations = List.of(
                checked.eventBus().subscribe(HistoryLifecycleEvent.class, drafts::onHistoryLifecycle),
                checked.eventBus().subscribe(ProjectDocumentLifecycleEvent.class, drafts::onProjectDocumentLifecycle),
                checked.eventBus()
                        .subscribe(
                                ProjectDocumentLifecycleEvent.After.class, spatialSummary::onProjectDocumentLifecycle));
        final AuthoringTransactionService authoringTransactions = optionalAuthoringTransactions(checked.cubism());
        final McpToolCatalog tools = McpTransactionDomain.attach(
                McpToolCatalog.combine(
                        production.tools(),
                        parameters.toolCatalog(),
                        parameterStructure.tools(),
                        documents.tools(),
                        historyCommands.tools(),
                        externalAppLink.tools(),
                        glues.tools(),
                        artPaths.tools(),
                        textures.tools(execution),
                        psdRoundTrip.tools(),
                        drawables.tools(),
                        render.tools(),
                        visualInspect.tools(),
                        poses.tools(),
                        storedAuthoring.tools(),
                        spatialSummary.tools(),
                        physics.tools(),
                        expressionPose.tools(),
                        owHitAreas.tools(),
                        shapeCopyPaste.tools(),
                        owMotions.tools(),
                        owUserData.tools(),
                        owModelSettings.tools(),
                        owPreview.tools(),
                        owProject.tools(),
                        owDiagnostics.tools(),
                        autoYure.tools(),
                        deformerLifecycle.tools(),
                        rotate3d.tools(),
                        parameterControllers.tools(),
                        autoFace.tools(),
                        effectParameterGroups.tools(),
                        motionSync.tools(),
                        validation.tools(),
                        meshGeometry.tools(),
                        autoMeshAlgorithms.tools(),
                        meshEdit.tools(),
                        blendShapes.tools(),
                        parameterInterpolation.tools(),
                        skinning.tools(),
                        deformPaths.tools(),
                        templates.tools(),
                        keyforms.tools(),
                        masks.tools(),
                        mirror.tools(),
                        properties.tools(),
                        atlas.tools(),
                        mocExport.tools(),
                        exportPreflight.tools(),
                        animations.tools(),
                        animationExport.tools(),
                        fileGrants.tools(),
                        head3d.tools(),
                        documentFiles.tools(),
                        references.tools()),
                authoringTransactions,
                execution,
                catalog -> runtimeDiagnostics.observe(references.protect(McpToolCatalog.combine(
                        catalog, new McpReferenceTransfers(references, catalog, execution).tools()))),
                toolSource -> new McpDraftDomain(
                                toolSource, authoringTransactions, checked.cubism(), drafts, authoringSnapshots)
                        .tools(execution));
        final McpResourceCatalog resources = runtimeDiagnostics.observe(McpResourceCatalog.combine(
                production.resourceCatalog(),
                diagnostics.resourceCatalog(),
                parameterResources,
                historyCommands.resources(),
                externalAppLink.resources(),
                McpGuideResources.catalog()));
        final McpConnectionHistory history = new McpConnectionHistory();
        final McpRequestRegistry requests = new McpRequestRegistry();
        final List<Consumer<String>> sessionCleanups = List.of(
                requests::dropSession,
                eventBroker::dropSession,
                fileGrants::dropSession,
                head3d::dropSession,
                atlas::dropSession,
                psdRoundTrip::dropSession,
                mocExport::dropSession,
                animations::dropSession,
                animationExport::dropSession,
                poses::dropSession,
                authoringSnapshots::dropSession,
                drafts::dropSession,
                keyforms::dropSession,
                properties::dropSession,
                blendShapes::dropSession,
                parameterStructure::dropSession,
                references::dropSession,
                documents::dropSession,
                documentFiles::dropSession);
        final McpSessionRegistry sessions = new McpSessionRegistry(
                Duration.ofMinutes(checked.sessionIdleTimeoutMinutes()), java.time.Clock.systemUTC(), session -> {
                    sessionCleanups.forEach(cleanup -> cleanup.accept(session));
                    history.record(McpConnectionHistory.Event.SESSION_EXPIRED, "", "idle timeout");
                });
        return new GraphParts(
                McpProtocol.forCatalogs(tools, resources, McpPromptCatalog.defaults(), requests, eventBroker),
                tools,
                sessions,
                fileGrants,
                atlas,
                psdRoundTrip,
                mocExport,
                animationExport,
                labelStyles,
                history,
                eventBroker,
                eventBusBridge,
                sessionCleanups,
                eventRegistrations);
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
            final boolean portable = exchange.getRequestHeaders().containsKey(TurboismMcpBridge.PORTABLE_HEADER);
            final Object request;
            try {
                final var parsed = Json.parseObject(body);
                request = portable ? protocol.canonicalRequest(parsed) : parsed;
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
                final McpProtocol.Outcome outcome = protocol.handle(request);
                if (outcome.body() == null) {
                    sendEmpty(exchange, outcome.status());
                } else {
                    McpProtocol.negotiatedVersion(outcome).ifPresent(version -> {
                        final McpSessionRegistry.Session session = sessions.create(version);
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
            if (write && exchange.getRequestHeaders().containsKey(READ_ONLY_HEADER)) {
                sendEmpty(exchange, FORBIDDEN_STATUS);
                return;
            }
            if ((write || (requireAuthForRead && requiresReadAuth(request))) && !authorized(exchange)) {
                unauthorized(exchange);
                return;
            }
            history.record(McpConnectionHistory.Event.REQUEST, "", requestMethod(request));
            if (awaitsJob(request) || awaitsInFlightIdempotent(request, session.id())) {
                handedOff = handOffJobAwait(exchange, request, session.id(), portable);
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
                outcome = protocol.handle(request, session.id(), portable);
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
            final HttpExchange exchange, final Object request, final String sessionId, final boolean portable)
            throws IOException {
        if (closed.get() || !awaitLane.tryEnter()) {
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
        try {
            awaitExecutor.execute(() -> runJobAwait(exchange, request, sessionId, portable));
            return true;
        } catch (RejectedExecutionException rejected) {
            awaitLane.exit();
            exchange.getResponseHeaders().set(RETRY_AFTER_HEADER, "1");
            sendEmpty(exchange, 503);
            return false;
        }
    }

    private void runJobAwait(
            final HttpExchange exchange, final Object request, final String sessionId, final boolean portable) {
        try (exchange) {
            final McpProtocol.Outcome outcome = protocol.handle(request, sessionId, portable);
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
        final McpToolCatalog current = tools;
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
        final McpToolCatalog current = tools;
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

    /** @return installed tool catalog; test support only */
    McpToolCatalog toolCatalog() {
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
        final LinkedHashMap<String, Object> content = new LinkedHashMap<>();
        content.put("transport", "streamable-http");
        content.put("endpoint", endpoint.toString());
        content.put("protocolVersion", McpProtocol.VERSION);
        content.put(
                "authentication",
                Map.of(
                        "scheme",
                        "bearer",
                        "scope",
                        requireAuthForRead
                                ? "tools/call, resources/read, discovery methods, and DELETE"
                                : "mutating tools/call methods and DELETE",
                        "tokenFile",
                        McpAccessToken.FILE_NAME));
        content.put("stdio", McpStdioBridge.clientConfig(connectionFile.getParent()));
        content.put("pid", ProcessHandle.current().pid());
        content.put("startedAt", Instant.now().toString());
        McpStateFiles.publish(connectionFile, ".mcp-connection-", Json.bytes(content), logger::warn);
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
        return accessToken.accepts(exchange.getRequestHeaders().getFirst("Authorization"));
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

    private static boolean booleanProperty(final String name, final boolean defaultValue) {
        final String configured = System.getProperty(name);
        if (configured == null || configured.isBlank()) return defaultValue;
        final String normalized = configured.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) return true;
        if ("false".equals(normalized)) return false;
        throw new IllegalArgumentException(name + " must be true or false");
    }

    private static int integerProperty(
            final String name, final int defaultValue, final int minimum, final int maximum) {
        final String configured = System.getProperty(name);
        if (configured == null || configured.isBlank()) return defaultValue;
        try {
            final int value = Integer.parseInt(configured.strip());
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum);
            }
            return value;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(name + " must be an integer", failure);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        final McpEventBusBridge currentBridge = eventBusBridge;
        if (currentBridge != null) currentBridge.close();
        final McpEventBroker currentBroker = eventBroker;
        if (currentBroker != null) currentBroker.close();
        server.stop(0);
        // The tool surface may still be warming: every domain is released only when it exists,
        // and a warm-up that finishes after this point sees a closed server and exits.
        closeRegistrations(eventRegistrations);
        final McpAtlasDomain currentAtlas = atlas;
        if (currentAtlas != null) currentAtlas.close();
        final McpPsdRoundTripDomain currentPsd = psdRoundTrip;
        if (currentPsd != null) currentPsd.close();
        final McpMocExportDomain currentMoc = mocExport;
        if (currentMoc != null) currentMoc.close();
        final McpAnimationExportDomain currentAnimationExport = animationExport;
        if (currentAnimationExport != null) currentAnimationExport.close();
        final McpFileGrantDomain currentGrants = fileGrants;
        if (currentGrants != null) currentGrants.close();
        final McpLabelStyleSupport currentLabelStyles = labelStyles;
        if (currentLabelStyles != null) currentLabelStyles.close();
        awaitExecutor.shutdownNow();
        sseExecutor.shutdownNow();
        executor.shutdownNow();
        try {
            if (Files.isRegularFile(connectionFile, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isSymbolicLink(connectionFile)) {
                Files.deleteIfExists(connectionFile);
            } else if (Files.exists(connectionFile, LinkOption.NOFOLLOW_LINKS)) {
                logger.warn("Refused to remove an unsafe MCP connection file");
            }
        } catch (IOException failure) {
            logger.warn("Could not remove the MCP connection file");
        }
        logger.info("Turboism MCP server stopped");
    }

    private static void closeRegistrations(final List<Registration> registrations) {
        if (registrations == null) {
            return;
        }
        for (Registration registration : registrations) {
            if (registration != null) {
                try {
                    registration.close();
                } catch (RuntimeException ignored) {
                    // Best-effort listener unsubscription during shutdown.
                }
            }
        }
    }

    /**
     * Last-entered deterministic startup stage, advanced before every step.
     */
    private static final class StartupStage {
        private String current = "context dependency extraction";
        private final long startedNanos = System.nanoTime();
        private long markNanos = startedNanos;
        private final StringBuilder timings = new StringBuilder();

        private void enter(final String name) {
            final long now = System.nanoTime();
            timings.append(' ').append(current).append('=').append((now - markNanos) / 1_000_000L);
            markNanos = now;
            this.current = name;
        }

        private String profile() {
            final long now = System.nanoTime();
            return timings + " " + current + "=" + ((now - markNanos) / 1_000_000L) + " totalMs="
                    + ((now - startedNanos) / 1_000_000L);
        }

        private McpStartupFailure failure(final Throwable original) {
            return failure(original, "");
        }

        private McpStartupFailure failure(final Throwable original, final String profile) {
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

    /**
     * Exact-version absence of the history capability must not prevent read-only MCP startup.
     *
     * @param cubism the cubism
     * @return the result
     */
    public static CubismHistory optionalHistory(final CubismFacade cubism) {
        try {
            return cubism.history();
        } catch (CubismEditorApiUnavailableException unavailable) {
            return CubismHistory.unavailable();
        }
    }

    /**
     * Exact-version absence of this optional backend must not prevent read-only MCP startup.
     *
     * @param cubism the cubism
     * @return the result
     */
    public static AuthoringTransactionService optionalAuthoringTransactions(final CubismFacade cubism) {
        try {
            return cubism.authoringTransactions();
        } catch (CubismEditorApiUnavailableException unavailable) {
            return AuthoringTransactionService.unavailable();
        }
    }

    static EventBus optionalEventBus(final PluginContext context) {
        try {
            final EventBus bus = context.eventBus();
            return bus != null ? bus : Dependencies.noopEventBus();
        } catch (RuntimeException unavailable) {
            return Dependencies.noopEventBus();
        }
    }

    /** Cross-package type {@code Dependencies}. */
    public record Dependencies(
            PluginLogger logger,
            ModelObjectService modelObjects,
            ModelHierarchyQueryService hierarchyQuery,
            SelectionQueryService selectionQuery,
            CubismReadCapabilityService read,
            CubismClipMaskService clipMasks,
            CubismFacade cubism,
            CubismHistory history,
            WorkspaceService workspace,
            WorkspaceLayoutService workspaceLayout,
            DiagnosticReport diagnostics,
            EditorCommandService editorCommands,
            UiScheduler uiScheduler,
            Path stateDir,
            int port,
            int requestsPerMinute,
            boolean requireAuthForRead,
            UserFileAccessService userFiles,
            int sessionIdleTimeoutMinutes,
            ObjectMirrorRelationService objectMirror,
            ArtMeshMirrorService artMeshMirror,
            AutoMeshAlgorithmRegistry autoMeshAlgorithms,
            MeshEditService meshEdit,
            EventBus eventBus) {
        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         * @param userFiles the user files
         * @param sessionIdleTimeoutMinutes the session idle timeout minutes
         * @param objectMirror the object mirror
         * @param artMeshMirror the art mesh mirror
         * @param autoMeshAlgorithms the auto mesh algorithms
         * @param meshEdit the mesh edit
         */
        public Dependencies(
                PluginLogger logger,
                ModelObjectService modelObjects,
                ModelHierarchyQueryService hierarchyQuery,
                SelectionQueryService selectionQuery,
                CubismReadCapabilityService read,
                CubismClipMaskService clipMasks,
                CubismFacade cubism,
                CubismHistory history,
                WorkspaceService workspace,
                WorkspaceLayoutService workspaceLayout,
                DiagnosticReport diagnostics,
                EditorCommandService editorCommands,
                UiScheduler uiScheduler,
                Path stateDir,
                int port,
                int requestsPerMinute,
                boolean requireAuthForRead,
                UserFileAccessService userFiles,
                int sessionIdleTimeoutMinutes,
                ObjectMirrorRelationService objectMirror,
                ArtMeshMirrorService artMeshMirror,
                AutoMeshAlgorithmRegistry autoMeshAlgorithms,
                MeshEditService meshEdit) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    userFiles,
                    sessionIdleTimeoutMinutes,
                    objectMirror,
                    artMeshMirror,
                    autoMeshAlgorithms,
                    meshEdit,
                    noopEventBus());
        }

        /**
         * Handles with event bus.
         *
         * @param bus the bus
         * @return the result
         */
        public Dependencies withEventBus(final EventBus bus) {
            return new Dependencies(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    userFiles,
                    sessionIdleTimeoutMinutes,
                    objectMirror,
                    artMeshMirror,
                    autoMeshAlgorithms,
                    meshEdit,
                    bus);
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         * @param userFiles the user files
         * @param sessionIdleTimeoutMinutes the session idle timeout minutes
         * @param objectMirror the object mirror
         * @param artMeshMirror the art mesh mirror
         */
        public Dependencies(
                PluginLogger logger,
                ModelObjectService modelObjects,
                ModelHierarchyQueryService hierarchyQuery,
                SelectionQueryService selectionQuery,
                CubismReadCapabilityService read,
                CubismClipMaskService clipMasks,
                CubismFacade cubism,
                CubismHistory history,
                WorkspaceService workspace,
                WorkspaceLayoutService workspaceLayout,
                DiagnosticReport diagnostics,
                EditorCommandService editorCommands,
                UiScheduler uiScheduler,
                Path stateDir,
                int port,
                int requestsPerMinute,
                boolean requireAuthForRead,
                UserFileAccessService userFiles,
                int sessionIdleTimeoutMinutes,
                ObjectMirrorRelationService objectMirror,
                ArtMeshMirrorService artMeshMirror) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    userFiles,
                    sessionIdleTimeoutMinutes,
                    objectMirror,
                    artMeshMirror,
                    AutoMeshAlgorithmRegistry.unavailable(),
                    MeshEditService.unavailable());
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         * @param userFiles the user files
         * @param sessionIdleTimeoutMinutes the session idle timeout minutes
         */
        public Dependencies(
                PluginLogger logger,
                ModelObjectService modelObjects,
                ModelHierarchyQueryService hierarchyQuery,
                SelectionQueryService selectionQuery,
                CubismReadCapabilityService read,
                CubismClipMaskService clipMasks,
                CubismFacade cubism,
                CubismHistory history,
                WorkspaceService workspace,
                WorkspaceLayoutService workspaceLayout,
                DiagnosticReport diagnostics,
                EditorCommandService editorCommands,
                UiScheduler uiScheduler,
                Path stateDir,
                int port,
                int requestsPerMinute,
                boolean requireAuthForRead,
                UserFileAccessService userFiles,
                int sessionIdleTimeoutMinutes) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    userFiles,
                    sessionIdleTimeoutMinutes,
                    ObjectMirrorRelationService.unavailable(),
                    ArtMeshMirrorService.unavailable());
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         * @param userFiles the user files
         */
        public Dependencies(
                PluginLogger logger,
                ModelObjectService modelObjects,
                ModelHierarchyQueryService hierarchyQuery,
                SelectionQueryService selectionQuery,
                CubismReadCapabilityService read,
                CubismClipMaskService clipMasks,
                CubismFacade cubism,
                CubismHistory history,
                WorkspaceService workspace,
                WorkspaceLayoutService workspaceLayout,
                DiagnosticReport diagnostics,
                EditorCommandService editorCommands,
                UiScheduler uiScheduler,
                Path stateDir,
                int port,
                int requestsPerMinute,
                boolean requireAuthForRead,
                UserFileAccessService userFiles) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    userFiles,
                    DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES);
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         */
        public Dependencies(
                PluginLogger logger,
                ModelObjectService modelObjects,
                ModelHierarchyQueryService hierarchyQuery,
                SelectionQueryService selectionQuery,
                CubismReadCapabilityService read,
                CubismClipMaskService clipMasks,
                CubismFacade cubism,
                CubismHistory history,
                WorkspaceService workspace,
                WorkspaceLayoutService workspaceLayout,
                DiagnosticReport diagnostics,
                EditorCommandService editorCommands,
                UiScheduler uiScheduler,
                Path stateDir,
                int port,
                int requestsPerMinute,
                boolean requireAuthForRead) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    cubism,
                    history,
                    workspace,
                    workspaceLayout,
                    diagnostics,
                    editorCommands,
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    requireAuthForRead,
                    UserFileAccessService.unavailable());
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute) {
            this(
                    logger,
                    modelObjects,
                    hierarchyQuery,
                    selectionQuery,
                    read,
                    clipMasks,
                    unavailableCubism(),
                    CubismHistory.unavailable(),
                    WorkspaceService.unavailable(),
                    WorkspaceLayoutService.unavailable(),
                    emptyDiagnostics(),
                    EditorCommandService.unavailable(),
                    uiScheduler,
                    stateDir,
                    port,
                    requestsPerMinute,
                    false);
        }

        /**
         * Handles empty diagnostics.
         *
         * @return the result
         */
        public static DiagnosticReport emptyDiagnostics() {
            return new DiagnosticReport() {
                @Override
                public Instant createdAt() {
                    return null;
                }

                @Override
                public java.util.List<Problem> problems() {
                    return java.util.List.of();
                }
            };
        }

        static CubismFacade unavailableCubism() {
            return new CubismFacade() {
                @Override
                public dev.turboism.sdk.cubism.CubismRuntimeSnapshot runtime() {
                    return null;
                }

                @Override
                public java.util.Optional<dev.turboism.sdk.cubism.ProjectSnapshot> activeProject() {
                    return java.util.Optional.empty();
                }

                @Override
                public java.util.Optional<dev.turboism.sdk.cubism.DocumentSnapshot> activeDocument() {
                    return java.util.Optional.empty();
                }

                @Override
                public java.util.Optional<dev.turboism.sdk.cubism.ModelSnapshot> activeModel() {
                    return java.util.Optional.empty();
                }

                @Override
                public boolean isHostPresent() {
                    return false;
                }
            };
        }

        static EventBus noopEventBus() {
            return new EventBus() {
                @Override
                public <T extends TurboismEvent> Registration subscribe(
                        final Class<T> type, final Consumer<T> listener) {
                    return () -> {};
                }

                @Override
                public <T extends TurboismEvent> void publish(final T event) {
                    // No-op when no host EventBus is supplied.
                }
            };
        }

        /**
         * Creates a new {@code Dependencies} instance.
         *
         * @param logger the logger
         * @param modelObjects the model objects
         * @param hierarchyQuery the hierarchy query
         * @param selectionQuery the selection query
         * @param read the read
         * @param clipMasks the clip masks
         * @param cubism the cubism
         * @param history the history
         * @param workspace the workspace
         * @param workspaceLayout the workspace layout
         * @param diagnostics the diagnostics
         * @param editorCommands the editor commands
         * @param uiScheduler the ui scheduler
         * @param stateDir the state dir
         * @param port the port
         * @param requestsPerMinute the requests per minute
         * @param requireAuthForRead the require auth for read
         * @param userFiles the user files
         * @param sessionIdleTimeoutMinutes the session idle timeout minutes
         * @param objectMirror the object mirror
         * @param artMeshMirror the art mesh mirror
         * @param autoMeshAlgorithms the auto mesh algorithms
         * @param meshEdit the mesh edit
         * @param eventBus the event bus
         */
        public Dependencies {
            logger = Objects.requireNonNull(logger, "logger");
            modelObjects = Objects.requireNonNull(modelObjects, "modelObjects");
            hierarchyQuery = Objects.requireNonNull(hierarchyQuery, "hierarchyQuery");
            selectionQuery = Objects.requireNonNull(selectionQuery, "selectionQuery");
            read = Objects.requireNonNull(read, "read");
            clipMasks = Objects.requireNonNull(clipMasks, "clipMasks");
            cubism = Objects.requireNonNull(cubism, "cubism");
            history = Objects.requireNonNull(history, "history");
            workspace = Objects.requireNonNull(workspace, "workspace");
            workspaceLayout = Objects.requireNonNull(workspaceLayout, "workspaceLayout");
            diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
            editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
            userFiles = Objects.requireNonNull(userFiles, "userFiles");
            objectMirror = Objects.requireNonNull(objectMirror, "objectMirror");
            artMeshMirror = Objects.requireNonNull(artMeshMirror, "artMeshMirror");
            autoMeshAlgorithms = Objects.requireNonNull(autoMeshAlgorithms, "autoMeshAlgorithms");
            meshEdit = Objects.requireNonNull(meshEdit, "meshEdit");
            eventBus = Objects.requireNonNull(eventBus, "eventBus");
            uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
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
