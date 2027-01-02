package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.preview.RuntimePreviewFrameService;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.recentfile.RuntimeRecentFileService;
import dev.turboism.recentpreview.RecentPreviewCacheRegistry;
import dev.turboism.recentpreview.RuntimeRecentPreviewCacheService;
import dev.turboism.recentpreview.RuntimeRecentPreviewContributionService;
import dev.turboism.screenshot.RuntimeScreenshotCaptureService;
import dev.turboism.screenshot.SharedScreenshotCaptureEngine;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContributionService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.dialog.HostDialogAutomationService;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.resource.UiResourceService;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.ui.action.RuntimeActionCatalogService;
import dev.turboism.ui.appearance.RuntimeAppearanceService;
import dev.turboism.ui.dialog.RuntimeHostDialogAutomationService;
import dev.turboism.ui.filter.RuntimePaletteFilterRegistry;
import dev.turboism.ui.panel.PluginScopedHostViewPanel;
import dev.turboism.ui.toolbar.RuntimeMainToolbarRegistry;
import dev.turboism.ui.toolbar.RuntimePaletteToolbarRegistry;
import dev.turboism.ui.workspace.RuntimeWorkspaceService;
import dev.turboism.ui.workspace.layout.RuntimeWorkspaceLayoutService;
import dev.turboism.ui.workspace.layout.WorkspaceLayoutCoordinator;
import java.util.Objects;

/**
 * Immutable capability bundle holding UI, workspace, appearance, dialog and toolbar
 * contribution services for a plugin context.
 *
 * @param mainToolbarRegistry main toolbar registry
 * @param paletteToolbarRegistry palette toolbar registry
 * @param paletteFilterRegistry palette filter registry
 * @param contextMenuRegistry context menu registry
 * @param uiHostCapabilityService UI host capability service
 * @param hostViewPanel host view panel
 * @param uiResourceService UI resource service
 * @param hostDialogAutomationService host dialog automation service
 * @param appearanceService appearance service
 * @param workspaceService workspace service
 * @param workspaceLayoutService workspace layout service
 * @param sceneTableService scene table service
 * @param recentFileService recent file service
 * @param screenshotCaptureService screenshot capture service
 * @param recentPreviewContributionService recent preview contribution service
 * @param recentPreviewCacheService recent preview cache service
 * @param actionCatalogService action catalog service
 * @param previewFrameService preview frame service
 * @param partsTreeCustomObjectRegistry parts tree custom object registry
 * @param deformerTreeCustomObjectRegistry deformer tree custom object registry
 */
public record UiCapabilityBundle(
        MainToolbarRegistry mainToolbarRegistry,
        PaletteToolbarRegistry paletteToolbarRegistry,
        PaletteFilterRegistry paletteFilterRegistry,
        ContextMenuRegistry contextMenuRegistry,
        UiHostCapabilityService uiHostCapabilityService,
        HostViewPanel hostViewPanel,
        UiResourceService uiResourceService,
        HostDialogAutomationService hostDialogAutomationService,
        AppearanceService appearanceService,
        WorkspaceService workspaceService,
        WorkspaceLayoutService workspaceLayoutService,
        SceneTableService sceneTableService,
        RecentFileService recentFileService,
        ScreenshotCaptureService screenshotCaptureService,
        RecentPreviewContributionService recentPreviewContributionService,
        RecentPreviewCacheService recentPreviewCacheService,
        ActionCatalogService actionCatalogService,
        PreviewFrameService previewFrameService,
        PartsTreeCustomObjectRegistry partsTreeCustomObjectRegistry,
        DeformerTreeCustomObjectRegistry deformerTreeCustomObjectRegistry) {

    /**
     * Validates that all UI capability services are non-null.
     *
     * @param mainToolbarRegistry main toolbar registry
     * @param paletteToolbarRegistry palette toolbar registry
     * @param paletteFilterRegistry palette filter registry
     * @param contextMenuRegistry context menu registry
     * @param uiHostCapabilityService UI host capability service
     * @param hostViewPanel host view panel
     * @param uiResourceService UI resource service
     * @param hostDialogAutomationService host dialog automation service
     * @param appearanceService appearance service
     * @param workspaceService workspace service
     * @param workspaceLayoutService workspace layout service
     * @param sceneTableService scene table service
     * @param recentFileService recent file service
     * @param screenshotCaptureService screenshot capture service
     * @param recentPreviewContributionService recent preview contribution service
     * @param recentPreviewCacheService recent preview cache service
     * @param actionCatalogService action catalog service
     * @param previewFrameService preview frame service
     * @param partsTreeCustomObjectRegistry parts tree custom object registry
     * @param deformerTreeCustomObjectRegistry deformer tree custom object registry
     */
    public UiCapabilityBundle {
        Objects.requireNonNull(mainToolbarRegistry, "mainToolbarRegistry");
        Objects.requireNonNull(paletteToolbarRegistry, "paletteToolbarRegistry");
        Objects.requireNonNull(paletteFilterRegistry, "paletteFilterRegistry");
        Objects.requireNonNull(contextMenuRegistry, "contextMenuRegistry");
        Objects.requireNonNull(uiHostCapabilityService, "uiHostCapabilityService");
        Objects.requireNonNull(hostViewPanel, "hostViewPanel");
        Objects.requireNonNull(uiResourceService, "uiResourceService");
        Objects.requireNonNull(hostDialogAutomationService, "hostDialogAutomationService");
        Objects.requireNonNull(appearanceService, "appearanceService");
        Objects.requireNonNull(workspaceService, "workspaceService");
        Objects.requireNonNull(workspaceLayoutService, "workspaceLayoutService");
        Objects.requireNonNull(sceneTableService, "sceneTableService");
        Objects.requireNonNull(recentFileService, "recentFileService");
        Objects.requireNonNull(screenshotCaptureService, "screenshotCaptureService");
        Objects.requireNonNull(recentPreviewContributionService, "recentPreviewContributionService");
        Objects.requireNonNull(recentPreviewCacheService, "recentPreviewCacheService");
        Objects.requireNonNull(actionCatalogService, "actionCatalogService");
        Objects.requireNonNull(previewFrameService, "previewFrameService");
        Objects.requireNonNull(partsTreeCustomObjectRegistry, "partsTreeCustomObjectRegistry");
        Objects.requireNonNull(deformerTreeCustomObjectRegistry, "deformerTreeCustomObjectRegistry");
    }

    /**
     * Returns the Cubism editor foreground state supplier for host session snapshot sources.
     *
     * @return foreground state supplier
     */
    public static java.util.function.BooleanSupplier editorForegroundSupplier() {
        return dev.turboism.adapter.cubism.workspace.EditorForegroundState::isForeground;
    }

    /**
     * Assembles UI, workspace, appearance, dialog, and toolbar services for a plugin context.
     *
     * @param hostAccess verified host adapter access, or {@code null} in safe mode
     * @param adapters runtime host adapters
     * @param dependencies plugin capability inputs
     * @param localization plugin localization service, or {@code null}
     * @param boundaryProxy shared SDK boundary service gateway
     * @param recentPreviewCacheRegistry shared recent-preview cache registry
     * @param sharedScreenshotEngine shared screenshot capture engine, or {@code null}
     * @param keybindingService shared keybinding service, or {@code null}
     * @param keybindingsOpener callback to open keybindings UI, or {@code null}
     * @param uiHostCapabilityFactory factory creating and attaching the UI host capability service
     * @return assembled UI capability bundle
     */
    public static UiCapabilityBundle create(
            final RuntimeHostAdapterAccess hostAccess,
            final RuntimeHostAdapters adapters,
            final CapabilityBundleInputs dependencies,
            final PluginLocalization localization,
            final BoundaryServiceGateway boundaryProxy,
            final RecentPreviewCacheRegistry recentPreviewCacheRegistry,
            final SharedScreenshotCaptureEngine sharedScreenshotEngine,
            final dev.turboism.internal.core.KeybindingService keybindingService,
            final java.util.function.BiPredicate<String, String> keybindingsOpener,
            final java.util.function.BiFunction<PermissionChecker, UiResourceService, UiHostCapabilityService>
                    uiHostCapabilityFactory) {
        final MainToolbarRegistry mainToolbar = dependencies.mainToolbar();
        final PaletteToolbarRegistry paletteToolbar = dependencies.paletteToolbar();
        final PaletteFilterRegistry paletteFilter = dependencies.paletteFilter();
        final ContextMenuRegistry contextMenu = dependencies.contextMenu();
        final UiResourceService uiResourceService = adapters.uiResources();

        bindContributionLocalization(mainToolbar, paletteToolbar, paletteFilter, localization);

        final SceneTableService sceneTableService =
                hostAccess == null ? SceneTableService.unavailable() : hostAccess.sceneTable();

        final AppearanceService appearanceService;
        if (hostAccess == null) {
            appearanceService = AppearanceService.unavailable();
        } else {
            final String pluginId = dependencies.descriptor().id();
            final long pluginGeneration = 0L;
            final RuntimeAppearanceService appearance = new RuntimeAppearanceService(
                    pluginId,
                    pluginGeneration,
                    PermissionChecker.from(new CubismPermissionGate(
                            pluginId,
                            dependencies.permissions(),
                            dependencies.cubismAuditSink(),
                            dependencies.clock())),
                    hostAccess.appearanceCoordinator());
            appearanceService = appearance;
            dependencies
                    .disposableScope()
                    .register(() -> hostAccess.appearanceCoordinator().restore(pluginId, pluginGeneration));
        }

        final PermissionChecker uiPermissionChecker = PermissionChecker.from(new CubismPermissionGate(
                dependencies.descriptor().id(),
                dependencies.permissions(),
                dependencies.cubismAuditSink(),
                dependencies.clock()));

        final RecentFileService recentFileService = hostAccess == null
                ? RecentFileService.unavailable()
                : new RuntimeRecentFileService(adapters.recentFiles(), uiPermissionChecker);
        final ScreenshotCaptureService screenshotCaptureService;
        if (hostAccess == null) {
            screenshotCaptureService = ScreenshotCaptureService.unavailable();
        } else if (sharedScreenshotEngine != null) {
            screenshotCaptureService = new RuntimeScreenshotCaptureService(sharedScreenshotEngine, uiPermissionChecker);
        } else {
            final RuntimeScreenshotCaptureService standaloneScreenshots = new RuntimeScreenshotCaptureService(
                    adapters.screenshots(),
                    uiPermissionChecker,
                    hostAccess::modelAccess,
                    () -> adapters.recentFiles().available()
                            ? adapters.recentFiles().current()
                            : null);
            dependencies.disposableScope().register(standaloneScreenshots);
            screenshotCaptureService = standaloneScreenshots;
        }
        final RecentPreviewContributionService recentPreviewContributionService = hostAccess == null
                ? RecentPreviewContributionService.unavailable()
                : new RuntimeRecentPreviewContributionService(adapters.recentPreviews(), uiPermissionChecker);
        final RecentPreviewCacheService recentPreviewCacheService = hostAccess == null
                ? RecentPreviewCacheService.unavailable()
                : new RuntimeRecentPreviewCacheService(
                        dependencies.descriptor().id(), recentPreviewCacheRegistry, uiPermissionChecker);
        final HostDialogAutomationService hostDialogAutomationService =
                new RuntimeHostDialogAutomationService(uiPermissionChecker);
        final HostViewPanel hostViewPanel = hostAccess == null
                ? HostViewPanel.unavailable()
                : new PluginScopedHostViewPanel(
                        hostAccess.hostViewPanels(),
                        uiPermissionChecker,
                        dependencies.disposableScope(),
                        (actionId, event) -> hostAccess
                                .editorUiActionRouter()
                                .invoke(dependencies.descriptor().id(), actionId, event));
        // Declaring cubism.preview.capture is the admission condition: the capability row exists in
        // CapabilityAdmission, the permission is enforced per call by the service, and a plugin that
        // declares neither never resolves a preview surface.
        final PluginEventOwnerKey previewPluginEventOwner =
                dependencies.eventBus() instanceof PluginEventBus pluginEventBus
                        ? pluginEventBus.owner()
                        : dependencies
                                .eventBroker()
                                .pluginOwner(dependencies.descriptor().id());
        final RuntimePreviewFrameService previewFrameService =
                hostAccess == null || !RuntimePreviewFrameService.declaredBy(dependencies.descriptor())
                        ? null
                        : new RuntimePreviewFrameService(
                                hostAccess.previewSurfaces(),
                                uiPermissionChecker,
                                dependencies.disposableScope(),
                                previewPluginEventOwner);
        if (previewFrameService != null) {
            dependencies.disposableScope().register(previewFrameService::close);
        }
        final PreviewFrameService previewFrameServiceView =
                previewFrameService == null ? PreviewFrameService.unavailable() : previewFrameService;

        final WorkspaceService rawWorkspace = hostAccess == null
                ? WorkspaceService.unavailable()
                : new RuntimeWorkspaceService(uiPermissionChecker, hostAccess.workspaceCoordinator());
        final WorkspaceService workspaceService = boundaryProxy.wrap(rawWorkspace, WorkspaceService.class);
        if (rawWorkspace instanceof RuntimeWorkspaceService runtimeWorkspace) {
            dependencies.disposableScope().register(runtimeWorkspace);
        }

        final WorkspaceLayoutCoordinator layoutCoordinator =
                hostAccess == null ? null : hostAccess.workspaceLayoutCoordinator();
        final WorkspaceLayoutService workspaceLayoutService = hostAccess == null || layoutCoordinator == null
                ? WorkspaceLayoutService.unavailable()
                : new RuntimeWorkspaceLayoutService(uiPermissionChecker, layoutCoordinator);
        if (layoutCoordinator != null) {
            dependencies.disposableScope().register((RuntimeWorkspaceLayoutService) workspaceLayoutService);
        }

        final UiHostCapabilityService uiHostCapabilityService =
                uiHostCapabilityFactory.apply(uiPermissionChecker, uiResourceService);

        if (hostAccess != null) {
            UiContributionContextBinder.bind(
                    dependencies.menus(),
                    mainToolbar,
                    paletteToolbar,
                    paletteFilter,
                    contextMenu,
                    hostAccess.editorUiContributions());
            dependencies
                    .disposableScope()
                    .register(hostAccess
                            .editorUiActionRouter()
                            .register(dependencies.descriptor().id(), dependencies.actions()));
        }

        final PluginEventOwnerKey shortcutEventOwner =
                dependencies.eventBus() instanceof PluginEventBus pluginEventBus ? pluginEventBus.owner() : null;
        final ActionCatalogService actionCatalogService = hostAccess == null
                ? ActionCatalogService.unavailable()
                : new RuntimeActionCatalogService(
                        dependencies.descriptor().id(),
                        hostAccess.editorUiActionRouter(),
                        new CubismPermissionGate(
                                dependencies.descriptor().id(),
                                dependencies.permissions(),
                                dependencies.cubismAuditSink(),
                                dependencies.clock()),
                        dependencies.logger(),
                        keybindingService,
                        keybindingsOpener,
                        dependencies.disposableScope(),
                        shortcutEventOwner);

        final PartsTreeCustomObjectRegistry partsTreeCustomObjectRegistry = hostAccess == null
                ? PartsTreeCustomObjectRegistry.unavailable()
                : new dev.turboism.ui.partstree.RuntimePartsTreeCustomObjectRegistry(
                        dependencies.descriptor().id(),
                        uiPermissionChecker,
                        hostAccess.partsTreeCustomObjects(),
                        dependencies.disposableScope());

        final DeformerTreeCustomObjectRegistry deformerTreeCustomObjectRegistry = hostAccess == null
                ? DeformerTreeCustomObjectRegistry.unavailable()
                : new dev.turboism.ui.deformertree.RuntimeDeformerTreeCustomObjectRegistry(
                        dependencies.descriptor().id(),
                        uiPermissionChecker,
                        hostAccess.deformerTreeCustomObjects(),
                        dependencies.disposableScope());

        return new UiCapabilityBundle(
                mainToolbar,
                paletteToolbar,
                paletteFilter,
                contextMenu,
                uiHostCapabilityService,
                hostViewPanel,
                uiResourceService,
                hostDialogAutomationService,
                appearanceService,
                workspaceService,
                workspaceLayoutService,
                sceneTableService,
                recentFileService,
                screenshotCaptureService,
                recentPreviewContributionService,
                recentPreviewCacheService,
                actionCatalogService,
                previewFrameServiceView,
                partsTreeCustomObjectRegistry,
                deformerTreeCustomObjectRegistry);
    }

    private static void bindContributionLocalization(
            final MainToolbarRegistry mainToolbar,
            final PaletteToolbarRegistry paletteToolbar,
            final PaletteFilterRegistry paletteFilter,
            final PluginLocalization localization) {
        if (mainToolbar instanceof RuntimeMainToolbarRegistry runtimeMainToolbar) {
            if (localization == null) {
                runtimeMainToolbar.lockWithoutLocalization();
            } else {
                runtimeMainToolbar.bindLocalization(localization);
            }
        }
        if (paletteToolbar instanceof RuntimePaletteToolbarRegistry runtimePaletteToolbar) {
            if (localization == null) {
                runtimePaletteToolbar.lockWithoutLocalization();
            } else {
                runtimePaletteToolbar.bindLocalization(localization);
            }
        }
        if (paletteFilter instanceof RuntimePaletteFilterRegistry runtimePaletteFilter) {
            if (localization == null) {
                runtimePaletteFilter.lockWithoutLocalization();
            } else {
                runtimePaletteFilter.bindLocalization(localization);
            }
        }
    }

    /**
     * Registers all services provided by this bundle into the given service directory registrar.
     *
     * @param directory service directory registrar
     */
    public void registerServices(final ServiceDirectoryRegistrar directory) {
        directory.install(PluginService.MAIN_TOOLBAR, () -> mainToolbarRegistry, MainToolbarRegistry::unavailable);
        directory.install(
                PluginService.PALETTE_TOOLBAR, () -> paletteToolbarRegistry, PaletteToolbarRegistry::unavailable);
        directory.install(
                PluginService.PALETTE_FILTER, () -> paletteFilterRegistry, PaletteFilterRegistry::unavailable);
        directory.install(PluginService.CONTEXT_MENU, () -> contextMenuRegistry, ContextMenuRegistry::unavailable);
        directory.install(PluginService.SCENE_TABLE, () -> sceneTableService, SceneTableService::unavailable);
        directory.installWhenPresent(PluginService.UI_HOST, () -> uiHostCapabilityService);
        directory.install(PluginService.UI_RESOURCES, () -> uiResourceService, UiResourceService::unavailable);
        directory.installWhenPresent(PluginService.HOST_DIALOGS, () -> hostDialogAutomationService);
        directory.install(PluginService.HOST_VIEW_PANEL, () -> hostViewPanel, HostViewPanel::unavailable);
        directory.install(PluginService.APPEARANCE, () -> appearanceService, AppearanceService::unavailable);
        directory.install(PluginService.WORKSPACE, () -> workspaceService, WorkspaceService::unavailable);
        directory.install(
                PluginService.WORKSPACE_LAYOUT, () -> workspaceLayoutService, WorkspaceLayoutService::unavailable);
        directory.install(PluginService.ACTION_CATALOG, () -> actionCatalogService, ActionCatalogService::unavailable);
        directory.install(PluginService.RECENT_FILES, () -> recentFileService, RecentFileService::unavailable);
        directory.install(
                PluginService.SCREENSHOTS, () -> screenshotCaptureService, ScreenshotCaptureService::unavailable);
        directory.install(
                PluginService.RECENT_PREVIEWS,
                () -> recentPreviewContributionService,
                RecentPreviewContributionService::unavailable);
        directory.install(
                PluginService.RECENT_PREVIEW_CACHE,
                () -> recentPreviewCacheService,
                RecentPreviewCacheService::unavailable);
        directory.install(PluginService.PREVIEW_FRAMES, () -> previewFrameService, PreviewFrameService::unavailable);
        directory.install(
                PluginService.PARTS_TREE_CUSTOM_OBJECTS,
                () -> partsTreeCustomObjectRegistry,
                PartsTreeCustomObjectRegistry::unavailable);
        directory.install(
                PluginService.DEFORMER_TREE_CUSTOM_OBJECTS,
                () -> deformerTreeCustomObjectRegistry,
                DeformerTreeCustomObjectRegistry::unavailable);
    }
}
