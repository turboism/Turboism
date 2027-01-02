package dev.turboism.kernel;

import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.lifecycle.PluginAdmissionView;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import dev.turboism.core.plugin.PluginRuntime;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.kernel.lifecycle.PluginGenerationGuard;
import dev.turboism.kernel.wiring.KernelHostFeatureServices;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Minimal real plugin loading and lifecycle path for Turboism 0.1. */
public final class LocalPluginRuntime implements AutoCloseable {

    private final Path home;
    private final KernelPluginRuntimeResources resources;
    private final ParameterLifecycleCoordinator parameterLifecycle;
    private final PartLifecycleCoordinator partLifecycle;
    private final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    private final ProjectFileLifecycleCoordinator projectFileLifecycle;
    private final EditorLifecycleCoordinator editorLifecycleEvents;
    private final List<LoadedPlugin> loaded = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final dev.turboism.internal.core.GuidePreferences guidePreferences;
    private final dev.turboism.internal.core.UpdateNotesService updateNotesService;
    private final KernelLog log;
    private final dev.turboism.internal.core.ShellAdmission shellAdmission;
    private final boolean sessionSafeMode;
    private final KernelHostFeatureServices.KeybindingHandle keybindings;
    private volatile CoreShellRuntime coreShell;
    private volatile LoadReport lastLoadReport;
    private List<LoadedPluginSummary> closedSummaries = List.of();
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private dev.turboism.cleanup.RetryableCleanup cleanup;

    /**
     * Composition convenience: the framework shell is admitted by default. The lazily
     * resolved default keeps a runtime built without the shell classes linkable only
     * through the explicit headless overload below.
     *
     * @param home Turboism home directory containing plugins and state
     * @param scheduler runtime scheduler used for lifecycle and background work
     * @param hostAccess host adapter access surface exposed to plugins
     * @param log kernel log sink
     */
    public LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log) {
        this(home, scheduler, hostAccess, log, CoreShellRuntime.frameworkAdmission());
    }

    /**
     * Composition seam for the framework shell: a {@code null} {@code shellAdmission}
     * runs the runtime headless — external plugins still load, no shell is admitted
     * and no shell implementation class is resolved.
     *
     * @param home Turboism home directory containing plugins and state
     * @param scheduler runtime scheduler used for lifecycle and background work
     * @param hostAccess host adapter access surface exposed to plugins
     * @param log kernel log sink
     * @param shellAdmission optional framework shell admission policy, or {@code null} for headless mode
     */
    public LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final dev.turboism.internal.core.ShellAdmission shellAdmission) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                new RuntimeFailureCollector(),
                (pluginId, phase) -> {},
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                hostAccess.projectFileLifecycle(),
                hostAccess.editorLifecycleEvents(),
                null,
                CubismHostLocale.resolve(),
                null,
                shellAdmission,
                false);
    }

    /** Package-private parameter-lifecycle seam retained for integration tests. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final ParameterLifecycleCoordinator parameterLifecycle) {
        this(home, scheduler, hostAccess, log, parameterLifecycle, null);
    }

    /** Production seam: preview runtime passes the shared file-chooser history singleton. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                parameterLifecycle,
                fileChooserHistory,
                CubismHostLocale.resolve(),
                null,
                false);
    }

    /** Production composition seam with the locale resolved once at startup. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final dev.turboism.internal.core.ShellAdmission shellAdmission) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                parameterLifecycle,
                fileChooserHistory,
                effectiveLocale,
                shellAdmission,
                false);
    }

    /** Production composition seam with the locale resolved once at startup and Safe Mode override. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final dev.turboism.internal.core.ShellAdmission shellAdmission,
            final boolean sessionSafeMode) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                new RuntimeFailureCollector(),
                (pluginId, phase) -> {},
                parameterLifecycle,
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                hostAccess.projectFileLifecycle(),
                hostAccess.editorLifecycleEvents(),
                fileChooserHistory,
                effectiveLocale,
                null,
                shellAdmission,
                sessionSafeMode);
    }

    /** Package-private close/report-failure seam retained for lifecycle tests. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final PluginCloseHook pluginCloseHook) {
        this(home, scheduler, hostAccess, log, pluginCloseHook, null, null);
    }

    /** Package-private report-failure seam retained for focused preview tests. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                failureCollector,
                (pluginId, phase) -> {},
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                hostAccess.projectFileLifecycle(),
                hostAccess.editorLifecycleEvents(),
                null,
                CubismHostLocale.resolve(),
                null,
                null,
                false);
    }

    /** Package-private lifecycle-policy seam retained for lifecycle tests. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final PluginCloseHook pluginCloseHook,
            final PluginLifecyclePolicy lifecyclePolicy) {
        this(home, scheduler, hostAccess, log, pluginCloseHook, lifecyclePolicy, null);
    }

    /** Package-private seam combining a custom lifecycle policy with a shell admission. */
    LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final PluginCloseHook pluginCloseHook,
            final PluginLifecyclePolicy lifecyclePolicy,
            final dev.turboism.internal.core.ShellAdmission shellAdmission) {
        this(
                home,
                scheduler,
                hostAccess,
                log,
                new RuntimeFailureCollector(),
                pluginCloseHook,
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                hostAccess.projectFileLifecycle(),
                hostAccess.editorLifecycleEvents(),
                null,
                CubismHostLocale.resolve(),
                lifecyclePolicy,
                shellAdmission,
                false);
    }

    private LocalPluginRuntime(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final PluginCloseHook pluginCloseHook,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final PluginLifecyclePolicy lifecyclePolicy,
            final dev.turboism.internal.core.ShellAdmission shellAdmission,
            final boolean sessionSafeMode) {
        this.home = Objects.requireNonNull(home, "home").toAbsolutePath().normalize();
        this.sessionSafeMode = sessionSafeMode;
        final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService resolvedFileChooserHistory =
                fileChooserHistory != null
                        ? fileChooserHistory
                        : KernelHostFeatureServices.createFileChooserHistoryService(
                                KernelStartupSequence.separateExportSaveDirectorySupplier(home, log));
        this.resources = KernelPluginRuntimeResources.create(
                home,
                scheduler,
                hostAccess,
                log,
                failureCollector,
                pluginCloseHook,
                loaded,
                parameterLifecycle,
                partLifecycle,
                editorObjectLifecycle,
                projectFileLifecycle,
                editorLifecycleEvents,
                resolvedFileChooserHistory,
                effectiveLocale,
                lifecyclePolicy,
                sessionSafeMode);
        this.resources.pluginManagement().bindLoadFailures(this::loadFailuresById);
        this.resources.pluginManagement().bindLoadFailureCodes(this::loadFailureCodesById);
        this.resources.pluginManagement().bindQuarantinedEventRouteResetter(this::resetQuarantinedEventRoutes);
        this.guidePreferences =
                new dev.turboism.config.RuntimeGuidePreferences(home, message -> log.warn("config", message));
        this.updateNotesService = new dev.turboism.update.RuntimeUpdateNotesService(
                home, this.guidePreferences, message -> log.warn("update", message));
        this.shellAdmission = shellAdmission;
        this.keybindings = KernelHostFeatureServices.createKeybindingService(
                home,
                hostAccess,
                this::pluginDisplayName,
                this.resources.contextFactory().eventBroker(),
                log);
        this.resources
                .contextFactory()
                .bindKeybindings(
                        keybindings.service(),
                        (r, q) -> !closed.get() && coreShell != null && coreShell.showKeybindings(r, q));
        this.log = log;
        this.parameterLifecycle = java.util.Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
        this.partLifecycle = java.util.Objects.requireNonNull(partLifecycle, "partLifecycle");
        this.editorObjectLifecycle = java.util.Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
        this.projectFileLifecycle = java.util.Objects.requireNonNull(projectFileLifecycle, "projectFileLifecycle");
        this.editorLifecycleEvents = java.util.Objects.requireNonNull(editorLifecycleEvents, "editorLifecycleEvents");
    }

    void bindExportSettingsAuthority(
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority) {
        resources.bindExportSettingsAuthority(authority);
    }

    boolean hasPluginSettings(final String pluginId) {
        if (closed.get() || coreShell == null || pluginId == null || pluginId.isBlank()) {
            return false;
        }
        return KernelHostFeatureServices.hasPluginSettings(
                resources.contextFactory().hostAccessIdentity(), pluginId);
    }

    boolean showPluginSettingsModal(final Object ownerWindow, final String pluginId) {
        final CoreShellRuntime shell = coreShell;
        return !closed.get() && shell != null && shell.showPluginSettingsModal(ownerWindow, pluginId);
    }

    dev.turboism.automesh.AutoMeshSelectionState autoMeshSelection() {
        return resources.contextFactory().autoMeshSelection();
    }

    dev.turboism.automesh.AutoMeshAlgorithmCatalog autoMeshCatalog() {
        return resources.contextFactory().autoMeshCatalog();
    }

    dev.turboism.core.event.RuntimeEventBroker eventBroker() {
        return resources.contextFactory().eventBroker();
    }

    dev.turboism.pluginmanagement.RuntimePluginManagementService pluginManagement() {
        return resources.pluginManagement();
    }

    /**
     * Starts the runtime-owned framework shell (when wired) and loads every discovered external
     * plugin once per runtime instance.
     *
     * @return the load outcome for the discovered plugins
     * @throws IllegalStateException if the runtime has already been started or is closed, or if
     *     the runtime-owned shell failed to start
     */
    public synchronized LoadReport loadAll() {
        ensureCanStart();
        final KernelPluginLoadCoordinator.DiscoveryPlan discoveryPlan =
                resources.loadCoordinator().discoverAll();
        resources.pluginManagement().plugins();
        keybindings.starter().run();
        final AutoCloseable deferredUi = resources.contextFactory().deferEditorUiReconciles();
        boolean handoffToLoader = false;
        try {
            coreShell = resources.startCoreShell(
                    home,
                    shellAdmission,
                    keybindings.service(),
                    guidePreferences,
                    updateNotesService,
                    log,
                    sessionSafeMode,
                    this::close);
            handoffToLoader = true;
            final LoadReport report = resources.loadCoordinator().loadDiscovered(discoveryPlan, deferredUi);
            lastLoadReport = report;
            return report;
        } finally {
            if (!handoffToLoader) {
                try {
                    deferredUi.close();
                } catch (Exception ignored) {
                    // Shell startup already failed and closed the runtime.
                }
            }
        }
    }

    private Map<String, String> loadFailuresById() {
        return KernelPluginRuntimeResources.loadFailuresById(lastLoadReport, resources.crashFaults());
    }

    private Map<String, String> loadFailureCodesById() {
        return KernelPluginRuntimeResources.loadFailureCodesById(lastLoadReport, resources.crashFaults());
    }

    /**
     * @return summaries of the plugins currently held live by this runtime, in load order and
     *     unsorted; empty after {@link #close()} has cleared them. For report output prefer
     *     {@link #reportSummaries()}, which survives shutdown and is sorted.
     */
    public synchronized List<LoadedPluginSummary> loadedPlugins() {
        return loaded.stream().map(KernelPluginSummaryFactory::active).toList();
    }

    /**
     * Clears quarantined event subscriber routes for the specified currently loaded plugin.
     *
     * @param pluginId unique identifier of a currently loaded plugin
     * @return number of quarantined routes cleared, or {@code -1} if {@code pluginId} is not loaded
     */
    public int resetQuarantinedEventRoutes(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return -1;
        }
        final String normalized = pluginId.strip();
        for (final LoadedPlugin plugin : loaded) {
            if (plugin.runtime().descriptor().id().equals(normalized)) {
                return plugin.eventOwner().resetQuarantinedRoutes();
            }
        }
        return -1;
    }

    /**
     * @return the coordinator for runtime hot load, hot unload, and hot reload operations
     */
    public PluginHotReloadCoordinator hotReloadCoordinator() {
        return resources.loadCoordinator().hotReloadCoordinator();
    }

    StartupEnvironment startupEnvironment() {
        return new StartupEnvironment(
                resources.contextFactory().pythonConfiguration(),
                KernelHostFeatureServices.discoveredScriptCount(home));
    }

    synchronized LocalPluginRuntimeReportSnapshot reportSnapshot() {
        return new LocalPluginRuntimeReportSnapshot(
                closed.get() ? closedSummaries : currentSummaries(),
                resources.failureCollector().snapshot());
    }

    /**
     * @return sorted plugin summaries suitable for a report
     */
    public synchronized List<LoadedPluginSummary> reportSummaries() {
        return closed.get() ? closedSummaries : currentSummaries();
    }

    @Override
    public synchronized void close() {
        closed.set(true);
        if (cleanup == null) {
            cleanup = resources.createCleanup(
                    keybindings,
                    loaded,
                    summaries -> closedSummaries = summaries,
                    () -> {
                        if (coreShell != null) {
                            coreShell.close();
                            coreShell = null;
                        }
                    },
                    parameterLifecycle,
                    partLifecycle,
                    editorObjectLifecycle,
                    projectFileLifecycle,
                    editorLifecycleEvents);
        }
        cleanup.close();
    }

    private void ensureCanStart() {
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("LocalPluginRuntime has already started");
        }
        if (closed.get()) {
            throw new IllegalStateException("LocalPluginRuntime is closed");
        }
    }

    private volatile List<dev.turboism.internal.core.CorePluginManagement.PluginInfo> pluginNameCache = List.of();

    private String pluginDisplayName(final String pluginId) {
        final String cached = KernelPluginRuntimeResources.pluginDisplayName(pluginNameCache, pluginId);
        if (cached != null) {
            return cached;
        }
        try {
            pluginNameCache = List.copyOf(resources.pluginManagement().plugins());
        } catch (RuntimeException unavailable) {
            return pluginId;
        }
        final String resolved = KernelPluginRuntimeResources.pluginDisplayName(pluginNameCache, pluginId);
        return resolved == null ? pluginId : resolved;
    }

    private List<LoadedPluginSummary> currentSummaries() {
        return KernelPluginSummaryFactory.sorted(
                loaded.stream().map(KernelPluginSummaryFactory::active).toList());
    }

    record StartupEnvironment(
            dev.turboism.script.host.PythonHostConfiguration pythonConfiguration, int discoveredScriptCount) {
        StartupEnvironment {
            pythonConfiguration = Objects.requireNonNull(pythonConfiguration, "pythonConfiguration");
            if (discoveredScriptCount < 0) {
                throw new IllegalArgumentException("discoveredScriptCount must not be negative");
            }
        }
    }

    @FunctionalInterface
    interface PluginCloseHook {
        void run(String pluginId, String phase) throws Throwable;
    }

    /**
     * Immutable per-plugin startup timing snapshot captured when a plugin finishes loading.
     *
     * @param loadMillis total plugin load duration in milliseconds, non-negative
     * @param edtCalls number of EDT dispatches performed on the loader worker thread, non-negative
     * @param edtWaitMillis total milliseconds spent waiting on the EDT during load, non-negative
     * @param phaseTimeline trimmed per-phase timing breakdown string
     */
    public record LoadProfile(long loadMillis, long edtCalls, long edtWaitMillis, String phaseTimeline) {
        /**
         * Validates non-negative startup timing metrics and normalizes the phase timeline.
         *
         * @param loadMillis total plugin load duration in milliseconds, non-negative
         * @param edtCalls number of EDT dispatches performed on the loader worker thread, non-negative
         * @param edtWaitMillis total milliseconds spent waiting on the EDT during load, non-negative
         * @param phaseTimeline per-phase timing breakdown string, normalized to trimmed non-null text
         */
        public LoadProfile {
            if (loadMillis < 0L) {
                throw new IllegalArgumentException("loadMillis must not be negative");
            }
            if (edtCalls < 0L) {
                throw new IllegalArgumentException("edtCalls must not be negative");
            }
            if (edtWaitMillis < 0L) {
                throw new IllegalArgumentException("edtWaitMillis must not be negative");
            }
            phaseTimeline = phaseTimeline == null ? "" : phaseTimeline.trim();
        }
    }

    /**
     * Aggregated startup window timing summary for a plugin load pass.
     *
     * @param loadWindowMillis wall-clock duration of the plugin load pass in milliseconds, non-negative
     * @param workerBusyMillis cumulative worker-thread busy time across loaded plugins in milliseconds, non-negative
     * @param edtWaitMillis total milliseconds spent waiting on the EDT during the load pass, non-negative
     */
    public record StartupWindowSummary(long loadWindowMillis, long workerBusyMillis, long edtWaitMillis) {
        /**
         * Validates non-negative aggregated startup window timing values.
         *
         * @param loadWindowMillis wall-clock duration of the plugin load pass in milliseconds, non-negative
         * @param workerBusyMillis cumulative worker-thread busy time across loaded plugins in milliseconds, non-negative
         * @param edtWaitMillis total milliseconds spent waiting on the EDT during the load pass, non-negative
         */
        public StartupWindowSummary {
            if (loadWindowMillis < 0L) {
                throw new IllegalArgumentException("loadWindowMillis must not be negative");
            }
            if (workerBusyMillis < 0L) {
                throw new IllegalArgumentException("workerBusyMillis must not be negative");
            }
            if (edtWaitMillis < 0L) {
                throw new IllegalArgumentException("edtWaitMillis must not be negative");
            }
        }
    }

    static record LoadedPlugin(
            Path jar,
            PluginRuntime runtime,
            List<TurboismPlugin> entrypoints,
            DisposableScope scope,
            URLClassLoader classLoader,
            RuntimePluginLocalization localization,
            CleanupEvidenceCollector cleanupEvidence,
            dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner,
            dev.turboism.kernel.context.CorePluginContext context,
            PluginGenerationGuard guard,
            java.util.Optional<LoadProfile> loadProfile) {
        LoadedPlugin {
            entrypoints = List.copyOf(entrypoints);
            eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
            loadProfile = loadProfile == null ? java.util.Optional.empty() : loadProfile;
        }

        LoadedPlugin(
                final Path jar,
                final PluginRuntime runtime,
                final List<TurboismPlugin> entrypoints,
                final DisposableScope scope,
                final URLClassLoader classLoader,
                final RuntimePluginLocalization localization,
                final CleanupEvidenceCollector cleanupEvidence,
                final dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner,
                final dev.turboism.kernel.context.CorePluginContext context,
                final PluginGenerationGuard guard) {
            this(
                    jar,
                    runtime,
                    entrypoints,
                    scope,
                    classLoader,
                    localization,
                    cleanupEvidence,
                    eventOwner,
                    context,
                    guard,
                    java.util.Optional.empty());
        }

        LoadedPlugin withLoadProfile(final LoadProfile profile) {
            return new LoadedPlugin(
                    jar,
                    runtime,
                    entrypoints,
                    scope,
                    classLoader,
                    localization,
                    cleanupEvidence,
                    eventOwner,
                    context,
                    guard,
                    java.util.Optional.ofNullable(profile));
        }
    }

    /**
     * One thing that went wrong for a plugin, recorded against its summary.
     *
     * @param code stable diagnostic code; the part callers should branch on
     * @param phase lifecycle phase during which it happened, such as disable or unload
     * @param message human-readable detail, for reports only
     */
    public record PluginSummaryFailure(String code, String phase, String message) {}

    /**
     * Report-safe description of one plugin: its identity, its lifecycle outcome, and the evidence
     * gathered while shutting it down.
     *
     * <p>Carries scalars and copied lists only — never a live plugin object or classloader — so a
     * summary can outlive the plugin it describes, which is exactly what {@link #reportSummaries()}
     * relies on after {@link #close()}. The four {@code *State} components record how far each
     * shutdown step got.</p>
     *
     * @param id plugin identifier
     * @param name plugin display name
     * @param version plugin version string
     * @param state lifecycle state at the time the summary was taken
     * @param jar path of the plugin JAR this instance was loaded from
     * @param capabilities unmodifiable copy of the capabilities the plugin declared
     * @param permissionIds unmodifiable copy of the permission IDs the plugin declared
     * @param localization report view of the plugin's localization bundles
     * @param disableState outcome of the disable step
     * @param shutdownState outcome of the shutdown step
     * @param unloadState outcome of the unload step
     * @param scopeCleanupState outcome of releasing the plugin's disposable scope
     * @param classloaderCleanupState outcome of releasing the plugin's classloader
     * @param failures unmodifiable copy of the failures recorded for this plugin
     * @param cleanupEvidence evidence collected about what the plugin left behind; must not be {@code null}
     * @param loadProfile optional startup timing profile captured during load
     */
    public record LoadedPluginSummary(
            String id,
            String name,
            String version,
            PluginLifecycleState state,
            Path jar,
            List<String> capabilities,
            List<String> permissionIds,
            RuntimePluginLocalization.ReportSnapshot localization,
            String disableState,
            String shutdownState,
            String unloadState,
            String scopeCleanupState,
            String classloaderCleanupState,
            List<PluginSummaryFailure> failures,
            CleanupEvidenceCollector.Snapshot cleanupEvidence,
            java.util.Optional<LoadProfile> loadProfile)
            implements PluginAdmissionView {
        /**
         * Defensively copies list fields and normalizes optional startup profile state.
         *
         * @param id plugin identifier
         * @param name plugin display name
         * @param version plugin version string
         * @param state lifecycle state at the time the summary was taken
         * @param jar path of the plugin JAR this instance was loaded from
         * @param capabilities capabilities declared by the plugin
         * @param permissionIds permission IDs declared by the plugin
         * @param localization report view of the plugin's localization bundles
         * @param disableState outcome of the disable step
         * @param shutdownState outcome of the shutdown step
         * @param unloadState outcome of the unload step
         * @param scopeCleanupState outcome of releasing the plugin's disposable scope
         * @param classloaderCleanupState outcome of releasing the plugin's classloader
         * @param failures failures recorded for this plugin
         * @param cleanupEvidence evidence collected about what the plugin left behind; must not be {@code null}
         * @param loadProfile optional startup timing profile captured during load
         */
        public LoadedPluginSummary {
            capabilities = List.copyOf(capabilities);
            permissionIds = List.copyOf(permissionIds);
            failures = List.copyOf(failures);
            cleanupEvidence = Objects.requireNonNull(cleanupEvidence, "cleanupEvidence");
            loadProfile = loadProfile == null ? java.util.Optional.empty() : loadProfile;
        }

        /**
         * Creates a plugin summary without startup timing metrics.
         *
         * @param id plugin identifier
         * @param name plugin display name
         * @param version plugin version string
         * @param state lifecycle state at the time the summary was taken
         * @param jar path of the plugin JAR this instance was loaded from
         * @param capabilities capabilities declared by the plugin
         * @param permissionIds permission IDs declared by the plugin
         * @param localization report view of the plugin's localization bundles
         * @param disableState outcome of the disable step
         * @param shutdownState outcome of the shutdown step
         * @param unloadState outcome of the unload step
         * @param scopeCleanupState outcome of releasing the plugin's disposable scope
         * @param classloaderCleanupState outcome of releasing the plugin's classloader
         * @param failures failures recorded for this plugin
         * @param cleanupEvidence evidence collected about what the plugin left behind; must not be {@code null}
         */
        public LoadedPluginSummary(
                final String id,
                final String name,
                final String version,
                final PluginLifecycleState state,
                final Path jar,
                final List<String> capabilities,
                final List<String> permissionIds,
                final RuntimePluginLocalization.ReportSnapshot localization,
                final String disableState,
                final String shutdownState,
                final String unloadState,
                final String scopeCleanupState,
                final String classloaderCleanupState,
                final List<PluginSummaryFailure> failures,
                final CleanupEvidenceCollector.Snapshot cleanupEvidence) {
            this(
                    id,
                    name,
                    version,
                    state,
                    jar,
                    capabilities,
                    permissionIds,
                    localization,
                    disableState,
                    shutdownState,
                    unloadState,
                    scopeCleanupState,
                    classloaderCleanupState,
                    failures,
                    cleanupEvidence,
                    java.util.Optional.empty());
        }
    }

    /**
     * A plugin that could not be loaded at all, and therefore has no summary.
     *
     * @param pluginId identifier of the plugin, as far as it could be determined
     * @param jar path of the JAR that failed to load
     * @param code stable diagnostic code for the failure
     * @param message human-readable detail, for reports only
     */
    public record PluginFailure(String pluginId, Path jar, String code, String message) {}

    /**
     * Outcome of a whole load pass: what came up, what did not, and what could not be ordered.
     *
     * <p>All three list components are defensively copied. A non-empty {@code failures} or
     * {@code dependencyCycles} does not mean the runtime is unusable — the plugins in
     * {@code loaded} are live regardless.</p>
     *
     * @param loaded unmodifiable copy of the summaries of successfully loaded plugins
     * @param failures unmodifiable copy of the plugins that failed to load
     * @param dependencyCycles unmodifiable copy of the dependency cycles detected while ordering
     *     the load, whose members could not be loaded
     * @param startupSummary optional aggregated startup window timing summary for the load pass
     */
    public record LoadReport(
            List<LoadedPluginSummary> loaded,
            List<PluginFailure> failures,
            List<String> dependencyCycles,
            java.util.Optional<StartupWindowSummary> startupSummary) {
        /**
         * Defensively copies report lists and normalizes the optional startup summary.
         *
         * @param loaded summaries of successfully loaded plugins
         * @param failures plugins that failed to load
         * @param dependencyCycles dependency cycles detected while ordering the load
         * @param startupSummary optional aggregated startup window timing summary for the load pass
         */
        public LoadReport {
            loaded = List.copyOf(loaded);
            failures = List.copyOf(failures);
            dependencyCycles = List.copyOf(dependencyCycles);
            startupSummary = startupSummary == null ? java.util.Optional.empty() : startupSummary;
        }

        /**
         * Creates a load report without an aggregated startup window timing summary.
         *
         * @param loaded summaries of successfully loaded plugins
         * @param failures plugins that failed to load
         * @param dependencyCycles dependency cycles detected while ordering the load
         */
        public LoadReport(
                final List<LoadedPluginSummary> loaded,
                final List<PluginFailure> failures,
                final List<String> dependencyCycles) {
            this(loaded, failures, dependencyCycles, java.util.Optional.empty());
        }
    }
}
