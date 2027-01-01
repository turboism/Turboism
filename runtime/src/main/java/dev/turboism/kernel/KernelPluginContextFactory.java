package dev.turboism.kernel;

import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.kernel.context.BoundaryPolicy;
import dev.turboism.kernel.context.CorePluginContext;
import dev.turboism.kernel.context.PluginContextEnvironment;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonHostManager;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/** Assembles the preview-only PluginContext services owned by one plugin scope. */
final class KernelPluginContextFactory implements AutoCloseable {

    private static final String STATE_DIRECTORY = "state";
    private static final String RUNTIME_DIRECTORY = "runtime";
    private static final String AUTOMESH_PRESET_FILE = "automesh-presets.xml";
    private static final String AUTOMESH_LEGACY_PRESET_FILE = "automesh-presets.properties";
    private static final String AUTOMESH_LOG_COMPONENT = "automesh";

    private final RuntimeHostAdapterAccess hostAccess;
    private final Path home;
    private final KernelPluginServicesFactory servicesFactory;
    private final KernelLog log;
    private final PythonHostConfiguration pythonConfiguration;
    private final PythonHostManager pythonHost;
    private final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory;
    private volatile dev.turboism.pluginmanagement.RuntimePluginManagementService pluginManagement;
    private volatile dev.turboism.internal.core.KeybindingService keybindingService;
    private volatile java.util.function.BiPredicate<String, String> keybindingsOpener;
    /**
     * Session-wide auto-mesh catalog shared by every plugin generation. The native selection lives
     * here, so reloading a plugin never resets which algorithm the Auto Mesh Generate entry runs.
     */
    private final dev.turboism.automesh.AutoMeshAlgorithmCatalog autoMeshCatalog =
            new dev.turboism.automesh.AutoMeshAlgorithmCatalog();

    /**
     * Session-wide Auto Mesh selection bound to {@link #autoMeshCatalog}. The native entry reads the
     * same instance the selector row writes, so a plugin reload keeps the user's choice. The preset
     * list behind it is persisted, because a renamed preset outlives one Editor session.
     */
    private final dev.turboism.automesh.AutoMeshSelectionState autoMeshSelection;

    KernelPluginContextFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory) {
        this(
                home,
                scheduler,
                hostAccess,
                hostReadLane,
                log,
                failureCollector,
                fileChooserHistory,
                CubismHostLocale.resolve());
    }

    KernelPluginContextFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale) {
        this(
                home,
                scheduler,
                hostAccess,
                hostReadLane,
                log,
                failureCollector,
                fileChooserHistory,
                hostAccess.parameterLifecycle(),
                hostAccess.partLifecycle(),
                hostAccess.editorObjectLifecycle(),
                effectiveLocale);
    }

    KernelPluginContextFactory(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane hostReadLane,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator parameterLifecycle,
            final dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator partLifecycle,
            final dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final Locale effectiveLocale) {
        this.hostAccess = Objects.requireNonNull(hostAccess, "hostAccess");
        this.home = Objects.requireNonNull(home, "home");
        this.log = Objects.requireNonNull(log, "log");
        this.autoMeshSelection = new dev.turboism.automesh.AutoMeshSelectionState(
                autoMeshCatalog,
                new dev.turboism.automesh.AutoMeshPresetStore(
                        home.resolve(STATE_DIRECTORY).resolve(RUNTIME_DIRECTORY).resolve(AUTOMESH_PRESET_FILE),
                        home.resolve(STATE_DIRECTORY).resolve(RUNTIME_DIRECTORY).resolve(AUTOMESH_LEGACY_PRESET_FILE),
                        message -> log.warn(AUTOMESH_LOG_COMPONENT, message)));
        this.fileChooserHistory = Objects.requireNonNull(fileChooserHistory, "fileChooserHistory");
        this.pythonConfiguration = PythonHostConfiguration.resolve(home);
        this.pythonHost =
                new PythonHostManager(pythonConfiguration, diagnostic -> log.warn("python", diagnostic), scheduler);
        this.servicesFactory = new KernelPluginServicesFactory(
                home,
                scheduler,
                hostAccess,
                hostReadLane,
                log,
                failureCollector,
                Objects.requireNonNull(parameterLifecycle, "parameterLifecycle"),
                Objects.requireNonNull(partLifecycle, "partLifecycle"),
                Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle"),
                Objects.requireNonNull(effectiveLocale, "effectiveLocale"));
    }

    dev.turboism.core.event.RuntimeEventBroker eventBroker() {
        return servicesFactory.eventBroker();
    }

    void preflightEventContracts(final PluginDescriptor descriptor) {
        servicesFactory.preflightEventContracts(descriptor);
    }

    /**
     * Resolves the file-chooser history view one context receives: the shell's reserved identity
     * keeps the writable surface, every plugin gets the read-only view.
     */
    static dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistoryFor(
            final String pluginId, final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService service) {
        return dev.turboism.filechooser.FileChooserHistoryAdmission.forCaller(pluginId, service);
    }

    Object hostAccessIdentity() {
        return hostAccess;
    }

    /**
     * Defers Editor UI family reconciliation for a plugin load wave. The scope flushes
     * every armed family on close while contributions remain logically visible.
     */
    AutoCloseable deferEditorUiReconciles() {
        return hostAccess.editorUiContributions().deferReconciles();
    }

    PythonHostConfiguration pythonConfiguration() {
        return pythonConfiguration;
    }

    PythonHostManager pythonHost() {
        return pythonHost;
    }

    PluginContextBundle create(
            final PluginDescriptor descriptor, final ClassLoader pluginClassLoader, final DisposableScope scope)
            throws IOException {
        return create(descriptor, pluginClassLoader, scope, () -> true, null);
    }

    PluginContextBundle create(
            final PluginDescriptor descriptor,
            final ClassLoader pluginClassLoader,
            final DisposableScope scope,
            final BoundaryPolicy.GenerationGate generationGate)
            throws IOException {
        Objects.requireNonNull(generationGate, "generationGate");
        return create(descriptor, pluginClassLoader, scope, () -> !generationGate.isFenced(), generationGate);
    }

    PluginContextBundle create(
            final PluginDescriptor descriptor,
            final ClassLoader pluginClassLoader,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier generationAdmission)
            throws IOException {
        return create(descriptor, pluginClassLoader, scope, generationAdmission, null);
    }

    private PluginContextBundle create(
            final PluginDescriptor descriptor,
            final ClassLoader pluginClassLoader,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier generationAdmission,
            final BoundaryPolicy.GenerationGate generationGate)
            throws IOException {
        final PluginDescriptor requestedDescriptor = Objects.requireNonNull(descriptor, "descriptor");
        final ClassLoader requestedClassLoader = Objects.requireNonNull(pluginClassLoader, "pluginClassLoader");
        final DisposableScope requestedScope = Objects.requireNonNull(scope, "scope");
        final java.util.function.BooleanSupplier checkedGenerationAdmission =
                Objects.requireNonNull(generationAdmission, "generationAdmission");
        final dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner =
                servicesFactory.admitEventOwner(requestedDescriptor);
        try {
            requestedScope.register(hostAccess
                    .editorUiPluginResources()
                    .register(requestedDescriptor.id(), eventOwner.key().generation(), requestedClassLoader));
            if (eventOwner.key().generation() != 0L) {
                requestedScope.register(
                        hostAccess.editorUiPluginResources().register(requestedDescriptor.id(), requestedClassLoader));
            }
            requestedScope.register(() -> {
                eventOwner.beginClosing();
                if (!eventOwner.awaitQuiescence(java.time.Duration.ofSeconds(5))) {
                    throw new IllegalStateException(
                            "Plugin event owner did not quiesce during scope disposal: " + eventOwner.key());
                }
                eventOwner.close();
            });
            final PreviewPluginServices services =
                    servicesFactory.create(requestedDescriptor, requestedClassLoader, requestedScope, eventOwner);
            final dev.turboism.pluginmanagement.RuntimePluginManagementService management = this.pluginManagement;
            final dev.turboism.sdk.runtime.PluginCatalogService pluginCatalogService;
            final dev.turboism.sdk.runtime.PluginDevReloadService pluginDevReloadService;
            if (management != null) {
                final var permissionChecker = dev.turboism.permissions.PermissionChecker.from(
                        new dev.turboism.permissions.CubismPermissionGate(
                                requestedDescriptor.id(),
                                services.dependencies().permissions(),
                                services.dependencies().cubismAuditSink(),
                                services.dependencies().clock()));
                pluginCatalogService = new dev.turboism.pluginmanagement.catalog.RuntimePluginCatalogService(
                        requestedDescriptor.id(), permissionChecker, management);
                pluginDevReloadService = new dev.turboism.pluginmanagement.catalog.RuntimePluginDevReloadService(
                        requestedDescriptor.id(), permissionChecker, management);
            } else {
                pluginCatalogService = null;
                pluginDevReloadService = null;
            }
            final PluginContextEnvironment environment = PluginContextEnvironment.builder(hostAccess)
                    .generationAdmission(checkedGenerationAdmission)
                    .generationGate(generationGate)
                    .localization(services.localization())
                    .taskScheduler(services.taskScheduler())
                    .pluginStorage(services.pluginStorage())
                    .userFiles(services.userFiles())
                    .hostReads(services.hostReads())
                    .fileChooserHistory(fileChooserHistoryFor(requestedDescriptor.id(), fileChooserHistory))
                    .exportSettings(services.exportSettings())
                    .mcpConnectionService(services.mcpConnections())
                    .pluginCatalogService(pluginCatalogService)
                    .pluginDevReloadService(pluginDevReloadService)
                    .recentPreviewCacheRegistry(servicesFactory.recentPreviewCacheRegistry())
                    .screenshotCaptureEngine(servicesFactory.screenshotCaptureEngine())
                    .keybindingService(keybindingService)
                    .keybindingsOpener(keybindingsOpener)
                    .build();
            final CorePluginContext context =
                    new CorePluginContext(services.dependencies().withConfig(services.typedConfig()), environment);
            if (requestedDescriptor
                    .capabilities()
                    .contains(dev.turboism.adapter.cubism.mesh.RuntimeMeshToolRegistry.REQUIRED_CAPABILITY)) {
                // The runtime canvas point-and-edge session is admitted by this declaration, so a
                // plugin that declares it receives the session for its own tool.
                final boolean pointAndEdgeLayout = requestedDescriptor
                        .capabilities()
                        .contains(
                                dev.turboism.adapter.cubism.mesh.RuntimeMeshToolRegistry
                                        .POINT_AND_EDGE_LAYOUT_CAPABILITY);
                final var meshTools = new dev.turboism.adapter.cubism.mesh.RuntimeMeshToolRegistry(
                        requestedDescriptor.id(),
                        eventOwner.key().generation(),
                        eventOwner.key(),
                        dev.turboism.permissions.PermissionChecker.from(
                                new dev.turboism.permissions.CubismPermissionGate(
                                        requestedDescriptor.id(),
                                        services.dependencies().permissions(),
                                        services.dependencies().cubismAuditSink(),
                                        services.dependencies().clock())),
                        true,
                        pointAndEdgeLayout,
                        hostAccess.meshToolCoordinator(),
                        hostAccess.editorUiContributions());
                try {
                    context.installMeshTools(meshTools);
                } catch (RuntimeException | Error failure) {
                    meshTools.close();
                    throw failure;
                }
            }
            if (requestedDescriptor
                    .capabilities()
                    .contains(dev.turboism.adapter.cubism.modeling.RuntimeModelingToolRegistry.REQUIRED_CAPABILITY)) {
                final var modelingTools = new dev.turboism.adapter.cubism.modeling.RuntimeModelingToolRegistry(
                        requestedDescriptor.id(),
                        eventOwner.key().generation(),
                        dev.turboism.permissions.PermissionChecker.from(
                                new dev.turboism.permissions.CubismPermissionGate(
                                        requestedDescriptor.id(),
                                                services.dependencies().permissions(),
                                        services.dependencies().cubismAuditSink(),
                                                services.dependencies().clock())),
                        true,
                        hostAccess.modelingToolCoordinator(),
                        hostAccess.editorUiContributions());
                try {
                    context.installModelingTools(modelingTools);
                } catch (RuntimeException | Error failure) {
                    modelingTools.close();
                    throw failure;
                }
            }
            if (requestedDescriptor
                    .capabilities()
                    .contains(dev.turboism.automesh.RuntimeAutoMeshAlgorithmRegistry.REQUIRED_CAPABILITY)) {
                final var autoMeshAlgorithms = new dev.turboism.automesh.RuntimeAutoMeshAlgorithmRegistry(
                        requestedDescriptor.id(),
                        eventOwner.key().generation(),
                        dev.turboism.permissions.PermissionChecker.from(
                                new dev.turboism.permissions.CubismPermissionGate(
                                        requestedDescriptor.id(),
                                        services.dependencies().permissions(),
                                        services.dependencies().cubismAuditSink(),
                                        services.dependencies().clock())),
                        true,
                        autoMeshCatalog,
                        autoMeshSelection);
                try {
                    context.installAutoMeshAlgorithms(autoMeshAlgorithms);
                } catch (RuntimeException | Error failure) {
                    autoMeshAlgorithms.close();
                    throw failure;
                }
            }
            context.installScriptService(new dev.turboism.script.RuntimeScriptService(
                    home,
                    context,
                    requestedScope,
                    pythonHost,
                    diagnostic -> log.warn(requestedDescriptor.id(), diagnostic)));
            final var temporaryDeformTools =
                    new dev.turboism.adapter.cubism.temporarydeform.RuntimeTemporaryDeformToolRegistry(
                            requestedDescriptor.id(),
                            eventOwner.key().generation(),
                            dev.turboism.permissions.PermissionChecker.from(
                                    new dev.turboism.permissions.CubismPermissionGate(
                                            requestedDescriptor.id(),
                                            services.dependencies().permissions(),
                                            services.dependencies().cubismAuditSink(),
                                            services.dependencies().clock())),
                            hostAccess.temporaryDeformCoordinator(),
                            hostAccess.editorUiContributions());
            try {
                context.installTemporaryDeformTools(temporaryDeformTools);
            } catch (RuntimeException | Error failure) {
                temporaryDeformTools.close();
                throw failure;
            }
            return new PluginContextBundle(context, services.localization(), services.cleanupEvidence(), eventOwner);
        } catch (IOException | RuntimeException | Error failure) {
            // @containment-exempt: closes eventOwner before rethrowing primary failure with fatal prioritized
            Throwable toThrow = failure;
            eventOwner.beginClosing();
            if (eventOwner.awaitQuiescence(java.time.Duration.ZERO)) {
                try {
                    eventOwner.close();
                } catch (RuntimeException | Error cleanupFailure) {
                    // @containment-exempt: eventOwner close failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            if (toThrow instanceof IOException ioException) {
                throw ioException;
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    /**
     * @return the session Auto Mesh selection the native entry and the selector row share; the
     *     instance is stable for the runtime's lifetime
     */
    dev.turboism.automesh.AutoMeshSelectionState autoMeshSelection() {
        return autoMeshSelection;
    }

    private dev.turboism.cleanup.RetryableCleanup cleanup;

    @Override
    public synchronized void close() {
        if (cleanup == null) {
            cleanup = new dev.turboism.cleanup.RetryableCleanup(
                    "Plugin context service cleanup failed", servicesFactory::close, pythonHost::close);
        }
        cleanup.close();
    }

    /** Forwards the host-level export-settings authority to the per-plugin services factory. */
    void bindExportSettingsAuthority(
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority) {
        servicesFactory.bindExportSettingsAuthority(authority);
    }

    /** Binds the runtime plugin management service for per-plugin catalog and dev reload facades. */
    void bindPluginManagement(final dev.turboism.pluginmanagement.RuntimePluginManagementService management) {
        this.pluginManagement = Objects.requireNonNull(management, "management");
    }

    /** Binds the runtime keybinding service and controlled Keybindings window opener. */
    void bindKeybindings(
            final dev.turboism.internal.core.KeybindingService keybindingService,
            final java.util.function.BiPredicate<String, String> keybindingsOpener) {
        this.keybindingService = Objects.requireNonNull(keybindingService, "keybindingService");
        this.keybindingsOpener = Objects.requireNonNull(keybindingsOpener, "keybindingsOpener");
    }

    /**
     * Returns the session auto-mesh catalog.
     *
     * <p>The native selector row and the dispatch guard read the same catalog, so the algorithm a
     * user picks is exactly the algorithm a confirmation runs. The catalog outlives every plugin
     * generation, which is what keeps the selection across a plugin reload.</p>
     *
     * @return the session catalog
     */
    dev.turboism.automesh.AutoMeshAlgorithmCatalog autoMeshCatalog() {
        return autoMeshCatalog;
    }
}

record PluginContextBundle(
        CorePluginContext context,
        RuntimePluginLocalization localization,
        CleanupEvidenceCollector cleanupEvidence,
        dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner) {
    PluginContextBundle {
        context = Objects.requireNonNull(context, "context");
        localization = Objects.requireNonNull(localization, "localization");
        cleanupEvidence = Objects.requireNonNull(cleanupEvidence, "cleanupEvidence");
        eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
    }
}
