package dev.turboism.kernel.wiring;

import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.service.log.CubismLogServiceHost;
import dev.turboism.adapter.cubism.service.read.M12ReadSnapshotSource;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceReadSources;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.failure.RuntimeFailureSink;
import dev.turboism.home.PluginHomePaths;
import dev.turboism.home.TurboismHomeLayout;
import dev.turboism.hostread.RuntimeAsyncHostReadService;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.kernel.context.CorePluginContext;
import dev.turboism.kernel.logging.KernelDiagnosticReport;
import dev.turboism.kernel.logging.KernelLogSink;
import dev.turboism.kernel.logging.KernelPluginLogger;
import dev.turboism.performance.RuntimePerformanceEventPublisher;
import dev.turboism.performance.RuntimePerformanceProbeService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.storage.RuntimePluginStorage;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.ui.RuntimeUiScheduler;
import dev.turboism.ui.UiHostStateSource;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Creates the shared service graph for one preview plugin scope. */
public final class KernelPluginServicesFactory implements AutoCloseable {

    private final Path home;
    private final RuntimeScheduler scheduler;
    private final RuntimeEventBroker eventBroker;
    private final RuntimeHostAdapterAccess hostAccess;
    private final SharedAsyncHostReadLane hostReadLane;
    private final KernelLogSink log;
    private final RuntimeFailureCollector failureCollector;
    private final Locale effectiveLocale;
    private final RuntimePerformanceProbeService performanceProbe;
    private final RuntimePerformanceEventPublisher performanceEvents;
    private final dev.turboism.adapter.host.HostSessionSnapshotSource sessionSnapshotSource;
    private final dev.turboism.adapter.cubism.workspace.SelectionObservationPublisher selectionObserver;
    private final dev.turboism.worktime.RuntimeProjectWorkTimeService projectWorkTime;
    private dev.turboism.cleanup.RetryableCleanup cleanup;
    private final dev.turboism.mcp.McpConnectionRegistry mcpConnections = new dev.turboism.mcp.McpConnectionRegistry();
    /**
     * Shared preview cache broker: the provider plugin registers its deletion handler and every
     * dependent reaches it through this one instance, so a plugin context never owns cache state.
     */
    private final dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry =
            new dev.turboism.recentpreview.RecentPreviewCacheRegistry();
    /**
     * Session-shared screenshot capture and PNG encoding engine. Every plugin context wraps this
     * instance in a lightweight permission-gated facade so reloads never allocate or leak encoder
     * threads.
     */
    private final dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine;
    /**
     * Result of creating one plugin's export-settings contribution service and teardown guards.
     *
     * @param service export-settings contribution service exposed to the plugin
     * @param hostBinder callback binding the service to the host authority (if any)
     * @param scopeCloseGuard close guard registered last on the plugin's disposable scope
     */
    public record ExportSettingsRegistration(
            dev.turboism.sdk.cubism.export.ExportSettingsContributionService service,
            Runnable hostBinder,
            AutoCloseable scopeCloseGuard) {}

    /** Factory creating and optionally binding per-plugin export-settings contribution registries. */
    @FunctionalInterface
    public interface ExportSettingsRegistrar {
        /**
         * Creates one plugin's export-settings registration.
         *
         * @param descriptor plugin descriptor
         * @param generation plugin generation number
         * @param localization plugin localization bundle
         * @param scope plugin disposable scope
         * @return created export-settings registration
         */
        ExportSettingsRegistration create(
                PluginDescriptor descriptor,
                long generation,
                RuntimePluginLocalization localization,
                DisposableScope scope);
    }

    /** Factory creating the typed plugin config service for one plugin scope. */
    @FunctionalInterface
    public interface TypedPluginConfigFactory {
        /**
         * Creates the typed plugin config service wrapping {@code baseConfig}.
         *
         * @param baseConfig base plugin config service
         * @param pluginId plugin identifier
         * @param configDir plugin config directory
         * @param permissions granted permission IDs
         * @param tasks plugin task scheduler
         * @param scope plugin disposable scope
         * @param evidence cleanup evidence collector
         * @param failureCollector runtime failure collector
         * @param pluginName localized plugin display name
         * @param hostAccess host adapter access surface
         * @param eventBroker session event broker
         * @return typed plugin config service
         */
        dev.turboism.sdk.config.PluginConfigRegistry create(
                dev.turboism.sdk.config.PluginConfigRegistry baseConfig,
                String pluginId,
                Path configDir,
                Set<String> permissions,
                RuntimePluginTaskScheduler tasks,
                DisposableScope scope,
                CleanupEvidenceCollector evidence,
                RuntimeFailureCollector failureCollector,
                String pluginName,
                RuntimeHostAdapterAccess hostAccess,
                RuntimeEventBroker eventBroker);
    }

    /**
     * Host-level export-settings registrar, bound by the runtime before any plugin is loaded.
     */
    private volatile ExportSettingsRegistrar exportSettingsRegistrar;

    private volatile TypedPluginConfigFactory typedConfigFactory;

    /**
     * Creates a services factory using the resolved host locale and default lifecycle coordinators.
     *
     * @param home Turboism home directory
     * @param scheduler runtime scheduler
     * @param hostAccess host adapter access surface
     * @param hostReadLane shared async host read lane
     * @param log runtime log sink
     * @param failureCollector runtime failure collector
     */
    public KernelPluginServicesFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLogSink log,
            final RuntimeFailureCollector failureCollector) {
        this(
                home,
                scheduler,
                hostAccess,
                hostReadLane,
                log,
                failureCollector,
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                CubismHostLocale.resolve());
    }

    /**
     * Creates a services factory with an explicit locale and default lifecycle coordinators.
     *
     * @param home Turboism home directory
     * @param scheduler runtime scheduler
     * @param hostAccess host adapter access surface
     * @param hostReadLane shared async host read lane
     * @param log runtime log sink
     * @param failureCollector runtime failure collector
     * @param effectiveLocale resolved effective locale
     */
    public KernelPluginServicesFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLogSink log,
            final RuntimeFailureCollector failureCollector,
            final Locale effectiveLocale) {
        this(
                home,
                scheduler,
                hostAccess,
                hostReadLane,
                log,
                failureCollector,
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                effectiveLocale);
    }

    /**
     * Creates a services factory with explicit lifecycle coordinators and locale.
     *
     * @param home Turboism home directory
     * @param scheduler runtime scheduler
     * @param hostAccess host adapter access surface
     * @param hostReadLane shared async host read lane
     * @param log runtime log sink
     * @param failureCollector runtime failure collector
     * @param parameterLifecycle parameter lifecycle coordinator
     * @param partLifecycle part lifecycle coordinator
     * @param editorObjectLifecycle editor-object lifecycle coordinator
     * @param effectiveLocale resolved effective locale
     */
    public KernelPluginServicesFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLogSink log,
            final RuntimeFailureCollector failureCollector,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator partLifecycle,
            final dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final Locale effectiveLocale) {
        this.home = home;
        this.scheduler = scheduler;
        this.eventBroker = new RuntimeEventBroker(
                scheduler,
                64,
                diagnostic -> {
                    log.warn(
                            diagnostic.owner().pluginId(),
                            "Event delivery " + diagnostic.code()
                                    + (diagnostic.eventType().isBlank() ? "" : " event=" + diagnostic.eventType()));
                    if (diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_QUARANTINED) {
                        failureCollector.record(
                                dev.turboism.failure.RuntimeFailureDomain.EVENT,
                                new dev.turboism.failure.RuntimeFailure(
                                        "SUBSCRIBER_QUARANTINED",
                                        "WARN",
                                        "event-delivery",
                                        diagnostic.owner().pluginId(),
                                        "event.subscribe",
                                        null,
                                        "Event subscriber quarantined: event=" + diagnostic.eventType(),
                                        null,
                                        1L));
                    }
                },
                failure -> failureCollector.record(
                        dev.turboism.failure.RuntimeFailureDomain.EVENT,
                        new dev.turboism.failure.RuntimeFailure(
                                "EVENT_SUBSCRIBER_FAILED",
                                "ERROR",
                                "event-delivery",
                                failure.owner().pluginId(),
                                failure.operationId(),
                                null,
                                "Event subscriber failed: event=" + failure.eventType()
                                        + " exception=" + failure.exceptionType()
                                        + " advised=" + failure.advised()
                                        + (failure.message() != null ? " message=" + failure.message() : ""),
                                null,
                                1L)),
                java.time.Duration.ofSeconds(5),
                dev.turboism.ui.host.EdtDispatch::postDeferred);
        Objects.requireNonNull(parameterLifecycle, "parameterLifecycle").attachEventBroker(eventBroker);
        Objects.requireNonNull(partLifecycle, "partLifecycle").attachEventBroker(eventBroker);
        Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle").attachEventBroker(eventBroker);
        Objects.requireNonNull(hostAccess, "hostAccess").attachEventBroker(eventBroker);
        hostAccess.appearanceCoordinator().attachEventBroker(eventBroker);
        if (hostAccess.history()
                instanceof dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider history) {
            history.attachEventBroker(eventBroker);
        }
        hostAccess.nativeEditIngress().attachEventBroker(eventBroker);
        hostAccess.textureAtlasLayouts().attachEventBroker(eventBroker);
        hostAccess.textureAtlasEditorUi().attachEventBroker(eventBroker);
        if (hostAccess.sceneTable() instanceof dev.turboism.ui.table.RuntimeSceneTableService sceneTable) {
            sceneTable.attachEventBroker(eventBroker);
        }
        if (hostAccess.cubismLog() instanceof CubismLogServiceHost cubismLog) {
            cubismLog.attachEventBroker(eventBroker, scheduler);
        }
        hostAccess.mirrorRelations().attachEventBroker(eventBroker);
        hostAccess.physicsEditorCoordinator().attachEventBroker(eventBroker);
        hostAccess.previewSurfaces().attachEventBroker(eventBroker);
        mcpConnections.attachEventBroker(eventBroker);
        this.performanceProbe = new RuntimePerformanceProbeService(
                "runtime.performance", dev.turboism.permissions.PermissionChecker.allowAll(), Clock.systemUTC());
        eventBroker
                .observationBaseline(dev.turboism.sdk.performance.PerformanceProbeService.class)
                .set(performanceProbe);
        this.performanceEvents = new RuntimePerformanceEventPublisher(performanceProbe, eventBroker, scheduler);
        this.hostAccess = hostAccess;
        this.screenshotCaptureEngine = new dev.turboism.screenshot.SharedScreenshotCaptureEngine(
                hostAccess.adapters().screenshots(),
                hostAccess::modelAccess,
                () -> hostAccess.adapters().recentFiles().available()
                        ? hostAccess.adapters().recentFiles().current()
                        : null);
        this.hostReadLane = hostReadLane;
        this.log = log;
        this.failureCollector = failureCollector;
        this.effectiveLocale = Objects.requireNonNull(effectiveLocale, "effectiveLocale");
        // One session snapshot source shared by every plugin query facade and the
        // selection observer: a single invalidation-token domain lets the shared
        // observation baseline order query results against sampler results.
        this.sessionSnapshotSource = (dev.turboism.adapter.host.HostSessionSnapshotSource)
                dev.turboism.adapter.host.HostSessionSnapshotSource.forSession(
                        hostAccess.adapters().projectWorkspace(),
                        hostAccess::currentHostSelection,
                        dev.turboism.adapter.cubism.workspace.EditorForegroundState::isForeground);
        // Session-scoped selection observation on the bounded host-read lane.
        this.selectionObserver = new dev.turboism.adapter.cubism.workspace.SelectionObservationPublisher(
                sessionSnapshotSource,
                hostReadLane,
                scheduler,
                eventBroker,
                eventBroker.observationBaseline(dev.turboism.adapter.cubism.workspace.SelectionObservation.class));
        this.selectionObserver.signalDemand();
        this.projectWorkTime = new dev.turboism.worktime.RuntimeProjectWorkTimeService(
                sessionSnapshotSource,
                eventBroker,
                scheduler,
                hostReadLane,
                home.resolve("state/runtime/project-work-time.json"),
                Clock.systemUTC());
        eventBroker
                .observationBaseline(dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService.class)
                .set(projectWorkTime);
        this.projectWorkTime.start();
    }

    RuntimeEventBroker.Owner admitEventOwner(final PluginDescriptor descriptor) {
        return eventBroker.admit(descriptor);
    }

    void preflightEventContracts(final PluginDescriptor descriptor) {
        eventBroker.preflight(descriptor);
    }

    /**
     * Admits an event owner for the given plugin identifier.
     *
     * @param pluginId plugin identifier
     * @return admitted event broker owner
     */
    public RuntimeEventBroker.Owner admitEventOwner(final String pluginId) {
        return eventBroker.admit(pluginId);
    }

    /**
     * Returns the session-scoped runtime event broker.
     *
     * @return runtime event broker
     */
    public RuntimeEventBroker eventBroker() {
        return eventBroker;
    }

    /** @return the shared preview cache broker every plugin scope resolves */
    dev.turboism.recentpreview.RecentPreviewCacheRegistry recentPreviewCacheRegistry() {
        return recentPreviewCacheRegistry;
    }

    /** @return the session-shared screenshot capture engine every plugin scope delegates to */
    dev.turboism.screenshot.SharedScreenshotCaptureEngine screenshotCaptureEngine() {
        return screenshotCaptureEngine;
    }

    @Override
    public synchronized void close() {
        if (cleanup == null) {
            cleanup = new dev.turboism.cleanup.RetryableCleanup(
                    "Shared plugin service cleanup failed",
                    selectionObserver::close,
                    projectWorkTime::close,
                    performanceEvents::close,
                    performanceProbe::close,
                    mcpConnections::close,
                    recentPreviewCacheRegistry::close,
                    screenshotCaptureEngine::close,
                    () -> eventBroker
                            .observationBaseline(dev.turboism.sdk.performance.PerformanceProbeService.class)
                            .compareAndSet(performanceProbe, null),
                    () -> eventBroker
                            .observationBaseline(dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService.class)
                            .compareAndSet(projectWorkTime, null));
        }
        cleanup.close();
    }

    PreviewPluginServices create(
            final PluginDescriptor descriptor,
            final ClassLoader classLoader,
            final DisposableScope scope,
            final RuntimeEventBroker.Owner eventOwner)
            throws IOException {
        final RuntimeUiScheduler uiScheduler = new RuntimeUiScheduler(scheduler, descriptor.id());
        scope.register(uiScheduler);
        final PluginHomePaths paths = TurboismHomeLayout.create(home).plugin(descriptor.id());
        final CleanupEvidenceCollector evidence = new CleanupEvidenceCollector();
        final RuntimePluginTaskScheduler tasks = tasks(descriptor, scope, evidence);
        final Set<String> permissions = permissionIds(descriptor);
        final CorePluginContext.Dependencies dependencies =
                dependencies(descriptor, paths, uiScheduler, scope, eventOwner, classLoader);
        final RuntimePluginLocalization pluginLocalization = localization(descriptor, classLoader);
        final ExportSettingsRegistrar registrar = exportSettingsRegistrar;
        final ExportSettingsRegistration exportRegistration = registrar == null
                ? new ExportSettingsRegistration(
                        dev.turboism.sdk.cubism.export.ExportSettingsContributionService.unavailable(),
                        () -> {},
                        () -> {})
                : registrar.create(
                        descriptor,
                        Objects.requireNonNull(eventOwner, "eventOwner").key().generation(),
                        pluginLocalization,
                        scope);
        final PreviewPluginServices services = new PreviewPluginServices(
                dependencies,
                pluginLocalization,
                tasks,
                storage(descriptor, paths, permissions, tasks, scope, evidence),
                typedConfig(
                        dependencies,
                        descriptor,
                        pluginDisplayName(descriptor.name(), pluginLocalization),
                        paths,
                        permissions,
                        tasks,
                        scope,
                        evidence),
                userFiles(descriptor, paths, permissions, tasks, scope, evidence),
                hostReads(descriptor, permissions, tasks, scope),
                new dev.turboism.mcp.RuntimeMcpConnectionService(
                        descriptor.id(),
                        (permissionId, operation) -> {
                            if (!permissions.contains(permissionId)) {
                                throw new dev.turboism.sdk.permission.CubismPermissionException(
                                        "Missing required permission " + permissionId + " for " + operation);
                            }
                        },
                        mcpConnections,
                        scope,
                        eventOwner.key()),
                exportRegistration.service(),
                evidence);
        // The registry binding is removed before the guard below runs, so a dialog that is still
        // open when the plugin unloads is marked stale instead of reading a closing registry.
        exportRegistration.hostBinder().run();
        // Register last: DisposableScope closes in reverse order, so this guard runs before the
        // registry and every other plugin resource. A failed guard makes shutdown retain the
        // classloader instead of claiming a clean unload while a callback is still running.
        scope.register(exportRegistration.scopeCloseGuard());
        return services;
    }

    /**
     * Binds the host-level export-settings registrar.
     *
     * <p>Must be called at most once before any plugin is created.</p>
     *
     * @param registrar host-level export-settings registrar
     * @throws IllegalStateException if a registrar is already bound
     */
    public void bindExportSettingsRegistrar(final ExportSettingsRegistrar registrar) {
        final ExportSettingsRegistrar requested = Objects.requireNonNull(registrar, "registrar");
        if (exportSettingsRegistrar != null) {
            throw new IllegalStateException("export settings authority is already bound");
        }
        exportSettingsRegistrar = requested;
    }

    /**
     * Binds the typed plugin config factory used when creating plugin contexts.
     *
     * @param factory typed plugin config factory
     */
    public void bindTypedConfigFactory(final TypedPluginConfigFactory factory) {
        this.typedConfigFactory = Objects.requireNonNull(factory, "factory");
    }

    private CorePluginContext.Dependencies dependencies(
            final PluginDescriptor descriptor,
            final PluginHomePaths paths,
            final RuntimeUiScheduler uiScheduler,
            final DisposableScope scope,
            final RuntimeEventBroker.Owner eventOwner,
            final ClassLoader classLoader) {
        return CorePluginContext.Dependencies.builder(
                        descriptor,
                        new KernelPluginLogger(log, descriptor.id()),
                        paths,
                        uiScheduler,
                        scheduler,
                        new KernelDiagnosticReport(),
                        scope)
                .hostSnapshotSource(sessionSnapshotSource)
                .m12ReadSnapshotSource(M12ReadSnapshotSource.EMPTY)
                .uiHostStateSource(new PreviewUiHostStateSource(paths))
                .cubismAuditSink(event -> log.debug(descriptor.id(), event.toString()))
                .clock(Clock.systemUTC())
                .failureSink(failureCollector)
                .eventBroker(eventBroker)
                .eventOwner(Objects.requireNonNull(eventOwner, "eventOwner").key())
                .pluginClassLoader(Objects.requireNonNull(classLoader, "classLoader"))
                .build();
    }

    private RuntimePluginLocalization localization(final PluginDescriptor descriptor, final ClassLoader classLoader) {
        return RuntimePluginLocalization.createResolved(
                descriptor.id(),
                classLoader,
                descriptor.i18n(),
                effectiveLocale,
                diagnostic -> log.warn(descriptor.id(), diagnostic.code() + ": " + diagnostic.message()));
    }

    private RuntimePluginTaskScheduler tasks(
            final PluginDescriptor descriptor, final DisposableScope scope, final CleanupEvidenceCollector evidence) {
        return new RuntimePluginTaskScheduler(descriptor.id(), scheduler, scope, evidence, failureCollector);
    }

    private static Set<String> permissionIds(final PluginDescriptor descriptor) {
        return descriptor.permissions().stream()
                .map(permission -> permission.id())
                .collect(Collectors.toUnmodifiableSet());
    }

    private RuntimePluginStorage storage(
            final PluginDescriptor descriptor,
            final PluginHomePaths paths,
            final Set<String> permissions,
            final RuntimePluginTaskScheduler tasks,
            final DisposableScope scope,
            final CleanupEvidenceCollector evidence)
            throws IOException {
        return new RuntimePluginStorage(
                descriptor.id(), storageRoots(paths), permissions, tasks, scope, evidence, failureCollector);
    }

    private static Map<StorageRoot, Path> storageRoots(final PluginHomePaths paths) {
        return Map.of(
                StorageRoot.DATA,
                paths.dataDir(),
                StorageRoot.STATE,
                paths.stateDir(),
                StorageRoot.CACHE,
                paths.cacheDir());
    }

    /**
     * Resolves a plugin's localized display name, falling back to {@code fallback} when absent.
     *
     * @param fallback default display name from the manifest
     * @param localization plugin localization bundle
     * @return localized name or fallback
     */
    public static String pluginDisplayName(final String fallback, final PluginLocalization localization) {
        final String defaultName = Objects.requireNonNull(fallback, "fallback");
        final PluginLocalization resolved = Objects.requireNonNull(localization, "localization");
        if (!resolved.contains("plugin.name")) return defaultName;
        final String localized = resolved.text("plugin.name");
        return localized == null || localized.isBlank() ? defaultName : localized;
    }

    private dev.turboism.sdk.config.PluginConfigRegistry typedConfig(
            final CorePluginContext.Dependencies dependencies,
            final PluginDescriptor descriptor,
            final String pluginName,
            final PluginHomePaths paths,
            final Set<String> permissions,
            final RuntimePluginTaskScheduler tasks,
            final DisposableScope scope,
            final CleanupEvidenceCollector evidence) {
        final TypedPluginConfigFactory factory = typedConfigFactory;
        if (factory == null) {
            return dependencies.config();
        }
        return factory.create(
                dependencies.config(),
                descriptor.id(),
                paths.configDir(),
                permissions,
                tasks,
                scope,
                evidence,
                failureCollector,
                pluginName,
                hostAccess,
                eventBroker);
    }

    /**
     * Returns an unavailable user-file grant source for headless preview contexts.
     *
     * @param pluginId plugin identifier
     * @param failureSink failure sink
     * @param cleanupEvidence cleanup evidence collector
     * @return unavailable grant source
     */
    public static UserFileGrantSource newUserFileGrantSource(
            final String pluginId,
            final RuntimeFailureSink failureSink,
            final CleanupEvidenceCollector cleanupEvidence) {
        // The preview runtime has no host window that could carry a Swing chooser,
        // so user-file requests must report RUNTIME_UNAVAILABLE deterministically —
        // on headful machines too (an always-available Swing source would either
        // open a real chooser with nowhere to parent it or hang the plugin).
        return UserFileGrantSource.unavailable();
    }

    /**
     * The embedded host has no interactive chooser, so grants stay unavailable unless a
     * task-scoped run pins one fixed target through {@code turboism.preview.userFileFixedGrant}.
     * The property is set only by host-validation wrappers; a blank or malformed value keeps
     * the source unavailable rather than granting anything.
     *
     * @return pinned fixed-selection grant source or unavailable source
     */
    public static UserFileGrantSource userFileGrantSource() {
        final String fixed = System.getProperty("turboism.preview.userFileFixedGrant", "");
        if (fixed.isBlank()) {
            return UserFileGrantSource.unavailable();
        }
        try {
            return UserFileGrantSource.fixedSelection(Path.of(fixed));
        } catch (RuntimeException invalid) {
            return UserFileGrantSource.unavailable();
        }
    }

    private RuntimeUserFileAccessService userFiles(
            final PluginDescriptor descriptor,
            final PluginHomePaths paths,
            final Set<String> permissions,
            final RuntimePluginTaskScheduler tasks,
            final DisposableScope scope,
            final CleanupEvidenceCollector evidence) {
        // Validation probes retain their bounded noninteractive grant policy.
        // Ordinary plugins obtain paths only through an explicit user choice.
        final dev.turboism.userfile.UserFileGrantSource grants;
        if (descriptor.id().startsWith("dev.turboism.validation.")) {
            grants = ValidationFileGrants.source(descriptor.id(), paths);
        } else {
            final var chooser = new dev.turboism.userfile.SwingUserFileGrantSource();
            scope.register(chooser);
            grants = chooser;
        }
        return new RuntimeUserFileAccessService(
                descriptor.id(), permissions, grants, tasks, scope, evidence, failureCollector);
    }

    private RuntimeAsyncHostReadService hostReads(
            final PluginDescriptor descriptor,
            final Set<String> permissions,
            final RuntimePluginTaskScheduler tasks,
            final DisposableScope scope) {
        return new RuntimeAsyncHostReadService(
                descriptor.id(),
                permissions,
                ProjectWorkspaceReadSources.from(hostAccess.adapters().projectWorkspace()),
                hostReadLane,
                tasks,
                scope);
    }
}

record PreviewPluginServices(
        CorePluginContext.Dependencies dependencies,
        RuntimePluginLocalization localization,
        RuntimePluginTaskScheduler taskScheduler,
        RuntimePluginStorage pluginStorage,
        dev.turboism.sdk.config.PluginConfigRegistry typedConfig,
        RuntimeUserFileAccessService userFiles,
        RuntimeAsyncHostReadService hostReads,
        dev.turboism.sdk.mcp.McpConnectionService mcpConnections,
        dev.turboism.sdk.cubism.export.ExportSettingsContributionService exportSettings,
        CleanupEvidenceCollector cleanupEvidence) {}

/**
 * Preview UiHostStateSource that can open the plugin storage directory in the
 * host file manager and detects the active color mode from the UIManager.
 */
final class PreviewUiHostStateSource implements UiHostStateSource {

    private final PluginHomePaths paths;

    PreviewUiHostStateSource(final PluginHomePaths paths) {
        this.paths = paths;
    }

    @Override
    public void openDirectory(final dev.turboism.sdk.storage.StoragePath directory) {
        final java.nio.file.Path base = paths.dataDir();
        final java.nio.file.Path resolved =
                base.resolve(directory.relativePath()).normalize();
        if (!resolved.startsWith(base)) {
            return;
        }
        try {
            java.nio.file.Files.createDirectories(resolved);
        } catch (java.io.IOException ignored) {
            return;
        }
        if (java.awt.Desktop.isDesktopSupported()) {
            try {
                java.awt.Desktop.getDesktop().open(resolved.toFile());
            } catch (java.io.IOException ignored) {
                // Opening a directory is best-effort on the validation host.
            }
        }
    }
}
