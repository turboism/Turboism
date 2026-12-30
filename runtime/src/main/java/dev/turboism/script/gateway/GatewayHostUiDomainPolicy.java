package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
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
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Host service, UI, toolbar, dialog, workspace, MCP, file/config/storage, and {@link EventBus}
 * permission rules and boundary narrowing delegates for {@link GatewayPermissionPolicy}.
 */
final class GatewayHostUiDomainPolicy {

    private static final Set<String> HOST_TABLE_SURFACE_READ_METHODS =
            Set.of("tableId", "scopeId", "rows", "subscribeRowChanges");
    private static final Set<String> HOST_PANEL_SURFACE_READ_METHODS =
            Set.of("surfaceId", "physicsParameterState", "subscribePhysicsParameterState");

    static final Set<Class<?>> UNPRIVILEGED_INFRASTRUCTURE_TYPES = Set.of(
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
            Set.of("canvasOverlayCapabilities", "currentColorMode", "hostLocale", "onUiHostReady", "themeTokens");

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
            Map.entry("openCanvasOverlay", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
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
            Map.entry("contributeHorizontalPanel", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            Map.entry("contributeVerticalToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            Map.entry("contributePaletteToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE),
            Map.entry("contributePaletteFilter", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE));

    private static final HandleCapabilityScope SCOPE_EVENT_PUBLISH =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_PUBLISH);
    static final HandleCapabilityScope SCOPE_EVENT_SUBSCRIBE =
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
    private static final HandleCapabilityScope SCOPE_UI_WORKSPACE_MODIFY =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_WORKSPACE_MODIFY);
    private static final HandleCapabilityScope SCOPE_UI_SCENE_TABLE =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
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

    private static final Map<String, GatewayPermissionPrimitives.PermissionDecision> UI_HOST_DECISIONS =
            buildUiHostDecisions();
    static final Map<Class<?>, Map<String, ServiceGate>> NARROWED_SERVICE_GATE_TABLES =
            buildNarrowedServiceGateTables();

    private GatewayHostUiDomainPolicy() {}

    private static Map<String, GatewayPermissionPrimitives.PermissionDecision> buildUiHostDecisions() {
        final Map<String, GatewayPermissionPrimitives.PermissionDecision> map = new LinkedHashMap<>();
        for (final String method : UI_HOST_UNPRIVILEGED_METHODS) {
            map.put(
                    method,
                    GatewayPermissionPrimitives.PermissionDecision.allow(HandleCapabilityScope.unprivilegedReadOnly()));
        }
        for (final Map.Entry<String, String> entry : UI_HOST_METHOD_PERMISSIONS.entrySet()) {
            final String requiredPermission = entry.getValue();
            final HandleCapabilityScope scope = (PermissionIds.TURBOISM_UI_VIEWPORT_READ.equals(requiredPermission)
                            || PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ.equals(requiredPermission))
                    ? HandleCapabilityScope.readOnly(requiredPermission)
                    : HandleCapabilityScope.full(requiredPermission);
            map.put(
                    entry.getKey(),
                    GatewayPermissionPrimitives.PermissionDecision.requireOne(requiredPermission, scope));
        }
        return Map.copyOf(map);
    }

    static GatewayPermissionPrimitives.ExplicitDomain resolvePreFacadeHostUiDomain(
            final Class<?> concreteClass, final boolean appearanceModelType) {
        if (EventBus.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.EVENT_BUS;
        }
        if (ActionRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.ACTION_REGISTRY;
        }
        if (MenuRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.MENU_REGISTRY;
        }
        if (UserFileAccessService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.USER_FILE_ACCESS;
        }
        if (PluginConfigRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PLUGIN_CONFIG_REGISTRY;
        }
        if (PluginConfigStore.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PLUGIN_CONFIG_STORE;
        }
        if (PluginStorage.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PLUGIN_STORAGE;
        }
        if (AsyncHostReadService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.ASYNC_HOST_READ;
        }
        if (MainToolbarRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.MAIN_TOOLBAR;
        }
        if (PaletteToolbarRegistry.class.isAssignableFrom(concreteClass)
                || PaletteFilterRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PALETTE_TOOLBAR;
        }
        if (ContextMenuRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.CONTEXT_MENU;
        }
        if (HostViewPanel.class.isAssignableFrom(concreteClass)
                || PartsTreeCustomObjectRegistry.class.isAssignableFrom(concreteClass)
                || DeformerTreeCustomObjectRegistry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.HOST_VIEW_PANEL_OR_PARTS_TREE;
        }
        if (HostDialogAutomationService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.HOST_DIALOG_AUTOMATION;
        }
        if (AppearanceService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.APPEARANCE_SERVICE;
        }
        if (PaletteEntry.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PALETTE_ENTRY;
        }
        if (appearanceModelType) {
            return GatewayPermissionPrimitives.ExplicitDomain.APPEARANCE_MODEL;
        }
        if (WorkspaceService.class.isAssignableFrom(concreteClass)
                || WorkspaceLayoutService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.WORKSPACE;
        }
        if (SceneTableService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.SCENE_TABLE;
        }
        if (HostTableSurface.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.HOST_TABLE_SURFACE;
        }
        if (HostPanelSurface.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.HOST_PANEL_SURFACE;
        }
        if (ActionCatalogService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.ACTION_CATALOG;
        }
        if (CubismLogService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.CUBISM_LOG;
        }
        if (McpConnectionService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.MCP_CONNECTION;
        }
        if (PerformanceProbeService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.PERFORMANCE_PROBE;
        }
        return GatewayPermissionPrimitives.ExplicitDomain.NONE;
    }

    static GatewayPermissionPrimitives.ExplicitDomain resolvePostFacadeHostUiDomain(final Class<?> concreteClass) {
        if (UiHostCapabilityService.class.isAssignableFrom(concreteClass)) {
            return GatewayPermissionPrimitives.ExplicitDomain.UI_HOST_CAPABILITY;
        }
        return GatewayPermissionPrimitives.ExplicitDomain.NONE;
    }

    static HandleCapabilityScope enforceHostUiExplicitDomain(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        return switch (metadata.explicitDomain()) {
            case EVENT_BUS -> {
                if ("publish".equals(memberName) || "publishCustom".equals(memberName)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_EVENT_PUBLISH);
                    yield SCOPE_EVENT_PUBLISH;
                }
                if ("subscribe".equals(memberName) || "subscribeCustom".equals(memberName)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
                    yield SCOPE_EVENT_SUBSCRIBE;
                }
                if (narrowed) {
                    throw new CubismPermissionException(
                            "Narrowed script session denied unmapped EventBus method: " + memberName);
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
                yield SCOPE_EVENT_SUBSCRIBE;
            }
            case ACTION_REGISTRY -> {
                if ("invoke".equals(memberName)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
                    yield SCOPE_ACTION_INVOKE;
                }
                if (memberName != null && memberName.startsWith("register")) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_REGISTER;
                }
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)) {
                    GatewayPermissionPrimitives.requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_ACTION_INVOKE,
                            PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_READ;
                }
                if (narrowed) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                    yield SCOPE_ACTION_REGISTER;
                }
                yield HandleCapabilityScope.unprivileged();
            }
            case MENU_REGISTRY -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE);
                yield SCOPE_UI_MENU_CONTRIBUTE;
            }
            case USER_FILE_ACCESS -> enforceUserFileAccess(memberName, grantedPermissionIds);
            case PLUGIN_CONFIG_REGISTRY -> enforcePluginConfig(memberName, grantedPermissionIds);
            case PLUGIN_CONFIG_STORE -> enforcePluginConfigStore(memberName, grantedPermissionIds);
            case PLUGIN_STORAGE -> {
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
                    yield SCOPE_FILE_READ;
                }
                GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
                yield SCOPE_FILE_WRITE;
            }
            case ASYNC_HOST_READ -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                yield GatewayCubismDomainPolicy.SCOPE_PROJECT_READ;
            }
            case MAIN_TOOLBAR -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_MAIN;
            }
            case PALETTE_TOOLBAR -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_PALETTE;
            }
            case MESH_TOOL -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
                yield SCOPE_UI_TOOLBAR_MESH;
            }
            case CONTEXT_MENU -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE);
                yield SCOPE_UI_CONTEXT_MENU;
            }
            case HOST_VIEW_PANEL_OR_PARTS_TREE -> {
                if (argCount == 0 && GatewayPermissionPrimitives.isTerminalVerb(memberName)) {
                    yield null;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
                yield SCOPE_UI_PANEL;
            }
            case HOST_DIALOG_AUTOMATION -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE);
                yield SCOPE_UI_DIALOG_AUTOMATE;
            }
            case EXPORT_SETTINGS_CONTRIBUTION -> {
                if (argCount == 0 && GatewayPermissionPrimitives.isTerminalVerb(memberName)) {
                    yield null;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
                yield SCOPE_UI_DIALOG_CONTRIBUTE;
            }
            case APPEARANCE_SERVICE -> {
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)
                        || (memberName != null && memberName.startsWith("observe"))) {
                    GatewayPermissionPrimitives.requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE,
                            PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                    yield SCOPE_UI_APPEARANCE_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                yield SCOPE_UI_APPEARANCE_MODIFY;
            }
            case PALETTE_ENTRY -> {
                if (memberName != null && memberName.startsWith("override")) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                    yield SCOPE_UI_APPEARANCE_MODIFY;
                }
                yield HandleCapabilityScope.unprivilegedReadOnly();
            }
            case APPEARANCE_MODEL -> {
                if (memberName != null && (memberName.startsWith("set") || memberName.startsWith("replace"))) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                    yield GatewayCubismDomainPolicy.SCOPE_CUBISM_MODEL_WRITE;
                }
                yield HandleCapabilityScope.unprivilegedReadOnly();
            }
            case WORKSPACE -> {
                if (argCount == 0 && GatewayPermissionPrimitives.isTerminalVerb(memberName)) {
                    yield null;
                }
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)
                        || (memberName != null && memberName.startsWith("observe"))) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                    yield GatewayCubismDomainPolicy.SCOPE_PROJECT_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_WORKSPACE_MODIFY);
                yield SCOPE_UI_WORKSPACE_MODIFY;
            }
            case SCENE_TABLE -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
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
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
                yield SCOPE_ACTION_INVOKE;
            }
            case SCREENSHOT_OR_PREVIEW -> {
                if (argCount == 0 && GatewayPermissionPrimitives.isTerminalVerb(memberName)) {
                    yield null;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_VIEWPORT_READ);
                yield SCOPE_UI_VIEWPORT_READ;
            }
            case RECENT_PREVIEW_CONTRIBUTION -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
                yield SCOPE_UI_RECENT_PREVIEW_CONTRIBUTE;
            }
            case RECENT_PREVIEW_CACHE -> {
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)) {
                    GatewayPermissionPrimitives.requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                            PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
                    yield SCOPE_UI_RECENT_PREVIEW_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
                yield SCOPE_UI_RECENT_PREVIEW_MANAGE;
            }
            case CUBISM_LOG -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
                yield SCOPE_CUBISM_LOG_OBSERVE;
            }
            case MCP_CONNECTION -> {
                if (GatewayPermissionPrimitives.isReadQueryMethod(memberName)
                        || (memberName != null && memberName.startsWith("observe"))) {
                    GatewayPermissionPrimitives.requirePermission(
                            grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_READ);
                    yield SCOPE_MCP_CONNECTION_READ;
                }
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
                yield SCOPE_MCP_CONNECTION_PUBLISH;
            }
            case PERFORMANCE_PROBE -> {
                GatewayPermissionPrimitives.requirePermission(
                        grantedPermissionIds, PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
                yield SCOPE_PERFORMANCE_STATS_READ;
            }
            case UI_HOST_CAPABILITY -> enforceUiHostCapability(memberName, grantedPermissionIds, narrowed);
            default -> throw new IllegalStateException("Unexpected Host/UI domain: " + metadata.explicitDomain());
        };
    }

    private static HandleCapabilityScope enforceHostSurface(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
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
        if ((memberName != null && readMethods.contains(memberName))
                || GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
            GatewayPermissionPrimitives.requireAnyPermission(
                    grantedPermissionIds,
                    PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return GatewayCubismDomainPolicy.SCOPE_CUBISM_MODEL_OBSERVE_READ;
        }
        if (capabilityScope != null && capabilityScope.readOnly()) {
            throw new CubismPermissionException("Read-only capability scope denied write method "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        return GatewayCubismDomainPolicy.SCOPE_CUBISM_MODEL_WRITE;
    }

    private static HandleCapabilityScope enforceUserFileAccess(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("request".equals(memberName)) {
            GatewayPermissionPrimitives.requirePermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
            GatewayPermissionPrimitives.requireAnyPermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE);
            return SCOPE_USER_FILE_REQUEST;
        }
        if (memberName != null && memberName.startsWith("read")) {
            GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
            return SCOPE_FILE_READ;
        }
        GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
        return SCOPE_FILE_WRITE;
    }

    private static HandleCapabilityScope enforcePluginConfig(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("readScope".equals(memberName) || "readString".equals(memberName) || "read".equals(memberName)) {
            GatewayPermissionPrimitives.requirePermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return SCOPE_CONFIG_READ;
        }
        GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return SCOPE_CONFIG_WRITE;
    }

    private static HandleCapabilityScope enforcePluginConfigStore(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("get".equals(memberName)) {
            GatewayPermissionPrimitives.requirePermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return SCOPE_CONFIG_READ;
        }
        GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return SCOPE_CONFIG_WRITE;
    }

    private static HandleCapabilityScope enforceUiHostCapability(
            final String memberName, final Set<String> grantedPermissionIds, final boolean narrowed) {
        if (memberName == null) {
            throw new CubismPermissionException("Missing required permission for UiHostCapabilityService");
        }
        final GatewayPermissionPrimitives.PermissionDecision decision = UI_HOST_DECISIONS.get(memberName);
        if (decision != null) {
            return decision.enforce(grantedPermissionIds, narrowed);
        }
        if (narrowed) {
            throw new CubismPermissionException(
                    "Narrowed script session denied unmapped UiHostCapabilityService method: " + memberName);
        }
        return null;
    }

    static HandleCapabilityScope enforceEventPayload(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final Set<String> grantedPermissionIds) {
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
                    GatewayPermissionPrimitives.requireAnyPermission(
                            grantedPermissionIds,
                            PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                } else {
                    GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, requiredPermission);
                }
            }
        } else if (CancellableEvent.class.isAssignableFrom(metadata.concreteClass())) {
            throw new CubismPermissionException("Unmapped CancellableEvent mutation denied: "
                    + metadata.concreteClass().getName()
                    + "#"
                    + memberName);
        } else if (metadata.cubismEventPayload()) {
            GatewayPermissionPrimitives.requireAnyPermission(
                    grantedPermissionIds,
                    PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        return null;
    }

    static Object unavailableHostUiContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        return switch (methodName) {
            case "userFiles" ->
                GatewayPermissionPrimitives.hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                                PermissionIds.TURBOISM_FILE_READ,
                                PermissionIds.TURBOISM_FILE_WRITE)
                        ? null
                        : UserFileAccessService.unavailable();
            case "config" ->
                GatewayPermissionPrimitives.hasAnyPermission(
                                scriptPermissions,
                                PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
                                PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE)
                        ? null
                        : PluginConfigRegistry.unavailable();
            case "storage" ->
                GatewayPermissionPrimitives.hasAnyPermission(
                                scriptPermissions, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE)
                        ? null
                        : PluginStorage.unavailable();
            case "hostReads" ->
                scriptPermissions.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)
                        ? null
                        : AsyncHostReadService.unavailable();
            default -> null;
        };
    }

    static boolean isHostUiServicePermitted(final Class<?> serviceType, final Set<String> granted) {
        if (UNPRIVILEGED_DIRECTORY_SERVICES.contains(serviceType)) {
            return true;
        }
        if (serviceType == HostTableSurfaceService.class || serviceType == HostPanelSurfaceService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        if (serviceType == ViewContextMenuRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_CONTRIBUTE);
        }
        if (serviceType == UserFileAccessService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted,
                    PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                    PermissionIds.TURBOISM_FILE_READ,
                    PermissionIds.TURBOISM_FILE_WRITE);
        }
        if (serviceType == PluginConfigRegistry.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        }
        if (serviceType == PluginStorage.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE);
        }
        if (serviceType == AsyncHostReadService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
        }
        if (serviceType == MainToolbarRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
        }
        if (serviceType == PaletteToolbarRegistry.class || serviceType == PaletteFilterRegistry.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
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
        if (serviceType == AppearanceService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
        }
        if (serviceType == WorkspaceService.class || serviceType == WorkspaceLayoutService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_CUBISM_PROJECT_READ, PermissionIds.TURBOISM_UI_WORKSPACE_MODIFY);
        }
        if (serviceType == SceneTableService.class) {
            return granted.contains(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
        }
        if (serviceType == ActionCatalogService.class) {
            return granted.contains(PermissionIds.TURBOISM_ACTION_INVOKE);
        }
        if (serviceType == CubismLogService.class) {
            return granted.contains(PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
        }
        if (serviceType == McpConnectionService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_MCP_CONNECTION_READ, PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
        }
        if (serviceType == PerformanceProbeService.class) {
            return granted.contains(PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
        }
        if (serviceType == PluginCatalogService.class) {
            return GatewayPermissionPrimitives.hasAnyPermission(
                    granted, PermissionIds.TURBOISM_PLUGIN_CATALOG_READ, PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT);
        }
        if (serviceType == PluginDevReloadService.class) {
            return granted.contains(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD);
        }
        if (serviceType == UiHostCapabilityService.class) {
            // UiHostCapabilityService exposes unprivileged reads (currentColorMode, hostLocale);
            // per-method fail-closed enforcement is handled by enforceUiHostCapability.
            return true;
        }
        return false;
    }

    static PluginContext narrowStandaloneContext(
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
                        return GatewayPermissionPrimitives.invokeDelegateMethod(delegate, method, args);
                    } catch (InvocationTargetException targetFailure) {
                        final Throwable cause = targetFailure.getCause();
                        FatalErrors.rethrowIfFatal(cause);
                        throw cause;
                    }
                });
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
        for (final Class<?> api : GatewayPermissionPrimitives.SERVICE_GATE_ROWS_BY_API.keySet()) {
            final List<ServiceGate> baseRows = ServiceGateInstaller.rowsFor(api);
            final List<ServiceGate> effectiveRows = new ArrayList<>(baseRows.size());
            for (final ServiceGate row : baseRows) {
                if (row.permissionId() == null && row.access() == ServiceGate.Access.WRITE) {
                    final String capabilityPermission = GatewayPermissionPrimitives.capabilityWritePermissionFor(api);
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
}
