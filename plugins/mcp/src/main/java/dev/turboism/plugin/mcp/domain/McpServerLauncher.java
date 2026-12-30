package dev.turboism.plugin.mcp.domain;

import dev.turboism.plugin.mcp.domain.common.McpServerLauncherDefaults;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.launcher.McpSurfaceAssembler;
import dev.turboism.plugin.mcp.support.McpPluginSettings;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpInstanceRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommandService;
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
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Composition root for assembling the MCP domain graph and launching {@link McpHttpServer}.
 */
public final class McpServerLauncher {

    /** Constant or field for port property. */
    public static final String PORT_PROPERTY = McpSurfaceAssembler.PORT_PROPERTY;
    /** Constant or field for requests per minute property. */
    public static final String REQUESTS_PER_MINUTE_PROPERTY = McpSurfaceAssembler.REQUESTS_PER_MINUTE_PROPERTY;
    /** Constant or field for require auth for read property. */
    public static final String REQUIRE_AUTH_FOR_READ_PROPERTY = McpSurfaceAssembler.REQUIRE_AUTH_FOR_READ_PROPERTY;
    /** Constant or field for session idle timeout minutes property. */
    public static final String SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY =
            McpSurfaceAssembler.SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY;
    /** Constant or field for auto port fallback property. */
    public static final String AUTO_PORT_FALLBACK_PROPERTY = McpSurfaceAssembler.AUTO_PORT_FALLBACK_PROPERTY;
    /** Constant or field for max port probe count property. */
    public static final String MAX_PORT_PROBE_COUNT_PROPERTY = McpSurfaceAssembler.MAX_PORT_PROBE_COUNT_PROPERTY;

    private McpServerLauncher() {}

    /**
     * Starts the MCP HTTP server using default settings.
     *
     * @param context plugin context
     * @return the started HTTP server
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final PluginContext context) throws IOException {
        return start(context, null);
    }

    /**
     * Starts the MCP HTTP server using the supplied plugin context and optional settings.
     *
     * @param context plugin context
     * @param settings optional plugin settings
     * @return the started HTTP server
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final PluginContext context, final McpPluginSettings settings)
            throws IOException {
        Objects.requireNonNull(context, "context");
        final McpHttpServer.StartupStage stage = new McpHttpServer.StartupStage();
        try {
            return start(fromExtracted(McpSurfaceAssembler.extractDependencies(context, settings, stage)), stage);
        } catch (McpHttpServer.McpStartupFailure failure) {
            throw failure;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            throw stage.failure(failure);
        }
    }

    /**
     * Starts the MCP HTTP server with explicit dependencies.
     *
     * @param dependencies server dependencies
     * @return the started HTTP server
     * @throws IOException if starting the HTTP server fails
     */
    public static McpHttpServer start(final Dependencies dependencies) throws IOException {
        return start(dependencies, new McpHttpServer.StartupStage());
    }

    private static McpHttpServer start(final Dependencies dependencies, final McpHttpServer.StartupStage stage)
            throws IOException {
        final Dependencies checked = Objects.requireNonNull(dependencies, "dependencies");
        final McpHttpServer server = McpHttpServer.start(
                McpSurfaceAssembler.toTransportConfig(checked),
                () -> McpSurfaceAssembler.buildSurface(
                        checked, broker -> McpEventBusBridge.attach(checked.eventBus(), broker)),
                stage);
        final McpInstanceRegistry.ActiveDocument initialDocument =
                McpSurfaceAssembler.readActiveDocument(checked.cubism());
        if (initialDocument != null) {
            server.updateActiveDocument(initialDocument);
        }
        final Registration documentSubscription = checked.eventBus()
                .subscribe(ProjectDocumentLifecycleEvent.After.class, event -> {
                    if (event != null && event.succeeded()) {
                        server.updateActiveDocument(McpSurfaceAssembler.readActiveDocument(checked.cubism()));
                    }
                });
        if (documentSubscription != null) {
            server.registerLifecycleCloseable(documentSubscription);
        }
        return server;
    }

    /**
     * Builds the production MCP tool catalog for the supplied server dependencies.
     *
     * @param dependencies server dependencies used to assemble the tool graph
     * @return the assembled production tool catalog
     */
    public static McpToolCatalog productionToolCatalog(final Dependencies dependencies) {
        final Dependencies checked = Objects.requireNonNull(dependencies, "dependencies");
        return (McpToolCatalog) McpSurfaceAssembler.buildSurface(
                        checked, broker -> McpEventBusBridge.attach(checked.eventBus(), broker))
                .tools();
    }

    /**
     * Exact-version absence of the history capability must not prevent read-only MCP startup.
     *
     * @param cubism the cubism facade
     * @return the history capability or an unavailable placeholder
     */
    public static CubismHistory optionalHistory(final CubismFacade cubism) {
        return McpSurfaceAssembler.optionalHistory(cubism);
    }

    /**
     * Exact-version absence of this optional backend must not prevent read-only MCP startup.
     *
     * @param cubism the cubism facade
     * @return the authoring transaction service or an unavailable placeholder
     */
    public static AuthoringTransactionService optionalAuthoringTransactions(final CubismFacade cubism) {
        return McpSurfaceAssembler.optionalAuthoringTransactions(cubism);
    }

    static EventBus optionalEventBus(final PluginContext context) {
        return McpSurfaceAssembler.optionalEventBus(context);
    }

    private static Dependencies fromExtracted(final McpSurfaceAssembler.ExtractedDependencies e) {
        return new Dependencies(
                e.logger(),
                e.modelObjects(),
                e.hierarchyQuery(),
                e.selectionQuery(),
                e.read(),
                e.clipMasks(),
                e.cubism(),
                e.history(),
                e.workspace(),
                e.workspaceLayout(),
                e.diagnostics(),
                e.editorCommands(),
                e.uiScheduler(),
                e.stateDir(),
                e.port(),
                e.requestsPerMinute(),
                e.requireAuthForRead(),
                e.userFiles(),
                e.sessionIdleTimeoutMinutes(),
                e.objectMirror(),
                e.artMeshMirror(),
                e.autoMeshAlgorithms(),
                e.meshEdit(),
                e.eventBus(),
                e.pluginCatalog(),
                e.pluginDevReload(),
                e.autoPortFallback(),
                e.maxPortProbeCount());
    }

    /** Dependencies required to assemble the MCP domain graph and launch {@link McpHttpServer}. */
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
            EventBus eventBus,
            PluginCatalogService pluginCatalog,
            PluginDevReloadService pluginDevReload,
            boolean autoPortFallback,
            int maxPortProbeCount)
            implements McpSurfaceAssembler.ServerDependencies {

        /**
         * Creates a {@code Dependencies} instance without plugin dev services.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param objectMirror object mirror relation service
         * @param artMeshMirror ArtMesh mirror service
         * @param autoMeshAlgorithms auto-mesh algorithm registry
         * @param meshEdit mesh edit service
         * @param eventBus host event bus
         * @param autoPortFallback whether consecutive fallback ports are probed on bind conflicts
         * @param maxPortProbeCount maximum number of consecutive fallback ports to probe
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles,
                final int sessionIdleTimeoutMinutes,
                final ObjectMirrorRelationService objectMirror,
                final ArtMeshMirrorService artMeshMirror,
                final AutoMeshAlgorithmRegistry autoMeshAlgorithms,
                final MeshEditService meshEdit,
                final EventBus eventBus,
                final boolean autoPortFallback,
                final int maxPortProbeCount) {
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
                    eventBus,
                    PluginCatalogService.unavailable(),
                    PluginDevReloadService.unavailable(),
                    autoPortFallback,
                    maxPortProbeCount);
        }

        /**
         * Creates a {@code Dependencies} instance without plugin dev services and with default port fallback settings.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param objectMirror object mirror relation service
         * @param artMeshMirror ArtMesh mirror service
         * @param autoMeshAlgorithms auto-mesh algorithm registry
         * @param meshEdit mesh edit service
         * @param eventBus host event bus
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles,
                final int sessionIdleTimeoutMinutes,
                final ObjectMirrorRelationService objectMirror,
                final ArtMeshMirrorService artMeshMirror,
                final AutoMeshAlgorithmRegistry autoMeshAlgorithms,
                final MeshEditService meshEdit,
                final EventBus eventBus) {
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
                    eventBus,
                    PluginCatalogService.unavailable(),
                    PluginDevReloadService.unavailable(),
                    McpHttpServer.DEFAULT_AUTO_PORT_FALLBACK,
                    McpHttpServer.DEFAULT_MAX_PORT_PROBE_COUNT);
        }

        /**
         * Creates a {@code Dependencies} instance with a no-op event bus.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param objectMirror object mirror relation service
         * @param artMeshMirror ArtMesh mirror service
         * @param autoMeshAlgorithms auto-mesh algorithm registry
         * @param meshEdit mesh edit service
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles,
                final int sessionIdleTimeoutMinutes,
                final ObjectMirrorRelationService objectMirror,
                final ArtMeshMirrorService artMeshMirror,
                final AutoMeshAlgorithmRegistry autoMeshAlgorithms,
                final MeshEditService meshEdit) {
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
         * Returns a copy of these dependencies with the given event bus.
         *
         * @param bus event bus
         * @return updated dependencies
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
                    bus,
                    pluginCatalog,
                    pluginDevReload,
                    autoPortFallback,
                    maxPortProbeCount);
        }

        /**
         * Returns a copy of these dependencies with the given plugin catalog and dev reload services.
         *
         * @param catalog plugin catalog service
         * @param devReload plugin dev reload service
         * @return updated dependencies
         */
        public Dependencies withPluginDevServices(
                final PluginCatalogService catalog, final PluginDevReloadService devReload) {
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
                    eventBus,
                    catalog,
                    devReload,
                    autoPortFallback,
                    maxPortProbeCount);
        }

        /**
         * Returns a copy of these dependencies with the given port fallback configuration.
         *
         * @param fallback whether consecutive fallback ports are probed on bind conflicts
         * @param probeCount maximum number of consecutive fallback ports to probe
         * @return updated dependencies
         */
        public Dependencies withPortFallback(final boolean fallback, final int probeCount) {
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
                    eventBus,
                    pluginCatalog,
                    pluginDevReload,
                    fallback,
                    probeCount);
        }

        /**
         * Creates a {@code Dependencies} instance without auto-mesh or mesh-edit services.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param objectMirror object mirror relation service
         * @param artMeshMirror ArtMesh mirror service
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles,
                final int sessionIdleTimeoutMinutes,
                final ObjectMirrorRelationService objectMirror,
                final ArtMeshMirrorService artMeshMirror) {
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
         * Creates a {@code Dependencies} instance without mirror services.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles,
                final int sessionIdleTimeoutMinutes) {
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
         * Creates a {@code Dependencies} instance with default session idle timeout.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead,
                final UserFileAccessService userFiles) {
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
                    McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES);
        }

        /**
         * Creates a {@code Dependencies} instance with unavailable user file access.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         */
        public Dependencies(
                final PluginLogger logger,
                final ModelObjectService modelObjects,
                final ModelHierarchyQueryService hierarchyQuery,
                final SelectionQueryService selectionQuery,
                final CubismReadCapabilityService read,
                final CubismClipMaskService clipMasks,
                final CubismFacade cubism,
                final CubismHistory history,
                final WorkspaceService workspace,
                final WorkspaceLayoutService workspaceLayout,
                final DiagnosticReport diagnostics,
                final EditorCommandService editorCommands,
                final UiScheduler uiScheduler,
                final Path stateDir,
                final int port,
                final int requestsPerMinute,
                final boolean requireAuthForRead) {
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
         * Creates a minimal {@code Dependencies} instance for read-only tests.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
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
         * Returns an empty diagnostic report.
         *
         * @return empty diagnostic report
         */
        public static DiagnosticReport emptyDiagnostics() {
            return McpServerLauncherDefaults.emptyDiagnostics();
        }

        /**
         * Returns an unavailable {@link CubismFacade} placeholder.
         *
         * @return unavailable Cubism facade
         */
        public static CubismFacade unavailableCubism() {
            return McpServerLauncherDefaults.unavailableCubism();
        }

        /**
         * Returns a no-op {@link EventBus}.
         *
         * @return no-op event bus
         */
        public static EventBus noopEventBus() {
            return McpServerLauncherDefaults.noopEventBus();
        }

        /**
         * Validates all dependency arguments.
         *
         * @param logger plugin logger
         * @param modelObjects model object service
         * @param hierarchyQuery hierarchy query service
         * @param selectionQuery selection query service
         * @param read Cubism read capability service
         * @param clipMasks clip mask service
         * @param cubism Cubism facade
         * @param history Cubism undo history
         * @param workspace workspace service
         * @param workspaceLayout workspace layout service
         * @param diagnostics diagnostic report
         * @param editorCommands editor command service
         * @param uiScheduler UI thread scheduler
         * @param stateDir persistent MCP state directory
         * @param port loopback TCP port
         * @param requestsPerMinute per-session request rate limit
         * @param requireAuthForRead whether read calls require authentication
         * @param userFiles user file access service
         * @param sessionIdleTimeoutMinutes idle session timeout in minutes
         * @param objectMirror object mirror relation service
         * @param artMeshMirror ArtMesh mirror service
         * @param autoMeshAlgorithms auto-mesh algorithm registry
         * @param meshEdit mesh edit service
         * @param eventBus host event bus
         * @param pluginCatalog host plugin catalog and preflight service
         * @param pluginDevReload host plugin hot-reload and enablement service
         * @param autoPortFallback whether consecutive fallback ports are probed on bind conflicts
         * @param maxPortProbeCount maximum number of consecutive fallback ports to probe
         */
        public Dependencies {
            stateDir = Objects.requireNonNull(stateDir, "stateDir")
                    .toAbsolutePath()
                    .normalize();
            McpSurfaceAssembler.validateDependencies(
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
                    userFiles,
                    objectMirror,
                    artMeshMirror,
                    autoMeshAlgorithms,
                    meshEdit,
                    eventBus,
                    pluginCatalog,
                    pluginDevReload,
                    uiScheduler,
                    port,
                    requestsPerMinute,
                    sessionIdleTimeoutMinutes,
                    maxPortProbeCount);
        }
    }
}
