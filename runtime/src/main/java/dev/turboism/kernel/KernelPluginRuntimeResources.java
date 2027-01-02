package dev.turboism.kernel;

import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHookRegistry;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.hostread.SharedAsyncHostReadLane;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.kernel.lifecycle.PluginLifecycleEvents;
import dev.turboism.kernel.lifecycle.PluginLifecycleLane;
import dev.turboism.kernel.lifecycle.RetainedPluginGenerations;
import dev.turboism.kernel.logging.RuntimeCrashFaultRegistry;
import dev.turboism.kernel.wiring.KernelHostFeatureServices;
import dev.turboism.kernel.wiring.KernelPluginContextFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Owns the preview runtime resources shared by loading and shutdown. */
record KernelPluginRuntimeResources(
        SharedAsyncHostReadLane hostReadLane,
        RuntimeFailureCollector failureCollector,
        KernelPluginLoadCoordinator loadCoordinator,
        KernelPluginShutdown shutdown,
        dev.turboism.pluginmanagement.RuntimePluginManagementService pluginManagement,
        KernelPluginContextFactory contextFactory,
        dev.turboism.sdk.runtime.RuntimeSettingsService runtimeSettings,
        dev.turboism.internal.core.CubismJvmSettingsService cubismJvmSettings,
        dev.turboism.internal.core.OptimizationSettingsService optimizationSettings,
        dev.turboism.internal.core.CoreUpdateService updateService,
        PluginLifecyclePolicy lifecyclePolicy,
        PluginLifecycleLane lifecycleLane,
        RetainedPluginGenerations retention,
        RuntimeCrashFaultRegistry crashFaults,
        AutoCloseable archiveLifecycleCleanup) {
    static KernelPluginRuntimeResources create(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final LocalPluginRuntime.PluginCloseHook pluginCloseHook,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory) {
        return create(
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
                fileChooserHistory,
                CubismHostLocale.resolve(),
                null);
    }

    static KernelPluginRuntimeResources create(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final LocalPluginRuntime.PluginCloseHook pluginCloseHook,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final PluginLifecyclePolicy lifecyclePolicy) {
        return create(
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
                fileChooserHistory,
                effectiveLocale,
                lifecyclePolicy,
                false);
    }

    static KernelPluginRuntimeResources create(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final LocalPluginRuntime.PluginCloseHook pluginCloseHook,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final PluginLifecyclePolicy lifecyclePolicy,
            final boolean sessionSafeMode) {
        final Path normalizedHome =
                Objects.requireNonNull(home, "home").toAbsolutePath().normalize();
        final SharedAsyncHostReadLane lane = new SharedAsyncHostReadLane(32);
        final RuntimeScheduler runtimeScheduler = Objects.requireNonNull(scheduler, "scheduler");
        final RuntimeHostAdapterAccess runtimeHostAccess = Objects.requireNonNull(hostAccess, "hostAccess");
        final KernelLog runtimeLog = Objects.requireNonNull(log, "log");
        final RuntimeFailureCollector collector = Objects.requireNonNull(failureCollector, "failureCollector");
        final ParameterLifecycleCoordinator runtimeParameterLifecycle =
                Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
        final ParameterHookRegistry parameterHookRegistry = new ParameterHookRegistry(runtimeParameterLifecycle);
        final PartHookRegistry partHookRegistry =
                new PartHookRegistry(Objects.requireNonNull(partLifecycle, "partLifecycle"));
        final EditorObjectHookRegistry editorObjectHookRegistry =
                new EditorObjectHookRegistry(Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle"));
        final ProjectFileLifecycleCoordinator runtimeProjectFileLifecycle =
                Objects.requireNonNull(projectFileLifecycle, "projectFileLifecycle");
        final EditorLifecycleCoordinator runtimeEditorLifecycle =
                Objects.requireNonNull(editorLifecycleEvents, "editorLifecycleEvents");
        final ProjectLifecycleHookRegistry projectLifecycleHookRegistry =
                new ProjectLifecycleHookRegistry(runtimeProjectFileLifecycle, runtimeEditorLifecycle);
        return assemble(
                normalizedHome,
                runtimeScheduler,
                runtimeHostAccess,
                lane,
                runtimeLog,
                collector,
                pluginCloseHook,
                loaded,
                parameterHookRegistry,
                partHookRegistry,
                editorObjectHookRegistry,
                projectLifecycleHookRegistry,
                fileChooserHistory,
                Objects.requireNonNull(effectiveLocale, "effectiveLocale"),
                lifecyclePolicy == null ? PluginLifecyclePolicy.production() : lifecyclePolicy,
                sessionSafeMode);
    }

    private static KernelPluginRuntimeResources assemble(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeHostAdapterAccess hostAccess,
            final SharedAsyncHostReadLane lane,
            final KernelLog log,
            final RuntimeFailureCollector failureCollector,
            final LocalPluginRuntime.PluginCloseHook pluginCloseHook,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final ParameterHookRegistry parameterHookRegistry,
            final PartHookRegistry partHookRegistry,
            final EditorObjectHookRegistry editorObjectHookRegistry,
            final ProjectLifecycleHookRegistry projectLifecycleHookRegistry,
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory,
            final Locale effectiveLocale,
            final PluginLifecyclePolicy lifecyclePolicy,
            final boolean sessionSafeMode) {
        final dev.turboism.pluginmanagement.RuntimePluginManagementService pluginManagement =
                dev.turboism.pluginmanagement.RuntimePluginManagementService.withMetadataLocale(
                        home,
                        () -> loaded.stream()
                                .map(plugin -> {
                                    final var descriptor = plugin.runtime().descriptor();
                                    final var metadata = localizedMetadata(
                                            plugin.localization(), descriptor.name(), descriptor.description());
                                    return new dev.turboism.internal.core.CorePluginManagement.PluginInfo(
                                            descriptor.id(),
                                            metadata.name(),
                                            descriptor.version(),
                                            metadata.description(),
                                            plugin.runtime().state().name(),
                                            plugin.runtime().state()
                                                            == dev.turboism.core.lifecycle.PluginLifecycleState.ENABLED
                                                    ? "ENABLED"
                                                    : "DISABLED",
                                            false,
                                            java.util.Optional.empty(),
                                            dev.turboism.pluginmanagement.PluginCategoryRegistry.presentation(
                                                    descriptor.id(),
                                                    descriptor.category(),
                                                    diagnostic -> log.warn(
                                                            "plugin-management",
                                                            diagnostic.code() + ": " + diagnostic.message())),
                                            java.util.List.copyOf(descriptor.tags()),
                                            descriptor.authors().stream()
                                                    .map(author ->
                                                            new dev.turboism.internal.core.CorePluginManagement.Author(
                                                                    author.name(), author.email()))
                                                    .toList(),
                                            plugin.loadProfile()
                                                    .map(profile ->
                                                            new dev.turboism.internal.core.CorePluginManagement
                                                                    .StartupMetrics(
                                                                    profile.loadMillis(),
                                                                    profile.edtCalls(),
                                                                    profile.edtWaitMillis(),
                                                                    profile.phaseTimeline())));
                                })
                                .toList(),
                        (dev.turboism.pluginmanagement.RuntimePluginManagementService.MetadataLocaleProvider)
                                () -> effectiveLocale,
                        message -> log.warn("plugin-management", message));
        final KernelPluginContextFactory contextFactory = new KernelPluginContextFactory(
                home,
                scheduler,
                hostAccess,
                lane,
                log,
                failureCollector,
                fileChooserHistory,
                parameterHookRegistry.coordinator(),
                partHookRegistry.coordinator(),
                editorObjectHookRegistry.coordinator(),
                effectiveLocale);
        contextFactory.bindPluginManagement(
                (pluginId, permissionChecker) -> new KernelPluginContextFactory.PluginManagementFacades(
                        new dev.turboism.pluginmanagement.catalog.RuntimePluginCatalogService(
                                pluginId, permissionChecker, pluginManagement),
                        new dev.turboism.pluginmanagement.catalog.RuntimePluginDevReloadService(
                                pluginId, permissionChecker, pluginManagement)));
        contextFactory.bindTypedConfigFactory(
                (baseConfig,
                        pluginId,
                        configDir,
                        permissions,
                        tasks,
                        scope,
                        evidence,
                        collector,
                        pluginName,
                        adapterAccess,
                        broker) -> new dev.turboism.config.RuntimeTypedPluginConfigRegistry(
                        baseConfig,
                        pluginId,
                        configDir,
                        permissions,
                        tasks,
                        scope,
                        evidence,
                        collector,
                        pluginName,
                        dev.turboism.ui.settings.ProcessSettingsContributions.forHost(adapterAccess)::register,
                        broker));
        projectLifecycleHookRegistry.projectFiles().attachEventBroker(contextFactory.eventBroker());
        projectLifecycleHookRegistry.editor().attachEventBroker(contextFactory.eventBroker());
        final dev.turboism.core.event.RuntimeEventBroker sessionEventBroker = contextFactory.eventBroker();
        final AutoCloseable archiveLifecycleCleanup = KernelHostFeatureServices.bindArchiveLifecycle(
                projectLifecycleHookRegistry.projectFiles(),
                editorObjectHookRegistry.coordinator().exportLifecycle(),
                sessionEventBroker);
        final dev.turboism.config.RuntimeSettingsFileService runtimeSettings =
                new dev.turboism.config.RuntimeSettingsFileService(
                        home,
                        hostAccess.dockMaintenance()::cleanEmptyDocks,
                        log::setMinimumLevel,
                        log::setMaxStorageMiB,
                        message -> log.warn("config", message),
                        KernelHostFeatureServices.archiveSettingsApplier());
        final dev.turboism.sdk.runtime.RuntimeSettings settings = runtimeSettings.read();
        log.setMinimumLevel(settings.logLevel());
        log.setMaxStorageMiB(settings.maxLogStorageMiB());
        KernelHostFeatureServices.applyArchiveSettings(settings);
        final dev.turboism.config.CubismJvmSettingsFileService cubismJvmSettings =
                new dev.turboism.config.CubismJvmSettingsFileService(home, message -> log.warn("config", message));
        final dev.turboism.config.OptimizationSettingsFileService optimizationSettings =
                new dev.turboism.config.OptimizationSettingsFileService(home);
        final dev.turboism.update.RuntimeUpdateService updateService =
                dev.turboism.update.RuntimeUpdateService.channelAware(
                        home,
                        scheduler,
                        runtimeSettings,
                        dev.turboism.update.HttpUpdateTransport::new,
                        java.time.Clock.systemUTC(),
                        dev.turboism.update.InstalledBuild.current(),
                        dev.turboism.update.RuntimeUpdateService.STARTUP_DELAY,
                        dev.turboism.update.RuntimeUpdateService.AUTOMATIC_INTERVAL,
                        // A failed check must leave a trace: the user-visible state is deliberately vague
                        // (unavailable), so the reason belongs in the log rather than nowhere at all.
                        message -> log.warn("updates", message));
        updateService.attachEventBroker(contextFactory.eventBroker());
        updateService.bindSessionSafeMode(sessionSafeMode);
        final dev.turboism.internal.core.CoreFrameworkUpdates frameworkUpdates =
                dev.turboism.update.RuntimeFrameworkUpdates.createConfigured(
                        home, updateService, message -> log.warn("updates", message));
        if (frameworkUpdates instanceof dev.turboism.update.RuntimeFrameworkUpdates runtimeFrameworkUpdates) {
            runtimeFrameworkUpdates.attachEventBroker(contextFactory.eventBroker());
        }
        updateService.bindFrameworkUpdates(frameworkUpdates);
        final java.util.function.Supplier<dev.turboism.core.FrameworkBuildInfo.Channel> activeChannelSupplier =
                () -> dev.turboism.update.UpdatePreferencesStore.toFrameworkChannel(updateService.updateChannel());
        pluginManagement.bindChannelSupplier(activeChannelSupplier);
        final dev.turboism.pluginmanagement.RuntimePluginAutoUpdater pluginAutoUpdater =
                new dev.turboism.pluginmanagement.RuntimePluginAutoUpdater(
                        home,
                        scheduler,
                        runtimeSettings,
                        activeChannelSupplier,
                        hostAccess::cubismEditorVersion,
                        message -> log.warn("plugin-updates", message));
        pluginAutoUpdater.attachEventBroker(contextFactory.eventBroker());
        pluginAutoUpdater.bindSessionSafeMode(sessionSafeMode);
        pluginManagement.bindAutoUpdater(pluginAutoUpdater);
        final PluginLifecycleLane lifecycleLane = new PluginLifecycleLane(lifecyclePolicy.toBounds());
        final RetainedPluginGenerations retention =
                new RetainedPluginGenerations(lifecycleLane, lifecyclePolicy.toBounds(), log);
        final RuntimeCrashFaultRegistry crashFaults = new RuntimeCrashFaultRegistry();
        // The shutdown is assembled before the coordinator so dependency rollback can reach it.
        final KernelPluginShutdown shutdown = new KernelPluginShutdown(
                log,
                Objects.requireNonNull(pluginCloseHook, "pluginCloseHook"),
                parameterHookRegistry,
                partHookRegistry,
                editorObjectHookRegistry,
                projectLifecycleHookRegistry,
                lifecycleLane,
                lifecyclePolicy,
                retention,
                new PluginLifecycleEvents(contextFactory.eventBroker(), log));
        final KernelPluginLoadCoordinator coordinator = new KernelPluginLoadCoordinator(
                home,
                home.resolve("plugins"),
                contextFactory,
                log,
                loaded,
                parameterHookRegistry,
                partHookRegistry,
                editorObjectHookRegistry,
                projectLifecycleHookRegistry,
                lifecycleLane,
                lifecyclePolicy,
                retention,
                shutdown,
                crashFaults,
                sessionSafeMode);
        pluginManagement.bindHotReloadCoordinator(coordinator.hotReloadCoordinator());
        pluginManagement.bindSessionSafeMode(sessionSafeMode);
        pluginManagement.bindCubismVersion(hostAccess::cubismEditorVersion);
        pluginManagement.bindStartupSummary(() -> coordinator
                .lastStartupSummary()
                .map(summary -> new dev.turboism.internal.core.CorePluginManagement.StartupSummary(
                        summary.loadWindowMillis(), summary.workerBusyMillis(), summary.edtWaitMillis())));
        contextFactory.pythonHost().setPluginCrashListener((pluginId, reason) -> {
            log.warn(pluginId, "Python plugin worker terminated unexpectedly; unloading plugin: " + reason);
            coordinator.hotReloadCoordinator().unloadCrashedPlugin(pluginId, reason);
        });
        return new KernelPluginRuntimeResources(
                lane,
                failureCollector,
                coordinator,
                shutdown,
                pluginManagement,
                contextFactory,
                runtimeSettings,
                cubismJvmSettings,
                optimizationSettings,
                updateService,
                lifecyclePolicy,
                lifecycleLane,
                retention,
                crashFaults,
                archiveLifecycleCleanup);
    }

    /**
     * Forwards the host-level export-settings authority to the plugin context factory.
     *
     * <p>Called once by the owning runtime before any plugin is loaded.</p>
     */
    void bindExportSettingsAuthority(
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority) {
        final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority requested =
                Objects.requireNonNull(authority, "authority");
        contextFactory.bindExportSettingsRegistrar(
                KernelProtectedExportFactory.exportSettingsRegistrar(() -> requested));
    }

    private static Metadata localizedMetadata(
            final dev.turboism.sdk.i18n.PluginLocalization localization,
            final String fallbackName,
            final String fallbackDescription) {
        return new Metadata(
                localized(localization, "plugin.name", fallbackName),
                localized(localization, "plugin.description", fallbackDescription));
    }

    private static String localized(
            final dev.turboism.sdk.i18n.PluginLocalization localization, final String key, final String fallback) {
        try {
            if (localization.contains(key)) {
                final String value = localization.text(key);
                if (value != null && !value.isBlank()) return value;
            }
        } catch (RuntimeException ignored) {
            // Optional metadata localization must never hide a plugin from management.
        }
        return fallback;
    }

    private record Metadata(String name, String description) {}

    static java.util.Map<String, String> loadFailuresById(
            final LocalPluginRuntime.LoadReport report, final RuntimeCrashFaultRegistry crashFaults) {
        final java.util.Map<String, String> runtimeCrashes = crashFaults.failureDetailsById();
        if (report == null && runtimeCrashes.isEmpty()) {
            return java.util.Map.of();
        }
        final java.util.Map<String, String> failures = new java.util.LinkedHashMap<>();
        if (report != null) {
            for (final LocalPluginRuntime.PluginFailure failure : report.failures()) {
                final String message =
                        failure.message() == null ? "" : failure.message().strip();
                failures.put(failure.pluginId(), message.isEmpty() ? failure.code() : message);
            }
        }
        failures.putAll(runtimeCrashes);
        return failures;
    }

    static java.util.Map<String, String> loadFailureCodesById(
            final LocalPluginRuntime.LoadReport report, final RuntimeCrashFaultRegistry crashFaults) {
        final java.util.Map<String, String> runtimeCrashCodes = crashFaults.failureCodesById();
        if (report == null && runtimeCrashCodes.isEmpty()) {
            return java.util.Map.of();
        }
        final java.util.Map<String, String> codes = new java.util.LinkedHashMap<>();
        if (report != null) {
            for (final LocalPluginRuntime.PluginFailure failure : report.failures()) {
                if (failure.code() != null && !failure.code().isBlank()) {
                    codes.put(failure.pluginId(), failure.code().strip());
                }
            }
        }
        codes.putAll(runtimeCrashCodes);
        return codes;
    }

    static String pluginDisplayName(
            final List<dev.turboism.internal.core.CorePluginManagement.PluginInfo> infos, final String pluginId) {
        for (dev.turboism.internal.core.CorePluginManagement.PluginInfo info : infos) {
            if (info.id().equals(pluginId)) {
                return info.name();
            }
        }
        return null;
    }

    CoreShellRuntime startCoreShell(
            final Path home,
            final dev.turboism.internal.core.ShellAdmission shellAdmission,
            final dev.turboism.internal.core.KeybindingService keybindingService,
            final dev.turboism.internal.core.GuidePreferences guidePreferences,
            final dev.turboism.internal.core.UpdateNotesService updateNotesService,
            final KernelLog log,
            final boolean sessionSafeMode,
            final Runnable onFailureClose) {
        if (shellAdmission == null) {
            log.info("plugins", "Plugin lifecycle: no shell admission wired; running headless");
            return null;
        }
        final long shellStartedAt = System.nanoTime();
        try {
            return CoreShellRuntime.start(
                    contextFactory,
                    shutdown,
                    shellAdmission,
                    KernelHostFeatureServices.createShellServices(
                            runtimeSettings,
                            cubismJvmSettings,
                            optimizationSettings,
                            contextFactory.hostAccessIdentity(),
                            pluginManagement,
                            log,
                            updateService,
                            keybindingService,
                            guidePreferences,
                            updateNotesService,
                            home,
                            sessionSafeMode),
                    lifecyclePolicy,
                    lifecycleLane,
                    retention,
                    log);
        } catch (Exception failure) {
            log.error(
                    dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID,
                    "Shell startup failed after "
                            + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - shellStartedAt)
                            + " ms",
                    failure);
            onFailureClose.run();
            throw new IllegalStateException("Runtime-owned shell failed to start", failure);
        }
    }

    dev.turboism.cleanup.RetryableCleanup createCleanup(
            final KernelHostFeatureServices.KeybindingHandle keybindings,
            final List<LocalPluginRuntime.LoadedPlugin> loaded,
            final java.util.function.Consumer<List<LocalPluginRuntime.LoadedPluginSummary>> closedSummariesSink,
            final Runnable closeShell,
            final ParameterLifecycleCoordinator parameterLifecycle,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorObjectLifecycle,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorLifecycleCoordinator editorLifecycleEvents) {
        return new dev.turboism.cleanup.RetryableCleanup(
                "Local plugin runtime cleanup failed",
                keybindings.closer()::close,
                () -> shutdown.fence(loaded),
                () -> {
                    closedSummariesSink.accept(KernelPluginSummaryFactory.sorted(shutdown.closeAll(loaded)));
                    loaded.clear();
                },
                closeShell::run,
                () -> {
                    lifecycleLane.stopAdmission();
                    retention.retire(lifecycleLane::shutdown);
                },
                updateService::close,
                pluginManagement::close,
                () -> {
                    if (cubismJvmSettings instanceof AutoCloseable closeable) {
                        try {
                            closeable.close();
                        } catch (Exception | Error failure) {
                            shutdown.tryLogStableFailure("runtime", "GRAAL_RUNTIME_CLOSE_FAILED");
                            throw failure;
                        }
                    }
                },
                archiveLifecycleCleanup::close,
                contextFactory::close,
                editorLifecycleEvents::close,
                projectFileLifecycle::close,
                editorObjectLifecycle::close,
                partLifecycle::close,
                parameterLifecycle::close,
                () -> {
                    try {
                        hostReadLane.close();
                    } catch (RuntimeException | Error failure) {
                        shutdown.tryLogStableFailure("runtime", "HOST_READ_LANE_CLOSE_FAILED");
                        throw failure;
                    }
                });
    }
}
