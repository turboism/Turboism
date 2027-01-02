package dev.turboism.kernel.context;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.kernel.context.capability.DefaultCubismServicesFactory;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import java.util.Objects;

/**
 * Immutable environment bundle encapsulating host adapters, services factory, and
 * optional plugin-scoped services for {@link CorePluginContext} composition.
 */
public final class PluginContextEnvironment {

    private final RuntimeHostAdapterAccess hostAccess;
    private final RuntimeHostAdapters hostAdapters;
    private final CubismServicesFactory servicesFactory;
    private final PluginLocalization localization;
    private final PluginTaskScheduler taskScheduler;
    private final PluginStorage pluginStorage;
    private final UserFileAccessService userFileAccessService;
    private final AsyncHostReadService asyncHostReadService;
    private final RuntimeSettingsService runtimeSettings;
    private final FileChooserHistoryService fileChooserHistory;
    private final ExportSettingsContributionService exportSettings;
    private final ScriptService scriptService;
    private final McpConnectionService mcpConnectionService;
    private final PluginCatalogService pluginCatalogService;
    private final PluginDevReloadService pluginDevReloadService;
    private final dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry;
    private final dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine;
    private final dev.turboism.internal.core.KeybindingService keybindingService;
    private final java.util.function.BiPredicate<String, String> keybindingsOpener;
    private final java.util.function.BooleanSupplier generationAdmission;
    private final BoundaryPolicy.GenerationGate generationGate;

    PluginContextEnvironment(
            final RuntimeHostAdapterAccess hostAccess,
            final RuntimeHostAdapters hostAdapters,
            final CubismServicesFactory servicesFactory,
            final PluginLocalization localization,
            final PluginTaskScheduler taskScheduler,
            final PluginStorage pluginStorage,
            final UserFileAccessService userFileAccessService,
            final AsyncHostReadService asyncHostReadService,
            final RuntimeSettingsService runtimeSettings,
            final FileChooserHistoryService fileChooserHistory,
            final ExportSettingsContributionService exportSettings,
            final ScriptService scriptService,
            final McpConnectionService mcpConnectionService,
            final PluginCatalogService pluginCatalogService,
            final PluginDevReloadService pluginDevReloadService,
            final dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry,
            final dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine,
            final dev.turboism.internal.core.KeybindingService keybindingService,
            final java.util.function.BiPredicate<String, String> keybindingsOpener,
            final java.util.function.BooleanSupplier generationAdmission,
            final BoundaryPolicy.GenerationGate generationGate) {
        this.hostAccess = hostAccess;
        this.hostAdapters = Objects.requireNonNull(hostAdapters, "hostAdapters");
        this.servicesFactory = Objects.requireNonNull(servicesFactory, "servicesFactory");
        this.localization = localization;
        this.taskScheduler = taskScheduler;
        this.pluginStorage = pluginStorage;
        this.userFileAccessService = userFileAccessService;
        this.asyncHostReadService = asyncHostReadService;
        this.runtimeSettings = runtimeSettings;
        this.fileChooserHistory = fileChooserHistory;
        this.exportSettings = exportSettings;
        this.scriptService = scriptService;
        this.mcpConnectionService = mcpConnectionService;
        this.pluginCatalogService = pluginCatalogService;
        this.pluginDevReloadService = pluginDevReloadService;
        this.recentPreviewCacheRegistry = recentPreviewCacheRegistry;
        this.screenshotCaptureEngine = screenshotCaptureEngine;
        this.keybindingService = keybindingService;
        this.keybindingsOpener = keybindingsOpener;
        this.generationAdmission = Objects.requireNonNull(generationAdmission, "generationAdmission");
        this.generationGate = generationGate;
    }

    /**
     * Creates a new builder configured for the given host adapter access.
     *
     * @param hostAccess verified host session access
     * @return a new mutable environment builder
     */
    public static Builder builder(final RuntimeHostAdapterAccess hostAccess) {
        return new Builder(Objects.requireNonNull(hostAccess, "hostAccess"));
    }

    /**
     * Creates a new builder configured for the given host adapters without direct host session access.
     *
     * @param hostAdapters verified host adapters
     * @return a new mutable environment builder
     */
    public static Builder builder(final RuntimeHostAdapters hostAdapters) {
        return new Builder(Objects.requireNonNull(hostAdapters, "hostAdapters"));
    }

    /**
     * Creates a safe-mode environment builder defaulting to inert safe-mode host adapters.
     *
     * @return a safe-mode environment builder
     */
    public static Builder safeMode() {
        return new Builder(RuntimeHostAdapters.safeMode());
    }

    /**
     * Returns the host adapter access, or {@code null} if safe-mode or headless.
     *
     * @return host adapter access or {@code null}
     */
    public RuntimeHostAdapterAccess hostAccess() {
        return hostAccess;
    }

    /**
     * Returns the verified runtime host adapters.
     *
     * @return host adapters
     */
    public RuntimeHostAdapters hostAdapters() {
        return hostAdapters;
    }

    /**
     * Returns the Cubism services factory.
     *
     * @return Cubism services factory
     */
    public CubismServicesFactory servicesFactory() {
        return servicesFactory;
    }

    /**
     * Returns the plugin localization service, or {@code null} if omitted.
     *
     * @return localization service or {@code null}
     */
    public PluginLocalization localization() {
        return localization;
    }

    /**
     * Returns the plugin task scheduler, or {@code null} if omitted.
     *
     * @return task scheduler or {@code null}
     */
    public PluginTaskScheduler taskScheduler() {
        return taskScheduler;
    }

    /**
     * Returns the plugin storage service, or {@code null} if omitted.
     *
     * @return storage service or {@code null}
     */
    public PluginStorage pluginStorage() {
        return pluginStorage;
    }

    /**
     * Returns the mediated user file access service, or {@code null} if omitted.
     *
     * @return user file access service or {@code null}
     */
    public UserFileAccessService userFileAccessService() {
        return userFileAccessService;
    }

    /**
     * Returns the asynchronous host read service, or {@code null} if omitted.
     *
     * @return host read service or {@code null}
     */
    public AsyncHostReadService asyncHostReadService() {
        return asyncHostReadService;
    }

    /**
     * Returns the runtime settings service, or {@code null} if omitted.
     *
     * @return runtime settings service or {@code null}
     */
    public RuntimeSettingsService runtimeSettings() {
        return runtimeSettings;
    }

    /**
     * Returns the file chooser history service, or {@code null} if omitted.
     *
     * @return file chooser history service or {@code null}
     */
    public FileChooserHistoryService fileChooserHistory() {
        return fileChooserHistory;
    }

    /**
     * Returns the export settings contribution service, or {@code null} if omitted.
     *
     * @return export settings service or {@code null}
     */
    public ExportSettingsContributionService exportSettings() {
        return exportSettings;
    }

    /**
     * Returns the script service, or {@code null} if omitted.
     *
     * @return script service or {@code null}
     */
    public ScriptService scriptService() {
        return scriptService;
    }

    /**
     * Returns the MCP connection service, or {@code null} if omitted.
     *
     * @return MCP connection service or {@code null}
     */
    public McpConnectionService mcpConnectionService() {
        return mcpConnectionService;
    }

    /**
     * Returns the plugin catalog service, or {@code null} if omitted.
     *
     * @return plugin catalog service or {@code null}
     */
    public PluginCatalogService pluginCatalogService() {
        return pluginCatalogService;
    }

    /**
     * Returns the plugin dev reload service, or {@code null} if omitted.
     *
     * @return plugin dev reload service or {@code null}
     */
    public PluginDevReloadService pluginDevReloadService() {
        return pluginDevReloadService;
    }

    /**
     * Returns the runtime-owned preview cache broker, or {@code null} if omitted.
     *
     * @return preview cache broker or {@code null}
     */
    public dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry() {
        return recentPreviewCacheRegistry;
    }

    /**
     * Returns the session-shared screenshot capture engine when provided by the host session.
     *
     * @return shared screenshot capture engine or {@code null}
     */
    public dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine() {
        return screenshotCaptureEngine;
    }

    /**
     * Returns the runtime keybinding service, or {@code null} if omitted.
     *
     * @return keybinding service or {@code null}
     */
    public dev.turboism.internal.core.KeybindingService keybindingService() {
        return keybindingService;
    }

    /**
     * Returns the controlled keybindings window opener callback, or {@code null} if omitted.
     *
     * @return keybindings opener callback or {@code null}
     */
    public java.util.function.BiPredicate<String, String> keybindingsOpener() {
        return keybindingsOpener;
    }

    /**
     * Returns the generation admission gate supplier.
     *
     * @return generation admission supplier
     */
    public java.util.function.BooleanSupplier generationAdmission() {
        return generationAdmission;
    }

    /**
     * Returns the per-generation admission gate shared with the unified SDK boundary proxy, or
     * {@code null} for standalone contexts.
     *
     * @return generation gate or {@code null}
     */
    public BoundaryPolicy.GenerationGate generationGate() {
        return generationGate;
    }

    static DefaultCubismServicesFactory defaultServicesFactory(
            final RuntimeHostAdapterAccess hostAccess, final UserFileAccessService userFiles) {
        return DefaultCubismServicesFactory.fromHostAccess(hostAccess, userFiles);
    }

    /**
     * Fluent builder for {@link PluginContextEnvironment}.
     */
    public static final class Builder {

        private final RuntimeHostAdapterAccess hostAccess;
        private final RuntimeHostAdapters hostAdapters;
        private CubismServicesFactory servicesFactory;
        private PluginLocalization localization;
        private PluginTaskScheduler taskScheduler;
        private PluginStorage pluginStorage;
        private UserFileAccessService userFiles;
        private AsyncHostReadService hostReads;
        private RuntimeSettingsService runtimeSettings;
        private FileChooserHistoryService fileChooserHistory;
        private ExportSettingsContributionService exportSettings;
        private ScriptService scriptService;
        private McpConnectionService mcpConnectionService;
        private PluginCatalogService pluginCatalogService;
        private PluginDevReloadService pluginDevReloadService;
        private dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry =
                new dev.turboism.recentpreview.RecentPreviewCacheRegistry();
        private dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine;
        private dev.turboism.internal.core.KeybindingService keybindingService;
        private java.util.function.BiPredicate<String, String> keybindingsOpener;
        private java.util.function.BooleanSupplier generationAdmission = () -> true;
        private BoundaryPolicy.GenerationGate generationGate;

        Builder(final RuntimeHostAdapterAccess hostAccess) {
            this.hostAccess = Objects.requireNonNull(hostAccess, "hostAccess");
            this.hostAdapters = hostAccess.adapters();
        }

        Builder(final RuntimeHostAdapters hostAdapters) {
            this.hostAccess = null;
            this.hostAdapters = Objects.requireNonNull(hostAdapters, "hostAdapters");
        }

        /**
         * Sets the Cubism services factory.
         *
         * @param servicesFactory custom services factory
         * @return this builder
         */
        public Builder servicesFactory(final CubismServicesFactory servicesFactory) {
            this.servicesFactory = servicesFactory;
            return this;
        }

        /**
         * Sets the plugin localization service.
         *
         * @param localization localization catalog
         * @return this builder
         */
        public Builder localization(final PluginLocalization localization) {
            this.localization = localization;
            return this;
        }

        /**
         * Sets the plugin task scheduler.
         *
         * @param taskScheduler task scheduler
         * @return this builder
         */
        public Builder taskScheduler(final PluginTaskScheduler taskScheduler) {
            this.taskScheduler = taskScheduler;
            return this;
        }

        /**
         * Sets the plugin storage service.
         *
         * @param pluginStorage storage service
         * @return this builder
         */
        public Builder pluginStorage(final PluginStorage pluginStorage) {
            this.pluginStorage = pluginStorage;
            return this;
        }

        /**
         * Sets the mediated user file access service.
         *
         * @param userFiles user file access service
         * @return this builder
         */
        public Builder userFiles(final UserFileAccessService userFiles) {
            this.userFiles = userFiles;
            return this;
        }

        /**
         * Sets the asynchronous host read service.
         *
         * @param hostReads host read service
         * @return this builder
         */
        public Builder hostReads(final AsyncHostReadService hostReads) {
            this.hostReads = hostReads;
            return this;
        }

        /**
         * Sets the runtime settings service.
         *
         * @param runtimeSettings runtime settings service
         * @return this builder
         */
        public Builder runtimeSettings(final RuntimeSettingsService runtimeSettings) {
            this.runtimeSettings = runtimeSettings;
            return this;
        }

        /**
         * Sets the file chooser history service.
         *
         * @param fileChooserHistory file chooser history service
         * @return this builder
         */
        public Builder fileChooserHistory(final FileChooserHistoryService fileChooserHistory) {
            this.fileChooserHistory = fileChooserHistory;
            return this;
        }

        /**
         * Sets the export settings contribution service.
         *
         * @param exportSettings export settings service
         * @return this builder
         */
        public Builder exportSettings(final ExportSettingsContributionService exportSettings) {
            this.exportSettings = exportSettings;
            return this;
        }

        /**
         * Sets the script execution service.
         *
         * @param scriptService script service
         * @return this builder
         */
        public Builder scriptService(final ScriptService scriptService) {
            this.scriptService = scriptService;
            return this;
        }

        /**
         * Sets the MCP connection service.
         *
         * @param mcpConnectionService MCP connection service
         * @return this builder
         */
        public Builder mcpConnectionService(final McpConnectionService mcpConnectionService) {
            this.mcpConnectionService = mcpConnectionService;
            return this;
        }

        /**
         * Sets the plugin catalog service.
         *
         * @param pluginCatalogService plugin catalog service
         * @return this builder
         */
        public Builder pluginCatalogService(final PluginCatalogService pluginCatalogService) {
            this.pluginCatalogService = pluginCatalogService;
            return this;
        }

        /**
         * Sets the plugin dev reload service.
         *
         * @param pluginDevReloadService plugin dev reload service
         * @return this builder
         */
        public Builder pluginDevReloadService(final PluginDevReloadService pluginDevReloadService) {
            this.pluginDevReloadService = pluginDevReloadService;
            return this;
        }

        /**
         * Sets the runtime-owned preview cache broker.
         *
         * @param registry the runtime-owned preview cache broker shared by every plugin scope
         * @return this builder
         */
        public Builder recentPreviewCacheRegistry(
                final dev.turboism.recentpreview.RecentPreviewCacheRegistry registry) {
            this.recentPreviewCacheRegistry = registry;
            return this;
        }

        /**
         * Sets the host-session-shared screenshot capture engine.
         *
         * @param engine shared screenshot capture engine, or {@code null} for standalone scopes
         * @return this builder
         */
        public Builder screenshotCaptureEngine(final dev.turboism.screenshot.SharedScreenshotCaptureEngine engine) {
            this.screenshotCaptureEngine = engine;
            return this;
        }

        /**
         * Sets the runtime keybinding service.
         *
         * @param keybindingService runtime keybinding authority, or {@code null}
         * @return this builder
         */
        public Builder keybindingService(final dev.turboism.internal.core.KeybindingService keybindingService) {
            this.keybindingService = keybindingService;
            return this;
        }

        /**
         * Sets the controlled Keybindings window opener callback.
         *
         * @param keybindingsOpener opener callback {@code (rowId, fallbackQuery) -> opened}, or {@code null}
         * @return this builder
         */
        public Builder keybindingsOpener(final java.util.function.BiPredicate<String, String> keybindingsOpener) {
            this.keybindingsOpener = keybindingsOpener;
            return this;
        }

        /**
         * Sets the generation admission gate supplier.
         *
         * @param generationAdmission generation admission supplier
         * @return this builder
         */
        public Builder generationAdmission(final java.util.function.BooleanSupplier generationAdmission) {
            this.generationAdmission = Objects.requireNonNull(generationAdmission, "generationAdmission");
            return this;
        }

        /**
         * Sets the per-generation admission gate shared with the unified SDK boundary proxy.
         *
         * @param generationGate generation gate, or {@code null} for standalone contexts
         * @return this builder
         */
        public Builder generationGate(final BoundaryPolicy.GenerationGate generationGate) {
            this.generationGate = generationGate;
            return this;
        }

        /**
         * Builds the immutable {@link PluginContextEnvironment}.
         *
         * @return assembled environment
         */
        public PluginContextEnvironment build() {
            final CubismServicesFactory factory = servicesFactory != null
                    ? servicesFactory
                    : CorePluginContextComposition.adaptFactory(
                            hostAccess != null
                                    ? defaultServicesFactory(hostAccess, userFiles)
                                    : DefaultCubismServicesFactory.builder(hostAdapters)
                                            .build());
            return new PluginContextEnvironment(
                    hostAccess,
                    hostAdapters,
                    factory,
                    localization,
                    taskScheduler,
                    pluginStorage,
                    userFiles,
                    hostReads,
                    runtimeSettings,
                    fileChooserHistory,
                    exportSettings,
                    scriptService,
                    mcpConnectionService,
                    pluginCatalogService,
                    pluginDevReloadService,
                    recentPreviewCacheRegistry,
                    screenshotCaptureEngine,
                    keybindingService,
                    keybindingsOpener,
                    generationAdmission,
                    generationGate);
        }
    }
}
