package dev.turboism.plugin.mcp.domain;

import dev.turboism.plugin.mcp.domain.animation.McpAnimationDomain;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain;
import dev.turboism.plugin.mcp.domain.animation.McpAnimationFrameDomain;
import dev.turboism.plugin.mcp.domain.animation.McpExpressionPoseTools;
import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain;
import dev.turboism.plugin.mcp.domain.animation.McpOwDiagnosticsTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwHitAreaTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwModelSettingsTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwMotionTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwPreviewTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwProjectTools;
import dev.turboism.plugin.mcp.domain.animation.McpOwUserDataTools;
import dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpGuideResources;
import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpServerLauncherDefaults;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpBlendShapeDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpRotationChainDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpArtPathDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpAtlasDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpAutoFaceDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpAutoMeshAlgorithmDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpAutoYureDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpDeformPathDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpDeformerLifecycleDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpDrawableDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpGlueDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpMaskDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpMeshEditDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpMirrorDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpRotate3DDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpShapeCopyPasteTools;
import dev.turboism.plugin.mcp.domain.mesh.McpSkinningDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpSourcePropertiesDomain;
import dev.turboism.plugin.mcp.domain.mesh.McpTextureDomain;
import dev.turboism.plugin.mcp.domain.session.McpDiagnosticsDomain;
import dev.turboism.plugin.mcp.domain.session.McpDocumentFileDomain;
import dev.turboism.plugin.mcp.domain.session.McpDocumentLifecycleDomain;
import dev.turboism.plugin.mcp.domain.session.McpDraftDomain;
import dev.turboism.plugin.mcp.domain.session.McpDraftStore;
import dev.turboism.plugin.mcp.domain.session.McpEffectParameterGroupsDomain;
import dev.turboism.plugin.mcp.domain.session.McpExportPreflightDomain;
import dev.turboism.plugin.mcp.domain.session.McpExternalAppLinkDomain;
import dev.turboism.plugin.mcp.domain.session.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.domain.session.McpMocExportDomain;
import dev.turboism.plugin.mcp.domain.session.McpModelTemplateDomain;
import dev.turboism.plugin.mcp.domain.session.McpModelingSoloDomain;
import dev.turboism.plugin.mcp.domain.session.McpParameterControllerDomain;
import dev.turboism.plugin.mcp.domain.session.McpParameterDomain;
import dev.turboism.plugin.mcp.domain.session.McpParameterInterpolationDomain;
import dev.turboism.plugin.mcp.domain.session.McpParameterStructureDomain;
import dev.turboism.plugin.mcp.domain.session.McpPluginDevDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.McpPsdRoundTripDomain;
import dev.turboism.plugin.mcp.domain.session.McpReferenceDomain;
import dev.turboism.plugin.mcp.domain.session.McpReferenceTransfers;
import dev.turboism.plugin.mcp.domain.session.McpRuntimeDiagnostics;
import dev.turboism.plugin.mcp.domain.session.McpSpatialSummaryDomain;
import dev.turboism.plugin.mcp.domain.session.McpTools;
import dev.turboism.plugin.mcp.domain.validation.McpGeometryValidationDomain;
import dev.turboism.plugin.mcp.domain.validation.McpValidationDomain;
import dev.turboism.plugin.mcp.domain.visual.McpCaptureCompareDomain;
import dev.turboism.plugin.mcp.domain.visual.McpCaptureStore;
import dev.turboism.plugin.mcp.domain.visual.McpPoseGridDomain;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.plugin.mcp.support.McpPluginSettings;
import dev.turboism.plugin.mcp.transport.McpConnectionHistory;
import dev.turboism.plugin.mcp.transport.McpEventBroker;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.plugin.mcp.transport.McpInstanceRegistry;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.mcp.transport.McpSessionRegistry;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Composition root for assembling the MCP domain graph and launching {@link McpHttpServer}.
 */
public final class McpServerLauncher {

    /** Constant or field for port property. */
    public static final String PORT_PROPERTY = "turboism.mcp.port";
    /** Constant or field for requests per minute property. */
    public static final String REQUESTS_PER_MINUTE_PROPERTY = "turboism.mcp.requestsPerMinute";
    /** Constant or field for require auth for read property. */
    public static final String REQUIRE_AUTH_FOR_READ_PROPERTY = "turboism.mcp.requireAuthForRead";
    /** Constant or field for session idle timeout minutes property. */
    public static final String SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY = "turboism.mcp.sessionIdleTimeoutMinutes";
    /** Constant or field for auto port fallback property. */
    public static final String AUTO_PORT_FALLBACK_PROPERTY = "turboism.mcp.autoPortFallback";
    /** Constant or field for max port probe count property. */
    public static final String MAX_PORT_PROBE_COUNT_PROPERTY = "turboism.mcp.maxPortProbeCount";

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
            stage.enter("context.services().find(PluginCatalogService.class)");
            final PluginCatalogService pluginCatalog =
                    context.services().find(PluginCatalogService.class).orElseGet(PluginCatalogService::unavailable);
            stage.enter("context.services().find(PluginDevReloadService.class)");
            final PluginDevReloadService pluginDevReload = context.services()
                    .find(PluginDevReloadService.class)
                    .orElseGet(PluginDevReloadService::unavailable);
            stage.enter("context.paths().stateDir()");
            final Path stateDir = context.paths().stateDir();
            stage.enter("port property");
            final int defaultPort = settings != null ? settings.port() : McpHttpServer.DEFAULT_PORT;
            final int port = McpServerLauncherDefaults.integerProperty(
                    PORT_PROPERTY, defaultPort, McpHttpServer.MIN_PORT, McpHttpServer.MAX_PORT);
            stage.enter("requests-per-minute property");
            final int defaultRequestsPerMinute =
                    settings != null ? settings.requestsPerMinute() : McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE;
            final int requestsPerMinute = McpServerLauncherDefaults.integerProperty(
                    REQUESTS_PER_MINUTE_PROPERTY,
                    defaultRequestsPerMinute,
                    McpHttpServer.MIN_REQUESTS_PER_MINUTE,
                    McpHttpServer.MAX_REQUESTS_PER_MINUTE);
            stage.enter("require-auth-for-read property");
            final boolean defaultRequireAuth =
                    settings != null ? settings.requireAuthForRead() : McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
            final boolean requireAuthForRead =
                    McpServerLauncherDefaults.booleanProperty(REQUIRE_AUTH_FOR_READ_PROPERTY, defaultRequireAuth);
            stage.enter("session-idle-timeout property");
            final int defaultIdleMinutes = settings != null
                    ? settings.sessionIdleTimeoutMinutes()
                    : McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES;
            final int sessionIdleTimeoutMinutes = McpServerLauncherDefaults.integerProperty(
                    SESSION_IDLE_TIMEOUT_MINUTES_PROPERTY,
                    defaultIdleMinutes,
                    McpHttpServer.MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                    McpHttpServer.MAX_SESSION_IDLE_TIMEOUT_MINUTES);
            stage.enter("auto-port-fallback property");
            final boolean defaultAutoPortFallback =
                    settings != null ? settings.autoPortFallback() : McpHttpServer.DEFAULT_AUTO_PORT_FALLBACK;
            final boolean autoPortFallback =
                    McpServerLauncherDefaults.booleanProperty(AUTO_PORT_FALLBACK_PROPERTY, defaultAutoPortFallback);
            stage.enter("max-port-probe-count property");
            final int maxPortProbeCount = McpServerLauncherDefaults.integerProperty(
                    MAX_PORT_PROBE_COUNT_PROPERTY,
                    McpHttpServer.DEFAULT_MAX_PORT_PROBE_COUNT,
                    McpHttpServer.MIN_MAX_PORT_PROBE_COUNT,
                    McpHttpServer.MAX_MAX_PORT_PROBE_COUNT);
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
                            eventBus,
                            pluginCatalog,
                            pluginDevReload,
                            autoPortFallback,
                            maxPortProbeCount),
                    stage);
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
        final McpHttpServer.TransportConfig config = new McpHttpServer.TransportConfig(
                checked.logger(),
                checked.stateDir(),
                checked.port(),
                checked.requestsPerMinute(),
                checked.requireAuthForRead(),
                checked.sessionIdleTimeoutMinutes(),
                checked.autoPortFallback(),
                checked.maxPortProbeCount());
        final McpHttpServer server = McpHttpServer.start(config, () -> buildSurface(checked), stage);
        final McpInstanceRegistry.ActiveDocument initialDocument = readActiveDocument(checked.cubism());
        if (initialDocument != null) {
            server.updateActiveDocument(initialDocument);
        }
        final Registration documentSubscription = checked.eventBus()
                .subscribe(ProjectDocumentLifecycleEvent.After.class, event -> {
                    if (event != null && event.succeeded()) {
                        server.updateActiveDocument(readActiveDocument(checked.cubism()));
                    }
                });
        if (documentSubscription != null) {
            server.registerLifecycleCloseable(documentSubscription);
        }
        return server;
    }

    private static McpInstanceRegistry.ActiveDocument readActiveDocument(final CubismFacade cubism) {
        try {
            final DocumentSnapshot snapshot = cubism.activeDocument().orElse(null);
            if (snapshot == null) {
                return null;
            }
            return new McpInstanceRegistry.ActiveDocument(
                    snapshot.documentId(), snapshot.name(), snapshot.relativePath());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Builds the production MCP tool catalog for the supplied server dependencies.
     *
     * @param dependencies server dependencies used to assemble the tool graph
     * @return the assembled production tool catalog
     */
    public static McpToolCatalog productionToolCatalog(final Dependencies dependencies) {
        return (McpToolCatalog) buildSurface(Objects.requireNonNull(dependencies, "dependencies"))
                .tools();
    }

    private static McpHttpServer.Surface buildSurface(final Dependencies checked) {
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
        final var cubism = checked.cubism();
        final McpParameterDomain parameters = new McpParameterDomain(cubism, execution, labelStyles);
        final McpResourceCatalog parameterResources = parameters.resourceCatalog();
        final McpGlueDomain glues = new McpGlueDomain(cubism, execution);
        final McpArtPathDomain artPaths = new McpArtPathDomain(cubism, execution);
        final McpTextureDomain textures = new McpTextureDomain(cubism);
        final McpPsdRoundTripDomain psdRoundTrip =
                new McpPsdRoundTripDomain(cubism, execution, eventBroker::publishJobCompleted);
        final McpDrawableDomain drawables = new McpDrawableDomain(cubism, execution);
        final McpFileGrantDomain fileGrants =
                new McpFileGrantDomain(checked.userFiles(), execution, eventBroker::publishJobCompleted);
        final McpHead3dLibrary head3d = new McpHead3dLibrary(checked.userFiles(), fileGrants, execution);
        final McpRenderDomain render = new McpRenderDomain(cubism, execution);
        final McpCaptureStore captureStore = new McpCaptureStore();
        final McpVisualInspectDomain visualInspect =
                new McpVisualInspectDomain(cubism, execution, render, captureStore);
        final McpPoseGridDomain poses = new McpPoseGridDomain(
                cubism, execution, render, head3d, eventBroker::publishJobCompleted, captureStore);
        final McpCaptureCompareDomain captureCompare = new McpCaptureCompareDomain(execution, captureStore);
        final McpAuthoringSnapshotStore authoringSnapshots = new McpAuthoringSnapshotStore();
        final McpStoredAuthoringDomain storedAuthoring =
                new McpStoredAuthoringDomain(cubism, execution, authoringSnapshots);
        final McpSpatialSummaryDomain spatialSummary = new McpSpatialSummaryDomain(execution, storedAuthoring::context);
        final McpPhysicsDomain physics =
                new McpPhysicsDomain(cubism, checked.userFiles(), fileGrants, execution, storedAuthoring::context);
        final McpExpressionPoseTools expressionPose = new McpExpressionPoseTools(cubism, fileGrants, execution);
        final McpOwHitAreaTools owHitAreas = new McpOwHitAreaTools(cubism, execution);
        final McpShapeCopyPasteTools shapeCopyPaste = new McpShapeCopyPasteTools(cubism, execution);
        final McpOwMotionTools owMotions = new McpOwMotionTools(cubism, fileGrants, execution);
        final McpOwUserDataTools owUserData = new McpOwUserDataTools(cubism, fileGrants, execution);
        final McpOwModelSettingsTools owModelSettings = new McpOwModelSettingsTools(cubism, fileGrants, execution);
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
        final McpValidationDomain validation =
                new McpValidationDomain(checked.userFiles(), fileGrants, execution, storedAuthoring::context);
        final McpGeometryValidationDomain geometryValidation = new McpGeometryValidationDomain(
                authoringSnapshots, execution, storedAuthoring::context, checked.cubism(), render);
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
        final McpAnimationFrameDomain animationFrames =
                new McpAnimationFrameDomain(checked.cubism(), execution, render);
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
        final AuthoringTransactionService authoringTransactions = optionalAuthoringTransactions(checked.cubism());
        final McpMeshEditDomain meshEdit =
                new McpMeshEditDomain(checked.meshEdit(), authoringTransactions, execution, storedAuthoring::context);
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
        final McpRotationChainDomain rotationChains = new McpRotationChainDomain(
                checked.cubism(), checked.hierarchyQuery(), authoringSnapshots, execution, storedAuthoring::context);
        final McpHistoryCommandDomain historyCommands =
                new McpHistoryCommandDomain(checked.history(), checked.editorCommands(), execution);
        final McpExternalAppLinkDomain externalAppLink = new McpExternalAppLinkDomain(checked.cubism(), execution);
        final McpModelingSoloDomain modelingSolo = new McpModelingSoloDomain(checked.cubism(), execution);
        final McpPluginDevDomain pluginDev =
                new McpPluginDevDomain(checked.pluginCatalog(), checked.pluginDevReload(), fileGrants, execution);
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
                checked.eventBus().subscribe(HistoryLifecycleEvent.After.class, drafts::onHistoryLifecycle),
                checked.eventBus()
                        .subscribe(ProjectDocumentLifecycleEvent.After.class, drafts::onProjectDocumentLifecycle),
                checked.eventBus()
                        .subscribe(
                                ProjectDocumentLifecycleEvent.After.class, spatialSummary::onProjectDocumentLifecycle));
        final McpToolCatalog tools = McpTransactionDomain.attach(
                McpToolCatalog.combine(
                        production.tools(),
                        parameters.toolCatalog(),
                        parameterStructure.tools(),
                        documents.tools(),
                        historyCommands.tools(),
                        externalAppLink.tools(),
                        modelingSolo.tools(),
                        glues.tools(),
                        artPaths.tools(),
                        textures.tools(execution),
                        psdRoundTrip.tools(),
                        drawables.tools(),
                        render.tools(),
                        visualInspect.tools(),
                        poses.tools(),
                        captureCompare.tools(),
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
                        McpToolCatalog.of(List.of(geometryValidation.intervalScanTool())),
                        meshGeometry.tools(),
                        autoMeshAlgorithms.tools(),
                        meshEdit.tools(),
                        blendShapes.tools(),
                        parameterInterpolation.tools(),
                        skinning.tools(),
                        deformPaths.tools(),
                        templates.tools(),
                        keyforms.tools(),
                        rotationChains.tools(),
                        masks.tools(),
                        mirror.tools(),
                        properties.tools(),
                        atlas.tools(),
                        mocExport.tools(),
                        exportPreflight.tools(),
                        animations.tools(),
                        animationFrames.tools(),
                        animationExport.tools(),
                        fileGrants.tools(),
                        head3d.tools(),
                        documentFiles.tools(),
                        references.tools(),
                        pluginDev.tools()),
                authoringTransactions,
                execution,
                catalog -> runtimeDiagnostics.observe(references.protect(McpToolCatalog.combine(
                        catalog, new McpReferenceTransfers(references, catalog, execution).tools()))),
                toolSource -> new McpDraftDomain(toolSource, authoringTransactions, cubism, drafts, authoringSnapshots)
                        .tools(execution),
                cubism);
        final McpResourceCatalog resources = runtimeDiagnostics.observe(McpResourceCatalog.combine(
                production.resourceCatalog(),
                diagnostics.resourceCatalog(),
                parameterResources,
                historyCommands.resources(),
                externalAppLink.resources(),
                modelingSolo.resources(),
                pluginDev.resources(),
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
                captureStore::dropSession,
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
        final List<AutoCloseable> closeables = new ArrayList<>();
        closeables.add(eventBusBridge);
        closeables.addAll(eventRegistrations);
        closeables.add(atlas);
        closeables.add(psdRoundTrip);
        closeables.add(mocExport);
        closeables.add(animationExport);
        closeables.add(fileGrants);
        closeables.add(labelStyles);
        return new McpHttpServer.Surface(
                McpProtocol.forCatalogs(tools, resources, McpPromptCatalog.defaults(), requests, eventBroker),
                tools,
                sessions,
                history,
                eventBroker,
                sessionCleanups,
                List.copyOf(closeables));
    }

    /**
     * Exact-version absence of the history capability must not prevent read-only MCP startup.
     *
     * @param cubism the cubism facade
     * @return the history capability or an unavailable placeholder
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
     * @param cubism the cubism facade
     * @return the authoring transaction service or an unavailable placeholder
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
            int maxPortProbeCount) {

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
            pluginCatalog = Objects.requireNonNull(pluginCatalog, "pluginCatalog");
            pluginDevReload = Objects.requireNonNull(pluginDevReload, "pluginDevReload");
            uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
            stateDir = Objects.requireNonNull(stateDir, "stateDir")
                    .toAbsolutePath()
                    .normalize();
            if (port < McpHttpServer.MIN_PORT || port > McpHttpServer.MAX_PORT) {
                throw new IllegalArgumentException(
                        "port must be between " + McpHttpServer.MIN_PORT + " and " + McpHttpServer.MAX_PORT);
            }
            if (requestsPerMinute < 1 || requestsPerMinute > McpHttpServer.MAX_REQUESTS_PER_MINUTE) {
                throw new IllegalArgumentException(
                        "requestsPerMinute must be between 1 and " + McpHttpServer.MAX_REQUESTS_PER_MINUTE);
            }
            if (sessionIdleTimeoutMinutes < McpHttpServer.MIN_SESSION_IDLE_TIMEOUT_MINUTES
                    || sessionIdleTimeoutMinutes > McpHttpServer.MAX_SESSION_IDLE_TIMEOUT_MINUTES) {
                throw new IllegalArgumentException("sessionIdleTimeoutMinutes must be between "
                        + McpHttpServer.MIN_SESSION_IDLE_TIMEOUT_MINUTES
                        + " and "
                        + McpHttpServer.MAX_SESSION_IDLE_TIMEOUT_MINUTES);
            }
            if (maxPortProbeCount < McpHttpServer.MIN_MAX_PORT_PROBE_COUNT
                    || maxPortProbeCount > McpHttpServer.MAX_MAX_PORT_PROBE_COUNT) {
                throw new IllegalArgumentException("maxPortProbeCount must be between "
                        + McpHttpServer.MIN_MAX_PORT_PROBE_COUNT
                        + " and "
                        + McpHttpServer.MAX_MAX_PORT_PROBE_COUNT);
            }
        }
    }
}
