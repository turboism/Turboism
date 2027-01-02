package dev.turboism.kernel.context;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.host.HostSessionSnapshotSource;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.kernel.context.capability.CapabilityBundleInputs;
import dev.turboism.kernel.context.capability.DefaultCubismServicesFactory;
import dev.turboism.kernel.context.capability.HostCapabilityBundle;
import dev.turboism.kernel.context.capability.HostCapabilityInputs;
import dev.turboism.kernel.context.capability.HostSurfaceServiceFactory;
import dev.turboism.kernel.context.capability.MeshCapabilityBundle;
import dev.turboism.kernel.context.capability.UiCapabilityBundle;
import java.util.List;
import java.util.Objects;

/**
 * Host-service composition for one {@link CorePluginContext}.
 *
 * <p>Assembles the capability bundles a context exposes: the framework core services, the mesh and
 * UI bundles, and the host bundle, all sharing a single {@link SdkBoundaryProxy} instance so every
 * controlled SDK service and nested handle executes behind one boundary proxy layer.</p>
 */
final class CorePluginContextComposition {

    private CorePluginContextComposition() {}

    /**
     * Composes the host services a plugin context exposes.
     *
     * @param dependencies the caller's dependencies; a verified host session replaces the host
     *     snapshot source so plugins read the live session instead of a static one
     * @param environment the assembled host environment and scoped services
     * @return the composed services, shared boundary proxy, and dependencies actually bound
     */
    static Composition compose(
            final CorePluginContext.Dependencies dependencies, final PluginContextEnvironment environment) {
        Objects.requireNonNull(dependencies, "dependencies");
        final PluginContextEnvironment env = Objects.requireNonNull(environment, "environment");
        final RuntimeHostAdapterAccess hostAccess = env.hostAccess();
        final CorePluginContext.Dependencies resolvedDependencies = hostAccess == null
                ? dependencies
                : dependencies.withHostSnapshotSource(
                        dependencies.hostSnapshotSource() instanceof HostSessionSnapshotSource
                                ? dependencies.hostSnapshotSource()
                                : HostSessionSnapshotSource.forSession(
                                        hostAccess.adapters().projectWorkspace(),
                                        hostAccess::currentHostSelection,
                                        UiCapabilityBundle.editorForegroundSupplier()));
        final RuntimeHostAdapters adapters = env.hostAdapters();
        final CubismServicesFactory servicesFactory = env.servicesFactory();
        final DefaultCubismServicesFactory defaultFactory =
                servicesFactory instanceof DefaultCubismServicesAdapter a ? a.delegate() : null;
        final BoundaryPolicy.AvailabilityPolicy availabilityPolicy = new BoundaryPolicy.AvailabilityPolicy(
                defaultFactory != null ? defaultFactory.cubismEditorVersion() : java.util.Optional::empty,
                defaultFactory != null ? defaultFactory.admittedCubismCapabilities() : java.util.Set::of,
                defaultFactory != null ? defaultFactory.admittedCubismGeneration() : java.util.Optional::empty);
        final SdkBoundaryProxy boundaryProxy =
                new SdkBoundaryProxy(BoundaryPolicy.create(env.generationGate(), availabilityPolicy));
        final CubismContextServices cubismServices = servicesFactory.create(
                resolvedDependencies,
                env.taskScheduler() instanceof dev.turboism.task.RuntimePluginTaskScheduler runtimeTasks
                        ? runtimeTasks
                        : null,
                env.generationAdmission(),
                boundaryProxy);
        final CapabilityBundleInputs capabilityInputs = toCapabilityInputs(resolvedDependencies);
        final MeshCapabilityBundle meshCapabilities =
                MeshCapabilityBundle.create(hostAccess, capabilityInputs, boundaryProxy);
        final UiCapabilityBundle uiCapabilities = UiCapabilityBundle.create(
                hostAccess,
                adapters,
                capabilityInputs,
                env.localization(),
                boundaryProxy,
                env.recentPreviewCacheRegistry(),
                env.screenshotCaptureEngine(),
                env.keybindingService(),
                env.keybindingsOpener(),
                (uiPermissionChecker, uiResourceService) -> createUiHostCapabilityService(
                        hostAccess,
                        adapters,
                        resolvedDependencies,
                        env.localization(),
                        uiPermissionChecker,
                        uiResourceService));
        final HostCapabilityBundle hostCapabilities =
                HostCapabilityBundle.create(hostAccess, capabilityInputs, toHostInputs(env), boundaryProxy);
        return new Composition(
                resolvedDependencies,
                cubismServices,
                hostCapabilities,
                List.of(
                        cubismServices,
                        meshCapabilities::registerServices,
                        uiCapabilities::registerServices,
                        hostCapabilities::registerServices),
                boundaryProxy);
    }

    private static dev.turboism.sdk.ui.UiHostCapabilityService createUiHostCapabilityService(
            final RuntimeHostAdapterAccess hostAccess,
            final RuntimeHostAdapters adapters,
            final CorePluginContext.Dependencies dependencies,
            final dev.turboism.sdk.i18n.PluginLocalization localization,
            final dev.turboism.permissions.PermissionChecker uiPermissionChecker,
            final dev.turboism.sdk.ui.resource.UiResourceService uiResourceService) {
        final dev.turboism.core.event.PluginEventOwnerKey hostReadinessOwner =
                dependencies.eventBus() instanceof dev.turboism.core.event.PluginEventBus pluginEventBus
                        ? pluginEventBus.owner()
                        : dependencies
                                .eventBroker()
                                .pluginOwner(dependencies.descriptor().id());
        final dev.turboism.ui.RuntimeUiHostCapabilityService service = hostAccess == null
                ? new dev.turboism.ui.RuntimeUiHostCapabilityService(
                        uiPermissionChecker,
                        dependencies.descriptor().id(),
                        dependencies.uiHostStateSource(),
                        dependencies.disposableScope(),
                        adapters.statusToolbar(),
                        adapters.uiSurface(),
                        localization,
                        dev.turboism.ui.settings.ProcessSettingsContributions.forHost(hostAccess),
                        dependencies.logger())
                : new dev.turboism.ui.RuntimeUiHostCapabilityService(
                        uiPermissionChecker,
                        dependencies.descriptor().id(),
                        dependencies.uiHostStateSource(),
                        dependencies.disposableScope(),
                        adapters.statusToolbar(),
                        adapters.uiSurface(),
                        localization,
                        dev.turboism.ui.settings.ProcessSettingsContributions.forHost(hostAccess),
                        hostAccess.editorUiContributions(),
                        hostAccess.embeddedPanelActivation(),
                        (contributionId, callback) -> dependencies
                                .runtimeScheduler()
                                .dispatch(
                                        new dev.turboism.core.runtime.contract.PluginTask(
                                                "ui.overlay-button.click",
                                                dependencies.descriptor().id(),
                                                contributionId,
                                                "none"),
                                        callback),
                        dependencies.logger(),
                        hostAccess.editorUiContributions().bindHostReadiness(hostReadinessOwner));
        service.withUiResources(uiResourceService);
        return service;
    }

    static CapabilityBundleInputs toCapabilityInputs(final CorePluginContext.Dependencies dependencies) {
        return new CapabilityBundleInputs(
                dependencies.descriptor(),
                dependencies.logger(),
                dependencies.paths(),
                dependencies.permissions(),
                dependencies.eventBus(),
                dependencies.actions(),
                dependencies.menus(),
                dependencies.mainToolbar(),
                dependencies.paletteToolbar(),
                dependencies.paletteFilter(),
                dependencies.contextMenu(),
                dependencies.uiScheduler(),
                dependencies.runtimeScheduler(),
                dependencies.disposableScope(),
                dependencies.hostSnapshotSource(),
                dependencies.m12ReadSnapshotSource(),
                dependencies.cubismAuditSink(),
                dependencies.clock(),
                dependencies.eventBroker());
    }

    private static HostCapabilityInputs toHostInputs(final PluginContextEnvironment env) {
        return new HostCapabilityInputs(
                env.localization(),
                env.taskScheduler(),
                env.pluginStorage(),
                env.userFileAccessService(),
                env.asyncHostReadService(),
                env.runtimeSettings(),
                env.fileChooserHistory(),
                env.exportSettings(),
                env.pluginCatalogService(),
                env.pluginDevReloadService());
    }

    static CubismServicesFactory adaptFactory(final DefaultCubismServicesFactory delegate) {
        return new DefaultCubismServicesAdapter(delegate);
    }

    private static final HostSurfaceServiceFactory HOST_SURFACES = new HostSurfaceServiceFactory() {
        @Override
        public dev.turboism.sdk.ui.table.HostTableSurfaceService tableService(
                final dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator coordinator,
                final dev.turboism.core.event.PluginEventOwnerKey owner,
                final dev.turboism.sdk.plugin.DisposableScope scope) {
            return PluginScopedHostSurfaceServices.tableService(coordinator, owner, scope);
        }

        @Override
        public dev.turboism.sdk.ui.surface.HostPanelSurfaceService panelService(
                final dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator coordinator,
                final dev.turboism.core.event.PluginEventOwnerKey owner,
                final dev.turboism.sdk.plugin.DisposableScope scope) {
            return PluginScopedHostSurfaceServices.panelService(coordinator, owner, scope);
        }
    };

    private record DefaultCubismServicesAdapter(DefaultCubismServicesFactory delegate)
            implements CubismServicesFactory {

        @Override
        public CubismContextServices create(
                final CorePluginContext.Dependencies dependencies,
                final dev.turboism.task.RuntimePluginTaskScheduler pluginTasks) {
            return create(dependencies, pluginTasks, () -> true);
        }

        @Override
        public CubismContextServices create(
                final CorePluginContext.Dependencies dependencies,
                final dev.turboism.task.RuntimePluginTaskScheduler pluginTasks,
                final java.util.function.BooleanSupplier generationAdmission) {
            final SdkBoundaryProxy proxy =
                    new SdkBoundaryProxy(BoundaryPolicy.forAvailability(new BoundaryPolicy.AvailabilityPolicy(
                            delegate.cubismEditorVersion(),
                            delegate.admittedCubismCapabilities(),
                            delegate.admittedCubismGeneration())));
            return create(dependencies, pluginTasks, generationAdmission, proxy);
        }

        @Override
        public CubismContextServices create(
                final CorePluginContext.Dependencies dependencies,
                final dev.turboism.task.RuntimePluginTaskScheduler pluginTasks,
                final java.util.function.BooleanSupplier generationAdmission,
                final SdkBoundaryProxy boundaryProxy) {
            final SdkBoundaryProxy effectiveBoundaryProxy = Objects.requireNonNull(boundaryProxy, "boundaryProxy");
            final CubismContextServices services = CubismContextServices.fromBundle(delegate.create(
                    toCapabilityInputs(dependencies),
                    pluginTasks,
                    generationAdmission,
                    effectiveBoundaryProxy,
                    HOST_SURFACES));
            return CubismEditorApiAvailabilityInterceptor.intercept(services, effectiveBoundaryProxy);
        }
    }

    /**
     * The composed context state.
     *
     * @param dependencies the dependencies bound to the context, with the host snapshot source
     *     replaced when a verified host session is present
     * @param cubismServices the framework core services exposed through the SDK façade
     * @param hostCapabilities the host bundle supplying localized, scheduled and storage services
     * @param capabilityBundles every bundle whose slots the service directory registers
     * @param boundaryProxy the unified single-layer boundary proxy shared by this context
     */
    record Composition(
            CorePluginContext.Dependencies dependencies,
            CubismContextServices cubismServices,
            HostCapabilityBundle hostCapabilities,
            List<PluginCapabilityBundle> capabilityBundles,
            SdkBoundaryProxy boundaryProxy) {}
}
