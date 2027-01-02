package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.cubism.service.log.CubismLogServiceHost;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.hostread.AsyncHostReadService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.CubismLogService;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Immutable capability bundle holding host, environment and auxiliary runtime services for a plugin context.
 *
 * @param localization plugin localization service
 * @param taskScheduler plugin task scheduler
 * @param pluginStorage plugin storage service
 * @param userFileAccessService user file access service
 * @param asyncHostReadService async host read service
 * @param cubismLogService Cubism log service
 * @param runtimeSettings runtime settings service
 * @param fileChooserHistory file-chooser history service, or {@code null}
 * @param exportSettings export-settings contribution service
 * @param pluginCatalog plugin catalog service
 * @param pluginDevReload plugin dev-reload service
 */
public record HostCapabilityBundle(
        PluginLocalization localization,
        PluginTaskScheduler taskScheduler,
        PluginStorage pluginStorage,
        UserFileAccessService userFileAccessService,
        AsyncHostReadService asyncHostReadService,
        CubismLogService cubismLogService,
        RuntimeSettingsService runtimeSettings,
        FileChooserHistoryService fileChooserHistory,
        ExportSettingsContributionService exportSettings,
        PluginCatalogService pluginCatalog,
        PluginDevReloadService pluginDevReload) {

    /**
     * Assembles host, environment, and auxiliary runtime services for a plugin context.
     *
     * @param hostAccess verified host adapter access, or {@code null} in safe mode
     * @param dependencies plugin capability inputs
     * @param env environment-supplied host services
     * @param boundaryProxy shared SDK boundary service gateway
     * @return assembled host capability bundle
     */
    public static HostCapabilityBundle create(
            final RuntimeHostAdapterAccess hostAccess,
            final CapabilityBundleInputs dependencies,
            final HostCapabilityInputs env,
            final BoundaryServiceGateway boundaryProxy) {
        Objects.requireNonNull(dependencies, "dependencies");
        Objects.requireNonNull(boundaryProxy, "boundaryProxy");
        final PluginLocalization localization = env.localization();
        final PluginTaskScheduler taskScheduler = env.taskScheduler();
        final PluginStorage pluginStorage = env.pluginStorage();
        final UserFileAccessService userFileAccessService = env.userFileAccessService();
        final AsyncHostReadService asyncHostReadService = env.asyncHostReadService();
        final CubismLogService rawCubismLog = hostAccess == null ? null : hostAccess.cubismLog();
        final CubismLogService cubismLogService;
        if (rawCubismLog == null || !rawCubismLog.isAvailable()) {
            cubismLogService = CubismLogService.unavailable();
        } else {
            final PermissionChecker logPermissionChecker = PermissionChecker.from(new CubismPermissionGate(
                    dependencies.descriptor().id(),
                    dependencies.permissions(),
                    dependencies.cubismAuditSink(),
                    dependencies.clock()));
            final DisposableScope scope = dependencies.disposableScope();
            final PluginEventOwnerKey pluginEventOwner =
                    dependencies.eventBus() instanceof PluginEventBus pluginEventBus
                            ? pluginEventBus.owner()
                            : dependencies
                                    .eventBroker()
                                    .pluginOwner(dependencies.descriptor().id());
            final CubismLogService scopedLog =
                    new PluginScopedCubismLogService(rawCubismLog, dependencies.eventBroker(), pluginEventOwner, scope);
            boundaryProxy.registerServiceGate(
                    CubismLogService.class,
                    logPermissionChecker,
                    scope,
                    () -> !scope.isSealed(),
                    ServiceGateInstaller.rowsFor(CubismLogService.class),
                    false);
            cubismLogService = boundaryProxy.wrap(scopedLog, CubismLogService.class);
        }
        final RuntimeSettingsService runtimeSettings = env.runtimeSettings();
        final FileChooserHistoryService fileChooserHistory = env.fileChooserHistory() == null
                ? null
                : boundaryProxy.wrap(env.fileChooserHistory(), FileChooserHistoryService.class);
        final ExportSettingsContributionService exportSettings = env.exportSettings() == null
                ? ExportSettingsContributionService.unavailable()
                : boundaryProxy.wrap(env.exportSettings(), ExportSettingsContributionService.class);
        final PluginCatalogService pluginCatalog = env.pluginCatalogService() == null
                ? PluginCatalogService.unavailable()
                : boundaryProxy.wrap(env.pluginCatalogService(), PluginCatalogService.class);
        final PluginDevReloadService pluginDevReload = env.pluginDevReloadService() == null
                ? PluginDevReloadService.unavailable()
                : boundaryProxy.wrap(env.pluginDevReloadService(), PluginDevReloadService.class);

        return new HostCapabilityBundle(
                localization,
                taskScheduler,
                pluginStorage,
                userFileAccessService,
                asyncHostReadService,
                cubismLogService,
                runtimeSettings,
                fileChooserHistory,
                exportSettings,
                pluginCatalog,
                pluginDevReload);
    }

    /**
     * Registers all services provided by this bundle into the given service directory registrar.
     *
     * @param directory service directory registrar
     */
    public void registerServices(final ServiceDirectoryRegistrar directory) {
        directory.install(PluginService.LOCALIZATION, () -> localization, PluginLocalization::unavailable);
        directory.install(PluginService.TASKS, () -> taskScheduler, PluginTaskScheduler::unavailable);
        directory.install(PluginService.HOST_READS, () -> asyncHostReadService, AsyncHostReadService::unavailable);
        directory.install(PluginService.STORAGE, () -> pluginStorage, PluginStorage::unavailable);
        directory.install(PluginService.USER_FILES, () -> userFileAccessService, UserFileAccessService::unavailable);
        directory.install(PluginService.CUBISM_LOG, () -> cubismLogService, CubismLogService::unavailable);
        directory.install(PluginService.RUNTIME_SETTINGS, () -> runtimeSettings, RuntimeSettingsService::unavailable);
        directory.install(
                PluginService.FILE_CHOOSER_HISTORY, () -> fileChooserHistory, FileChooserHistoryService::unavailable);
        directory.install(
                PluginService.EXPORT_SETTINGS, () -> exportSettings, ExportSettingsContributionService::unavailable);
        directory.install(PluginService.PLUGIN_CATALOG, () -> pluginCatalog, PluginCatalogService::unavailable);
        directory.install(PluginService.PLUGIN_DEV_RELOAD, () -> pluginDevReload, PluginDevReloadService::unavailable);
    }

    private static final class PluginScopedCubismLogService implements CubismLogService {

        private final CubismLogService delegate;
        private final RuntimeEventBroker eventBroker;
        private final PluginEventOwnerKey owner;
        private final DisposableScope scope;
        private final AtomicBoolean filterCleanupRegistered = new AtomicBoolean();
        private final AtomicReference<LogFilter> fallbackPreviousFilter = new AtomicReference<>();
        private final AtomicReference<LogFilter> fallbackAppliedFilter = new AtomicReference<>();

        private PluginScopedCubismLogService(
                final CubismLogService delegate,
                final RuntimeEventBroker eventBroker,
                final PluginEventOwnerKey owner,
                final DisposableScope scope) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.eventBroker = eventBroker;
            this.owner = Objects.requireNonNull(owner, "owner");
            this.scope = Objects.requireNonNull(scope, "scope");
        }

        @Override
        public Registration subscribe(final Consumer<LogEntry> listener) {
            if (delegate instanceof CubismLogServiceHost host) {
                if (eventBroker == null || host.attachedEventBroker() == eventBroker) {
                    return host.subscribe(owner, listener);
                }
                return host.subscribe(eventBroker, owner, listener);
            }
            return delegate.subscribe(listener);
        }

        @Override
        public void setFilter(final LogFilter filter) {
            final LogFilter target = Objects.requireNonNull(filter, "filter");
            if (delegate instanceof CubismLogServiceHost host) {
                registerFilterCleanup(() -> host.clearPluginFilter(owner));
                host.setPluginFilter(owner, target);
                return;
            }
            final LogFilter current = delegate.filter();
            fallbackPreviousFilter.compareAndSet(null, current == null ? LogFilter.all() : current);
            fallbackAppliedFilter.set(target);
            registerFilterCleanup(() -> {
                final LogFilter applied = fallbackAppliedFilter.getAndSet(null);
                final LogFilter previous = fallbackPreviousFilter.getAndSet(null);
                if (applied != null && previous != null && Objects.equals(delegate.filter(), applied)) {
                    delegate.setFilter(previous);
                }
            });
            delegate.setFilter(target);
        }

        @Override
        public LogFilter filter() {
            return delegate.filter();
        }

        @Override
        public boolean isAvailable() {
            return delegate.isAvailable();
        }

        private void registerFilterCleanup(final Runnable cleanup) {
            if (filterCleanupRegistered.compareAndSet(false, true)) {
                try {
                    scope.register(cleanup::run);
                } catch (RuntimeException | Error failure) {
                    filterCleanupRegistered.set(false);
                    throw failure;
                }
            }
        }
    }
}
