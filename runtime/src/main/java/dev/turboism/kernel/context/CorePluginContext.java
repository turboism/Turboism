package dev.turboism.kernel.context;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.service.read.M12ReadSnapshotSource;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.failure.RuntimeFailureSink;
import dev.turboism.kernel.context.capability.CorePluginServiceFactory;
import dev.turboism.kernel.context.capability.HostCapabilityBundle;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.SdkBoundaryNarrowable;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.script.ScriptService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.ui.UiHostStateSource;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The runtime's implementation of the SDK {@link PluginContext} — the single object through which
 * one loaded plugin reaches every service it is allowed to use.
 *
 * <p>Construction is driven by a {@code Dependencies} record, so a plugin never wires up its own
 * services and never gets a reference to anything the runtime did not hand it. The context holds
 * only SDK-facing types; native Editor objects stay behind the runtime services it exposes.
 */
public final class CorePluginContext implements PluginContext, SdkBoundaryNarrowable {

    private final Dependencies dependencies;
    private final CubismContextServices cubismServices;
    private final HostCapabilityBundle hostCapabilities;
    private final List<PluginCapabilityBundle> capabilityBundles;
    private final SdkBoundaryProxy boundaryProxy;
    private volatile ScriptService scriptService = ScriptService.unavailable();
    private volatile McpConnectionService mcpConnectionService = McpConnectionService.unavailable();
    private volatile dev.turboism.sdk.performance.PerformanceProbeService performanceStatsService;
    private volatile dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService projectWorkTimeService;
    private final CorePluginInstallableService<MeshToolRegistry> meshTools =
            new CorePluginInstallableService<>("mesh tools");
    private final CorePluginInstallableService<dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry>
            autoMeshAlgorithms = new CorePluginInstallableService<>("auto-mesh algorithms");
    private final CorePluginInstallableService<dev.turboism.sdk.cubism.modeling.ModelingToolRegistry> modelingTools =
            new CorePluginInstallableService<>("modeling tools");
    private final CorePluginInstallableService<dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry>
            temporaryDeformTools = new CorePluginInstallableService<>("temporary deform tools");
    private final RuntimePluginServiceDirectory serviceDirectory = new RuntimePluginServiceDirectory();

    /**
     * Safe-mode convenience constructor using inert host adapters and default unavailable optional services.
     *
     * @param dependencies immutable plugin dependencies and registries
     */
    public CorePluginContext(final Dependencies dependencies) {
        this(dependencies, PluginContextEnvironment.safeMode().build());
    }

    /**
     * Primary environment-based composition constructor for {@link CorePluginContext}.
     *
     * @param dependencies immutable plugin dependencies and registries
     * @param environment assembled host environment and scoped services
     */
    public CorePluginContext(final Dependencies dependencies, final PluginContextEnvironment environment) {
        final CorePluginContextComposition.Composition composition =
                CorePluginContextComposition.compose(dependencies, environment);
        this.dependencies = composition.dependencies();
        this.cubismServices = composition.cubismServices();
        this.hostCapabilities = composition.hostCapabilities();
        this.capabilityBundles = composition.capabilityBundles();
        this.boundaryProxy = composition.boundaryProxy();
        final PluginContextEnvironment env = Objects.requireNonNull(environment, "environment");
        if (env.scriptService() != null) {
            this.scriptService = env.scriptService();
        }
        if (env.mcpConnectionService() != null) {
            this.mcpConnectionService = boundaryProxy.wrap(env.mcpConnectionService(), McpConnectionService.class);
        }
        installServiceDirectory();
    }

    /**
     * Registers every {@link PluginService} slot this context can resolve into the runtime
     * service directory. Suppliers read the installation fields lazily, so late installs
     * ({@link #installScriptService}, {@link #installMcpConnectionService}) and
     * scope-sealed unloads (mesh/modeling tools) stay visible without re-registration.
     * Probing mirrors the retired {@code availableServices()}: sentinel-backed slots are
     * installed only when they do not resolve to an {@code unavailable()} instance, and
     * {@code PERFORMANCE_STATS} reports installed without forcing its lazy construction.
     */
    private void installServiceDirectory() {
        serviceDirectory.installWhenPresent(
                PluginService.MODELING_TOOLS, () -> disposableScope().isSealed() ? null : modelingTools.current());
        serviceDirectory.installWhenPresent(
                PluginService.TEMPORARY_DEFORM_TOOLS,
                () -> disposableScope().isSealed() ? null : temporaryDeformTools.current());
        serviceDirectory.installWhenPresent(
                PluginService.MESH_TOOLS, () -> disposableScope().isSealed() ? null : meshTools.current());
        serviceDirectory.installWhenPresent(
                PluginService.AUTOMESH_ALGORITHMS,
                () -> disposableScope().isSealed() ? null : autoMeshAlgorithms.current());
        serviceDirectory.install(PluginService.SCRIPTS, () -> scriptService, ScriptService::unavailable);
        serviceDirectory.install(
                PluginService.MCP_CONNECTIONS,
                () -> disposableScope().isSealed() ? McpConnectionService.unavailable() : mcpConnectionService,
                McpConnectionService::unavailable);
        serviceDirectory.install(PluginService.CONFIG, dependencies::config, PluginConfigRegistry::unavailable);
        serviceDirectory.installAlways(PluginService.PERFORMANCE_STATS, this::performanceProbeService);
        serviceDirectory.install(
                PluginService.PROJECT_WORK_TIME,
                this::projectWorkTimeService,
                dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService::unavailable);

        for (final PluginCapabilityBundle bundle : capabilityBundles) {
            bundle.registerServices(serviceDirectory);
        }
    }

    /**
     * Returns the unified SDK boundary proxy shared by this plugin context and its capability
     * bundles.
     *
     * @return the shared boundary proxy
     */
    public SdkBoundaryProxy boundaryProxy() {
        return boundaryProxy;
    }

    @Override
    public PluginContext narrow(final BoundaryNarrowingPolicy narrowingPolicy) {
        return boundaryProxy.deriveNarrowed(narrowingPolicy).wrap(this, PluginContext.class);
    }

    @Override
    public PluginDescriptor descriptor() {
        return dependencies.descriptor();
    }

    @Override
    public PluginLogger logger() {
        return dependencies.logger();
    }

    @Override
    public PluginPaths paths() {
        return dependencies.paths();
    }

    @Override
    public PluginLocalization localization() {
        return hostCapabilities.localization() == null
                ? PluginContext.super.localization()
                : hostCapabilities.localization();
    }

    @Override
    public PluginTaskScheduler tasks() {
        return hostCapabilities.taskScheduler() == null
                ? PluginContext.super.tasks()
                : hostCapabilities.taskScheduler();
    }

    @Override
    public AsyncHostReadService hostReads() {
        return hostCapabilities.asyncHostReadService() == null
                ? PluginContext.super.hostReads()
                : hostCapabilities.asyncHostReadService();
    }

    @Override
    public PluginStorage storage() {
        return hostCapabilities.pluginStorage() == null
                ? PluginContext.super.storage()
                : hostCapabilities.pluginStorage();
    }

    @Override
    public ScriptService scripts() {
        return scriptService;
    }

    /**
     * Runtime composition seam; plugins cannot link to this implementation type.
     *
     * @param service script service instance bound to this context
     */
    public void installScriptService(final ScriptService service) {
        this.scriptService = Objects.requireNonNull(service, "service");
    }

    /**
     * Installs and owns this generation's directory-only mesh-tool service exactly once.
     *
     * @param service mesh-tool registry bound to this plugin generation
     */
    public void installMeshTools(final MeshToolRegistry service) {
        meshTools.install(service, disposableScope());
    }

    /**
     * Installs the independently verified, directory-only ordinary tool service once.
     *
     * @param service modeling-tool registry bound to this plugin generation
     */
    public void installModelingTools(final dev.turboism.sdk.cubism.modeling.ModelingToolRegistry service) {
        modelingTools.install(service, disposableScope());
    }

    /**
     * Installs the directory-only temporary deform tool registry once for this plugin generation.
     *
     * @param service temporary deform tool registry bound to this plugin generation
     */
    public void installTemporaryDeformTools(
            final dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry service) {
        temporaryDeformTools.install(service, disposableScope());
    }

    /**
     * Runtime composition seam; installs the independently verified auto-mesh algorithm service once.
     *
     * @param service auto-mesh algorithm registry bound to this plugin generation
     */
    public void installAutoMeshAlgorithms(
            final dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry service) {
        autoMeshAlgorithms.install(service, disposableScope());
    }

    @Override
    public PluginServiceDirectory services() {
        return serviceDirectory;
    }

    /**
     * Runtime composition seam; plugins cannot replace their permission-scoped MCP view.
     *
     * @param service permission-scoped MCP connection service bound to this context
     */
    public void installMcpConnectionService(final McpConnectionService service) {
        this.mcpConnectionService =
                boundaryProxy.wrap(Objects.requireNonNull(service, "service"), McpConnectionService.class);
    }

    @Override
    public UserFileAccessService userFiles() {
        return hostCapabilities.userFileAccessService() == null
                ? PluginContext.super.userFiles()
                : hostCapabilities.userFileAccessService();
    }

    @Override
    public CubismFacade cubism() {
        return cubismServices.cubismFacade();
    }

    @Override
    public SelectionQueryService selectionQuery() {
        return cubismServices.selectionQueryService();
    }

    @Override
    public ModelHierarchyQueryService modelHierarchyQuery() {
        return cubismServices.modelHierarchyQueryService();
    }

    @Override
    public CubismReadCapabilityService cubismRead() {
        return cubismServices.cubismReadCapabilityService();
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelObjectService modelObjects() {
        return cubismServices.modelObjectService();
    }

    /** Stops plugin-owned backup work before plugin lifecycle shutdown clears plugin state. */
    public void quiesceBackupOperations() {
        if (cubismServices.backupService()
                instanceof dev.turboism.adapter.cubism.backup.AutoBackupCoordinator coordinator) {
            coordinator.close();
        }
    }

    @Override
    public List<PluginPermission> permissions() {
        return dependencies.permissions();
    }

    @Override
    public EventBus eventBus() {
        return dependencies.eventBus();
    }

    @Override
    public ActionRegistry actions() {
        return dependencies.actions();
    }

    @Override
    public MenuRegistry menus() {
        return dependencies.menus();
    }

    @Override
    public PluginConfigRegistry config() {
        return dependencies.config();
    }

    @Override
    public UiScheduler uiScheduler() {
        return dependencies.uiScheduler();
    }

    /**
     * Lazily binds the shared per-plugin performance probe. Kept private: plugins resolve it
     * through {@link #services()} ({@link PluginService#PERFORMANCE_STATS}).
     */
    private dev.turboism.sdk.performance.PerformanceProbeService performanceProbeService() {
        synchronized (this) {
            if (performanceStatsService == null) {
                performanceStatsService = CorePluginPermissionScopedServices.performanceProbe(dependencies);
            }
            return performanceStatsService;
        }
    }

    /**
     * Lazily binds the runtime-shared work-time tracker to this plugin's permission scope.
     * Plugins resolve it through {@link #services()} ({@link PluginService#PROJECT_WORK_TIME}).
     */
    private dev.turboism.sdk.cubism.worktime.ProjectWorkTimeService projectWorkTimeService() {
        synchronized (this) {
            if (projectWorkTimeService == null) {
                projectWorkTimeService = CorePluginPermissionScopedServices.projectWorkTime(dependencies);
            }
            return projectWorkTimeService;
        }
    }

    @Override
    public DiagnosticReport diagnostics() {
        return dependencies.diagnostics();
    }

    @Override
    public DisposableScope disposableScope() {
        return dependencies.disposableScope();
    }

    /**
     * Production dependencies of a plugin context. The convenience constructor derives
     * {@link #permissions} from {@link PluginDescriptor#permissions()} and constructs the
     * runtime registries from that list. This is the only path intended for plugin loading.
     *
     * <p>The canonical record constructor accepts a caller-supplied {@code permissions} list
     * and pre-built registries; it exists for tests and internal runtime wiring only. Callers
     * outside the runtime package should never use it to load a plugin with permissions that
     * differ from its descriptor.</p>
     */
    public record Dependencies(
            PluginDescriptor descriptor,
            PluginLogger logger,
            PluginPaths paths,
            List<PluginPermission> permissions,
            EventBus eventBus,
            ActionRegistry actions,
            MenuRegistry menus,
            MainToolbarRegistry mainToolbar,
            PaletteToolbarRegistry paletteToolbar,
            PaletteFilterRegistry paletteFilter,
            ContextMenuRegistry contextMenu,
            PluginConfigRegistry config,
            UiScheduler uiScheduler,
            RuntimeScheduler runtimeScheduler,
            DiagnosticReport diagnostics,
            DisposableScope disposableScope,
            HostSnapshotSource hostSnapshotSource,
            M12ReadSnapshotSource m12ReadSnapshotSource,
            UiHostStateSource uiHostStateSource,
            Consumer<CubismFacadeAuditEvent> cubismAuditSink,
            Clock clock,
            RuntimeEventBroker eventBroker) {
        private static final HostSnapshotSource EMPTY_HOST_SNAPSHOT_SOURCE = new HostSnapshotSource() {
            private static final HostSelection EMPTY_SELECTION = new HostSelection(
                    List.of(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty());

            @Override
            public java.util.Optional<HostProject> activeProject() {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<HostDocument> activeDocument() {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<HostModel> activeModel() {
                return java.util.Optional.empty();
            }

            @Override
            public HostSelection selection() {
                return EMPTY_SELECTION;
            }

            @Override
            public boolean isHostPresent() {
                return false;
            }

            @Override
            public long invalidationToken() {
                return 0L;
            }
        };

        /**
         * Creates a fluent builder for {@link Dependencies} that derives {@link #permissions} from
         * {@link PluginDescriptor#permissions()} and constructs the runtime registries from that list.
         *
         * @param descriptor plugin descriptor
         * @param logger plugin logger
         * @param paths plugin paths
         * @param uiScheduler UI scheduler
         * @param runtimeScheduler runtime scheduler
         * @param diagnostics diagnostic report
         * @param disposableScope plugin disposable scope
         * @return a new dependencies builder
         */
        public static Builder builder(
                final PluginDescriptor descriptor,
                final PluginLogger logger,
                final PluginPaths paths,
                final UiScheduler uiScheduler,
                final RuntimeScheduler runtimeScheduler,
                final DiagnosticReport diagnostics,
                final DisposableScope disposableScope) {
            return new Builder(descriptor, logger, paths, uiScheduler, runtimeScheduler, diagnostics, disposableScope);
        }

        /**
         * Fluent builder for {@link Dependencies}.
         */
        public static final class Builder {

            private final PluginDescriptor descriptor;
            private final PluginLogger logger;
            private final PluginPaths paths;
            private final UiScheduler uiScheduler;
            private final RuntimeScheduler runtimeScheduler;
            private final DiagnosticReport diagnostics;
            private final DisposableScope disposableScope;
            private HostSnapshotSource hostSnapshotSource = EMPTY_HOST_SNAPSHOT_SOURCE;
            private M12ReadSnapshotSource m12ReadSnapshotSource = M12ReadSnapshotSource.EMPTY;
            private UiHostStateSource uiHostStateSource = UiHostStateSource.DEFAULT;
            private Consumer<CubismFacadeAuditEvent> cubismAuditSink = ignored -> {};
            private Clock clock = Clock.systemUTC();
            private RuntimeFailureSink failureSink = RuntimeFailureSink.noop();
            private RuntimeEventBroker eventBroker;
            private dev.turboism.core.event.PluginEventOwnerKey eventOwner;
            private ClassLoader pluginClassLoader;

            private Builder(
                    final PluginDescriptor descriptor,
                    final PluginLogger logger,
                    final PluginPaths paths,
                    final UiScheduler uiScheduler,
                    final RuntimeScheduler runtimeScheduler,
                    final DiagnosticReport diagnostics,
                    final DisposableScope disposableScope) {
                this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
                this.logger = Objects.requireNonNull(logger, "logger");
                this.paths = Objects.requireNonNull(paths, "paths");
                this.uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
                this.runtimeScheduler = Objects.requireNonNull(runtimeScheduler, "runtimeScheduler");
                this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
                this.disposableScope = Objects.requireNonNull(disposableScope, "disposableScope");
            }

            /**
             * Sets the host snapshot source.
             *
             * @param hostSnapshotSource host snapshot source
             * @return this builder
             */
            public Builder hostSnapshotSource(final HostSnapshotSource hostSnapshotSource) {
                this.hostSnapshotSource = Objects.requireNonNull(hostSnapshotSource, "hostSnapshotSource");
                return this;
            }

            /**
             * Sets the M12 read snapshot source.
             *
             * @param m12ReadSnapshotSource M12 read snapshot source
             * @return this builder
             */
            public Builder m12ReadSnapshotSource(final M12ReadSnapshotSource m12ReadSnapshotSource) {
                this.m12ReadSnapshotSource = Objects.requireNonNull(m12ReadSnapshotSource, "m12ReadSnapshotSource");
                return this;
            }

            /**
             * Sets the UI host state source.
             *
             * @param uiHostStateSource UI host state source
             * @return this builder
             */
            public Builder uiHostStateSource(final UiHostStateSource uiHostStateSource) {
                this.uiHostStateSource = Objects.requireNonNull(uiHostStateSource, "uiHostStateSource");
                return this;
            }

            /**
             * Sets the Cubism audit event sink.
             *
             * @param cubismAuditSink audit event consumer
             * @return this builder
             */
            public Builder cubismAuditSink(final Consumer<CubismFacadeAuditEvent> cubismAuditSink) {
                this.cubismAuditSink = Objects.requireNonNull(cubismAuditSink, "cubismAuditSink");
                return this;
            }

            /**
             * Sets the runtime clock.
             *
             * @param clock clock instance
             * @return this builder
             */
            public Builder clock(final Clock clock) {
                this.clock = Objects.requireNonNull(clock, "clock");
                return this;
            }

            /**
             * Sets the runtime failure sink.
             *
             * @param failureSink failure sink
             * @return this builder
             */
            public Builder failureSink(final RuntimeFailureSink failureSink) {
                this.failureSink = RuntimeFailureSink.require(failureSink);
                return this;
            }

            /**
             * Sets the shared runtime event broker.
             *
             * @param eventBroker runtime event broker
             * @return this builder
             */
            public Builder eventBroker(final RuntimeEventBroker eventBroker) {
                this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
                return this;
            }

            /**
             * Sets the admitted plugin event owner key.
             *
             * @param eventOwner plugin event owner key
             * @return this builder
             */
            public Builder eventOwner(final dev.turboism.core.event.PluginEventOwnerKey eventOwner) {
                this.eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
                return this;
            }

            /**
             * Sets the plugin classloader used for callback thread context classloading.
             *
             * @param pluginClassLoader plugin classloader, or {@code null}
             * @return this builder
             */
            public Builder pluginClassLoader(final ClassLoader pluginClassLoader) {
                this.pluginClassLoader = pluginClassLoader;
                return this;
            }

            /**
             * Builds the immutable {@link Dependencies} record with registries derived from the descriptor.
             *
             * @return assembled dependencies
             */
            public Dependencies build() {
                final RuntimeEventBroker effectiveBroker = eventBroker != null
                        ? eventBroker
                        : new RuntimeEventBroker(runtimeScheduler, dev.turboism.ui.host.EdtDispatch::postDeferred);
                final dev.turboism.core.event.PluginEventOwnerKey effectiveOwner =
                        eventOwner != null ? eventOwner : effectiveBroker.pluginOwner(descriptor.id());
                final List<PluginPermission> derivedPermissions =
                        CorePluginServiceFactory.permissionsFromDescriptor(descriptor);
                final CorePluginServiceFactory.DefaultServices services = CorePluginServiceFactory.defaultServices(
                        descriptor,
                        derivedPermissions,
                        paths,
                        runtimeScheduler,
                        disposableScope,
                        cubismAuditSink,
                        clock,
                        logger,
                        failureSink,
                        effectiveBroker,
                        effectiveOwner,
                        pluginClassLoader);
                return new Dependencies(
                        descriptor,
                        logger,
                        paths,
                        derivedPermissions,
                        services.eventBus(),
                        services.actions(),
                        services.menus(),
                        services.mainToolbar(),
                        services.paletteToolbar(),
                        services.paletteFilter(),
                        services.contextMenu(),
                        services.config(),
                        uiScheduler,
                        runtimeScheduler,
                        diagnostics,
                        disposableScope,
                        hostSnapshotSource,
                        m12ReadSnapshotSource,
                        uiHostStateSource,
                        cubismAuditSink,
                        clock,
                        effectiveBroker);
            }
        }

        /**
         * @param replacement the config registry to use instead of the current one
         * @return a new dependencies record identical to this one except for the config registry;
         *     this record is left unchanged
         * @throws NullPointerException if {@code replacement} is {@code null}
         */
        public Dependencies withConfig(final PluginConfigRegistry replacement) {
            return new Dependencies(
                    descriptor,
                    logger,
                    paths,
                    permissions,
                    eventBus,
                    actions,
                    menus,
                    mainToolbar,
                    paletteToolbar,
                    paletteFilter,
                    contextMenu,
                    Objects.requireNonNull(replacement, "replacement"),
                    uiScheduler,
                    runtimeScheduler,
                    diagnostics,
                    disposableScope,
                    hostSnapshotSource,
                    m12ReadSnapshotSource,
                    uiHostStateSource,
                    cubismAuditSink,
                    clock,
                    eventBroker);
        }

        /**
         * @param replacement the host snapshot source to use instead of the current one
         * @return a new dependencies record identical to this one except for the host snapshot
         *     source; this record is left unchanged
         * @throws NullPointerException if {@code replacement} is {@code null}
         */
        public Dependencies withHostSnapshotSource(final HostSnapshotSource replacement) {
            return new Dependencies(
                    descriptor,
                    logger,
                    paths,
                    permissions,
                    eventBus,
                    actions,
                    menus,
                    mainToolbar,
                    paletteToolbar,
                    paletteFilter,
                    contextMenu,
                    config,
                    uiScheduler,
                    runtimeScheduler,
                    diagnostics,
                    disposableScope,
                    Objects.requireNonNull(replacement, "replacement"),
                    m12ReadSnapshotSource,
                    uiHostStateSource,
                    cubismAuditSink,
                    clock,
                    eventBroker);
        }

        /**
         * Validates that all required context dependencies are non-null and defensively copies permissions.
         *
         * @param descriptor plugin manifest descriptor
         * @param logger plugin-scoped logger
         * @param paths plugin-scoped filesystem paths
         * @param permissions granted plugin permissions
         * @param eventBus plugin-scoped event bus
         * @param actions action registry
         * @param menus menu registry
         * @param mainToolbar main toolbar registry
         * @param paletteToolbar palette toolbar registry
         * @param paletteFilter palette filter registry
         * @param contextMenu context menu registry
         * @param config plugin configuration store
         * @param uiScheduler EDT UI scheduler
         * @param runtimeScheduler background runtime scheduler
         * @param diagnostics runtime diagnostics sink
         * @param disposableScope plugin generation disposable scope
         * @param hostSnapshotSource host model snapshot source
         * @param m12ReadSnapshotSource read-only snapshot source
         * @param uiHostStateSource UI host state source
         * @param cubismAuditSink Cubism audit sink
         * @param clock runtime clock
         * @param eventBroker runtime event broker
         */
        public Dependencies {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            logger = Objects.requireNonNull(logger, "logger");
            paths = Objects.requireNonNull(paths, "paths");
            permissions = List.copyOf(Objects.requireNonNull(permissions, "permissions"));
            eventBus = Objects.requireNonNull(eventBus, "eventBus");
            actions = Objects.requireNonNull(actions, "actions");
            menus = Objects.requireNonNull(menus, "menus");
            mainToolbar = Objects.requireNonNull(mainToolbar, "mainToolbar");
            paletteToolbar = Objects.requireNonNull(paletteToolbar, "paletteToolbar");
            paletteFilter = Objects.requireNonNull(paletteFilter, "paletteFilter");
            contextMenu = Objects.requireNonNull(contextMenu, "contextMenu");
            config = Objects.requireNonNull(config, "config");
            uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
            runtimeScheduler = Objects.requireNonNull(runtimeScheduler, "runtimeScheduler");
            diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
            disposableScope = Objects.requireNonNull(disposableScope, "disposableScope");
            hostSnapshotSource = Objects.requireNonNull(hostSnapshotSource, "hostSnapshotSource");
            m12ReadSnapshotSource = Objects.requireNonNull(m12ReadSnapshotSource, "m12ReadSnapshotSource");
            uiHostStateSource = Objects.requireNonNull(uiHostStateSource, "uiHostStateSource");
            cubismAuditSink = Objects.requireNonNull(cubismAuditSink, "cubismAuditSink");
            clock = Objects.requireNonNull(clock, "clock");
            eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        }
    }
}
