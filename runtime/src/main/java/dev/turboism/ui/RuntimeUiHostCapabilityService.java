package dev.turboism.ui;

import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.BoundingBoxOverlayButton;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CardWindowRequest;
import dev.turboism.sdk.ui.ChoiceDialogRequest;
import dev.turboism.sdk.ui.CollapsibleSectionContribution;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.ProgressDialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.UiThemeTokens;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import dev.turboism.sdk.ui.ViewportSnapshot;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextSourceSnapshot;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.contribution.EditorUiContributionIdentity;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import dev.turboism.ui.overlay.CanvasOverlayEntry;
import dev.turboism.ui.panel.PanelCollapsibleContentCoordinator;
import dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator;
import dev.turboism.ui.surface.BoundedKeyedStore;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runtime implementation of SDK UI host services.
 *
 * <p>The service stores SDK descriptors only. It performs permission checks,
 * registers every contribution handle in the plugin DisposableScope, and keeps
 * real host UI placement/adaptation as a later adapter/UI bridge concern.</p>
 */
public final class RuntimeUiHostCapabilityService implements UiHostCapabilityService {

    /** Ui context source read. */
    public static final String UI_CONTEXT_SOURCE_READ = PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ;
    /** Ui overlay contribute. */
    public static final String UI_OVERLAY_CONTRIBUTE = PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE;
    /** Ui viewport read. */
    public static final String UI_VIEWPORT_READ = PermissionIds.TURBOISM_UI_VIEWPORT_READ;
    /** Ui dialog contribute. */
    public static final String UI_DIALOG_CONTRIBUTE = PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE;
    /** Ui panel contribute. */
    public static final String UI_PANEL_CONTRIBUTE = PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE;
    /** Ui settings contribute. */
    public static final String UI_SETTINGS_CONTRIBUTE = PermissionIds.TURBOISM_UI_SETTINGS_CONTRIBUTE;
    /** Ui file chooser request. */
    public static final String UI_FILE_CHOOSER_REQUEST = PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST;
    /** Ui status notify. */
    public static final String UI_STATUS_NOTIFY = PermissionIds.TURBOISM_UI_STATUS_NOTIFY;
    /** Ui canvas hint. */
    public static final String UI_CANVAS_HINT = PermissionIds.TURBOISM_UI_CANVAS_HINT;
    /** Ui context menu contribute. */
    public static final String UI_CONTEXT_MENU_CONTRIBUTE = PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE;
    /** Ui toolbar main contribute. */
    public static final String UI_TOOLBAR_MAIN_CONTRIBUTE = PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE;
    /** Ui toolbar palette contribute. */
    public static final String UI_TOOLBAR_PALETTE_CONTRIBUTE = PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE;

    private dev.turboism.sdk.ui.resource.UiResourceService uiResources =
            dev.turboism.sdk.ui.resource.UiResourceService.unavailable();

    /**
     * Binds the host-owned native resource view before publishing this service.
     *
     * @param resources the resources
     * @return the updated instance with ui resources
     */
    public RuntimeUiHostCapabilityService withUiResources(
            final dev.turboism.sdk.ui.resource.UiResourceService resources) {
        this.uiResources = Objects.requireNonNull(resources, "resources");
        return this;
    }

    private final PermissionChecker permissionChecker;
    private final String pluginId;
    private final UiHostStateSource stateSource;
    private final DisposableScope disposableScope;
    private static final String UI_HOST_READINESS_TABLE = "ui-host-readiness";
    private static final String OPENGL_VIEWPORT_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "openGlViewportClass");
    private static final String GL_WRAPPER_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "glWrapperClass");
    private static final String MENU_BAR_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "menuBarClass");
    private static final String MAIN_FRAME_CLASS =
            ReviewedResourceTable.baselineValue(UI_HOST_READINESS_TABLE, "mainFrameClass");
    private static final int MAX_TRANSIENT_ENTRIES = 64;
    private static final PluginLogger NOOP_LOGGER = new PluginLogger() {
        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {}

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {}
    };

    private final StatusToolbarAdapter statusToolbarAdapter;
    private final UiSurfaceAdapter uiSurfaceAdapter;
    private final PluginLocalization localization;
    private final PluginLogger logger;
    private final EditorUiContributionAuthority contributionAuthority;
    private final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator;
    private final CallbackDispatcher callbackDispatcher;
    private final dev.turboism.ui.settings.RuntimeSettingsRegistry settingsRegistry;
    private final CopyOnWriteArrayList<OverlayContribution> overlays = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<DialogRequest> dialogs = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<EmbeddedPanelContribution> panels = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<BoundingBoxOverlayButton> boundingBoxOverlayButtons =
            new CopyOnWriteArrayList<>();
    private final BoundedKeyedStore<String, TrackedNotification> notifications =
            new BoundedKeyedStore<>(MAX_TRANSIENT_ENTRIES);
    private final BoundedKeyedStore<String, TrackedCanvasHint> canvasHints =
            new BoundedKeyedStore<>(MAX_TRANSIENT_ENTRIES);
    private final CopyOnWriteArrayList<ContextMenuRegistry.ContextMenuContribution> contextMenus =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<MainToolbarRegistry.MainToolbarContribution> mainToolbars =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<VerticalToolbarContribution> verticalToolbars = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<HorizontalToolbarContribution> horizontalToolbars = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<PaletteToolbarRegistry.PaletteToolbarContribution> paletteToolbars =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<PaletteFilterRegistry.PaletteFilterContribution> paletteFilters =
            new CopyOnWriteArrayList<>();
    private final BoundedKeyedStore<String, SafeModeDiagnostic> statusToolbarDiagnostics =
            new BoundedKeyedStore<>(MAX_TRANSIENT_ENTRIES);

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     */
    public RuntimeUiHostCapabilityService(final PermissionChecker permissionChecker, final String pluginId) {
        this(permissionChecker, pluginId, UiHostStateSource.DEFAULT, new DisposableScope());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker, final String pluginId, final UiHostStateSource stateSource) {
        this(permissionChecker, pluginId, stateSource, new DisposableScope());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                StatusToolbarAdapter.safeMode(),
                UiSurfaceAdapter.safeMode());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                UiSurfaceAdapter.safeMode());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter) {
        this(permissionChecker, pluginId, stateSource, disposableScope, statusToolbarAdapter, uiSurfaceAdapter, null);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                new dev.turboism.ui.settings.SettingsContributionStore());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                settingsContributions,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()));
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     * @param logger the logger
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions,
            final PluginLogger logger) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                settingsContributions,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()),
                new RuntimeEmbeddedPanelActivationCoordinator(),
                CallbackDispatcher.direct(),
                logger);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param contributionAuthority the contribution authority
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final EditorUiContributionAuthority contributionAuthority) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                new dev.turboism.ui.settings.SettingsContributionStore(),
                contributionAuthority);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     * @param contributionAuthority the contribution authority
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions,
            final EditorUiContributionAuthority contributionAuthority) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                settingsContributions,
                contributionAuthority,
                new RuntimeEmbeddedPanelActivationCoordinator());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param contributionAuthority the contribution authority
     * @param panelActivationCoordinator the panel activation coordinator
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final EditorUiContributionAuthority contributionAuthority,
            final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                new dev.turboism.ui.settings.SettingsContributionStore(),
                contributionAuthority,
                panelActivationCoordinator);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     * @param contributionAuthority the contribution authority
     * @param panelActivationCoordinator the panel activation coordinator
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions,
            final EditorUiContributionAuthority contributionAuthority,
            final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                settingsContributions,
                contributionAuthority,
                panelActivationCoordinator,
                CallbackDispatcher.direct());
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param contributionAuthority the contribution authority
     * @param panelActivationCoordinator the panel activation coordinator
     * @param callbackDispatcher the callback dispatcher
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final EditorUiContributionAuthority contributionAuthority,
            final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator,
            final CallbackDispatcher callbackDispatcher) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                new dev.turboism.ui.settings.SettingsContributionStore(),
                contributionAuthority,
                panelActivationCoordinator,
                callbackDispatcher);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     * @param contributionAuthority the contribution authority
     * @param panelActivationCoordinator the panel activation coordinator
     * @param callbackDispatcher the callback dispatcher
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions,
            final EditorUiContributionAuthority contributionAuthority,
            final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator,
            final CallbackDispatcher callbackDispatcher) {
        this(
                permissionChecker,
                pluginId,
                stateSource,
                disposableScope,
                statusToolbarAdapter,
                uiSurfaceAdapter,
                localization,
                settingsContributions,
                contributionAuthority,
                panelActivationCoordinator,
                callbackDispatcher,
                NOOP_LOGGER);
    }

    /**
     * Creates a new {@code RuntimeUiHostCapabilityService} instance.
     *
     * @param permissionChecker the permission checker
     * @param pluginId the plugin id
     * @param stateSource the state source
     * @param disposableScope the disposable scope
     * @param statusToolbarAdapter the status toolbar adapter
     * @param uiSurfaceAdapter the ui surface adapter
     * @param localization the localization
     * @param settingsContributions the settings contributions
     * @param contributionAuthority the contribution authority
     * @param panelActivationCoordinator the panel activation coordinator
     * @param callbackDispatcher the callback dispatcher
     * @param logger the logger
     */
    public RuntimeUiHostCapabilityService(
            final PermissionChecker permissionChecker,
            final String pluginId,
            final UiHostStateSource stateSource,
            final DisposableScope disposableScope,
            final StatusToolbarAdapter statusToolbarAdapter,
            final UiSurfaceAdapter uiSurfaceAdapter,
            final PluginLocalization localization,
            final dev.turboism.ui.settings.SettingsContributionStore settingsContributions,
            final EditorUiContributionAuthority contributionAuthority,
            final RuntimeEmbeddedPanelActivationCoordinator panelActivationCoordinator,
            final CallbackDispatcher callbackDispatcher,
            final PluginLogger logger) {
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.stateSource = Objects.requireNonNull(stateSource, "stateSource");
        this.disposableScope = Objects.requireNonNull(disposableScope, "disposableScope");
        this.statusToolbarAdapter = Objects.requireNonNull(statusToolbarAdapter, "statusToolbarAdapter");
        this.uiSurfaceAdapter = Objects.requireNonNull(uiSurfaceAdapter, "uiSurfaceAdapter");
        this.localization = localization;
        this.logger = Objects.requireNonNull(logger, "logger");
        this.settingsRegistry = new dev.turboism.ui.settings.RuntimeSettingsRegistry(
                Objects.requireNonNull(settingsContributions, "settingsContributions"),
                this.pluginId,
                this.permissionChecker,
                this.disposableScope);
        this.contributionAuthority = Objects.requireNonNull(contributionAuthority, "contributionAuthority");
        this.panelActivationCoordinator =
                Objects.requireNonNull(panelActivationCoordinator, "panelActivationCoordinator");
        this.callbackDispatcher = Objects.requireNonNull(callbackDispatcher, "callbackDispatcher");
    }

    @Override
    public ContextSourceSnapshot contextSource() {
        permissionChecker.check(UI_CONTEXT_SOURCE_READ, "ui.context-source.read");
        return stateSource.contextSource();
    }

    @Override
    public Registration contributeOverlay(final OverlayContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_OVERLAY_CONTRIBUTE, "ui.overlay.contribute");
        return authoritativeRegistration(
                EditorUiFamily.OVERLAY_STATUS, contribution.id(), contribution.priority(), contribution, overlays);
    }

    @Override
    public CanvasOverlayCapabilityStatus canvasOverlayCapabilities() {
        if (contributionAuthority.isProviderAdmitted(EditorUiFamily.OVERLAY_STATUS)) {
            return new CanvasOverlayCapabilityStatus(true, true);
        }
        return CanvasOverlayCapabilityStatus.UNAVAILABLE;
    }

    @Override
    public CanvasOverlaySurface openCanvasOverlay(final OverlayContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_OVERLAY_CONTRIBUTE, "ui.overlay.contribute");
        final CanvasOverlayCapabilityStatus capabilities = canvasOverlayCapabilities();
        if (!capabilities.isReady()) {
            throw new IllegalStateException(
                    "Host canvas overlay provider is unavailable on this Cubism Editor session");
        }
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(contribution);
        final Registration authorityRegistration = contributionAuthority.contribute(new EditorUiContribution<>(
                new EditorUiContributionIdentity(pluginId, EditorUiFamily.OVERLAY_STATUS, contribution.id()),
                contribution.priority(),
                entry));
        overlays.add(contribution);
        final AtomicBoolean closed = new AtomicBoolean();
        final Registration lifecycleRegistration = () -> {
            if (closed.compareAndSet(false, true)) {
                entry.clear();
                overlays.remove(contribution);
                authorityRegistration.close();
            }
        };
        try {
            disposableScope.register(lifecycleRegistration);
        } catch (RuntimeException failure) {
            lifecycleRegistration.close();
            throw failure;
        }
        return new CanvasOverlaySurface() {
            @Override
            public OverlayContribution contribution() {
                return contribution;
            }

            @Override
            public void setScene(final CanvasOverlayScene scene) {
                Objects.requireNonNull(scene, "scene");
                if (closed.get()) {
                    return;
                }
                entry.updateScene(scene);
            }

            @Override
            public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
                if (closed.get()) {
                    return () -> {};
                }
                entry.setPointerListener(listener);
                if (listener == null) {
                    return () -> {};
                }
                return () -> {
                    if (!closed.get() && entry.pointerListener() == listener) {
                        entry.setPointerListener(null);
                    }
                };
            }

            @Override
            public boolean isRenderReady() {
                return !closed.get() && canvasOverlayCapabilities().renderReady();
            }

            @Override
            public boolean isPointerDispatchReady() {
                return !closed.get() && canvasOverlayCapabilities().pointerDispatchReady();
            }

            @Override
            public void close() {
                lifecycleRegistration.close();
            }
        };
    }

    @Override
    public Registration contributeBoundingBoxOverlayButton(final BoundingBoxOverlayButton contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_OVERLAY_CONTRIBUTE, "ui.bounding-box-overlay-button.contribute");
        return authoritativeRegistration(
                EditorUiFamily.BOUNDING_BOX_OVERLAY_BUTTON,
                contribution.id(),
                contribution.order(),
                contribution.withOnClick(() -> callbackDispatcher.dispatch(contribution.id(), contribution.onClick())),
                boundingBoxOverlayButtons);
    }

    @Override
    public ViewportSnapshot viewport() {
        permissionChecker.check(UI_VIEWPORT_READ, "ui.viewport.read");
        return stateSource.viewport();
    }

    @Override
    public Registration openDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        final AdapterResult<Registration> adapterResult = uiSurfaceAdapter.openDialog(request);
        if (adapterResult.isAvailable()) {
            return enrollAdapterRegistration(adapterResult.value().orElseThrow());
        }
        adapterResult.diagnostic().ifPresent(this::recordDiagnostic);
        dialogs.add(request);
        return scopedRegistration(dialogs, request);
    }

    @Override
    public boolean confirmDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        final AdapterResult<Boolean> adapterResult = uiSurfaceAdapter.confirmDialog(request);
        if (adapterResult.isAvailable()) {
            return adapterResult.value().orElseThrow();
        }
        adapterResult.diagnostic().ifPresent(this::recordDiagnostic);
        return stateSource.confirmDialog(request);
    }

    @Override
    public Optional<String> choose(final ChoiceDialogRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.choose");
        return RuntimeChoiceDialogs.choose(request);
    }

    @Override
    public void openChoiceDialog(
            final ChoiceDialogRequest request, final dev.turboism.sdk.ui.ChoiceDialogResultListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.choose");
        RuntimeChoiceDialogs.openAsync(request, listener);
    }

    @Override
    public void openFormDialog(
            final dev.turboism.sdk.ui.FormDialogRequest request,
            final dev.turboism.sdk.ui.FormDialogResultListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        if (request.fields().stream().anyMatch(DeformerColorPanel::isColor)) {
            permissionChecker.check(PermissionIds.TURBOISM_UI_APPEARANCE_MODIFY, DeformerColorPanel.PREVIEW);
        }
        RuntimeFormDialogs.openAsync(request, listener, localization);
    }

    @Override
    public Registration openSelectionTableDialog(
            final dev.turboism.sdk.ui.SelectionTableDialogRequest request,
            final dev.turboism.sdk.ui.SelectionTableFooter footer,
            final dev.turboism.sdk.ui.SelectionTableDialogResultListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        dev.turboism.sdk.ui.SelectionTableFooter.requireValid(footer);
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        return enrollAdapterRegistration(RuntimeSelectionTableDialog.openAsync(
                request,
                footer,
                (accepted, ids) -> {
                    if (!disposableScope.isSealed())
                        callbackDispatcher.dispatch(request.id(), () -> {
                            if (!disposableScope.isSealed()) listener.onResult(accepted, ids);
                        });
                },
                uiResources));
    }

    @Override
    public Registration openSelectionTableDialog(
            final dev.turboism.sdk.ui.SelectionTableDialogRequest request,
            final dev.turboism.sdk.ui.SelectionTableDialogResultListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(listener, "listener");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        return enrollAdapterRegistration(RuntimeSelectionTableDialog.openAsync(
                request,
                (accepted, ids) -> {
                    if (!disposableScope.isSealed())
                        callbackDispatcher.dispatch(request.id(), () -> {
                            if (!disposableScope.isSealed()) listener.onResult(accepted, ids);
                        });
                },
                uiResources));
    }

    @Override
    public void openColorPicker(
            final String id,
            final String title,
            final String initialColorHex,
            final dev.turboism.sdk.ui.ColorPickerResultListener listener) {
        java.util.Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        java.util.Objects.requireNonNull(title, "title");
        if (title.isBlank()) throw new IllegalArgumentException("title must not be blank");
        java.util.Objects.requireNonNull(listener, "listener");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.color-picker");
        RuntimeColorPickerDialogs.openAsync(id, title, initialColorHex, listener);
    }

    @Override
    public ProgressDialogHandle openProgressDialog(final ProgressDialogRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        final ProgressDialogRequest scopedRequest = request.onCancel() == null
                ? request
                : request.withCancel(request.cancelLabel(), () -> {
                    if (!disposableScope.isSealed()) {
                        callbackDispatcher.dispatch(request.id(), () -> {
                            if (!disposableScope.isSealed()) {
                                request.onCancel().run();
                            }
                        });
                    }
                });
        final AdapterResult<ProgressDialogHandle> adapterResult = uiSurfaceAdapter.openProgressDialog(scopedRequest);
        final ProgressDialogHandle handle = adapterResult.isAvailable()
                ? adapterResult.value().orElseThrow()
                : RuntimeProgressDialog.open(scopedRequest);
        return enrollProgressDialogHandle(handle);
    }

    @Override
    public Registration openCardWindow(final CardWindowRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        final CardWindowRequest scopedRequest = request.onDismissed() == null
                ? request
                : request.withOnDismissed(() -> {
                    if (!disposableScope.isSealed()) {
                        callbackDispatcher.dispatch(request.id(), () -> {
                            if (!disposableScope.isSealed()) {
                                request.onDismissed().run();
                            }
                        });
                    }
                });
        final AdapterResult<Registration> adapterResult = uiSurfaceAdapter.openCardWindow(scopedRequest);
        final Registration registration = adapterResult.isAvailable()
                ? adapterResult.value().orElseThrow()
                : RuntimeCardWindow.open(scopedRequest);
        return enrollAdapterRegistration(registration);
    }

    @Override
    public UiHostColorMode currentColorMode() {
        return stateSource.currentColorMode();
    }

    @Override
    public UiThemeTokens themeTokens() {
        return themeTokens(currentColorMode());
    }

    @Override
    public UiThemeTokens themeTokens(final UiHostColorMode mode) {
        final UiHostColorMode effective = mode == null ? currentColorMode() : mode;
        return RuntimeThemeTokens.forMode(effective);
    }

    @Override
    public java.util.Locale hostLocale() {
        return stateSource.hostLocale();
    }

    @Override
    public void openDirectory(final dev.turboism.sdk.storage.StoragePath directory) {
        Objects.requireNonNull(directory, "directory");
        permissionChecker.check(UI_DIALOG_CONTRIBUTE, "ui.dialog.contribute");
        stateSource.openDirectory(directory);
    }

    @Override
    public Registration contributeSettings(final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
        return settingsRegistry.contribute(contribution);
    }

    @Override
    public Registration contributeEmbeddedPanel(final EmbeddedPanelContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_PANEL_CONTRIBUTE, "ui.panel.contribute");
        return authoritativeRegistration(
                EditorUiFamily.PANEL, contribution.id(), contribution.priority(), contribution, panels);
    }

    @Override
    public Registration contributeRecentProjectBoard(final EmbeddedPanelContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_PANEL_CONTRIBUTE, "ui.recent-project-board.contribute");
        final AdapterResult<Registration> result =
                uiSurfaceAdapter.contributeRecentProjectBoard(pluginId, contribution);
        if (result.isAvailable()) {
            return enrollAdapterRegistration(result.value().orElseThrow());
        }
        throw new UnsupportedOperationException("recent-project board is unavailable");
    }

    @Override
    public boolean createNewAnimationProject() {
        permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "ui.new-animation-project");
        final AdapterResult<Boolean> result = uiSurfaceAdapter.createNewAnimationProject();
        return result.isAvailable() && Boolean.TRUE.equals(result.value().orElse(false));
    }

    @Override
    public Registration contributeCollapsibleSection(final CollapsibleSectionContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_PANEL_CONTRIBUTE, "ui.panel.contribute");
        final Registration registration =
                PanelCollapsibleContentCoordinator.shared().register(this.pluginId, contribution);
        disposableScope.register(registration);
        return registration;
    }

    @Override
    public void activateEmbeddedPanel(final EmbeddedPanelId panelId) {
        panelActivationCoordinator.activate(pluginId, Objects.requireNonNull(panelId, "panelId"));
    }

    @Override
    public void activateEmbeddedPanelFloating(final EmbeddedPanelId panelId) {
        panelActivationCoordinator.activateFloating(pluginId, Objects.requireNonNull(panelId, "panelId"));
    }

    @Override
    public java.util.List<dev.turboism.sdk.ui.PaletteTabInfo> listPaletteTabs() {
        permissionChecker.check(UI_PANEL_CONTRIBUTE, "ui.palette-flyout.list");
        final AdapterResult<java.util.List<dev.turboism.sdk.ui.PaletteTabInfo>> result =
                uiSurfaceAdapter.listPaletteTabs();
        return result.isAvailable() ? result.value().orElse(java.util.List.of()) : java.util.List.of();
    }

    @Override
    public Registration openPaletteFlyout(final dev.turboism.sdk.ui.PaletteFlyoutRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_PANEL_CONTRIBUTE, "ui.palette-flyout.open");
        final AdapterResult<Registration> result = uiSurfaceAdapter.openPaletteFlyout(pluginId, request);
        if (result.isAvailable()) {
            return enrollAdapterRegistration(result.value().orElseThrow());
        }
        throw new UnsupportedOperationException("palette flyout is unavailable");
    }

    @Override
    public Optional<String> requestFile(final FileChooserRequest request) {
        Objects.requireNonNull(request, "request");
        permissionChecker.check(UI_FILE_CHOOSER_REQUEST, "ui.file-chooser.request");
        final AdapterResult<Optional<String>> adapterResult = uiSurfaceAdapter.requestFile(request);
        if (adapterResult.isAvailable()) {
            return adapterResult.value().orElseThrow().map(RuntimeUiHostCapabilityService::validateRelativePath);
        }
        adapterResult.diagnostic().ifPresent(this::recordDiagnostic);
        return stateSource.chooseFile(request).map(RuntimeUiHostCapabilityService::validateRelativePath);
    }

    @Override
    public Registration notifyStatus(final StatusNotification notification) {
        Objects.requireNonNull(notification, "notification");
        permissionChecker.check(UI_STATUS_NOTIFY, "ui.status.notify");
        logStatus(notification);
        final AdapterResult<Registration> adapterResult =
                statusToolbarAdapter.notifyStatus(scopedForAdapter(notification));
        if (adapterResult.isAvailable()) {
            return enrollAdapterRegistration(adapterResult.value().orElseThrow());
        }
        adapterResult.diagnostic().ifPresent(this::recordDiagnostic);
        return trackNotification(notification);
    }

    /**
     * Shows a native canvas hint and returns its lifecycle handle.
     *
     * <p>The handle re-issues the same keyed hint on
     * {@link CanvasHintHandle#renew()} and clears it on close. Disposal is enrolled
     * with the plugin scope once, so renewing cannot grow that scope.</p>
     *
     * @param notification validated native canvas-hint request
     * @return the live hint handle
     */
    @Override
    public CanvasHintHandle notifyCanvasHint(final CanvasHintNotification notification) {
        Objects.requireNonNull(notification, "notification");
        permissionChecker.check(UI_CANVAS_HINT, "ui.canvas.hint");
        logCanvasHint(notification);
        return new CanvasHintHandleImpl(notification);
    }

    @Override
    public Registration contributeContextMenu(final ContextMenuRegistry.ContextMenuContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_CONTEXT_MENU_CONTRIBUTE, "ui.context-menu.contribute");
        return authoritativeRegistration(
                EditorUiFamily.CONTEXT_MENU, contribution.id(), contribution.priority(), contribution, contextMenus);
    }

    @Override
    public Registration contributeMainToolbar(final MainToolbarRegistry.MainToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_TOOLBAR_MAIN_CONTRIBUTE, "ui.main-toolbar.contribute");
        final MainToolbarRegistry.MainToolbarContribution resolved = resolveMainToolbarLabel(contribution);
        return authoritativeRegistration(
                EditorUiFamily.MAIN_TOOLBAR, resolved.contributionId(), resolved.order(), resolved, mainToolbars);
    }

    @Override
    public Registration contributeHorizontalToolbar(final HorizontalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_TOOLBAR_MAIN_CONTRIBUTE, "ui.horizontal-toolbar.contribute");
        return authoritativeRegistration(
                EditorUiFamily.HORIZONTAL_TOOLBAR, contribution.contributionId(), 0, contribution, horizontalToolbars);
    }

    @Override
    public Registration contributeVerticalToolbar(final VerticalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_TOOLBAR_MAIN_CONTRIBUTE, "ui.vertical-toolbar.contribute");
        return authoritativeRegistration(
                EditorUiFamily.VERTICAL_TOOLBAR, contribution.contributionId(), 0, contribution, verticalToolbars);
    }

    @Override
    public Registration contributePaletteToolbar(final PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_TOOLBAR_PALETTE_CONTRIBUTE, "ui.palette-toolbar.contribute");
        final PaletteToolbarRegistry.PaletteToolbarContribution resolved = resolvePaletteToolbarLabel(contribution);
        return authoritativeRegistration(
                EditorUiFamily.PALETTE_TOOLBAR, resolved.contributionId(), resolved.order(), resolved, paletteToolbars);
    }

    @Override
    public Registration contributePaletteFilter(final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        permissionChecker.check(UI_TOOLBAR_PALETTE_CONTRIBUTE, "ui.palette-filter.contribute");
        final PaletteFilterRegistry.PaletteFilterContribution resolved = resolvePaletteFilterPlaceholder(contribution);
        return authoritativeRegistration(
                EditorUiFamily.PALETTE_FILTER, resolved.contributionId(), resolved.order(), resolved, paletteFilters);
    }

    @Override
    public Registration onUiHostReady(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicBoolean awtNotifyQueued = new AtomicBoolean();
        final Runnable notifyReady = () -> {
            if (closed.get() || disposableScope.isSealed()) {
                return;
            }
            callbackDispatcher.dispatch("ui.host.ready", () -> {
                if (!closed.get() && !disposableScope.isSealed()) {
                    listener.run();
                }
            });
        };
        final AWTEventListener awtListener;
        if (!GraphicsEnvironment.isHeadless()) {
            awtListener = event -> {
                if (closed.get() || disposableScope.isSealed()) {
                    return;
                }
                if (isHostReadinessSurfaceEvent(event) && awtNotifyQueued.compareAndSet(false, true)) {
                    EventQueue.invokeLater(() -> {
                        awtNotifyQueued.set(false);
                        notifyReady.run();
                    });
                }
            };
            Toolkit.getDefaultToolkit()
                    .addAWTEventListener(awtListener, AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
        } else {
            awtListener = null;
        }
        final Registration lifecycleRegistration;
        boolean subscribed = false;
        try {
            lifecycleRegistration = contributionAuthority.subscribeHostLifecycle(snapshot -> {
                if (snapshot.isReady(EditorUiFamily.PANEL) && snapshot.isReady(EditorUiFamily.MENU)) {
                    notifyReady.run();
                }
            });
            subscribed = true;
        } finally {
            if (!subscribed && awtListener != null) {
                Toolkit.getDefaultToolkit().removeAWTEventListener(awtListener);
            }
        }
        final Registration registration = () -> {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            if (awtListener != null) {
                Toolkit.getDefaultToolkit().removeAWTEventListener(awtListener);
            }
            lifecycleRegistration.close();
        };
        disposableScope.register(registration);
        return registration;
    }

    private static boolean isHostReadinessSurfaceEvent(final AWTEvent event) {
        if (event instanceof ContainerEvent containerEvent
                && containerEvent.getID() == ContainerEvent.COMPONENT_ADDED) {
            final Component child = containerEvent.getChild();
            return isReadinessComponent(child);
        }
        if (event instanceof WindowEvent windowEvent && windowEvent.getID() == WindowEvent.WINDOW_OPENED) {
            return isReadinessComponent(windowEvent.getWindow());
        }
        return false;
    }

    private static boolean isReadinessComponent(final Component component) {
        if (component == null) {
            return false;
        }
        for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass()) {
            final String name = type.getName();
            if (OPENGL_VIEWPORT_CLASS.equals(name)
                    || GL_WRAPPER_CLASS.equals(name)
                    || MENU_BAR_CLASS.equals(name)
                    || MAIN_FRAME_CLASS.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adapter-backed host registrations are auto-enrolled in the plugin scope.
     * Plugins may also enroll the returned handle (for SDK stub hosts that do not auto-scope).
     * Wrap the host registration so dual enrollment cannot double-close the real host handle.
     */
    private Registration enrollAdapterRegistration(final Registration hostRegistration) {
        final Registration idempotent = IdempotentRegistration.of(hostRegistration);
        try {
            return disposableScope.register(idempotent);
        } catch (RuntimeException failure) {
            idempotent.close();
            throw failure;
        }
    }

    private ProgressDialogHandle enrollProgressDialogHandle(final ProgressDialogHandle delegate) {
        final ScopedProgressDialogHandle scoped = new ScopedProgressDialogHandle(delegate);
        try {
            disposableScope.register(scoped);
        } catch (RuntimeException failure) {
            scoped.close();
            throw failure;
        }
        return scoped;
    }

    private static final class ScopedProgressDialogHandle implements ProgressDialogHandle {

        private final ProgressDialogHandle delegate;
        private final java.util.concurrent.atomic.AtomicBoolean closed =
                new java.util.concurrent.atomic.AtomicBoolean();

        private ScopedProgressDialogHandle(final ProgressDialogHandle delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public void setMessage(final String message) {
            Objects.requireNonNull(message, "message");
            if (closed.get()) {
                return;
            }
            delegate.setMessage(message);
        }

        @Override
        public void setProgress(final int value, final int maximum) {
            if (maximum <= 0 || value < 0 || value > maximum) {
                throw new IllegalArgumentException("progress must be between zero and a positive maximum");
            }
            if (closed.get()) {
                return;
            }
            delegate.setProgress(value, maximum);
        }

        @Override
        public void setIndeterminate() {
            if (closed.get()) {
                return;
            }
            delegate.setIndeterminate();
        }

        @Override
        public void focus() {
            if (closed.get()) {
                return;
            }
            delegate.focus();
        }

        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                delegate.close();
            }
        }
    }

    /**
     * @return the id of the plugin this service instance is scoped to; every contribution it records
     *         is attributed to and disposed with that plugin
     */
    public String pluginId() {
        return pluginId;
    }

    /**
     * @return the overlay descriptors currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<OverlayContribution> overlays() {
        return List.copyOf(overlays);
    }

    /**
     * @return the dialog requests raised currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<DialogRequest> dialogs() {
        return List.copyOf(dialogs);
    }

    /**
     * @return the embedded panel descriptors currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<EmbeddedPanelContribution> panels() {
        return List.copyOf(panels);
    }

    /**
     * @return the status notifications still tracked for this plugin, as a snapshot taken at call
     *         time with the internal tracking wrapper stripped; dismissed notifications are absent
     */
    public List<StatusNotification> notifications() {
        return notifications.snapshot().stream()
                .map(TrackedNotification::notification)
                .toList();
    }

    /**
     * @return the canvas hints still tracked for this plugin, as a snapshot taken at call time;
     *         dismissed hints are absent
     */
    public List<CanvasHintNotification> canvasHints() {
        return canvasHints.snapshot().stream()
                .map(TrackedCanvasHint::notification)
                .toList();
    }

    /**
     * @return the context-menu contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<ContextMenuRegistry.ContextMenuContribution> contextMenus() {
        return List.copyOf(contextMenus);
    }

    /**
     * @return the main-toolbar contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<MainToolbarRegistry.MainToolbarContribution> mainToolbars() {
        return List.copyOf(mainToolbars);
    }

    /**
     * @return the vertical-toolbar contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<VerticalToolbarContribution> verticalToolbars() {
        return List.copyOf(verticalToolbars);
    }

    /**
     * @return the horizontal-toolbar contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<HorizontalToolbarContribution> horizontalToolbars() {
        return List.copyOf(horizontalToolbars);
    }

    /**
     * @return the palette-toolbar contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<PaletteToolbarRegistry.PaletteToolbarContribution> paletteToolbars() {
        return List.copyOf(paletteToolbars);
    }

    /**
     * @return the palette-filter contributions currently registered by this plugin, as an immutable copy taken at call time; later
     *         registrations are not reflected in the returned list
     */
    public List<PaletteFilterRegistry.PaletteFilterContribution> paletteFilters() {
        return List.copyOf(paletteFilters);
    }

    /**
     * Safe-mode diagnostics accumulated while placing this plugin's UI contributions.
     *
     * <p>A non-empty result means some contribution could not reach the real host and was recorded
     * as a descriptor only; the registration itself still succeeded.
     *
     * @return a snapshot of the diagnostics across all UI adapter families
     */
    public List<SafeModeDiagnostic> uiDiagnostics() {
        return statusToolbarDiagnostics.snapshot();
    }

    /**
     * Scopes the adapter-visible notification ID with the plugin ID using length-prefix
     * encoding, so two plugins cannot collide on the host even when their local IDs
     * share prefixes or contain separators. Message and severity are unchanged.
     */
    private void logStatus(final StatusNotification notification) {
        final String message = "Status: " + notification.message();
        if (notification.presentation() == StatusNotification.Presentation.COMPACT_METRIC) {
            logger.debug(message);
            return;
        }
        switch (notification.severity()) {
            case "WARNING" -> logger.warn(message);
            case "ERROR" -> logger.error(message);
            default -> logger.info(message);
        }
    }

    private void logCanvasHint(final CanvasHintNotification notification) {
        logger.info("Canvas hint: " + notification.message());
    }

    private StatusNotification scopedForAdapter(final StatusNotification notification) {
        final String scopedId = pluginId.length() + ":" + pluginId + ":" + notification.id();
        return new StatusNotification(
                scopedId, notification.severity(), notification.message(), notification.presentation());
    }

    /**
     * Rewrites the hint key with the plugin scope. The click action and the position
     * override are carried through unchanged: the click action is what routes the hint
     * to the host's clickable entry point, and both are host-facing plugin intent rather
     * than anything the scope identifies.
     */
    private CanvasHintNotification scopedForAdapter(final CanvasHintNotification notification) {
        final String scopedId = pluginId.length() + ":" + pluginId + ":" + notification.id();
        return new CanvasHintNotification(
                scopedId,
                notification.message(),
                notification.durationSeconds(),
                notification.onClick(),
                notification.position());
    }

    private Registration trackNotification(final StatusNotification notification) {
        final TrackedNotification tracked = new TrackedNotification(notification);
        notifications.put(notification.id(), tracked);
        final Registration registration = () -> notifications.removeIfSame(notification.id(), tracked);
        try {
            return disposableScope.register(registration);
        } catch (RuntimeException failure) {
            registration.close();
            throw failure;
        }
    }

    private Registration trackCanvasHint(final CanvasHintNotification notification) {
        final TrackedCanvasHint tracked = new TrackedCanvasHint(notification);
        canvasHints.put(notification.id(), tracked);
        return () -> canvasHints.removeIfSame(notification.id(), tracked);
    }

    /**
     * Live canvas hint. The handle owns the newest native registration for its keyed
     * hint and re-issues that hint on {@link CanvasHintHandle#renew()}, which is the
     * native way to extend a hint's deadline without creating a second hint.
     *
     * <p>Disposal is enrolled once, not once per renew, so a long-running condition
     * watch cannot grow the plugin's disposal scope.</p>
     */
    private final class CanvasHintHandleImpl implements CanvasHintHandle {

        private final CanvasHintNotification scopedNotification;
        private final Object stateLock = new Object();
        private Registration current;
        private boolean closed;

        private CanvasHintHandleImpl(final CanvasHintNotification notification) {
            this.scopedNotification = scopedForAdapter(notification);
            this.current = show();
            try {
                disposableScope.register(this::close);
            } catch (RuntimeException failure) {
                close();
                throw failure;
            }
        }

        private Registration show() {
            final AdapterResult<Registration> adapterResult = statusToolbarAdapter.notifyCanvasHint(scopedNotification);
            if (adapterResult.isAvailable()) {
                return adapterResult.value().orElseThrow();
            }
            adapterResult.diagnostic().ifPresent(RuntimeUiHostCapabilityService.this::recordDiagnostic);
            return trackCanvasHint(scopedNotification);
        }

        @Override
        public void renew() {
            synchronized (stateLock) {
                if (closed) {
                    return;
                }
                // The host replaces the hint under the same key; the previous registration
                // for that key is stale by construction and must not be closed here.
                current = show();
            }
        }

        @Override
        public void close() {
            final Registration toClose;
            synchronized (stateLock) {
                if (closed) {
                    return;
                }
                closed = true;
                toClose = current;
                current = null;
            }
            if (toClose != null) {
                toClose.close();
            }
        }
    }

    private void recordDiagnostic(final SafeModeDiagnostic diagnostic) {
        statusToolbarDiagnostics.put(
                pluginId + "|" + diagnostic.code().name() + "|" + diagnostic.capability(), diagnostic);
    }

    private <T> Registration authoritativeRegistration(
            final EditorUiFamily family,
            final String contributionId,
            final int order,
            final T value,
            final CopyOnWriteArrayList<T> target) {
        final Registration authorityRegistration = contributionAuthority.contribute(new EditorUiContribution<>(
                new EditorUiContributionIdentity(pluginId, family, contributionId), order, value));
        target.add(value);
        Registration registration = new Registration() {
            private boolean closed;

            @Override
            public void close() {
                if (closed) {
                    return;
                }
                closed = true;
                target.remove(value);
                // The authority registration must always be released: it is idempotent and
                // skips contributions a newer same-identity registration already owns.
                authorityRegistration.close();
            }
        };
        try {
            disposableScope.register(registration);
        } catch (RuntimeException failure) {
            // Enrollment is what hands the registration to the plugin lifecycle; if the scope
            // is already sealed, undo the authority and tracking writes so nothing leaks.
            registration.close();
            throw failure;
        }
        return registration;
    }

    private <T> Registration scopedRegistration(final CopyOnWriteArrayList<T> target, final T value) {
        Registration registration = new Registration() {
            private boolean closed;

            @Override
            public void close() {
                if (closed) {
                    return;
                }
                closed = true;
                target.remove(value);
            }
        };
        try {
            disposableScope.register(registration);
        } catch (RuntimeException failure) {
            registration.close();
            throw failure;
        }
        return registration;
    }

    /** Decides how one contribution's callback reaches its plugin-facing invocation path. */
    @FunctionalInterface
    public interface CallbackDispatcher {
        /**
         * @param contributionId the contribution whose callback is being delivered
         * @param callback the work to run
         * @return whether the callback was accepted for dispatch; {@code false} means it was
         *         not run and will not run
         */
        boolean dispatch(String contributionId, Runnable callback);

        /**
         * @return a dispatcher that runs every callback inline on the calling thread
         */
        static CallbackDispatcher direct() {
            return (ignored, callback) -> {
                callback.run();
                return true;
            };
        }
    }

    private static final class TrackedNotification {
        private final StatusNotification notification;

        private TrackedNotification(final StatusNotification notification) {
            this.notification = Objects.requireNonNull(notification, "notification");
        }

        private StatusNotification notification() {
            return notification;
        }
    }

    private static final class TrackedCanvasHint {
        private final CanvasHintNotification notification;

        private TrackedCanvasHint(final CanvasHintNotification notification) {
            this.notification = Objects.requireNonNull(notification, "notification");
        }

        private CanvasHintNotification notification() {
            return notification;
        }
    }

    private static String validateRelativePath(final String value) {
        Objects.requireNonNull(value, "file chooser result");
        if (value.isBlank() || value.startsWith("/") || value.contains("..") || value.contains("\\")) {
            throw new IllegalArgumentException("file chooser result must be a relative path without parent segments");
        }
        return value;
    }

    private MainToolbarRegistry.MainToolbarContribution resolveMainToolbarLabel(
            final MainToolbarRegistry.MainToolbarContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new MainToolbarRegistry.MainToolbarContribution(
                contribution.contributionId(),
                contribution.actionId(),
                localization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                contribution.iconResourcePath(),
                contribution.anchor(),
                contribution.order());
    }

    private PaletteToolbarRegistry.PaletteToolbarContribution resolvePaletteToolbarLabel(
            final PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new PaletteToolbarRegistry.PaletteToolbarContribution(
                contribution.contributionId(),
                contribution.actionId(),
                localization.text(Requirements.text(contribution.labelKey(), "labelKey")),
                contribution.iconResourcePath(),
                contribution.paletteId(),
                contribution.anchor(),
                contribution.order(),
                contribution.nativeIcon());
    }

    private PaletteFilterRegistry.PaletteFilterContribution resolvePaletteFilterPlaceholder(
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (localization == null) {
            return contribution;
        }
        return new PaletteFilterRegistry.PaletteFilterContribution(
                contribution.contributionId(),
                contribution.paletteId(),
                localization.text(Requirements.text(contribution.placeholderKey(), "placeholderKey")),
                contribution.order());
    }
}
