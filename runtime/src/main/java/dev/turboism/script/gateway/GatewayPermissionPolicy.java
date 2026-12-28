package dev.turboism.script.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.event.EventSubscriptionPermissionCatalog;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.CubismFacadeNarrowable;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkBoundaryNarrowable;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContributionService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.CubismLogService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.dialog.HostDialogAutomationService;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Explicit, fail-closed permission enforcement and context-narrowing policy for
 * {@link PythonSdkGatewaySession}.
 *
 * <p>Service-gated SDK interfaces are checked directly against {@link ServiceGateInstaller#rows()},
 * non-Cubism and core service domains are checked against explicit permission mappings, and
 * narrowed script sessions fail closed for any unknown service or method.</p>
 */
final class GatewayPermissionPolicy {

    private static final String AVAILABLE_PROBE_METHOD = "isAvailable";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String CUBISM_EDIT_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.edit.";
    private static final String APPEARANCE_MODEL_PACKAGE_PREFIX = "dev.turboism.sdk.ui.appearance.model.";

    private static final Set<String> TERMINAL_VERBS = Set.of("close", "cancel", "dispose", "release", "unregister");
    private static final Set<String> OBJECT_ZERO_ARG_READ_METHODS = Set.of("hashCode", "toString");
    private static final Set<String> EXTERNAL_APP_LINK_READ_METHODS =
            Set.of("isAvailable", "status", "activeSessions", "getAuth", "listAuthorizedClients");
    private static final Set<String> DEFORM_PATH_READ_METHODS = Set.of("inspect", "inspectTarget");
    private static final Set<String> OW_PROJECT_READ_METHODS = Set.of("capabilities", "readState");
    private static final Set<String> HOST_TABLE_SURFACE_READ_METHODS =
            Set.of("tableId", "scopeId", "rows", "subscribeRowChanges");
    private static final Set<String> HOST_PANEL_SURFACE_READ_METHODS =
            Set.of("surfaceId", "physicsParameterState", "subscribePhysicsParameterState");

    private static final Set<Class<?>> TOP_LEVEL_CORE_SERVICES = Set.of(
            PluginContext.class,
            PluginServiceDirectory.class,
            CubismFacade.class,
            EventBus.class,
            ActionRegistry.class,
            MenuRegistry.class,
            AuthoringTransactionService.class);

    private static final Set<String> CUBISM_ANY_READ_PERMISSIONS = Set.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
            PermissionIds.TURBOISM_CUBISM_MESH_READ,
            PermissionIds.TURBOISM_CUBISM_PROJECT_READ);

    private static final Set<Class<?>> UNPRIVILEGED_INFRASTRUCTURE_TYPES = Set.of(
            PluginContext.class,
            PluginServiceDirectory.class,
            PluginDescriptor.class,
            PluginLogger.class,
            PluginPaths.class,
            PluginPermission.class,
            UiScheduler.class,
            DiagnosticReport.class,
            DisposableScope.class,
            Registration.class,
            PluginLocalization.class,
            PluginTaskScheduler.class,
            ScriptService.class,
            ScriptRunHandle.class,
            RuntimeSettingsService.class,
            UiResourceService.class,
            BoundedLineReader.class,
            CancellationToken.class,
            McpHttpConnection.class,
            McpStdioLaunch.class);

    private static final Set<Class<?>> UNPRIVILEGED_DIRECTORY_SERVICES = Set.of(
            PluginLocalization.class,
            PluginTaskScheduler.class,
            ScriptService.class,
            RuntimeSettingsService.class,
            UiResourceService.class);

    private static final Set<String> UI_HOST_UNPRIVILEGED_METHODS =
            Set.of("currentColorMode", "hostLocale", "onUiHostReady", "themeTokens");

    private static final Map<String, String> UI_HOST_METHOD_PERMISSIONS = Map.ofEntries(
            Map.entry("contextSource", PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ),
            Map.entry("viewport", PermissionIds.TURBOISM_UI_VIEWPORT_READ),
            Map.entry("requestFile", PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
            Map.entry("createNewAnimationProject", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
            Map.entry("contributeSettings", PermissionIds.TURBOISM_UI_SETTINGS_CONTRIBUTE),
            Map.entry("notifyStatus", PermissionIds.TURBOISM_UI_STATUS_NOTIFY),
            Map.entry("notifyCanvasHint", PermissionIds.TURBOISM_UI_CANVAS_HINT),
            Map.entry("notifyDismissibleCanvasHint", PermissionIds.TURBOISM_UI_CANVAS_HINT),
            Map.entry("showCanvasHintWhile", PermissionIds.TURBOISM_UI_CANVAS_HINT),
            Map.entry("contributeOverlay", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
            Map.entry("contributeBoundingBoxOverlayButton", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
            Map.entry("openDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("confirmDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("choose", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openChoiceDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openFormDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openSelectionTableDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openColorPicker", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openDirectory", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openProgressDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("openCardWindow", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            Map.entry("contributeEmbeddedPanel", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("contributeRecentProjectBoard", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("contributeCollapsibleSection", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("activateEmbeddedPanel", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("activateEmbeddedPanelFloating", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("listPaletteTabs", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("openPaletteFlyout", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            Map.entry("contributeContextMenu", PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE),
            Map.entry("contributeMainToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            Map.entry("contributeHorizontalToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            Map.entry("contributeVerticalToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            Map.entry("contributePaletteToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE),
            Map.entry("contributePaletteFilter", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE));

    private static final Map<Class<?>, Map<String, ServiceGate>> SERVICE_GATE_ROWS_BY_API = indexServiceGateRows();
    private static final String STATIC_PERMISSION_MANIFEST_RESOURCE = "python-sdk-static-permission-manifest.json";
    private static final StaticPermissionManifest STATIC_PERMISSION_MANIFEST = loadStaticPermissionManifest();

    private static final HandleCapabilityScope SCOPE_EVENT_PUBLISH =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_PUBLISH);
    private static final HandleCapabilityScope SCOPE_EVENT_SUBSCRIBE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
    private static final HandleCapabilityScope SCOPE_ACTION_INVOKE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_INVOKE);
    private static final HandleCapabilityScope SCOPE_ACTION_REGISTER =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_REGISTER);
    private static final HandleCapabilityScope SCOPE_ACTION_READ = HandleCapabilityScope.readOnlyAny(
            Set.of(PermissionIds.TURBOISM_ACTION_INVOKE, PermissionIds.TURBOISM_ACTION_REGISTER));
    private static final HandleCapabilityScope SCOPE_UI_MENU_CONTRIBUTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_USER_FILE_REQUEST = HandleCapabilityScope.full(
            Set.of(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
            Set.of(PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE));
    private static final HandleCapabilityScope SCOPE_FILE_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_FILE_READ);
    private static final HandleCapabilityScope SCOPE_FILE_WRITE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_FILE_WRITE);
    private static final HandleCapabilityScope SCOPE_CONFIG_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
    private static final HandleCapabilityScope SCOPE_CONFIG_WRITE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
    private static final HandleCapabilityScope SCOPE_PROJECT_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
    private static final HandleCapabilityScope SCOPE_UI_TOOLBAR_MAIN =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_TOOLBAR_PALETTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_TOOLBAR_MESH =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_CONTEXT_MENU =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_PANEL =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_DIALOG_AUTOMATE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE);
    private static final HandleCapabilityScope SCOPE_UI_DIALOG_CONTRIBUTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_APPEARANCE_READ = HandleCapabilityScope.readOnlyAny(
            Set.of(PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY));
    private static final HandleCapabilityScope SCOPE_UI_APPEARANCE_MODIFY =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
    private static final HandleCapabilityScope SCOPE_CUBISM_MODEL_WRITE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
    private static final HandleCapabilityScope SCOPE_CUBISM_MODEL_OBSERVE_READ = HandleCapabilityScope.readOnlyAny(
            Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
    private static final HandleCapabilityScope SCOPE_CUBISM_MODEL_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_MODEL_READ);
    private static final HandleCapabilityScope SCOPE_CUBISM_ANY_READ =
            HandleCapabilityScope.readOnlyAny(CUBISM_ANY_READ_PERMISSIONS);
    private static final HandleCapabilityScope SCOPE_HOST_UNSAFE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_HOST_UNSAFE);
    private static final HandleCapabilityScope SCOPE_UI_SCENE_TABLE =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
    private static final HandleCapabilityScope SCOPE_RECENT_FILE_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
    private static final HandleCapabilityScope SCOPE_UI_VIEWPORT_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_VIEWPORT_READ);
    private static final HandleCapabilityScope SCOPE_UI_RECENT_PREVIEW_CONTRIBUTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
    private static final HandleCapabilityScope SCOPE_UI_RECENT_PREVIEW_READ = HandleCapabilityScope.readOnlyAny(Set.of(
            PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE));
    private static final HandleCapabilityScope SCOPE_UI_RECENT_PREVIEW_MANAGE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
    private static final HandleCapabilityScope SCOPE_CUBISM_LOG_OBSERVE =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
    private static final HandleCapabilityScope SCOPE_MCP_CONNECTION_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_MCP_CONNECTION_READ);
    private static final HandleCapabilityScope SCOPE_MCP_CONNECTION_PUBLISH =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
    private static final HandleCapabilityScope SCOPE_PERFORMANCE_STATS_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
    private static final HandleCapabilityScope SCOPE_CUBISM_BACKUP_OBSERVE =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
    private static final HandleCapabilityScope SCOPE_CUBISM_EDIT =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_EDIT);
    private static final HandleCapabilityScope SCOPE_NETWORK_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_NETWORK);
    private static final HandleCapabilityScope SCOPE_NETWORK_PROCESS = HandleCapabilityScope.full(
            Set.of(PermissionIds.TURBOISM_NETWORK, PermissionIds.TURBOISM_PROCESS), Set.of());
    private static final HandleCapabilityScope SCOPE_CUBISM_MODEL_WRITE_AND_EDIT = HandleCapabilityScope.full(
            Set.of(
                    PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                    PermissionIds.TURBOISM_CUBISM_EDIT),
            Set.of());
    private static final HandleCapabilityScope SCOPE_UI_FILE_CHOOSER_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
    private static final HandleCapabilityScope SCOPE_AUTOMESH_CONTRIBUTE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);

    private static final Map<String, PermissionDecision> UI_HOST_DECISIONS = buildUiHostDecisions();
    private static final Map<Class<?>, ServiceGateBinding> SERVICE_GATE_BINDINGS_BY_API = buildServiceGateBindings();

    private static final ReflectCaches.PerClassCache<ClassPermissionMetadata> CLASS_METADATA =
            ReflectCaches.perClass(GatewayPermissionPolicy::computeClassMetadata);

    private GatewayPermissionPolicy() {}

    private static Map<String, PermissionDecision> buildUiHostDecisions() {
        final Map<String, PermissionDecision> map = new LinkedHashMap<>();
        for (final String method : UI_HOST_UNPRIVILEGED_METHODS) {
            map.put(method, PermissionDecision.allow(HandleCapabilityScope.unprivilegedReadOnly()));
        }
        for (final Map.Entry<String, String> entry : UI_HOST_METHOD_PERMISSIONS.entrySet()) {
            final String requiredPermission = entry.getValue();
            final HandleCapabilityScope scope = (PermissionIds.TURBOISM_UI_VIEWPORT_READ.equals(requiredPermission)
                            || PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ.equals(requiredPermission))
                    ? HandleCapabilityScope.readOnly(requiredPermission)
                    : HandleCapabilityScope.full(requiredPermission);
            map.put(entry.getKey(), PermissionDecision.requireOne(requiredPermission, scope));
        }
        return Map.copyOf(map);
    }

    private static Map<Class<?>, ServiceGateBinding> buildServiceGateBindings() {
        final Map<Class<?>, ServiceGateBinding> map = new LinkedHashMap<>();
        for (final Map.Entry<Class<?>, Map<String, ServiceGate>> entry : SERVICE_GATE_ROWS_BY_API.entrySet()) {
            final Class<?> api = entry.getKey();
            final Map<String, ServiceGate> rows = entry.getValue();
            final String capabilityPermission = capabilityWritePermissionFor(api);
            final Map<String, PermissionDecision> decisions = new LinkedHashMap<>(rows.size() * 2);
            for (final Map.Entry<String, ServiceGate> rowEntry : rows.entrySet()) {
                final ServiceGate row = rowEntry.getValue();
                final PermissionDecision decision;
                if (row.access() == ServiceGate.Access.TERMINAL) {
                    decision = PermissionDecision.allow(null);
                } else if (row.permissionId() != null) {
                    final HandleCapabilityScope scope = row.access() == ServiceGate.Access.READ
                            ? HandleCapabilityScope.readOnly(row.permissionId())
                            : HandleCapabilityScope.full(row.permissionId());
                    decision = PermissionDecision.requireOne(row.permissionId(), scope);
                } else if (row.access() == ServiceGate.Access.WRITE) {
                    if (capabilityPermission != null) {
                        decision = PermissionDecision.requireOne(
                                capabilityPermission, HandleCapabilityScope.full(capabilityPermission));
                    } else {
                        decision = PermissionDecision.denyWhenNarrowed(
                                "Narrowed script session denied capability-gated write "
                                        + api.getName()
                                        + "#"
                                        + row.method(),
                                HandleCapabilityScope.unprivileged());
                    }
                } else {
                    decision = PermissionDecision.allow(HandleCapabilityScope.unprivilegedReadOnly());
                }
                decisions.put(rowEntry.getKey(), decision);
            }
            map.put(api, new ServiceGateBinding(api, Map.copyOf(decisions), collectZeroArgTerminals(api)));
        }
        return Map.copyOf(map);
    }

    private static ClassPermissionMetadata computeClassMetadata(final Class<?> concreteClass) {
        final List<Class<?>> publicSdkTypes = computePublicSdkTypes(concreteClass);
        final String primarySdkTypeName = publicSdkTypes.isEmpty()
                ? Object.class.getName()
                : publicSdkTypes.get(0).getName();

        final List<ServiceGateBinding> serviceGates = new ArrayList<>();
        boolean topLevelService = false;
        boolean cubismSdkType = CubismFacade.class.isAssignableFrom(concreteClass);
        boolean cubismEditType = false;
        boolean appearanceModelType = false;
        boolean unprivilegedInfrastructure = PluginContext.class.isAssignableFrom(concreteClass)
                || PluginServiceDirectory.class.isAssignableFrom(concreteClass)
                || Registration.class.isAssignableFrom(concreteClass)
                || DisposableScope.class.isAssignableFrom(concreteClass);
        final Set<String> publicSdkZeroArgTerminals = new LinkedHashSet<>();

        for (final Class<?> sdkType : publicSdkTypes) {
            final ServiceGateBinding binding = SERVICE_GATE_BINDINGS_BY_API.get(sdkType);
            if (binding != null) {
                serviceGates.add(binding);
                topLevelService = true;
            } else if (!topLevelService && isTopLevelServiceType(sdkType)) {
                topLevelService = true;
            }
            final String name = sdkType.getName();
            if (!cubismSdkType && name.startsWith(CUBISM_SDK_PACKAGE_PREFIX)) {
                cubismSdkType = true;
            }
            if (!cubismEditType && name.startsWith(CUBISM_EDIT_PACKAGE_PREFIX)) {
                cubismEditType = true;
            }
            if (!appearanceModelType && name.startsWith(APPEARANCE_MODEL_PACKAGE_PREFIX)) {
                appearanceModelType = true;
            }
            if (!unprivilegedInfrastructure && UNPRIVILEGED_INFRASTRUCTURE_TYPES.contains(sdkType)) {
                unprivilegedInfrastructure = true;
            }
            publicSdkZeroArgTerminals.addAll(collectZeroArgTerminals(sdkType));
        }

        final boolean isRecord = Record.class.isAssignableFrom(concreteClass);
        final ExplicitDomain preFacadeDomain = resolvePreFacadeExplicitDomain(concreteClass, appearanceModelType);
        final boolean cubismFacadeBeforeExplicitDomain;
        final ExplicitDomain explicitDomain;
        if (preFacadeDomain != ExplicitDomain.NONE) {
            cubismFacadeBeforeExplicitDomain = false;
            explicitDomain = preFacadeDomain;
        } else {
            cubismFacadeBeforeExplicitDomain = CubismFacade.class.isAssignableFrom(concreteClass);
            explicitDomain = resolvePostFacadeExplicitDomain(concreteClass, isRecord, cubismEditType);
        }

        final boolean eventPayload = EventBus.TurboismEvent.class.isAssignableFrom(concreteClass);
        final boolean cubismEventPayload =
                eventPayload && concreteClass.getName().startsWith(CUBISM_SDK_PACKAGE_PREFIX);
        final Set<String> eventRequiredPermissions = eventPayload
                ? EventSubscriptionPermissionCatalog.requiredPermissions(
                        concreteClass.asSubclass(EventBus.TurboismEvent.class))
                : Set.of();

        final boolean unprivilegedSdkValueType;
        if (isRecord) {
            unprivilegedSdkValueType = !publicSdkTypes.isEmpty() && !topLevelService;
        } else if (Enum.class.isAssignableFrom(concreteClass)) {
            final Class<?> enumClass = concreteClass.isEnum() ? concreteClass : concreteClass.getSuperclass();
            unprivilegedSdkValueType = enumClass != null
                    && enumClass.isEnum()
                    && Modifier.isPublic(enumClass.getModifiers())
                    && enumClass.getName().startsWith("dev.turboism.sdk.")
                    && !enumClass.getName().startsWith("dev.turboism.sdk.ui.window.")
                    && !topLevelService;
        } else {
            unprivilegedSdkValueType = false;
        }

        final String implName = concreteClass.getName();
        final boolean cubismImplFallback = implName.contains(".cubism.model") || implName.contains(".adapter.cubism");
        final boolean contextOrDirectory = PluginContext.class.isAssignableFrom(concreteClass)
                || PluginServiceDirectory.class.isAssignableFrom(concreteClass);
        final boolean autoCloseable = AutoCloseable.class.isAssignableFrom(concreteClass);
        final boolean canReceivePropagatedScope = !publicSdkTypes.isEmpty() && !topLevelService;

        return new ClassPermissionMetadata(
                concreteClass,
                publicSdkTypes,
                primarySdkTypeName,
                List.copyOf(serviceGates),
                cubismFacadeBeforeExplicitDomain,
                explicitDomain,
                topLevelService,
                canReceivePropagatedScope,
                cubismSdkType,
                cubismEditType,
                appearanceModelType,
                cubismImplFallback,
                unprivilegedInfrastructure,
                contextOrDirectory,
                unprivilegedSdkValueType,
                autoCloseable,
                eventPayload,
                cubismEventPayload,
                eventRequiredPermissions,
                Set.copyOf(publicSdkZeroArgTerminals));
    }

    private static ExplicitDomain resolvePreFacadeExplicitDomain(
            final Class<?> concreteClass, final boolean appearanceModelType) {
        if (EventBus.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.EVENT_BUS;
        }
        if (ActionRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.ACTION_REGISTRY;
        }
        if (MenuRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.MENU_REGISTRY;
        }
        if (UserFileAccessService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.USER_FILE_ACCESS;
        }
        if (PluginConfigRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PLUGIN_CONFIG_REGISTRY;
        }
        if (PluginConfigStore.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PLUGIN_CONFIG_STORE;
        }
        if (PluginStorage.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PLUGIN_STORAGE;
        }
        if (AsyncHostReadService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.ASYNC_HOST_READ;
        }
        if (MainToolbarRegistry.class.isAssignableFrom(concreteClass)
                || ModelingToolRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.MAIN_TOOLBAR;
        }
        if (PaletteToolbarRegistry.class.isAssignableFrom(concreteClass)
                || PaletteFilterRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PALETTE_TOOLBAR;
        }
        if (MeshToolRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.MESH_TOOL;
        }
        if (ContextMenuRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.CONTEXT_MENU;
        }
        if (HostViewPanel.class.isAssignableFrom(concreteClass)
                || PartsTreeCustomObjectRegistry.class.isAssignableFrom(concreteClass)
                || DeformerTreeCustomObjectRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.HOST_VIEW_PANEL_OR_PARTS_TREE;
        }
        if (HostDialogAutomationService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.HOST_DIALOG_AUTOMATION;
        }
        if (ExportSettingsContributionService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.EXPORT_SETTINGS_CONTRIBUTION;
        }
        if (AppearanceService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.APPEARANCE_SERVICE;
        }
        if (PaletteEntry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PALETTE_ENTRY;
        }
        if (appearanceModelType) {
            return ExplicitDomain.APPEARANCE_MODEL;
        }
        if (WorkspaceService.class.isAssignableFrom(concreteClass)
                || WorkspaceLayoutService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.WORKSPACE;
        }
        if (SceneTableService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.SCENE_TABLE;
        }
        if (HostTableSurface.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.HOST_TABLE_SURFACE;
        }
        if (HostPanelSurface.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.HOST_PANEL_SURFACE;
        }
        if (ActionCatalogService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.ACTION_CATALOG;
        }
        if (RecentFileService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.RECENT_FILE;
        }
        if (ScreenshotCaptureService.class.isAssignableFrom(concreteClass)
                || PreviewFrameService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.SCREENSHOT_OR_PREVIEW;
        }
        if (RecentPreviewContributionService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.RECENT_PREVIEW_CONTRIBUTION;
        }
        if (RecentPreviewCacheService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.RECENT_PREVIEW_CACHE;
        }
        if (CubismLogService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.CUBISM_LOG;
        }
        if (McpConnectionService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.MCP_CONNECTION;
        }
        if (PerformanceProbeService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PERFORMANCE_PROBE;
        }
        if (ProjectWorkTimeService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.PROJECT_WORK_TIME;
        }
        if (EditorAutoBackupService.class.isAssignableFrom(concreteClass)
                || BackupArtifactHandle.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.EDITOR_AUTO_BACKUP;
        }
        return ExplicitDomain.NONE;
    }

    private static ExplicitDomain resolvePostFacadeExplicitDomain(
            final Class<?> concreteClass, final boolean isRecord, final boolean cubismEditType) {
        if (!isRecord && cubismEditType) {
            return ExplicitDomain.CUBISM_EDIT;
        }
        if (FileChooserHistoryService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.FILE_CHOOSER_HISTORY;
        }
        if (AutoMeshAlgorithmRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.AUTO_MESH_ALGORITHM;
        }
        if (TemporaryDeformToolRegistry.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.TEMPORARY_DEFORM_TOOL;
        }
        if (EditorCommandService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.EDITOR_COMMAND;
        }
        if (AuthoringTransactionService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.AUTHORING_TRANSACTION;
        }
        if (UiHostCapabilityService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.UI_HOST_CAPABILITY;
        }
        if (ExternalAppLinkService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.EXTERNAL_APP_LINK;
        }
        if (SkinningService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.SKINNING;
        }
        if (DeformPathService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.DEFORM_PATH;
        }
        if (OwProjectService.class.isAssignableFrom(concreteClass)) {
            return ExplicitDomain.OW_PROJECT;
        }
        return ExplicitDomain.NONE;
    }

    private static Set<String> collectZeroArgTerminals(final Class<?> type) {
        Set<String> found = null;
        for (final Method method : type.getMethods()) {
            if (method.getDeclaringClass() != Object.class
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && TERMINAL_VERBS.contains(method.getName())) {
                if (found == null) {
                    found = new LinkedHashSet<>(4);
                }
                found.add(method.getName());
            }
        }
        return found == null ? Set.of() : Set.copyOf(found);
    }

    static HandleCapabilityScope eventSubscriberCapabilityScope() {
        return SCOPE_EVENT_SUBSCRIBE;
    }

    static ClassPermissionMetadata metadataFor(final Class<?> concreteClass) {
        return CLASS_METADATA.get(concreteClass);
    }

    static String primarySdkTypeName(final Class<?> concreteClass) {
        return concreteClass == null
                ? Object.class.getName()
                : CLASS_METADATA.get(concreteClass).primarySdkTypeName();
    }

    private static Map<Class<?>, Map<String, ServiceGate>> indexServiceGateRows() {
        final Map<Class<?>, Map<String, ServiceGate>> mutable = new LinkedHashMap<>();
        for (final ServiceGate row : ServiceGateInstaller.rows()) {
            mutable.computeIfAbsent(row.api(), ignored -> new LinkedHashMap<>()).put(row.method(), row);
        }
        final Map<Class<?>, Map<String, ServiceGate>> frozen = new LinkedHashMap<>();
        for (final Map.Entry<Class<?>, Map<String, ServiceGate>> entry : mutable.entrySet()) {
            frozen.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        return Map.copyOf(frozen);
    }

    record StaticHandleArgument(Object target, HandleCapabilityScope scope) {}

    static HandleCapabilityScope checkStaticCallPermissions(
            final String ownerBinaryName,
            final String memberName,
            final int argCount,
            final boolean staticCall,
            final List<StaticHandleArgument> handleArgs,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final String owner = ownerBinaryName == null ? "" : ownerBinaryName;
        final String member = memberName == null ? "" : memberName;
        final StaticPermissionEntry entry = STATIC_PERMISSION_MANIFEST.lookup(owner, member, argCount);
        HandleCapabilityScope resultScope = null;
        if (entry != null) {
            if (entry.denyInNarrowed() && narrowed) {
                throw new CubismPermissionException(
                        "Narrowed script session denied static method " + owner + "#" + member);
            }
            for (final String permissionId : entry.requiredAllPermissions()) {
                requirePermission(grantedPermissionIds, permissionId);
            }
            if (!entry.requiredAnyPermissions().isEmpty()) {
                boolean matchedAny = false;
                for (final String permissionId : entry.requiredAnyPermissions()) {
                    if (grantedPermissionIds.contains(permissionId)) {
                        matchedAny = true;
                        break;
                    }
                }
                if (!matchedAny) {
                    throw new CubismPermissionException("Script or plugin did not declare required permission: "
                            + entry.requiredAnyPermissions().iterator().next());
                }
            }
            resultScope = entry.toScope();
        }
        if (handleArgs != null && !handleArgs.isEmpty()) {
            for (final StaticHandleArgument arg : handleArgs) {
                if (arg == null || arg.target() == null) {
                    continue;
                }
                final Object target = arg.target();
                final HandleCapabilityScope argScope = arg.scope();
                final ClassPermissionMetadata metadata = CLASS_METADATA.get(target.getClass());
                if (argScope != null && !argScope.isSatisfiedBy(grantedPermissionIds)) {
                    throw new CubismPermissionException(
                            "Narrowed script session lacks capability scope for argument handle "
                                    + metadata.primarySdkTypeName()
                                    + " passed to "
                                    + owner
                                    + "#"
                                    + member);
                }
                if (argScope != null && argScope.readOnly() && entry != null && !entry.readOnly()) {
                    throw new CubismPermissionException(
                            "Read-only capability scope denied non-read-only static method " + owner + "#" + member);
                }
                final boolean privileged = isPrivilegedStaticArgument(metadata, argScope);
                if (privileged) {
                    if (entry == null && narrowed) {
                        final String callKind = staticCall ? "static method" : "constructor";
                        throw new CubismPermissionException("Narrowed script session denied unregistered "
                                + callKind
                                + " "
                                + owner
                                + "#"
                                + member
                                + " with privileged handle argument "
                                + metadata.primarySdkTypeName());
                    }
                    if ((metadata.cubismSdkType() || metadata.cubismImplFallback())
                            && !hasAnyCubismReadPermission(grantedPermissionIds)) {
                        throw new CubismPermissionException(
                                "Missing required permission: " + PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    }
                    resultScope = HandleCapabilityScope.merge(resultScope, argScope);
                }
            }
        }
        return resultScope;
    }

    private static boolean isPrivilegedStaticArgument(
            final ClassPermissionMetadata metadata, final HandleCapabilityScope argScope) {
        if (metadata.unprivilegedSdkValueType()) {
            return false;
        }
        if (metadata.contextOrDirectory()
                || !metadata.serviceGates().isEmpty()
                || metadata.explicitDomain() != ExplicitDomain.NONE
                || metadata.cubismSdkType()
                || metadata.cubismImplFallback()
                || metadata.topLevelService()) {
            return true;
        }
        if (argScope != null
                && (!argScope.requiredAllPermissions().isEmpty()
                        || !argScope.requiredAnyPermissions().isEmpty())) {
            return true;
        }
        return !metadata.unprivilegedInfrastructure() && !metadata.eventPayload();
    }

    static HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        return checkReceiverPermissions(receiver, null, memberName, argCount, readOnly, grantedPermissionIds, narrowed);
    }

    static HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (receiver == null) {
            return null;
        }
        if (AVAILABLE_PROBE_METHOD.equals(memberName) && argCount == 0) {
            return null;
        }
        final ClassPermissionMetadata metadata = CLASS_METADATA.get(receiver.getClass());

        // 1. ServiceGateInstaller-managed interfaces: enforce canonical row metadata.
        final List<ServiceGateBinding> serviceGates = metadata.serviceGates();
        if (!serviceGates.isEmpty()) {
            if (serviceGates.size() == 1) {
                return enforceServiceGateBinding(
                        serviceGates.get(0), memberName, argCount, grantedPermissionIds, narrowed);
            }
            HandleCapabilityScope serviceGateScope = null;
            for (int i = 0, n = serviceGates.size(); i < n; i++) {
                serviceGateScope = HandleCapabilityScope.merge(
                        serviceGateScope,
                        enforceServiceGateBinding(
                                serviceGates.get(i), memberName, argCount, grantedPermissionIds, narrowed));
            }
            return serviceGateScope;
        }

        // 2. Explicit non-ServiceGateInstaller service domains (PluginContext + PluginServiceDirectory + SDK helpers).
        if (metadata.cubismFacadeBeforeExplicitDomain() && argCount == 0) {
            if ("edit".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                return SCOPE_CUBISM_EDIT;
            }
            if ("externalAppLink".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_NETWORK);
                return SCOPE_NETWORK_READ;
            }
        }
        if (metadata.explicitDomain() != ExplicitDomain.NONE) {
            return enforceExplicitDomain(
                    metadata, capabilityScope, memberName, argCount, grantedPermissionIds, narrowed);
        }

        // 2b. Event payloads already authorized and delivered via EventBus/hook delivery.
        if (metadata.eventPayload()) {
            return enforceEventPayload(metadata, memberName, grantedPermissionIds);
        }

        // 2c. Pure SDK value types (records and non-service enums). Service-implementing
        // Unavailable sentinel enums are already handled by steps 1 and 2 and excluded by
        // isTopLevelService.
        if (metadata.unprivilegedSdkValueType()) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }

        // 3. Remaining Cubism SDK objects (CubismFacade, CubismModel, CubismParameter, etc.).
        final boolean scopedNonCubismHandle =
                !metadata.cubismSdkType() && capabilityScope != null && metadata.canReceivePropagatedScope();
        if (metadata.cubismSdkType() || (!scopedNonCubismHandle && metadata.cubismImplFallback())) {
            if (argCount == 0 && isZeroArgTerminal(metadata.publicSdkZeroArgTerminals(), memberName)) {
                return null;
            }
            return enforceCubismDomain(memberName, argCount, readOnly, grantedPermissionIds);
        }

        // 4. Unprivileged core context infrastructure, pure value objects, callback tokens & zero-arg terminal verbs.
        if (metadata.unprivilegedInfrastructure()) {
            return metadata.contextOrDirectory() ? null : HandleCapabilityScope.unprivileged();
        }
        if (argCount == 0
                && isTerminalVerb(memberName)
                && (metadata.autoCloseable()
                        || metadata.publicSdkZeroArgTerminals().contains(memberName))) {
            return null;
        }

        // 4b. Propagated capability scope for non-top-level SDK handles returned by authorized parent calls.
        if (capabilityScope != null && metadata.canReceivePropagatedScope()) {
            enforcePropagatedScope(metadata, memberName, argCount, readOnly, capabilityScope, grantedPermissionIds);
            return capabilityScope;
        }

        // 5. Fail closed on narrowed sessions for any unknown service or receiver.
        if (narrowed) {
            throw new CubismPermissionException("Narrowed script session denied access to unmapped SDK service "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        return null;
    }

    private static HandleCapabilityScope enforceServiceGateBinding(
            final ServiceGateBinding binding,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final PermissionDecision decision =
                memberName == null ? null : binding.decisions().get(memberName);
        if (decision != null) {
            return decision.enforce(grantedPermissionIds, narrowed);
        }
        if (argCount == 0 && isZeroArgTerminal(binding.zeroArgTerminals(), memberName)) {
            return null;
        }
        throw new CubismPermissionException("Service method "
                + binding.api().getName()
                + "#"
                + memberName
                + " is not permitted by ServiceGateInstaller");
    }

    @SuppressWarnings(
            "deprecation") // Retains deprecated PhysicsEditorService permission policy for plugin compatibility
    private static String capabilityWritePermissionFor(final Class<?> api) {
        if (api == ViewContextMenuRegistry.class) {
            return PermissionIds.TURBOISM_UI_TOOLBAR_CONTRIBUTE;
        }
        if (api == PhysicsEditorService.class
                || api == HostTableSurfaceService.class
                || api == HostPanelSurfaceService.class
                || api == WarpAltMirrorParticipation.class
                || api.getName().startsWith(CUBISM_SDK_PACKAGE_PREFIX)) {
            return PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;
        }
        return null;
    }

    private static HandleCapabilityScope enforceExplicitDomain(
            final ClassPermissionMetadata metadata,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        return switch (metadata.explicitDomain()) {
            case EVENT_BUS -> {
                if ("publish".equals(memberName) || "publishCustom".equals(memberName)) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_EVENT_PUBLISH);
                    yield SCOPE_EVENT_PUBLISH;
                }
                if ("subscribe".equals(memberName) || "subscribeCustom".equals(memberName)) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
                    yield SCOPE_EVENT_SUBSCRIBE;
                }
                if (narrowed) {
                    throw new CubismPermissionException(
                            "Narrowed script session denied unmapped EventBus method: " + memberName);
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
                yield SCOPE_EVENT_SUBSCRIBE;
            }
            case ACTION_REGISTRY -> {
                if ("invoke".equals(memberName)) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
                    yield SCOPE_ACTION_INVOKE;
                }
                if (memberName != null && memberName.startsWith("register")) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_REGISTER;
                }
                if (isReadQueryMethod(memberName)) {
                    requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_ACTION_INVOKE,
                            PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_READ;
                }
                if (narrowed) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_REGISTER;
                }
                yield HandleCapabilityScope.unprivileged();
            }
            case MENU_REGISTRY -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE);
                yield SCOPE_UI_MENU_CONTRIBUTE;
            }
            case USER_FILE_ACCESS -> enforceUserFileAccess(memberName, grantedPermissionIds);
            case PLUGIN_CONFIG_REGISTRY -> enforcePluginConfig(memberName, grantedPermissionIds);
            case PLUGIN_CONFIG_STORE -> enforcePluginConfigStore(memberName, grantedPermissionIds);
            case PLUGIN_STORAGE -> {
                if (isReadQueryMethod(memberName)) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
                    yield SCOPE_FILE_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
                yield SCOPE_FILE_WRITE;
            }
            case ASYNC_HOST_READ -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                yield SCOPE_PROJECT_READ;
            }
            case MAIN_TOOLBAR -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_MAIN;
            }
            case PALETTE_TOOLBAR -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_PALETTE;
            }
            case MESH_TOOL -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_MESH;
            }
            case CONTEXT_MENU -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE);
                yield SCOPE_UI_CONTEXT_MENU;
            }
            case HOST_VIEW_PANEL_OR_PARTS_TREE -> {
                if (argCount == 0 && isTerminalVerb(memberName)) {
                    yield null;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
                yield SCOPE_UI_PANEL;
            }
            case HOST_DIALOG_AUTOMATION -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE);
                yield SCOPE_UI_DIALOG_AUTOMATE;
            }
            case EXPORT_SETTINGS_CONTRIBUTION -> {
                if (argCount == 0 && isTerminalVerb(memberName)) {
                    yield null;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
                yield SCOPE_UI_DIALOG_CONTRIBUTE;
            }
            case APPEARANCE_SERVICE -> {
                if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                    requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE,
                            PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                    yield SCOPE_UI_APPEARANCE_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                yield SCOPE_UI_APPEARANCE_MODIFY;
            }
            case PALETTE_ENTRY -> {
                if (memberName != null && memberName.startsWith("override")) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                    yield SCOPE_UI_APPEARANCE_MODIFY;
                }
                yield HandleCapabilityScope.unprivilegedReadOnly();
            }
            case APPEARANCE_MODEL -> {
                if (memberName != null && (memberName.startsWith("set") || memberName.startsWith("replace"))) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                    yield SCOPE_CUBISM_MODEL_WRITE;
                }
                yield HandleCapabilityScope.unprivilegedReadOnly();
            }
            case WORKSPACE -> {
                if (argCount == 0 && isTerminalVerb(memberName)) {
                    yield null;
                }
                if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                    yield SCOPE_PROJECT_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_HOST_UNSAFE);
                yield SCOPE_HOST_UNSAFE;
            }
            case SCENE_TABLE -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
                yield SCOPE_UI_SCENE_TABLE;
            }
            case HOST_TABLE_SURFACE ->
                enforceHostSurface(
                        metadata,
                        capabilityScope,
                        memberName,
                        argCount,
                        HOST_TABLE_SURFACE_READ_METHODS,
                        grantedPermissionIds,
                        narrowed);
            case HOST_PANEL_SURFACE ->
                enforceHostSurface(
                        metadata,
                        capabilityScope,
                        memberName,
                        argCount,
                        HOST_PANEL_SURFACE_READ_METHODS,
                        grantedPermissionIds,
                        narrowed);
            case ACTION_CATALOG -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
                yield SCOPE_ACTION_INVOKE;
            }
            case RECENT_FILE -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
                yield SCOPE_RECENT_FILE_READ;
            }
            case SCREENSHOT_OR_PREVIEW -> {
                if (argCount == 0 && isTerminalVerb(memberName)) {
                    yield null;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_VIEWPORT_READ);
                yield SCOPE_UI_VIEWPORT_READ;
            }
            case RECENT_PREVIEW_CONTRIBUTION -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
                yield SCOPE_UI_RECENT_PREVIEW_CONTRIBUTE;
            }
            case RECENT_PREVIEW_CACHE -> {
                if (isReadQueryMethod(memberName)) {
                    requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                            PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
                    yield SCOPE_UI_RECENT_PREVIEW_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
                yield SCOPE_UI_RECENT_PREVIEW_MANAGE;
            }
            case CUBISM_LOG -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
                yield SCOPE_CUBISM_LOG_OBSERVE;
            }
            case MCP_CONNECTION -> {
                if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_READ);
                    yield SCOPE_MCP_CONNECTION_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
                yield SCOPE_MCP_CONNECTION_PUBLISH;
            }
            case PERFORMANCE_PROBE -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
                yield SCOPE_PERFORMANCE_STATS_READ;
            }
            case PROJECT_WORK_TIME -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                yield SCOPE_PROJECT_READ;
            }
            case EDITOR_AUTO_BACKUP -> {
                if (argCount == 0 && isTerminalVerb(memberName)) {
                    yield null;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
                yield SCOPE_CUBISM_BACKUP_OBSERVE;
            }
            case CUBISM_EDIT -> {
                if (argCount == 0 && isZeroArgTerminal(metadata.publicSdkZeroArgTerminals(), memberName)) {
                    yield null;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_EDIT;
            }
            case FILE_CHOOSER_HISTORY -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
                yield SCOPE_UI_FILE_CHOOSER_READ;
            }
            case AUTO_MESH_ALGORITHM -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);
                yield SCOPE_AUTOMESH_CONTRIBUTE;
            }
            case TEMPORARY_DEFORM_TOOL -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case EDITOR_COMMAND -> {
                if ("available".equals(memberName)) {
                    requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case AUTHORING_TRANSACTION -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case UI_HOST_CAPABILITY -> enforceUiHostCapability(memberName, grantedPermissionIds, narrowed);
            case EXTERNAL_APP_LINK -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_NETWORK);
                if (EXTERNAL_APP_LINK_READ_METHODS.contains(memberName) || isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_NETWORK_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_PROCESS);
                yield SCOPE_NETWORK_PROCESS;
            }
            case SKINNING -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if ("inspect".equals(memberName) || isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_MODEL_WRITE_AND_EDIT;
            }
            case DEFORM_PATH -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if (DEFORM_PATH_READ_METHODS.contains(memberName) || isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                yield SCOPE_CUBISM_MODEL_WRITE_AND_EDIT;
            }
            case OW_PROJECT -> {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                if (OW_PROJECT_READ_METHODS.contains(memberName) || isObjectReadMethod(memberName, argCount)) {
                    yield SCOPE_CUBISM_MODEL_READ;
                }
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                yield SCOPE_CUBISM_MODEL_WRITE;
            }
            case NONE -> null;
        };
    }

    private static HandleCapabilityScope enforceHostSurface(
            final ClassPermissionMetadata metadata,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final Set<String> readMethods,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (narrowed && capabilityScope == null) {
            throw new CubismPermissionException("Narrowed script session denied unscoped access to "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        if (capabilityScope != null && !capabilityScope.isSatisfiedBy(grantedPermissionIds)) {
            throw new CubismPermissionException("Narrowed script session lacks propagated capability scope for "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        if ((memberName != null && readMethods.contains(memberName)) || isObjectReadMethod(memberName, argCount)) {
            requireAnyPermission(
                    grantedPermissionIds,
                    PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return SCOPE_CUBISM_MODEL_OBSERVE_READ;
        }
        if (capabilityScope != null && capabilityScope.readOnly()) {
            throw new CubismPermissionException("Read-only capability scope denied write method "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        return SCOPE_CUBISM_MODEL_WRITE;
    }

    private static HandleCapabilityScope enforceUserFileAccess(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("request".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
            requireAnyPermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE);
            return SCOPE_USER_FILE_REQUEST;
        }
        if (memberName != null && memberName.startsWith("read")) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
            return SCOPE_FILE_READ;
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
        return SCOPE_FILE_WRITE;
    }

    private static HandleCapabilityScope enforcePluginConfig(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("readScope".equals(memberName) || "readString".equals(memberName) || "read".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return SCOPE_CONFIG_READ;
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return SCOPE_CONFIG_WRITE;
    }

    private static HandleCapabilityScope enforcePluginConfigStore(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("get".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return SCOPE_CONFIG_READ;
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return SCOPE_CONFIG_WRITE;
    }

    private static HandleCapabilityScope enforceUiHostCapability(
            final String memberName, final Set<String> grantedPermissionIds, final boolean narrowed) {
        if (memberName == null) {
            throw new CubismPermissionException("Missing required permission for UiHostCapabilityService");
        }
        final PermissionDecision decision = UI_HOST_DECISIONS.get(memberName);
        if (decision != null) {
            return decision.enforce(grantedPermissionIds, narrowed);
        }
        if (narrowed) {
            throw new CubismPermissionException(
                    "Narrowed script session denied unmapped UiHostCapabilityService method: " + memberName);
        }
        return null;
    }

    private static HandleCapabilityScope enforceEventPayload(
            final ClassPermissionMetadata metadata, final String memberName, final Set<String> grantedPermissionIds) {
        if (memberName == null || memberName.isEmpty()) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final boolean isMutator =
                "cancel".equals(memberName) || memberName.startsWith("set") || memberName.startsWith("replace");
        if (!isMutator) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final Set<String> requiredPermissions = metadata.eventRequiredPermissions();
        if (!requiredPermissions.isEmpty()) {
            for (final String requiredPermission : requiredPermissions) {
                if (PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT.equals(requiredPermission)) {
                    requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                } else {
                    requirePermission(grantedPermissionIds, requiredPermission);
                }
            }
        } else if (CancellableEvent.class.isAssignableFrom(metadata.concreteClass())) {
            throw new CubismPermissionException("Unmapped CancellableEvent mutation denied: "
                    + metadata.concreteClass().getName()
                    + "#"
                    + memberName);
        } else if (metadata.cubismEventPayload()) {
            requireAnyPermission(
                    grantedPermissionIds,
                    PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        return null;
    }

    private static HandleCapabilityScope enforceCubismDomain(
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds) {
        if (!hasAnyCubismReadPermission(grantedPermissionIds)) {
            throw new CubismPermissionException(
                    "Missing required permission: " + PermissionIds.TURBOISM_CUBISM_MODEL_READ);
        }
        if (!readOnly && !isObjectReadMethod(memberName, argCount)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return SCOPE_CUBISM_MODEL_WRITE;
        }
        return SCOPE_CUBISM_ANY_READ;
    }

    private static void enforcePropagatedScope(
            final ClassPermissionMetadata metadata,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final HandleCapabilityScope capabilityScope,
            final Set<String> grantedPermissionIds) {
        if (!capabilityScope.isSatisfiedBy(grantedPermissionIds)) {
            throw new CubismPermissionException("Narrowed script session lacks propagated capability scope for "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        if (capabilityScope.readOnly()
                && !isReadQueryMethod(memberName)
                && !readOnly
                && !isObjectReadMethod(memberName, argCount)
                && !(argCount == 0
                        && isTerminalVerb(memberName)
                        && (metadata.autoCloseable()
                                || metadata.publicSdkZeroArgTerminals().contains(memberName)))) {
            throw new CubismPermissionException("Read-only capability scope denied write method "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
    }

    static boolean isTopLevelService(final Object receiver, final List<Class<?>> publicSdkTypes) {
        if (receiver == null) {
            return false;
        }
        final ClassPermissionMetadata metadata = CLASS_METADATA.get(receiver.getClass());
        if (publicSdkTypes == metadata.publicSdkTypes()) {
            return metadata.topLevelService();
        }
        for (final Class<?> sdkType : publicSdkTypes) {
            if (isTopLevelServiceType(sdkType)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTopLevelServiceType(final Class<?> sdkType) {
        return SERVICE_GATE_ROWS_BY_API.containsKey(sdkType)
                || PluginService.forType(sdkType).isPresent()
                || TOP_LEVEL_CORE_SERVICES.contains(sdkType);
    }

    private static boolean isTerminalVerb(final String memberName) {
        return memberName != null && TERMINAL_VERBS.contains(memberName);
    }

    private static boolean isZeroArgTerminal(final Set<String> zeroArgTerminals, final String memberName) {
        return memberName != null && !zeroArgTerminals.isEmpty() && zeroArgTerminals.contains(memberName);
    }

    private static boolean hasAnyCubismReadPermission(final Set<String> grantedPermissionIds) {
        return grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_MODEL_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_MESH_READ)
                || grantedPermissionIds.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
    }

    private static boolean isObjectReadMethod(final String memberName, final int argCount) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        if ("equals".equals(memberName) && argCount == 1) {
            return true;
        }
        return argCount == 0 && OBJECT_ZERO_ARG_READ_METHODS.contains(memberName);
    }

    private static boolean isReadQueryMethod(final String memberName) {
        if (memberName == null || memberName.isEmpty()) {
            return false;
        }
        return "exists".equals(memberName)
                || "size".equals(memberName)
                || "count".equals(memberName)
                || "current".equals(memberName)
                || "list".equals(memberName)
                || "all".equals(memberName)
                || "snapshot".equals(memberName)
                || memberName.startsWith("read")
                || memberName.startsWith("get")
                || memberName.startsWith("find")
                || memberName.startsWith("list")
                || memberName.startsWith("has")
                || memberName.startsWith("is")
                || memberName.startsWith("contains")
                || memberName.startsWith("current")
                || memberName.startsWith("snapshot")
                || memberName.startsWith("stat");
    }

    static void requirePermission(final Set<String> grantedPermissionIds, final String permissionId) {
        if (!grantedPermissionIds.contains(permissionId)) {
            throw new CubismPermissionException(
                    "Script or plugin did not declare required permission: " + permissionId);
        }
    }

    static void checkOwProjectSaveAsUserFileHandle(final Set<String> grantedPermissionIds) {
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
    }

    private static void requireAnyPermission(
            final Set<String> grantedPermissionIds,
            final String primaryPermissionId,
            final String fallbackPermissionId) {
        if (!grantedPermissionIds.contains(primaryPermissionId)
                && !grantedPermissionIds.contains(fallbackPermissionId)) {
            throw new CubismPermissionException(
                    "Script or plugin did not declare required permission: " + primaryPermissionId);
        }
    }

    // -----------------------------------------------------------------------
    // Narrowed PluginContext & PluginServiceDirectory
    // -----------------------------------------------------------------------

    private static final Map<Class<?>, Map<String, ServiceGate>> NARROWED_SERVICE_GATE_TABLES =
            buildNarrowedServiceGateTables();

    static PluginContext narrowContext(final PluginContext delegate, final Set<String> scriptPermissions) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(scriptPermissions, "scriptPermissions");
        final List<PluginPermission> filteredPermissions = delegate.permissions().stream()
                .filter(p -> scriptPermissions.contains(p.id()))
                .toList();
        final Set<String> effectivePermissionIds =
                filteredPermissions.stream().map(PluginPermission::id).collect(Collectors.toUnmodifiableSet());
        final PermissionChecker narrowedChecker = checkerForPermissionIds(effectivePermissionIds);
        final AtomicReference<NarrowedEventBus> narrowedEventBusRef = new AtomicReference<>();
        final AtomicReference<NarrowedCubismFacadeEntry> narrowedCubismRef = new AtomicReference<>();
        final BoundaryNarrowingPolicy narrowingPolicy = new BoundaryNarrowingPolicy(
                filteredPermissions,
                serviceType -> isServicePermittedInNarrowedSession(serviceType, scriptPermissions),
                narrowedChecker,
                NARROWED_SERVICE_GATE_TABLES,
                methodName -> unavailableContextAccessor(methodName, scriptPermissions),
                delegateEventBus -> {
                    final NarrowedEventBus cached = narrowedEventBusRef.get();
                    if (cached != null && cached.delegate == delegateEventBus) {
                        return cached;
                    }
                    final NarrowedEventBus wrapped = new NarrowedEventBus(delegateEventBus, narrowedChecker);
                    if (narrowedEventBusRef.compareAndSet(cached, wrapped)) {
                        return wrapped;
                    }
                    final NarrowedEventBus winner = narrowedEventBusRef.get();
                    return winner != null && winner.delegate == delegateEventBus ? winner : wrapped;
                },
                delegateCubism -> narrowCubismFacadeCached(
                        delegateCubism, filteredPermissions, effectivePermissionIds, narrowedCubismRef));
        if (delegate instanceof SdkBoundaryNarrowable narrowable) {
            return narrowable.narrow(narrowingPolicy);
        }
        if (Proxy.isProxyClass(delegate.getClass())
                && Proxy.getInvocationHandler(delegate) instanceof SdkBoundaryNarrowable narrowable) {
            return narrowable.narrow(narrowingPolicy);
        }
        return narrowStandaloneContext(delegate, narrowingPolicy);
    }

    private static Object unavailableContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        return switch (methodName) {
            case "userFiles" ->
                hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                                PermissionIds.TURBOISM_FILE_READ,
                                PermissionIds.TURBOISM_FILE_WRITE)
                        ? null
                        : UserFileAccessService.unavailable();
            case "config" ->
                hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
                                PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE)
                        ? null
                        : PluginConfigRegistry.unavailable();
            case "storage" ->
                hasAnyPermission(scriptPermissions, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE)
                        ? null
                        : PluginStorage.unavailable();
            case "hostReads" ->
                scriptPermissions.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)
                        ? null
                        : AsyncHostReadService.unavailable();
            case "selectionQuery" ->
                hasAnyCubismReadPermission(scriptPermissions) ? null : SelectionQueryService.unavailable();
            case "modelHierarchyQuery" ->
                hasAnyCubismReadPermission(scriptPermissions) ? null : ModelHierarchyQueryService.unavailable();
            case "cubismRead" ->
                hasAnyCubismReadPermission(scriptPermissions) ? null : CubismReadCapabilityService.unavailable();
            case "modelObjects" ->
                hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)
                        ? null
                        : ModelObjectService.unavailable();
            default -> null;
        };
    }

    private static PluginContext narrowStandaloneContext(
            final PluginContext delegate, final BoundaryNarrowingPolicy narrowingPolicy) {
        final PluginServiceDirectory narrowedDirectory = narrowServiceDirectory(delegate.services(), narrowingPolicy);
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" ->
                                "NarrowedPluginContext[" + delegate.getClass().getName() + "]";
                            default -> throw new IllegalStateException("Unexpected Object method: " + method);
                        };
                    }
                    final int argCount = args == null ? 0 : args.length;
                    if (argCount == 0) {
                        if ("permissions".equals(method.getName())) {
                            return narrowingPolicy.filteredPermissions();
                        }
                        if ("services".equals(method.getName())) {
                            return narrowedDirectory;
                        }
                        if ("eventBus".equals(method.getName())) {
                            return narrowingPolicy.narrowEventBus(delegate.eventBus());
                        }
                        if ("cubism".equals(method.getName())) {
                            return narrowingPolicy.narrowCubismFacade(delegate.cubism());
                        }
                        final Object unavailable = narrowingPolicy.unavailableContextAccessor(method.getName());
                        if (unavailable != null) {
                            return unavailable;
                        }
                    }
                    try {
                        return invokeDelegateMethod(delegate, method, args);
                    } catch (InvocationTargetException targetFailure) {
                        final Throwable cause = targetFailure.getCause();
                        FatalErrors.rethrowIfFatal(cause);
                        throw cause;
                    }
                });
    }

    static PermissionChecker checkerForPermissionIds(final Set<String> grantedPermissionIds) {
        final Set<String> granted = Set.copyOf(Objects.requireNonNull(grantedPermissionIds, "grantedPermissionIds"));
        return (permissionId, operation) -> {
            if (granted.contains(permissionId)) {
                return;
            }
            throw new CubismPermissionException("Missing required permission " + permissionId + " for " + operation);
        };
    }

    static void checkEventSubscriptionPermissions(
            final Class<? extends EventBus.TurboismEvent> eventType, final PermissionChecker permissionChecker) {
        Objects.requireNonNull(permissionChecker, "permissionChecker");
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        EventSubscriptionPermissionCatalog.check(eventType, permissionChecker);
    }

    static EventBus ensureNarrowedEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(narrowedChecker, "narrowedChecker");
        if (delegate instanceof NarrowedEventBus) {
            return delegate;
        }
        return narrowEventBus(delegate, narrowedChecker);
    }

    static EventBus narrowEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
        return new NarrowedEventBus(delegate, narrowedChecker);
    }

    static EventBus unwrapNarrowedEventBus(final EventBus bus) {
        return bus instanceof NarrowedEventBus narrowedBus ? narrowedBus.delegate : bus;
    }

    static PermissionChecker narrowedEventBusChecker(final EventBus bus) {
        return bus instanceof NarrowedEventBus narrowedBus ? narrowedBus.narrowedChecker : null;
    }

    static <T extends EventBus.TurboismEvent> Consumer<T> filterListener(
            final Consumer<T> listener, final PermissionChecker checker) {
        final Consumer<T> callback = Objects.requireNonNull(listener, "listener");
        final PermissionChecker effectiveChecker = Objects.requireNonNull(checker, "checker");
        return event -> {
            if (event != null
                    && EventSubscriptionPermissionCatalog.isPermitted(
                            event.getClass().asSubclass(EventBus.TurboismEvent.class), effectiveChecker)) {
                callback.accept(event);
            }
        };
    }

    static EventBus mapNarrowedEventBusDelegate(
            final EventBus bus, final java.util.function.UnaryOperator<EventBus> transform) {
        Objects.requireNonNull(transform, "transform");
        if (bus instanceof NarrowedEventBus narrowedBus) {
            final EventBus updated = Objects.requireNonNull(transform.apply(narrowedBus.delegate), "transform result");
            return updated == narrowedBus.delegate
                    ? narrowedBus
                    : new NarrowedEventBus(updated, narrowedBus.narrowedChecker);
        }
        return null;
    }

    private static CubismFacade narrowCubismFacadeCached(
            final CubismFacade delegateCubism,
            final List<PluginPermission> filteredPermissions,
            final Set<String> effectivePermissionIds,
            final AtomicReference<NarrowedCubismFacadeEntry> cache) {
        if (delegateCubism == null) {
            throw new CubismPermissionException(
                    "Narrowed script session denied CubismFacade access because delegate CubismFacade is null");
        }
        final NarrowedCubismFacadeEntry cached = cache.get();
        if (cached != null && cached.delegate == delegateCubism) {
            return cached.narrowed;
        }
        final CubismFacade narrowedFacade = delegateCubism instanceof CubismFacadeNarrowable narrowable
                ? Objects.requireNonNull(narrowable.narrowPermissions(filteredPermissions), "narrowedCubismFacade")
                : wrapFallbackCubismFacade(delegateCubism, effectivePermissionIds);
        final NarrowedCubismFacadeEntry entry = new NarrowedCubismFacadeEntry(delegateCubism, narrowedFacade);
        if (cache.compareAndSet(cached, entry)) {
            return narrowedFacade;
        }
        final NarrowedCubismFacadeEntry winner = cache.get();
        return winner != null && winner.delegate == delegateCubism ? winner.narrowed : narrowedFacade;
    }

    private static CubismFacade wrapFallbackCubismFacade(
            final CubismFacade delegateCubism, final Set<String> effectivePermissionIds) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                new FallbackCubismInvocationHandler(delegateCubism, CubismFacade.class, effectivePermissionIds, null));
    }

    private static Object wrapFallbackResult(
            final Object result,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (result == null) {
            return null;
        }
        if (result instanceof Optional<?> opt) {
            if (opt.isEmpty()) {
                return opt;
            }
            final Object inner = opt.get();
            final Object wrapped = wrapFallbackSdkObject(inner, null, effectivePermissionIds, propagatedScope);
            return wrapped == inner ? opt : Optional.of(wrapped);
        }
        if (result instanceof List<?> list) {
            if (list.isEmpty()) {
                return list;
            }
            boolean changed = false;
            final List<Object> wrappedItems = new ArrayList<>(list.size());
            for (final Object item : list) {
                final Object wrapped = wrapFallbackSdkObject(item, null, effectivePermissionIds, propagatedScope);
                if (wrapped != item) {
                    changed = true;
                }
                wrappedItems.add(wrapped);
            }
            return changed ? Collections.unmodifiableList(wrappedItems) : list;
        }
        return wrapFallbackSdkObject(result, declaredReturnType, effectivePermissionIds, propagatedScope);
    }

    private static Object wrapFallbackSdkObject(
            final Object value,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (value == null || value instanceof Enum<?>) {
            return value;
        }
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof FallbackCubismInvocationHandler) {
            return value;
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && !declaredReturnType.isInterface()) {
            return value;
        }
        final ClassPermissionMetadata metadata = CLASS_METADATA.get(value.getClass());
        if (metadata.unprivilegedSdkValueType() || metadata.unprivilegedInfrastructure()) {
            return value;
        }
        final LinkedHashSet<Class<?>> proxyInterfaces = new LinkedHashSet<>();
        for (final Class<?> sdkType : metadata.publicSdkTypes()) {
            if (sdkType.isInterface() && Modifier.isPublic(sdkType.getModifiers())) {
                proxyInterfaces.add(sdkType);
            }
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()) {
            if (!declaredReturnType.isInstance(value)) {
                return value;
            }
            proxyInterfaces.add(declaredReturnType);
        }
        if (proxyInterfaces.isEmpty()) {
            return value;
        }
        final Class<?> primaryInterface =
                declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()
                        ? declaredReturnType
                        : proxyInterfaces.iterator().next();
        return Proxy.newProxyInstance(
                primaryInterface.getClassLoader(),
                proxyInterfaces.toArray(new Class<?>[0]),
                new FallbackCubismInvocationHandler(value, primaryInterface, effectivePermissionIds, propagatedScope));
    }

    private static boolean isGeneratedReadOnly(final Class<?> primaryInterface, final Method method) {
        int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                primaryInterface.getName(), method.getName(), method.getParameterTypes());
        if (methodId < 0 && method.getDeclaringClass() != primaryInterface) {
            methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    method.getDeclaringClass().getName(), method.getName(), method.getParameterTypes());
        }
        return methodId >= 0 && GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId);
    }

    private record NarrowedCubismFacadeEntry(CubismFacade delegate, CubismFacade narrowed) {}

    private static final class FallbackCubismInvocationHandler implements InvocationHandler {

        private final Object delegate;
        private final Class<?> primaryInterface;
        private final Set<String> effectivePermissionIds;
        private final HandleCapabilityScope capabilityScope;

        private FallbackCubismInvocationHandler(
                final Object delegate,
                final Class<?> primaryInterface,
                final Set<String> effectivePermissionIds,
                final HandleCapabilityScope capabilityScope) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.primaryInterface = Objects.requireNonNull(primaryInterface, "primaryInterface");
            this.effectivePermissionIds = Objects.requireNonNull(effectivePermissionIds, "effectivePermissionIds");
            this.capabilityScope = capabilityScope;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "NarrowedCubismFallbackProxy[" + primaryInterface.getName() + "]";
                    default -> throw new IllegalStateException("Unexpected Object method: " + method);
                };
            }
            final int argCount = args == null ? 0 : args.length;
            final boolean readOnly = isGeneratedReadOnly(primaryInterface, method);
            final HandleCapabilityScope nextScope = checkReceiverPermissions(
                    delegate, capabilityScope, method.getName(), argCount, readOnly, effectivePermissionIds, true);
            if (delegate instanceof OwProjectService
                    && "saveProjectAs".equals(method.getName())
                    && argCount == 1
                    && (args[0] instanceof UserFileHandle
                            || (method.getParameterCount() == 1
                                    && UserFileHandle.class.isAssignableFrom(method.getParameterTypes()[0])))) {
                checkOwProjectSaveAsUserFileHandle(effectivePermissionIds);
            }
            try {
                final Object result = invokeDelegateMethod(delegate, method, args);
                return wrapFallbackResult(result, method.getReturnType(), effectivePermissionIds, nextScope);
            } catch (InvocationTargetException targetFailure) {
                final Throwable cause = targetFailure.getCause();
                FatalErrors.rethrowIfFatal(cause);
                throw cause;
            }
        }
    }

    private static final class NarrowedEventBus implements EventBus {

        private final EventBus delegate;
        private final PermissionChecker narrowedChecker;

        private NarrowedEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.narrowedChecker = Objects.requireNonNull(narrowedChecker, "narrowedChecker");
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            checkEventSubscriptionPermissions(type, narrowedChecker);
            return delegate.subscribe(type, filterListener(listener));
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
            checkEventSubscriptionPermissions(type, narrowedChecker);
            return delegate.subscribe(type, Objects.requireNonNull(priority, "priority"), filterListener(listener));
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventThreadAffinity threadAffinity, final Consumer<T> listener) {
            checkEventSubscriptionPermissions(type, narrowedChecker);
            final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
            dev.turboism.core.event.RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
            return delegate.subscribe(type, effectiveAffinity, filterListener(listener));
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<T> listener) {
            checkEventSubscriptionPermissions(type, narrowedChecker);
            final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
            dev.turboism.core.event.RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
            return delegate.subscribe(
                    type, Objects.requireNonNull(priority, "priority"), effectiveAffinity, filterListener(listener));
        }

        @Override
        public <T extends TurboismEvent> void publish(final T event) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
            delegate.publish(event);
        }

        @Override
        public void publishCustom(final String eventId, final Map<String, ?> payload) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
            delegate.publishCustom(eventId, payload);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId, final String eventId, final Consumer<PluginCustomEvent> listener) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
            return delegate.subscribeCustom(providerId, eventId, Objects.requireNonNull(listener, "listener"));
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final Consumer<PluginCustomEvent> listener) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
            return delegate.subscribeCustom(
                    providerId,
                    eventId,
                    Objects.requireNonNull(priority, "priority"),
                    Objects.requireNonNull(listener, "listener"));
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
            return delegate.subscribeCustom(
                    providerId,
                    eventId,
                    Objects.requireNonNull(threadAffinity, "threadAffinity"),
                    Objects.requireNonNull(listener, "listener"));
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
            return delegate.subscribeCustom(
                    providerId,
                    eventId,
                    Objects.requireNonNull(priority, "priority"),
                    Objects.requireNonNull(threadAffinity, "threadAffinity"),
                    Objects.requireNonNull(listener, "listener"));
        }

        private <T extends TurboismEvent> Consumer<T> filterListener(final Consumer<T> listener) {
            return GatewayPermissionPolicy.filterListener(listener, narrowedChecker);
        }
    }

    private static PluginServiceDirectory narrowServiceDirectory(
            final PluginServiceDirectory delegate, final BoundaryNarrowingPolicy narrowingPolicy) {
        return new PluginServiceDirectory() {
            @Override
            public Set<PluginService> installed() {
                final EnumSet<PluginService> filtered = EnumSet.noneOf(PluginService.class);
                for (final PluginService service : delegate.installed()) {
                    if (narrowingPolicy.isServicePermitted(service.type())) {
                        filtered.add(service);
                    }
                }
                return Collections.unmodifiableSet(filtered);
            }

            @Override
            public <T> Optional<T> find(final Class<T> serviceType) {
                Objects.requireNonNull(serviceType, "serviceType");
                if (!narrowingPolicy.isServicePermitted(serviceType)) {
                    return Optional.empty();
                }
                final Optional<T> found = delegate.find(serviceType);
                if (found.isEmpty()) {
                    return Optional.empty();
                }
                final Map<String, ServiceGate> narrowedTable = narrowingPolicy.serviceGateTable(serviceType);
                if (narrowedTable != null) {
                    final T rawOrInstalled = found.orElseThrow();
                    final ServiceGateInstaller.InstalledGate installed =
                            ServiceGateInstaller.unwrapInstalled(rawOrInstalled);
                    final T realDelegate = installed != null ? serviceType.cast(installed.delegate()) : rawOrInstalled;
                    final List<ServiceGate> effectiveRows = List.copyOf(narrowedTable.values());
                    return Optional.of(ServiceGateInstaller.install(
                            serviceType,
                            realDelegate,
                            narrowingPolicy.narrowedChecker(),
                            installed != null ? installed.scope() : null,
                            installed != null ? installed.scopeActive() : null,
                            effectiveRows));
                }
                return found;
            }
        };
    }

    private static Map<Class<?>, Map<String, ServiceGate>> buildNarrowedServiceGateTables() {
        final Map<Class<?>, Map<String, ServiceGate>> tables = new LinkedHashMap<>();
        for (final Class<?> api : SERVICE_GATE_ROWS_BY_API.keySet()) {
            final List<ServiceGate> baseRows = ServiceGateInstaller.rowsFor(api);
            final List<ServiceGate> effectiveRows = new ArrayList<>(baseRows.size());
            for (final ServiceGate row : baseRows) {
                if (row.permissionId() == null && row.access() == ServiceGate.Access.WRITE) {
                    final String capabilityPermission = capabilityWritePermissionFor(api);
                    if (capabilityPermission != null) {
                        effectiveRows.add(new ServiceGate(
                                row.api(), row.method(), capabilityPermission, row.operationId(), row.access()));
                        continue;
                    }
                }
                effectiveRows.add(row);
            }
            tables.put(api, ServiceGateInstaller.admitTable(api, List.copyOf(effectiveRows)));
        }
        return Map.copyOf(tables);
    }

    @SuppressWarnings(
            "deprecation") // Retains deprecated PhysicsEditorService permission policy for plugin compatibility
    private static boolean isServicePermittedInNarrowedSession(final Class<?> serviceType, final Set<String> granted) {
        if (UNPRIVILEGED_DIRECTORY_SERVICES.contains(serviceType)) {
            return true;
        }
        if (serviceType == PhysicsEditorService.class
                || serviceType == HostTableSurfaceService.class
                || serviceType == HostPanelSurfaceService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == ViewContextMenuRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_CONTRIBUTE);
        }
        if (serviceType == MeshEditService.class
                || serviceType == MeshMirrorControl.class
                || serviceType == ModelingGuideService.class
                || serviceType == ArtMeshMirrorService.class
                || serviceType == WarpAltMirrorParticipation.class
                || serviceType == ObjectMirrorRelationService.class
                || serviceType == ModelObjectService.class
                || serviceType == EditorCommandService.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == MeshEditContributionSurface.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
        }
        if (serviceType == SelectionQueryService.class
                || serviceType == ModelHierarchyQueryService.class
                || serviceType == CubismReadCapabilityService.class
                || serviceType == CubismClipMaskService.class) {
            return hasAnyCubismReadPermission(granted);
        }
        if (serviceType == AuthoringTransactionService.class || serviceType == TemporaryDeformToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == UserFileAccessService.class) {
            return hasAnyPermission(
                    granted,
                    PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                    PermissionIds.TURBOISM_FILE_READ,
                    PermissionIds.TURBOISM_FILE_WRITE);
        }
        if (serviceType == PluginConfigRegistry.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        }
        if (serviceType == PluginStorage.class) {
            return hasAnyPermission(granted, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE);
        }
        if (serviceType == AsyncHostReadService.class || serviceType == ProjectWorkTimeService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
        }
        if (serviceType == MainToolbarRegistry.class || serviceType == ModelingToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
        }
        if (serviceType == PaletteToolbarRegistry.class || serviceType == PaletteFilterRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
        }
        if (serviceType == MeshToolRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
        }
        if (serviceType == ContextMenuRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE);
        }
        if (serviceType == HostViewPanel.class
                || serviceType == PartsTreeCustomObjectRegistry.class
                || serviceType == DeformerTreeCustomObjectRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
        }
        if (serviceType == HostDialogAutomationService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE);
        }
        if (serviceType == ExportSettingsContributionService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
        }
        if (serviceType == AppearanceService.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
        }
        if (serviceType == WorkspaceService.class || serviceType == WorkspaceLayoutService.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_PROJECT_READ, PermissionIds.TURBOISM_HOST_UNSAFE);
        }
        if (serviceType == SceneTableService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
        }
        if (serviceType == ActionCatalogService.class) {
            return granted.contains(PermissionIds.TURBOISM_ACTION_INVOKE);
        }
        if (serviceType == RecentFileService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
        }
        if (serviceType == ScreenshotCaptureService.class || serviceType == PreviewFrameService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_VIEWPORT_READ);
        }
        if (serviceType == RecentPreviewContributionService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
        }
        if (serviceType == RecentPreviewCacheService.class) {
            return hasAnyPermission(
                    granted,
                    PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                    PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
        }
        if (serviceType == CubismLogService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
        }
        if (serviceType == McpConnectionService.class) {
            return hasAnyPermission(
                    granted, PermissionIds.TURBOISM_MCP_CONNECTION_READ, PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
        }
        if (serviceType == PerformanceProbeService.class) {
            return granted.contains(PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
        }
        if (serviceType == EditorAutoBackupService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        }
        if (serviceType == FileChooserHistoryService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
        }
        if (serviceType == AutoMeshAlgorithmRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);
        }
        if (serviceType == UiHostCapabilityService.class) {
            // UiHostCapabilityService exposes unprivileged reads (currentColorMode, hostLocale);
            // per-method fail-closed enforcement is handled by enforceUiHostCapability.
            return true;
        }
        // Fail closed for any unknown service type on a narrowed session.
        return false;
    }

    private static boolean hasAnyPermission(final Set<String> granted, final String... candidates) {
        for (final String candidate : candidates) {
            if (granted.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static Object invokeDelegateMethod(final Object delegate, final Method method, final Object[] args)
            throws IllegalAccessException, InvocationTargetException {
        return method.invoke(delegate, args);
    }

    static List<Class<?>> collectPublicSdkTypes(final Class<?> concreteClass) {
        return concreteClass == null
                ? List.of()
                : CLASS_METADATA.get(concreteClass).publicSdkTypes();
    }

    private static List<Class<?>> computePublicSdkTypes(final Class<?> concreteClass) {
        final LinkedHashSet<Class<?>> result = new LinkedHashSet<>();
        Class<?> current = concreteClass;
        while (current != null && current != Object.class) {
            if (Modifier.isPublic(current.getModifiers())
                    && !current.isEnum()
                    && current.getName().startsWith("dev.turboism.sdk.")
                    && !current.getName().startsWith("dev.turboism.sdk.ui.window.")) {
                result.add(current);
            }
            for (final Class<?> iface : current.getInterfaces()) {
                collectSdkInterfaces(iface, result);
            }
            current = current.getSuperclass();
        }
        return List.copyOf(result);
    }

    private static void collectSdkInterfaces(final Class<?> iface, final Set<Class<?>> sink) {
        if (Modifier.isPublic(iface.getModifiers())
                && iface.getName().startsWith("dev.turboism.sdk.")
                && !iface.getName().startsWith("dev.turboism.sdk.ui.window.")) {
            sink.add(iface);
        }
        for (final Class<?> parent : iface.getInterfaces()) {
            collectSdkInterfaces(parent, sink);
        }
    }

    private enum ExplicitDomain {
        NONE,
        EVENT_BUS,
        ACTION_REGISTRY,
        MENU_REGISTRY,
        USER_FILE_ACCESS,
        PLUGIN_CONFIG_REGISTRY,
        PLUGIN_CONFIG_STORE,
        PLUGIN_STORAGE,
        ASYNC_HOST_READ,
        MAIN_TOOLBAR,
        PALETTE_TOOLBAR,
        MESH_TOOL,
        CONTEXT_MENU,
        HOST_VIEW_PANEL_OR_PARTS_TREE,
        HOST_DIALOG_AUTOMATION,
        EXPORT_SETTINGS_CONTRIBUTION,
        APPEARANCE_SERVICE,
        PALETTE_ENTRY,
        APPEARANCE_MODEL,
        WORKSPACE,
        SCENE_TABLE,
        HOST_TABLE_SURFACE,
        HOST_PANEL_SURFACE,
        ACTION_CATALOG,
        RECENT_FILE,
        SCREENSHOT_OR_PREVIEW,
        RECENT_PREVIEW_CONTRIBUTION,
        RECENT_PREVIEW_CACHE,
        CUBISM_LOG,
        MCP_CONNECTION,
        PERFORMANCE_PROBE,
        PROJECT_WORK_TIME,
        EDITOR_AUTO_BACKUP,
        CUBISM_EDIT,
        FILE_CHOOSER_HISTORY,
        AUTO_MESH_ALGORITHM,
        TEMPORARY_DEFORM_TOOL,
        EDITOR_COMMAND,
        AUTHORING_TRANSACTION,
        UI_HOST_CAPABILITY,
        EXTERNAL_APP_LINK,
        SKINNING,
        DEFORM_PATH,
        OW_PROJECT
    }

    private record ServiceGateBinding(
            Class<?> api, Map<String, PermissionDecision> decisions, Set<String> zeroArgTerminals) {}

    private static final class PermissionDecision {
        private enum Kind {
            ALLOW,
            REQUIRE_ONE,
            DENY_WHEN_NARROWED
        }

        private final Kind kind;
        private final String permissionId;
        private final HandleCapabilityScope scope;
        private final String narrowedDenyMessage;

        private PermissionDecision(
                final Kind kind,
                final String permissionId,
                final HandleCapabilityScope scope,
                final String narrowedDenyMessage) {
            this.kind = kind;
            this.permissionId = permissionId;
            this.scope = scope;
            this.narrowedDenyMessage = narrowedDenyMessage;
        }

        private static PermissionDecision allow(final HandleCapabilityScope scope) {
            return new PermissionDecision(Kind.ALLOW, null, scope, null);
        }

        private static PermissionDecision requireOne(final String permissionId, final HandleCapabilityScope scope) {
            return new PermissionDecision(Kind.REQUIRE_ONE, permissionId, scope, null);
        }

        private static PermissionDecision denyWhenNarrowed(
                final String narrowedDenyMessage, final HandleCapabilityScope unnarrowedScope) {
            return new PermissionDecision(Kind.DENY_WHEN_NARROWED, null, unnarrowedScope, narrowedDenyMessage);
        }

        private HandleCapabilityScope enforce(final Set<String> grantedPermissionIds, final boolean narrowed) {
            return switch (kind) {
                case ALLOW -> scope;
                case REQUIRE_ONE -> {
                    requirePermission(grantedPermissionIds, permissionId);
                    yield scope;
                }
                case DENY_WHEN_NARROWED -> {
                    if (narrowed) {
                        throw new CubismPermissionException(narrowedDenyMessage);
                    }
                    yield scope;
                }
            };
        }
    }

    private static StaticPermissionManifest loadStaticPermissionManifest() {
        final ObjectMapper mapper = RuntimeJson.strict();
        try (InputStream resource =
                GatewayPermissionPolicy.class.getResourceAsStream(STATIC_PERMISSION_MANIFEST_RESOURCE)) {
            if (resource == null) {
                throw new IllegalStateException(
                        "Missing static permission manifest resource: " + STATIC_PERMISSION_MANIFEST_RESOURCE);
            }
            return parseStaticPermissionManifest(mapper.readTree(resource), STATIC_PERMISSION_MANIFEST_RESOURCE);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to load static permission manifest resource: " + STATIC_PERMISSION_MANIFEST_RESOURCE,
                    failure);
        }
    }

    private static StaticPermissionManifest parseStaticPermissionManifest(final JsonNode root, final String source) {
        if (root == null || !root.isObject() || root.path("schemaVersion").asInt(-1) != 1) {
            throw new IllegalStateException("Invalid static permission manifest schema in " + source);
        }
        final JsonNode entries = root.path("entries");
        if (!entries.isArray()) {
            throw new IllegalStateException("Static permission manifest missing entries array in " + source);
        }
        final Map<String, StaticPermissionEntry> byOwnerMethod = new LinkedHashMap<>();
        final Map<String, StaticPermissionEntry> byOwnerMethodArity = new LinkedHashMap<>();
        for (final JsonNode node : entries) {
            final String ownerInternal = node.path("owner").asText("");
            final String method = node.path("method").asText("");
            if (ownerInternal.isEmpty() || method.isEmpty()) {
                throw new IllegalStateException("Malformed static permission manifest entry in " + source);
            }
            final String ownerBinary = ownerInternal.replace('/', '.');
            final Set<String> reqAll = readStringSet(node.path("requiredAllPermissions"));
            final Set<String> reqAny = readStringSet(node.path("requiredAnyPermissions"));
            final boolean denyInNarrowed = node.path("denyInNarrowed").asBoolean(false);
            final boolean readOnly = node.path("readOnly").asBoolean(true);
            final StaticPermissionEntry parsed = new StaticPermissionEntry(reqAll, reqAny, denyInNarrowed, readOnly);
            if (node.hasNonNull("argCount")) {
                final int argCount = node.path("argCount").asInt(-1);
                byOwnerMethodArity.put(ownerBinary + "#" + method + "/" + argCount, parsed);
            } else {
                byOwnerMethod.put(ownerBinary + "#" + method, parsed);
            }
        }
        return new StaticPermissionManifest(Map.copyOf(byOwnerMethod), Map.copyOf(byOwnerMethodArity));
    }

    private static Set<String> readStringSet(final JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            return Set.of();
        }
        final Set<String> values = new LinkedHashSet<>();
        for (final JsonNode item : arrayNode) {
            final String text = item.asText("");
            if (!text.isEmpty()) {
                values.add(text);
            }
        }
        return Set.copyOf(values);
    }

    private record StaticPermissionEntry(
            Set<String> requiredAllPermissions,
            Set<String> requiredAnyPermissions,
            boolean denyInNarrowed,
            boolean readOnly) {
        private HandleCapabilityScope toScope() {
            if (requiredAllPermissions.isEmpty() && requiredAnyPermissions.isEmpty()) {
                return null;
            }
            return readOnly
                    ? HandleCapabilityScope.readOnly(requiredAllPermissions, requiredAnyPermissions)
                    : HandleCapabilityScope.full(requiredAllPermissions, requiredAnyPermissions);
        }
    }

    private record StaticPermissionManifest(
            Map<String, StaticPermissionEntry> byOwnerMethod, Map<String, StaticPermissionEntry> byOwnerMethodArity) {
        private StaticPermissionEntry lookup(final String ownerBinary, final String method, final int argCount) {
            if (ownerBinary == null || ownerBinary.isEmpty() || method == null || method.isEmpty()) {
                return null;
            }
            final StaticPermissionEntry exact = byOwnerMethodArity.get(ownerBinary + "#" + method + "/" + argCount);
            if (exact != null) {
                return exact;
            }
            return byOwnerMethod.get(ownerBinary + "#" + method);
        }
    }

    record ClassPermissionMetadata(
            Class<?> concreteClass,
            List<Class<?>> publicSdkTypes,
            String primarySdkTypeName,
            List<ServiceGateBinding> serviceGates,
            boolean cubismFacadeBeforeExplicitDomain,
            ExplicitDomain explicitDomain,
            boolean topLevelService,
            boolean canReceivePropagatedScope,
            boolean cubismSdkType,
            boolean cubismEditType,
            boolean appearanceModelType,
            boolean cubismImplFallback,
            boolean unprivilegedInfrastructure,
            boolean contextOrDirectory,
            boolean unprivilegedSdkValueType,
            boolean autoCloseable,
            boolean eventPayload,
            boolean cubismEventPayload,
            Set<String> eventRequiredPermissions,
            Set<String> publicSdkZeroArgTerminals) {}
}
