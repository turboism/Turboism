package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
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
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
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
import dev.turboism.sdk.ui.dialog.HostDialogAutomationService;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
            Set.of("currentColorMode", "hostLocale", "themeTokens");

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

    private GatewayPermissionPolicy() {}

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
        final List<Class<?>> publicSdkTypes = collectPublicSdkTypes(receiver.getClass());

        // 1. ServiceGateInstaller-managed interfaces: enforce canonical row metadata.
        boolean matchedServiceGate = false;
        HandleCapabilityScope serviceGateScope = null;
        for (final Class<?> sdkType : publicSdkTypes) {
            final Map<String, ServiceGate> rows = SERVICE_GATE_ROWS_BY_API.get(sdkType);
            if (rows == null) {
                continue;
            }
            matchedServiceGate = true;
            serviceGateScope = HandleCapabilityScope.merge(
                    serviceGateScope,
                    enforceServiceGateRow(sdkType, rows, memberName, argCount, grantedPermissionIds, narrowed));
        }
        if (matchedServiceGate) {
            return serviceGateScope;
        }

        // 2. Explicit non-ServiceGateInstaller service domains (PluginContext + PluginServiceDirectory + SDK helpers).
        final DomainMatch explicitMatch = checkExplicitServiceDomains(
                receiver, publicSdkTypes, memberName, argCount, grantedPermissionIds, narrowed);
        if (explicitMatch != null) {
            return explicitMatch.scope();
        }

        // 2b. Event payloads already authorized and delivered via EventBus/hook delivery.
        if (receiver instanceof EventBus.TurboismEvent) {
            return enforceEventPayload(receiver, memberName, grantedPermissionIds);
        }

        // 2c. Pure SDK value types (records and non-service enums). Service-implementing
        // Unavailable sentinel enums are already handled by steps 1 and 2 and excluded by
        // isTopLevelService.
        if (isUnprivilegedSdkValueType(receiver, publicSdkTypes)) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }

        // 3. Remaining Cubism SDK objects (CubismFacade, CubismModel, CubismParameter, etc.).
        final String sdkTypeName = publicSdkTypes.isEmpty()
                ? Object.class.getName()
                : publicSdkTypes.get(0).getName();
        final String implName = receiver.getClass().getName();
        final boolean cubismSdkType = isCubismSdkType(receiver, publicSdkTypes);
        final boolean scopedNonCubismHandle = !cubismSdkType
                && capabilityScope != null
                && !publicSdkTypes.isEmpty()
                && !isTopLevelService(receiver, publicSdkTypes);
        if (cubismSdkType
                || (!scopedNonCubismHandle
                        && (implName.contains(".cubism.model") || implName.contains(".adapter.cubism")))) {
            if (argCount == 0
                    && TERMINAL_VERBS.contains(memberName)
                    && declaresZeroArgTerminalOnPublicSdkType(publicSdkTypes, memberName)) {
                return null;
            }
            return enforceCubismDomain(memberName, argCount, readOnly, grantedPermissionIds);
        }

        // 4. Unprivileged core context infrastructure, pure value objects, callback tokens & zero-arg terminal verbs.
        if (isUnprivilegedInfrastructure(receiver, publicSdkTypes)) {
            if (receiver instanceof PluginContext || receiver instanceof PluginServiceDirectory) {
                return null;
            }
            return HandleCapabilityScope.unprivileged();
        }
        if (argCount == 0
                && TERMINAL_VERBS.contains(memberName)
                && (receiver instanceof AutoCloseable
                        || declaresZeroArgTerminalOnPublicSdkType(publicSdkTypes, memberName))) {
            return null;
        }

        // 4b. Propagated capability scope for non-top-level SDK handles returned by authorized parent calls.
        if (capabilityScope != null && !publicSdkTypes.isEmpty() && !isTopLevelService(receiver, publicSdkTypes)) {
            enforcePropagatedScope(
                    receiver,
                    publicSdkTypes,
                    sdkTypeName,
                    memberName,
                    argCount,
                    readOnly,
                    capabilityScope,
                    grantedPermissionIds);
            return capabilityScope;
        }

        // 5. Fail closed on narrowed sessions for any unknown service or receiver.
        if (narrowed) {
            throw new CubismPermissionException(
                    "Narrowed script session denied access to unmapped SDK service " + sdkTypeName + "#" + memberName);
        }
        return null;
    }

    private static HandleCapabilityScope enforceServiceGateRow(
            final Class<?> api,
            final Map<String, ServiceGate> rows,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final ServiceGate row = memberName == null ? null : rows.get(memberName);
        if (row == null) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName) && declaresZeroArgMethod(api, memberName)) {
                return null;
            }
            throw new CubismPermissionException(
                    "Service method " + api.getName() + "#" + memberName + " is not permitted by ServiceGateInstaller");
        }
        if (row.access() == ServiceGate.Access.TERMINAL) {
            return null;
        }
        if (row.permissionId() != null) {
            requirePermission(grantedPermissionIds, row.permissionId());
            return row.access() == ServiceGate.Access.READ
                    ? HandleCapabilityScope.readOnly(row.permissionId())
                    : HandleCapabilityScope.full(row.permissionId());
        }
        if (row.access() == ServiceGate.Access.WRITE) {
            final String capabilityPermission = capabilityWritePermissionFor(api);
            if (capabilityPermission != null) {
                requirePermission(grantedPermissionIds, capabilityPermission);
                return HandleCapabilityScope.full(capabilityPermission);
            } else if (narrowed) {
                throw new CubismPermissionException(
                        "Narrowed script session denied capability-gated write " + api.getName() + "#" + memberName);
            }
            return HandleCapabilityScope.unprivileged();
        }
        return HandleCapabilityScope.unprivilegedReadOnly();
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

    private record DomainMatch(HandleCapabilityScope scope) {}

    private static DomainMatch checkExplicitServiceDomains(
            final Object receiver,
            final List<Class<?>> publicSdkTypes,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (receiver instanceof EventBus) {
            if ("publish".equals(memberName) || "publishCustom".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_EVENT_PUBLISH);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_PUBLISH));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_EVENT_SUBSCRIBE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));
        }
        if (receiver instanceof ActionRegistry) {
            if ("invoke".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_INVOKE));
            } else if (memberName != null && memberName.startsWith("register")) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_REGISTER));
            } else if (isReadQueryMethod(memberName)) {
                requireAnyPermission(
                        grantedPermissionIds,
                        PermissionIds.TURBOISM_ACTION_INVOKE,
                        PermissionIds.TURBOISM_ACTION_REGISTER);
                return new DomainMatch(HandleCapabilityScope.readOnlyAny(
                        Set.of(PermissionIds.TURBOISM_ACTION_INVOKE, PermissionIds.TURBOISM_ACTION_REGISTER)));
            } else if (narrowed) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_REGISTER);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_REGISTER));
            }
            return new DomainMatch(HandleCapabilityScope.unprivileged());
        }
        if (receiver instanceof MenuRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_MENU_CONTRIBUTE));
        }
        if (receiver instanceof UserFileAccessService) {
            return new DomainMatch(enforceUserFileAccess(memberName, grantedPermissionIds));
        }
        if (receiver instanceof PluginConfigRegistry) {
            return new DomainMatch(enforcePluginConfig(memberName, grantedPermissionIds));
        }
        if (receiver instanceof PluginConfigStore<?>) {
            return new DomainMatch(enforcePluginConfigStore(memberName, grantedPermissionIds));
        }
        if (receiver instanceof PluginStorage) {
            if (isReadQueryMethod(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
                return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_FILE_READ));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_FILE_WRITE));
        }
        if (receiver instanceof AsyncHostReadService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_PROJECT_READ));
        }
        if (receiver instanceof MainToolbarRegistry || receiver instanceof ModelingToolRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE));
        }
        if (receiver instanceof PaletteToolbarRegistry || receiver instanceof PaletteFilterRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE));
        }
        if (receiver instanceof MeshToolRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_TOOLBAR_MESH_CONTRIBUTE));
        }
        if (receiver instanceof ContextMenuRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE));
        }
        if (receiver instanceof HostViewPanel || receiver instanceof PartsTreeCustomObjectRegistry) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName)) {
                return new DomainMatch(null);
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE));
        }
        if (receiver instanceof HostDialogAutomationService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE));
        }
        if (receiver instanceof ExportSettingsContributionService) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName)) {
                return new DomainMatch(null);
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE));
        }
        if (receiver instanceof AppearanceService) {
            if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                requireAnyPermission(
                        grantedPermissionIds,
                        PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE,
                        PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                return new DomainMatch(HandleCapabilityScope.readOnlyAny(Set.of(
                        PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY)));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY));
        }
        if (receiver instanceof PaletteEntry) {
            if (memberName != null && memberName.startsWith("override")) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY));
            }
            return new DomainMatch(HandleCapabilityScope.unprivilegedReadOnly());
        }
        if (isAppearanceModelType(publicSdkTypes)) {
            if (memberName != null && (memberName.startsWith("set") || memberName.startsWith("replace"))) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
                return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            }
            return new DomainMatch(HandleCapabilityScope.unprivilegedReadOnly());
        }
        if (receiver instanceof WorkspaceService || receiver instanceof WorkspaceLayoutService) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName)) {
                return new DomainMatch(null);
            }
            if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
                return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_PROJECT_READ));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_HOST_UNSAFE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_HOST_UNSAFE));
        }
        if (receiver instanceof SceneTableService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE));
        }
        if (receiver instanceof ActionCatalogService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_ACTION_INVOKE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_ACTION_INVOKE));
        }
        if (receiver instanceof RecentFileService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ));
        }
        if (receiver instanceof ScreenshotCaptureService || receiver instanceof PreviewFrameService) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName)) {
                return new DomainMatch(null);
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_VIEWPORT_READ);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_VIEWPORT_READ));
        }
        if (receiver instanceof RecentPreviewContributionService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE));
        }
        if (receiver instanceof RecentPreviewCacheService) {
            if (isReadQueryMethod(memberName)) {
                requireAnyPermission(
                        grantedPermissionIds,
                        PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                        PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
                return new DomainMatch(HandleCapabilityScope.readOnlyAny(Set.of(
                        PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE,
                        PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE)));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE));
        }
        if (receiver instanceof CubismLogService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE));
        }
        if (receiver instanceof McpConnectionService) {
            if (isReadQueryMethod(memberName) || (memberName != null && memberName.startsWith("observe"))) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_READ);
                return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_MCP_CONNECTION_READ));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_MCP_CONNECTION_PUBLISH));
        }
        if (receiver instanceof PerformanceProbeService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_PERFORMANCE_STATS_READ);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_PERFORMANCE_STATS_READ));
        }
        if (receiver instanceof ProjectWorkTimeService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_PROJECT_READ));
        }
        if (receiver instanceof EditorAutoBackupService || receiver instanceof BackupArtifactHandle) {
            if (argCount == 0 && TERMINAL_VERBS.contains(memberName)) {
                return new DomainMatch(null);
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE));
        }
        if (receiver instanceof CubismFacade && "edit".equals(memberName) && argCount == 0) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_EDIT));
        }
        if (!(receiver instanceof Record) && isCubismEditType(publicSdkTypes)) {
            if (argCount == 0
                    && TERMINAL_VERBS.contains(memberName)
                    && declaresZeroArgTerminalOnPublicSdkType(publicSdkTypes, memberName)) {
                return new DomainMatch(null);
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_EDIT));
        }
        if (receiver instanceof FileChooserHistoryService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
            return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST));
        }
        if (receiver instanceof AutoMeshAlgorithmRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE));
        }
        if (receiver instanceof TemporaryDeformToolRegistry) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        }
        if (receiver instanceof EditorCommandService) {
            if ("available".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                return new DomainMatch(HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            }
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        }
        if (receiver instanceof AuthoringTransactionService) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return new DomainMatch(HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        }
        if (receiver instanceof UiHostCapabilityService) {
            return new DomainMatch(enforceUiHostCapability(memberName, grantedPermissionIds, narrowed));
        }
        return null;
    }

    private static HandleCapabilityScope enforceUserFileAccess(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("request".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST);
            requireAnyPermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE);
            return HandleCapabilityScope.full(
                    Set.of(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
                    Set.of(PermissionIds.TURBOISM_FILE_READ, PermissionIds.TURBOISM_FILE_WRITE));
        }
        if (memberName != null && memberName.startsWith("read")) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_READ);
            return HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_FILE_READ);
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
        return HandleCapabilityScope.full(PermissionIds.TURBOISM_FILE_WRITE);
    }

    private static HandleCapabilityScope enforcePluginConfig(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("readScope".equals(memberName) || "readString".equals(memberName) || "read".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return HandleCapabilityScope.full(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
    }

    private static HandleCapabilityScope enforcePluginConfigStore(
            final String memberName, final Set<String> grantedPermissionIds) {
        if ("get".equals(memberName)) {
            requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
            return HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
        }
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        return HandleCapabilityScope.full(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
    }

    private static HandleCapabilityScope enforceUiHostCapability(
            final String memberName, final Set<String> grantedPermissionIds, final boolean narrowed) {
        if (memberName == null) {
            throw new CubismPermissionException("Missing required permission for UiHostCapabilityService");
        }
        if (UI_HOST_UNPRIVILEGED_METHODS.contains(memberName)) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final String requiredPermission = UI_HOST_METHOD_PERMISSIONS.get(memberName);
        if (requiredPermission != null) {
            requirePermission(grantedPermissionIds, requiredPermission);
            if (PermissionIds.TURBOISM_UI_VIEWPORT_READ.equals(requiredPermission)
                    || PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ.equals(requiredPermission)) {
                return HandleCapabilityScope.readOnly(requiredPermission);
            }
            return HandleCapabilityScope.full(requiredPermission);
        }
        if (narrowed) {
            throw new CubismPermissionException(
                    "Narrowed script session denied unmapped UiHostCapabilityService method: " + memberName);
        }
        return null;
    }

    private static HandleCapabilityScope enforceEventPayload(
            final Object receiver, final String memberName, final Set<String> grantedPermissionIds) {
        if (memberName == null || memberName.isEmpty()) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final boolean isMutator = memberName.startsWith("set") || memberName.startsWith("replace");
        if (!isMutator) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }
        final String typeName = receiver.getClass().getName();
        if (typeName.startsWith(CUBISM_SDK_PACKAGE_PREFIX)) {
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
            return HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
        }
        return HandleCapabilityScope.readOnlyAny(CUBISM_ANY_READ_PERMISSIONS);
    }

    private static void enforcePropagatedScope(
            final Object receiver,
            final List<Class<?>> publicSdkTypes,
            final String sdkTypeName,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final HandleCapabilityScope capabilityScope,
            final Set<String> grantedPermissionIds) {
        if (!capabilityScope.isSatisfiedBy(grantedPermissionIds)) {
            throw new CubismPermissionException(
                    "Narrowed script session lacks propagated capability scope for " + sdkTypeName + "#" + memberName);
        }
        if (capabilityScope.readOnly()
                && !isReadQueryMethod(memberName)
                && !readOnly
                && !isObjectReadMethod(memberName, argCount)
                && !(argCount == 0
                        && TERMINAL_VERBS.contains(memberName)
                        && (receiver instanceof AutoCloseable
                                || declaresZeroArgTerminalOnPublicSdkType(publicSdkTypes, memberName)))) {
            throw new CubismPermissionException(
                    "Read-only capability scope denied write method " + sdkTypeName + "#" + memberName);
        }
    }

    private static boolean isCubismSdkType(final Object receiver, final List<Class<?>> publicSdkTypes) {
        if (receiver instanceof CubismFacade) {
            return true;
        }
        for (final Class<?> type : publicSdkTypes) {
            if (type.getName().startsWith(CUBISM_SDK_PACKAGE_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCubismEditType(final List<Class<?>> publicSdkTypes) {
        for (final Class<?> type : publicSdkTypes) {
            if (type.getName().startsWith(CUBISM_EDIT_PACKAGE_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAppearanceModelType(final List<Class<?>> publicSdkTypes) {
        for (final Class<?> type : publicSdkTypes) {
            if (type.getName().startsWith(APPEARANCE_MODEL_PACKAGE_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    static boolean isTopLevelService(final Object receiver, final List<Class<?>> publicSdkTypes) {
        if (receiver == null) {
            return false;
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

    private static boolean isUnprivilegedSdkValueType(final Object receiver, final List<Class<?>> publicSdkTypes) {
        if (receiver instanceof Record) {
            return !publicSdkTypes.isEmpty() && !isTopLevelService(receiver, publicSdkTypes);
        }
        if (receiver instanceof Enum<?> enumValue) {
            final Class<?> enumClass = enumValue.getDeclaringClass();
            return Modifier.isPublic(enumClass.getModifiers())
                    && enumClass.getName().startsWith("dev.turboism.sdk.")
                    && !enumClass.getName().startsWith("dev.turboism.sdk.ui.window.")
                    && !isTopLevelService(receiver, publicSdkTypes);
        }
        return false;
    }

    private static boolean isUnprivilegedInfrastructure(final Object receiver, final List<Class<?>> publicSdkTypes) {
        for (final Class<?> type : publicSdkTypes) {
            if (UNPRIVILEGED_INFRASTRUCTURE_TYPES.contains(type)) {
                return true;
            }
        }
        return receiver instanceof PluginContext
                || receiver instanceof PluginServiceDirectory
                || receiver instanceof Registration
                || receiver instanceof DisposableScope;
    }

    private static boolean declaresZeroArgTerminalOnPublicSdkType(
            final List<Class<?>> publicSdkTypes, final String memberName) {
        for (final Class<?> type : publicSdkTypes) {
            if (declaresZeroArgMethod(type, memberName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaresZeroArgMethod(final Class<?> type, final String memberName) {
        for (final Method method : type.getMethods()) {
            if (method.getDeclaringClass() != Object.class
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getName().equals(memberName)) {
                return true;
            }
        }
        return false;
    }

    static void requirePermission(final Set<String> grantedPermissionIds, final String permissionId) {
        if (!grantedPermissionIds.contains(permissionId)) {
            throw new CubismPermissionException(
                    "Script or plugin did not declare required permission: " + permissionId);
        }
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

    static PluginContext narrowContext(final PluginContext delegate, final Set<String> scriptPermissions) {
        final List<PluginPermission> filteredPermissions = delegate.permissions().stream()
                .filter(p -> scriptPermissions.contains(p.id()))
                .toList();
        final PermissionChecker narrowedChecker = PermissionChecker.from(filteredPermissions);
        final PluginServiceDirectory narrowedDirectory =
                narrowServiceDirectory(delegate.services(), scriptPermissions, narrowedChecker);
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    final int argCount = args == null ? 0 : args.length;
                    if (argCount == 0) {
                        switch (method.getName()) {
                            case "permissions":
                                return filteredPermissions;
                            case "services":
                                return narrowedDirectory;
                            case "userFiles":
                                return hasAnyPermission(
                                                scriptPermissions,
                                                PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                                                PermissionIds.TURBOISM_FILE_READ,
                                                PermissionIds.TURBOISM_FILE_WRITE)
                                        ? invokeContextMethod(delegate, method, args)
                                        : UserFileAccessService.unavailable();
                            case "config":
                                return hasAnyPermission(
                                                scriptPermissions,
                                                PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
                                                PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE)
                                        ? invokeContextMethod(delegate, method, args)
                                        : PluginConfigRegistry.unavailable();
                            case "storage":
                                return hasAnyPermission(
                                                scriptPermissions,
                                                PermissionIds.TURBOISM_FILE_READ,
                                                PermissionIds.TURBOISM_FILE_WRITE)
                                        ? invokeContextMethod(delegate, method, args)
                                        : PluginStorage.unavailable();
                            case "hostReads":
                                return scriptPermissions.contains(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)
                                        ? invokeContextMethod(delegate, method, args)
                                        : AsyncHostReadService.unavailable();
                            case "selectionQuery":
                                return hasAnyCubismReadPermission(scriptPermissions)
                                        ? invokeContextMethod(delegate, method, args)
                                        : SelectionQueryService.unavailable();
                            case "modelHierarchyQuery":
                                return hasAnyCubismReadPermission(scriptPermissions)
                                        ? invokeContextMethod(delegate, method, args)
                                        : ModelHierarchyQueryService.unavailable();
                            case "cubismRead":
                                return hasAnyCubismReadPermission(scriptPermissions)
                                        ? invokeContextMethod(delegate, method, args)
                                        : CubismReadCapabilityService.unavailable();
                            case "modelObjects":
                                return hasAnyPermission(
                                                scriptPermissions,
                                                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                                                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)
                                        ? invokeContextMethod(delegate, method, args)
                                        : ModelObjectService.unavailable();
                            default:
                                break;
                        }
                    }
                    try {
                        return invokeContextMethod(delegate, method, args);
                    } catch (InvocationTargetException targetFailure) {
                        final Throwable cause = targetFailure.getCause();
                        FatalErrors.rethrowIfFatal(cause);
                        throw cause;
                    }
                });
    }

    private static PluginServiceDirectory narrowServiceDirectory(
            final PluginServiceDirectory delegate,
            final Set<String> scriptPermissions,
            final PermissionChecker narrowedChecker) {
        return new PluginServiceDirectory() {
            @Override
            public Set<PluginService> installed() {
                final EnumSet<PluginService> filtered = EnumSet.noneOf(PluginService.class);
                for (final PluginService service : delegate.installed()) {
                    if (isServicePermittedInNarrowedSession(service.type(), scriptPermissions)) {
                        filtered.add(service);
                    }
                }
                return Collections.unmodifiableSet(filtered);
            }

            @Override
            public <T> Optional<T> find(final Class<T> serviceType) {
                Objects.requireNonNull(serviceType, "serviceType");
                if (!isServicePermittedInNarrowedSession(serviceType, scriptPermissions)) {
                    return Optional.empty();
                }
                final Optional<T> found = delegate.find(serviceType);
                if (found.isEmpty()) {
                    return Optional.empty();
                }
                if (SERVICE_GATE_ROWS_BY_API.containsKey(serviceType)) {
                    return Optional.of(wrapNarrowedServiceGate(serviceType, found.orElseThrow(), narrowedChecker));
                }
                return found;
            }
        };
    }

    private static <T> T wrapNarrowedServiceGate(
            final Class<T> api, final T delegate, final PermissionChecker narrowedChecker) {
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
        return ServiceGateInstaller.install(api, delegate, narrowedChecker, null, null, List.copyOf(effectiveRows));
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
        if (serviceType == HostViewPanel.class || serviceType == PartsTreeCustomObjectRegistry.class) {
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

    private static Object invokeContextMethod(final PluginContext delegate, final Method method, final Object[] args)
            throws IllegalAccessException, InvocationTargetException {
        return method.invoke(delegate, args);
    }

    static List<Class<?>> collectPublicSdkTypes(final Class<?> concreteClass) {
        final List<Class<?>> result = new ArrayList<>();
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
        return result;
    }

    private static void collectSdkInterfaces(final Class<?> iface, final List<Class<?>> sink) {
        if (Modifier.isPublic(iface.getModifiers())
                && iface.getName().startsWith("dev.turboism.sdk.")
                && !iface.getName().startsWith("dev.turboism.sdk.ui.window.")
                && !sink.contains(iface)) {
            sink.add(iface);
        }
        for (final Class<?> parent : iface.getInterfaces()) {
            collectSdkInterfaces(parent, sink);
        }
    }
}
