package dev.turboism.pluginmanagement;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.i18n.LocalizationDiagnosticSink;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.install.InstallThreadFactory;
import dev.turboism.pluginmanagement.install.PluginInstallOrchestrator;
import dev.turboism.pluginmanagement.lifecycle.BatchTargets;
import dev.turboism.pluginmanagement.lifecycle.InstalledPluginSummaryCache;
import dev.turboism.pluginmanagement.lifecycle.LocalDependencyCheck;
import dev.turboism.pluginmanagement.lifecycle.PluginBatchLifecycleCoordinator;
import dev.turboism.pluginmanagement.lifecycle.PluginMetadataProjection;
import dev.turboism.pluginmanagement.lifecycle.RestrictedModeLifecycleCoordinator;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.update.UpdateFileSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JFileChooser;

/** Runtime-owned desired-state manager; package mutation is applied only before next discovery. */
public final class RuntimePluginManagementService implements CorePluginManagement, PluginAutoUpdateControl {
    /** Supplies the locale used to select localized plugin descriptor metadata. */
    @FunctionalInterface
    public interface MetadataLocaleProvider {
        /**
         * @return the locale for the current metadata read
         */
        Locale get();
    }

    private final Path home;
    private final Path pluginsDirectory;
    private final ConfinedPluginFiles confinedFiles;
    private final Supplier<Optional<Path>> synchronousPackageChooser;
    private final Supplier<List<PluginInfo>> runtimePlugins;
    private final MetadataLocaleProvider metadataLocale;
    private final RuntimeConfigRepository config;
    private final PendingPluginOperations pending;
    private final PluginCatalogStateStore catalogState;
    private final PluginMarketService marketService;
    private final PluginInstallOrchestrator installOrchestrator;
    private final RestrictedModeLifecycleCoordinator restrictedModeCoordinator;
    private final PluginBatchLifecycleCoordinator batchLifecycleCoordinator;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final LocalizationDiagnosticSink metadataDiagnostics;
    private volatile PluginAutoUpdateControl autoUpdater = PluginAutoUpdateControl.unavailable();
    private volatile dev.turboism.core.plugin.PluginHotReloadPort hotReloadCoordinator;
    private volatile Supplier<Optional<String>> cubismVersion = Optional::empty;
    private volatile Supplier<Map<String, String>> loadFailures = Map::of;
    private volatile Supplier<Map<String, String>> loadFailureCodes = Map::of;
    private volatile Supplier<Optional<StartupSummary>> startupSummarySupplier = Optional::empty;
    private volatile java.util.function.ToIntFunction<String> quarantinedEventRouteResetter;
    private final Object mutationLock = new Object();
    private final InstalledPluginSummaryCache installedSummaryCache;
    volatile Runnable beforePythonZipInstall = () -> {};

    /**
     * Creates a new {@code RuntimePluginManagementService} instance.
     *
     * @param home the home
     * @param runtimePlugins the runtime plugins
     */
    public RuntimePluginManagementService(final Path home, final Supplier<List<PluginInfo>> runtimePlugins) {
        this(
                home,
                dev.turboism.pluginmanagement.install.SwingPackageChooser::choosePluginPackage,
                new SwingPackageChooser(),
                runtimePlugins,
                () -> Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * Creates a new {@code RuntimePluginManagementService} instance.
     *
     * @param home the home
     * @param packageChooser the package chooser
     * @param runtimePlugins the runtime plugins
     */
    public RuntimePluginManagementService(
            final Path home,
            final Supplier<Optional<Path>> packageChooser,
            final Supplier<List<PluginInfo>> runtimePlugins) {
        this(
                home,
                packageChooser,
                completion -> completion.accept(packageChooser.get()),
                runtimePlugins,
                () -> Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * Factory for callers that want localized plugin metadata but no diagnostics sink: metadata i18n
     * diagnostics are discarded rather than logged.
     *
     * @param home Turboism home directory holding the plugins, staging, and packages trees
     * @param runtimePlugins supplier of the plugins currently live in the runtime
     * @param metadataLocale locale used to select localized descriptor metadata
     * @return a service instance with the Swing package chooser installed
     */
    public static RuntimePluginManagementService withMetadataLocale(
            final Path home,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale) {
        return withMetadataLocale(home, runtimePlugins, metadataLocale, ignored -> {});
    }

    /**
     * Production factory: metadata i18n diagnostics reach the supplied runtime log sink.
     *
     * @param home the home
     * @param runtimePlugins the runtime plugins
     * @param metadataLocale the metadata locale
     * @param diagnostics the diagnostics
     * @return the updated instance with metadata locale
     */
    public static RuntimePluginManagementService withMetadataLocale(
            final Path home,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale,
            final Consumer<String> diagnostics) {
        return new RuntimePluginManagementService(
                home,
                dev.turboism.pluginmanagement.install.SwingPackageChooser::choosePluginPackage,
                new SwingPackageChooser(),
                runtimePlugins,
                metadataLocale,
                java.util.Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    RuntimePluginManagementService(
            final Path home, final PackageChooser packageChooser, final Supplier<List<PluginInfo>> runtimePlugins) {
        this(home, Optional::empty, packageChooser, runtimePlugins, () -> Locale.getDefault(Locale.Category.DISPLAY));
    }

    RuntimePluginManagementService(
            final Path home,
            final PackageChooser packageChooser,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final ExecutorService installExecutor) {
        this(
                home,
                Optional::empty,
                packageChooser,
                runtimePlugins,
                () -> Locale.getDefault(Locale.Category.DISPLAY),
                ignored -> {},
                installExecutor);
    }

    private RuntimePluginManagementService(
            final Path home,
            final Supplier<Optional<Path>> synchronousPackageChooser,
            final PackageChooser packageChooser,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale) {
        this(home, synchronousPackageChooser, packageChooser, runtimePlugins, metadataLocale, ignored -> {});
    }

    private RuntimePluginManagementService(
            final Path home,
            final Supplier<Optional<Path>> synchronousPackageChooser,
            final PackageChooser packageChooser,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale,
            final Consumer<String> diagnostics) {
        this(
                home,
                synchronousPackageChooser,
                packageChooser,
                runtimePlugins,
                metadataLocale,
                diagnostics,
                RuntimeThreads.serialLane(new InstallThreadFactory()));
    }

    private RuntimePluginManagementService(
            final Path home,
            final Supplier<Optional<Path>> synchronousPackageChooser,
            final PackageChooser packageChooser,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale,
            final Consumer<String> diagnostics,
            final ExecutorService installExecutor) {
        final Path normalized = home.toAbsolutePath().normalize();
        this.home = normalized;
        pluginsDirectory = normalized.resolve("plugins");
        confinedFiles = new ConfinedPluginFiles(normalized);
        this.synchronousPackageChooser =
                java.util.Objects.requireNonNull(synchronousPackageChooser, "synchronousPackageChooser");
        final PackageChooser validatedChooser = java.util.Objects.requireNonNull(packageChooser, "packageChooser");
        this.runtimePlugins = java.util.Objects.requireNonNull(runtimePlugins, "runtimePlugins");
        this.metadataLocale = java.util.Objects.requireNonNull(metadataLocale, "metadataLocale");
        final Consumer<String> diagnostic = java.util.Objects.requireNonNull(diagnostics, "diagnostics");
        this.metadataDiagnostics = value -> diagnostic.accept(value.code() + ": " + value.message());
        config = new RuntimeConfigRepository(normalized, ignored -> {});
        pending = new PendingPluginOperations(normalized);
        catalogState = new PluginCatalogStateStore(normalized, diagnostic);
        this.installedSummaryCache = new InstalledPluginSummaryCache(
                pluginsDirectory,
                this.metadataLocale::get,
                PythonPluginZipInstaller::isPythonPluginDirectory,
                (path, locale) -> PluginArchiveMetadata.readSummary(path, locale, metadataDiagnostics)
                        .filter(value -> !CORE_PLUGIN_ID.equals(value.id()))
                        .map(value -> new PluginInfo(
                                value.id(),
                                value.name(),
                                value.version(),
                                value.description(),
                                PluginLifecycleState.DISCOVERED.name(),
                                "ENABLED",
                                false,
                                Optional.empty(),
                                PluginCategoryRegistry.presentation(value.id(), value.category(), metadataDiagnostics),
                                value.tags(),
                                value.authors())));
        this.installOrchestrator = new PluginInstallOrchestrator(
                validatedChooser,
                java.util.Objects.requireNonNull(installExecutor, "installExecutor"),
                active,
                pending::recoveryRequired,
                this::stage);
        this.restrictedModeCoordinator = new RestrictedModeLifecycleCoordinator(
                config,
                this.runtimePlugins,
                this::installed,
                this::installedArchive,
                archive -> PluginArchiveMetadata.readSummary(archive, this.metadataLocale.get(), metadataDiagnostics)
                        .map(meta ->
                                meta.dependencies().stream().map(Dependency::id).toList())
                        .orElse(List.of()),
                () -> hotReloadCoordinator);
        this.batchLifecycleCoordinator = new PluginBatchLifecycleCoordinator(
                config, this.runtimePlugins, this::installed, this::installedArchive, () -> hotReloadCoordinator);
        this.marketService = new PluginMarketService(
                normalized,
                new PluginCatalogClient(),
                new PluginCatalogVerifier(),
                catalogState,
                pending,
                this,
                () -> cubismVersion.get(),
                FrameworkBuildInfo.current().apiVersion(),
                diagnostic);
    }

    /**
     * Binds the hot-reload coordinator for immediate runtime lifecycle operations.
     *
     * @param coordinator the coordinator
     */
    public void bindHotReloadCoordinator(final dev.turboism.core.plugin.PluginHotReloadPort coordinator) {
        this.hotReloadCoordinator = coordinator;
        if (marketService != null) {
            marketService.bindHotReloadCoordinator(coordinator);
        }
        if (autoUpdater instanceof RuntimePluginAutoUpdater rpau) {
            rpau.bindHotReloadCoordinator(coordinator);
        }
    }

    /**
     * Records whether this session was launched with a session-only Safe Mode override so the
     * plugin manager can distinguish session isolation from persisted {@code config.json} Safe Mode.
     *
     * @param active {@code true} when session-only Safe Mode is active for this launch
     */
    public void bindSessionSafeMode(final boolean active) {
        restrictedModeCoordinator.bindSessionSafeMode(active);
    }

    /**
     * Binds the host Cubism version provider.
     *
     * @param versionSupplier the version supplier
     */
    public void bindCubismVersion(final Supplier<Optional<String>> versionSupplier) {
        this.cubismVersion = Objects.requireNonNull(versionSupplier, "versionSupplier");
    }

    /**
     * Binds the live framework update channel supplier for the embedded plugin market service.
     *
     * @param channelSupplier supplier returning the active framework channel
     */
    public void bindChannelSupplier(final Supplier<FrameworkBuildInfo.Channel> channelSupplier) {
        marketService.bindChannelSupplier(Objects.requireNonNull(channelSupplier, "channelSupplier"));
    }

    /**
     * Returns the installation home directory path.
     *
     * @return the home directory
     */
    public Path homeDirectory() {
        return home;
    }

    /**
     * Returns the pending operations journal for startup staging.
     *
     * @return the pending operations
     */
    public PendingPluginOperations pendingOperations() {
        return pending;
    }

    /**
     * Returns the supplier of the current host Cubism version.
     *
     * @return the cubism version supplier
     */
    public Supplier<Optional<String>> cubismVersionSupplier() {
        return cubismVersion;
    }

    /**
     * Returns the market service for in-app catalog browsing and installs.
     *
     * @return the market service
     */
    public PluginMarketService marketService() {
        return marketService;
    }

    /** Protected MCP bridge plugin ID that cannot be hot-reloaded or disabled remotely. */
    public static final String MCP_PLUGIN_ID = "dev.turboism.plugin.mcp";

    /**
     * Returns whether the given target plugin is protected from remote dev reload or enablement changes.
     *
     * @param targetPluginId candidate target plugin id
     * @param callerPluginId authenticated calling plugin id
     * @return {@code true} if the target is protected
     */
    public static boolean isProtectedDevPlugin(final String targetPluginId, final String callerPluginId) {
        if (targetPluginId == null) {
            return false;
        }
        return MCP_PLUGIN_ID.equals(targetPluginId)
                || (callerPluginId != null && callerPluginId.equals(targetPluginId));
    }

    /**
     * Offline inspection outcome for a candidate Python plugin ZIP archive.
     *
     * @param valid whether the archive passed offline validation
     * @param code machine-readable status or error code
     * @param message diagnostic summary message
     * @param descriptor validated descriptor when {@code valid} is {@code true}, otherwise {@code null}
     * @param requiresPython optional Python interpreter constraint declared by the archive
     * @param cubismSidecar parsed Cubism version sidecar verdict, or {@link CubismVersionSidecar.Read.Absent}
     */
    public record PythonZipInspection(
            boolean valid,
            String code,
            String message,
            PluginDescriptor descriptor,
            Optional<String> requiresPython,
            CubismVersionSidecar.Read cubismSidecar) {
        /**
         * Creates a new {@code PythonZipInspection} instance, defaulting a {@code null} sidecar verdict to
         * {@link CubismVersionSidecar.Read.Absent}.
         *
         * @param valid whether the archive passed offline validation
         * @param code machine-readable status or error code
         * @param message diagnostic summary message
         * @param descriptor validated descriptor when {@code valid} is {@code true}, otherwise {@code null}
         * @param requiresPython optional Python interpreter constraint declared by the archive
         * @param cubismSidecar parsed Cubism version sidecar verdict, or {@code null} to default to
         *     {@link CubismVersionSidecar.Read.Absent}
         */
        public PythonZipInspection {
            cubismSidecar = cubismSidecar != null ? cubismSidecar : new CubismVersionSidecar.Read.Absent();
        }
    }

    /**
     * Returns the configured hot-reload port, or {@code null} when hot reload is unavailable.
     *
     * @return hot-reload port or {@code null}
     */
    public PluginHotReloadPort hotReloadPort() {
        return hotReloadCoordinator;
    }

    /**
     * Returns the runtime kind ({@code "python"} or {@code "java"}) for an installed plugin.
     *
     * @param pluginId installed plugin identifier
     * @return {@code "python"} if installed as a Python plugin directory, otherwise {@code "java"}
     */
    public String runtimeKindFor(final String pluginId) {
        return installedArchive(pluginId)
                .map(path -> PythonPluginZipInstaller.isPythonPluginDirectory(path) ? "python" : "java")
                .orElse("java");
    }

    /**
     * Performs zero-execution offline inspection of a candidate Python plugin ZIP archive.
     *
     * @param zipPath path to the candidate ZIP archive
     * @return offline inspection result
     */
    public PythonZipInspection inspectPythonZip(final Path zipPath) {
        final PythonPluginZipInstaller.InspectionResult result = PythonPluginZipInstaller.inspectZip(zipPath);
        final PythonPluginZipInstaller.ValidatedPythonZip validated = result.value();
        return new PythonZipInspection(
                result.valid(),
                result.code(),
                result.message(),
                validated != null ? validated.descriptor() : null,
                validated != null ? validated.requiresPython() : Optional.empty(),
                validated != null ? validated.cubismSidecar() : new CubismVersionSidecar.Read.Absent());
    }

    /**
     * Enables or disables a plugin on behalf of a protected dev-reload caller.
     *
     * @param pluginId target plugin identifier
     * @param enabled desired enabled state
     * @param protectedCallerId calling plugin identifier protected against self-modification
     * @return structured dev-reload outcome
     */
    public dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome setEnabledForDev(
            final String pluginId, final boolean enabled, final String protectedCallerId) {
        if (CORE_PLUGIN_ID.equals(pluginId)) {
            return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                    "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be modified.");
        }
        if (isProtectedDevPlugin(pluginId, protectedCallerId)) {
            return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                    "PLUGIN_SELF_PROTECTED", "Protected bridge or calling plugin cannot be modified remotely.");
        }
        final OperationResult result = setEnabled(pluginId, enabled);
        final java.util.OptionalLong generation = hotReloadCoordinator == null
                ? java.util.OptionalLong.empty()
                : hotReloadCoordinator.activeGeneration(pluginId);
        final Optional<String> version = plugins().stream()
                .filter(info -> info.id().equals(pluginId))
                .map(PluginInfo::version)
                .findFirst();
        return new dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome(
                result.accepted(), result.code(), false, generation, Optional.of(pluginId), version, result.message());
    }

    /**
     * Validates and immediately hot-reloads a local JAR or Python ZIP package without falling back to restart staging.
     *
     * @param packagePath local package archive path
     * @param protectedCallerId calling plugin identifier protected against self-modification
     * @return structured dev-reload outcome
     */
    public dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome hotReloadLocalPackage(
            final Path packagePath, final String protectedCallerId) {
        if (!isSupportedLocalPackagePath(packagePath)
                || !Files.isRegularFile(packagePath, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(packagePath)) {
            return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                    "PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", "Only regular .jar and .zip plugin packages are supported.");
        }
        if (PythonPluginZipInstaller.isZipFile(packagePath)) {
            return hotReloadPythonZip(packagePath, protectedCallerId);
        }
        return hotReloadJavaJar(packagePath, protectedCallerId);
    }

    private dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome hotReloadJavaJar(
            final Path jarPath, final String protectedCallerId) {
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "PLUGIN_PENDING_RECOVERY_REQUIRED",
                            "Plugin changes are blocked until the pending operations journal is recovered.");
                }
                final PluginHotReloadPort coordinator = this.hotReloadCoordinator;
                if (coordinator == null) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "HOT_RELOAD_UNAVAILABLE", "Hot reload is not available in this runtime.");
                }
                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                final Path packagesDir = stagingRoot.resolve("packages");
                final LocalPluginJarPreparer.Preparation prep =
                        new LocalPluginJarPreparer().prepare(jarPath, packagesDir);
                if (prep instanceof LocalPluginJarPreparer.PreparationRejected rejected) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            rejected.code(), "Plugin package was rejected during validation.");
                }
                final PreparedPluginJar prepared = ((LocalPluginJarPreparer.Prepared) prep).value();
                final String pluginId = prepared.descriptor().id();
                final String version = prepared.descriptor().version();
                try {
                    if (CORE_PLUGIN_ID.equals(pluginId)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be hot-reloaded.");
                    }
                    if (isProtectedDevPlugin(pluginId, protectedCallerId)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_SELF_PROTECTED",
                                "Protected bridge or calling plugin cannot be hot-reloaded remotely.");
                    }
                    final VersionRange apiRange;
                    try {
                        apiRange = VersionRange.parse(prepared.descriptor().turboismApi());
                    } catch (IllegalArgumentException invalid) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_META_BAD_VERSION_RANGE", "Plugin declares an invalid Turboism API range.");
                    }
                    if (!apiRange.contains(FrameworkBuildInfo.current().apiVersion())) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "TURBOISM_API_INCOMPATIBLE",
                                "Plugin requires Turboism API "
                                        + prepared.descriptor().turboismApi());
                    }
                    final LocalDependencyCheck depCheck =
                            LocalDependencyCheck.evaluate(prepared.descriptor(), plugins());
                    if (!depCheck.satisfied()) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                depCheck.rejection().code(),
                                depCheck.rejection().message());
                    }
                    if (depCheck.requiresRestartForDependency()
                            || hasPendingOperation(pluginId)
                            || !pending.canHotApply(pluginId, false)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_PENDING_CONFLICT",
                                "Plugin or dependency has pending operations requiring restart.");
                    }
                    if (!prepared.descriptor().hotReload() || !coordinator.isHotReloadSafe(prepared.stagedJar())) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "HOT_RELOAD_UNSAFE", "Plugin package is not admitted for hot reload.");
                    }
                    InstalledPluginResolver.ResolvedInstallation resolved;
                    try {
                        resolved = InstalledPluginResolver.resolve(confinedFiles, pluginsDirectory, pluginId);
                    } catch (IOException | RuntimeException resolutionFailure) {
                        resolved = null;
                    }
                    if (resolved == null || resolved.hasOtherArtifactType(false)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "HOT_RELOAD_ARTIFACT_CONFLICT", "Installed artifact layout prevents safe hot reload.");
                    }
                    final Path canonicalTarget = pluginsDirectory.resolve(pluginId + ".jar");
                    final Optional<Path> existingJar = resolved.singleTargetFor(false);
                    final Path targetPath = existingJar.orElse(canonicalTarget);
                    final boolean targetExists = existingJar.isPresent();
                    Files.createDirectories(pluginsDirectory);
                    final PluginHotReloadPort.HotReloadResult hotResult;
                    if (targetExists && coordinator.isLoaded(pluginId)) {
                        hotResult = coordinator.hotReplace(pluginId, prepared.stagedJar(), targetPath);
                    } else if (targetExists) {
                        UpdateFileSupport.copyAtomic(prepared.stagedJar(), targetPath);
                        hotResult = coordinator.hotLoad(targetPath);
                    } else {
                        UpdateFileSupport.copyAtomic(prepared.stagedJar(), targetPath);
                        hotResult = coordinator.hotLoad(targetPath);
                        if (!hotResult.succeeded()) {
                            Files.deleteIfExists(targetPath);
                        }
                    }
                    installedSummaryCache.clear();
                    return toDevReloadOutcome(coordinator, pluginId, version, hotResult);
                } catch (IOException | RuntimeException failure) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "HOT_RELOAD_FAILED", "Hot reload failed safely without applying replacement.");
                } finally {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                }
            }
        }
    }

    private dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome hotReloadPythonZip(
            final Path zipPath, final String protectedCallerId) {
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "PLUGIN_PENDING_RECOVERY_REQUIRED",
                            "Plugin changes are blocked until the pending operations journal is recovered.");
                }
                final PluginHotReloadPort coordinator = this.hotReloadCoordinator;
                if (coordinator == null) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "HOT_RELOAD_UNAVAILABLE", "Hot reload is not available in this runtime.");
                }
                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                final Path packagesDir = stagingRoot.resolve("packages");
                final PythonPluginZipInstaller.PreparationResult prep =
                        PythonPluginZipInstaller.prepareZip(zipPath, packagesDir, home);
                if (!prep.accepted() || prep.prepared() == null) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            prep.code(), "Python plugin package was rejected during validation.");
                }
                final PreparedPluginJar prepared = prep.prepared();
                final String pluginId = prepared.descriptor().id();
                final String version = prepared.descriptor().version();
                Path extractTempDir = null;
                try {
                    if (CORE_PLUGIN_ID.equals(pluginId)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be hot-reloaded.");
                    }
                    if (isProtectedDevPlugin(pluginId, protectedCallerId)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_SELF_PROTECTED",
                                "Protected bridge or calling plugin cannot be hot-reloaded remotely.");
                    }
                    if (!VersionRange.parse(prepared.descriptor().turboismApi())
                            .contains(FrameworkBuildInfo.current().apiVersion())) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "TURBOISM_API_INCOMPATIBLE",
                                "Plugin requires Turboism API "
                                        + prepared.descriptor().turboismApi());
                    }
                    final LocalDependencyCheck depCheck =
                            LocalDependencyCheck.evaluate(prepared.descriptor(), plugins());
                    if (!depCheck.satisfied()) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                depCheck.rejection().code(),
                                depCheck.rejection().message());
                    }
                    if (depCheck.requiresRestartForDependency()
                            || hasPendingOperation(pluginId)
                            || !pending.canHotApply(pluginId, true)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "PLUGIN_PENDING_CONFLICT",
                                "Plugin or dependency has pending operations requiring restart.");
                    }
                    if (!prepared.descriptor().hotReload()) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "HOT_RELOAD_UNSAFE", "Plugin package is not admitted for hot reload.");
                    }
                    InstalledPluginResolver.ResolvedInstallation resolved;
                    try {
                        resolved = InstalledPluginResolver.resolve(confinedFiles, pluginsDirectory, pluginId);
                    } catch (IOException | RuntimeException resolutionFailure) {
                        resolved = null;
                    }
                    if (resolved == null || resolved.hasOtherArtifactType(true)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "HOT_RELOAD_ARTIFACT_CONFLICT", "Installed artifact layout prevents safe hot reload.");
                    }
                    final Path canonicalDir =
                            pluginsDirectory.resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
                    final Optional<Path> existingPythonDir = resolved.singleTargetFor(true);
                    final Path targetDir = existingPythonDir.orElse(canonicalDir);
                    final boolean targetExists = existingPythonDir.isPresent();
                    Files.createDirectories(stagingRoot);
                    extractTempDir = Files.createTempDirectory(stagingRoot, ".py-hot-extract-");
                    final Path candidateRoot =
                            PythonPluginZipInstaller.extractToDirectory(prepared.stagedJar(), extractTempDir);
                    if (!coordinator.isHotReloadSafe(candidateRoot)) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                "HOT_RELOAD_UNSAFE", "Python plugin package is not admitted for hot reload.");
                    }
                    Files.createDirectories(pluginsDirectory);
                    final PluginHotReloadPort.HotReloadResult hotResult;
                    if (targetExists && coordinator.isLoaded(pluginId)) {
                        hotResult = coordinator.hotReplace(pluginId, candidateRoot, targetDir);
                    } else if (targetExists) {
                        UpdateFileSupport.replaceDirectoryAtomic(candidateRoot, targetDir);
                        hotResult = coordinator.hotLoad(targetDir);
                    } else {
                        UpdateFileSupport.replaceDirectoryAtomic(candidateRoot, targetDir);
                        hotResult = coordinator.hotLoad(targetDir);
                        if (!hotResult.succeeded()) {
                            UpdateFileSupport.deleteDirectoryTree(targetDir);
                        }
                    }
                    installedSummaryCache.clear();
                    return toDevReloadOutcome(coordinator, pluginId, version, hotResult);
                } catch (IOException | RuntimeException failure) {
                    return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                            "HOT_RELOAD_FAILED", "Python plugin hot reload failed safely.");
                } finally {
                    if (extractTempDir != null) {
                        try {
                            UpdateFileSupport.deleteDirectoryTree(extractTempDir);
                        } catch (IOException ignored) {
                            // Best-effort cleanup of temporary extraction directory.
                        }
                    }
                    pending.discardIfUnreferenced(prepared.stagedJar());
                }
            }
        }
    }

    private static dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome toDevReloadOutcome(
            final PluginHotReloadPort coordinator,
            final String pluginId,
            final String version,
            final PluginHotReloadPort.HotReloadResult hotResult) {
        final java.util.OptionalLong generation = coordinator.activeGeneration(pluginId);
        if (hotResult.succeeded()) {
            return new dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome(
                    true,
                    "PLUGIN_HOT_APPLIED",
                    false,
                    generation,
                    Optional.of(pluginId),
                    Optional.of(version),
                    "Plugin " + pluginId + " (" + version + ") was hot-reloaded immediately.");
        }
        if (hotResult.rolledBack()) {
            return new dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome(
                    false,
                    "PLUGIN_HOT_UPDATE_ROLLED_BACK",
                    true,
                    generation,
                    Optional.of(pluginId),
                    Optional.of(version),
                    "Plugin " + pluginId + " (" + version + ") failed to start; previous generation restored.");
        }
        final String safeMessage = "ROLLBACK_FAILED".equals(hotResult.code())
                ? "Hot reload and automatic rollback failed; manual recovery may be required."
                : (hotResult.message() != null && !hotResult.message().isBlank()
                        ? hotResult.message()
                        : "Hot reload was rejected (" + hotResult.code() + ").");
        return new dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome(
                false, hotResult.code(), false, generation, Optional.of(pluginId), Optional.of(version), safeMessage);
    }

    /**
     * Binds runtime load failure details for market reporting and plugin manager fallback state.
     *
     * @param supplier supplier of plugin id to human-readable failure detail
     */
    public void bindLoadFailures(final Supplier<Map<String, String>> supplier) {
        this.loadFailures = Objects.requireNonNull(supplier, "supplier");
        marketService.bindLoadFailures(this.loadFailures);
    }

    /**
     * Binds runtime load failure codes so the plugin manager reports exact failure states.
     *
     * @param supplier supplier of plugin id to machine-readable failure code
     */
    public void bindLoadFailureCodes(final Supplier<Map<String, String>> supplier) {
        this.loadFailureCodes = Objects.requireNonNull(supplier, "supplier");
    }

    /**
     * Binds the startup window timing summary supplier from the kernel load coordinator.
     *
     * @param supplier supplier returning the most recent startup summary, if recorded
     */
    public void bindStartupSummary(final Supplier<Optional<StartupSummary>> supplier) {
        this.startupSummarySupplier = Objects.requireNonNull(supplier, "supplier");
    }

    @Override
    public Optional<StartupSummary> startupSummary() {
        final Optional<StartupSummary> summary = startupSummarySupplier.get();
        return summary == null ? Optional.empty() : summary;
    }

    /**
     * Binds the runtime callback that clears quarantined event subscriber routes for a loaded plugin.
     *
     * @param resetter function taking a plugin id and returning the count of cleared routes, or {@code -1}
     *     when the plugin is not currently loaded
     */
    public void bindQuarantinedEventRouteResetter(final java.util.function.ToIntFunction<String> resetter) {
        this.quarantinedEventRouteResetter = Objects.requireNonNull(resetter, "resetter");
    }

    @Override
    public OperationResult resetQuarantinedEventRoutes(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return OperationResult.rejected("PLUGIN_ID_INVALID", "Plugin id must not be blank.");
        }
        final String normalized = pluginId.strip();
        final java.util.function.ToIntFunction<String> resetter = this.quarantinedEventRouteResetter;
        if (resetter == null) {
            return OperationResult.rejected("PLUGIN_OPERATION_UNAVAILABLE", "Event route recovery is unavailable.");
        }
        final int restored = resetter.applyAsInt(normalized);
        if (restored < 0) {
            return OperationResult.rejected("PLUGIN_NOT_LOADED", "Plugin is not currently loaded: " + normalized + ".");
        }
        return OperationResult.accepted(
                "PLUGIN_EVENT_ROUTES_RESTORED",
                "Restored " + restored + " quarantined event route(s) for " + normalized + ".");
    }

    /**
     * Returns the latest startup or runtime failure detail recorded for {@code pluginId}, if any.
     *
     * @param pluginId unique plugin identifier
     * @return optional human-readable diagnostic summary (including worker stderr summary when available)
     */
    public Optional<String> failureDetail(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return Optional.empty();
        }
        final String detail = safeMap(loadFailures).get(pluginId);
        return detail == null || detail.isBlank() ? Optional.empty() : Optional.of(detail);
    }

    /**
     * Binds the background official-plugin auto-updater owned by this management service.
     *
     * @param autoUpdater the auto updater
     */
    public void bindAutoUpdater(final PluginAutoUpdateControl autoUpdater) {
        this.autoUpdater = Objects.requireNonNull(autoUpdater, "autoUpdater");
        if (autoUpdater instanceof RuntimePluginAutoUpdater rpau && hotReloadCoordinator != null) {
            rpau.bindHotReloadCoordinator(hotReloadCoordinator);
        }
    }

    @Override
    public boolean autoUpdateAvailable() {
        return autoUpdater.autoUpdateAvailable();
    }

    @Override
    public Snapshot pluginUpdateSnapshot() {
        return autoUpdater.pluginUpdateSnapshot();
    }

    @Override
    public boolean automaticPluginUpdatesEnabled() {
        return autoUpdater.automaticPluginUpdatesEnabled();
    }

    @Override
    public CoreUpdateService.PreferenceSaveResult saveAutomaticPluginUpdatesEnabled(final boolean enabled) {
        return autoUpdater.saveAutomaticPluginUpdatesEnabled(enabled);
    }

    @Override
    public void startPluginAutoUpdater() {
        autoUpdater.startPluginAutoUpdater();
    }

    @Override
    public CompletionStage<Snapshot> checkForPluginUpdates() {
        return autoUpdater.checkForPluginUpdates();
    }

    @Override
    public Registration subscribePluginUpdates(final Consumer<Snapshot> listener) {
        return autoUpdater.subscribePluginUpdates(listener);
    }

    @Override
    public List<PluginInfo> plugins() {
        final Map<String, PluginInfo> catalog = new HashMap<>();
        runtimePlugins.get().forEach(plugin -> catalog.put(plugin.id(), plugin));
        final Map<String, String> failureCodes = safeMap(loadFailureCodes);
        final Map<String, String> failures = safeMap(loadFailures);
        installed()
                .forEach(plugin -> catalog.putIfAbsent(
                        plugin.id(), PluginMetadataProjection.withLoadFailureState(plugin, failureCodes, failures)));
        final PluginInfo loadedCore = catalog.get(CORE_PLUGIN_ID);
        catalog.put(
                CORE_PLUGIN_ID,
                loadedCore == null
                        ? PluginMetadataProjection.corePlugin()
                        : PluginMetadataProjection.withCoreFlag(loadedCore));
        final Set<String> disabled = config.disabledPlugins();
        final Map<String, String> stagedUpdates = catalogState.read().stagedUpdates();
        List<PendingPluginOperations.Operation> operations;
        try {
            operations = pending.operations();
        } catch (RuntimeException invalidJournal) {
            operations = List.of();
        }
        for (PendingPluginOperations.Operation operation : operations) {
            final PluginInfo existing = catalog.get(operation.pluginId());
            final String pendingLabel;
            if (operation.type().equals("INSTALL")) {
                if (existing != null && Objects.equals(stagedUpdates.get(operation.pluginId()), operation.version())) {
                    pendingLabel = "UPDATE (" + operation.version() + ")";
                } else {
                    pendingLabel = "INSTALL";
                }
            } else {
                pendingLabel = "UNINSTALL";
            }
            if (existing != null) {
                catalog.put(existing.id(), PluginMetadataProjection.withDesired(existing, disabled, pendingLabel));
            }
            if (existing == null && operation.type().equals("INSTALL")) {
                catalog.put(
                        operation.pluginId(),
                        new PluginInfo(
                                operation.pluginId(),
                                operation.pluginId(),
                                operation.version(),
                                "Pending plugin installation",
                                "NOT_INSTALLED",
                                "ENABLED",
                                false,
                                Optional.of("INSTALL"),
                                PluginCategoryRegistry.FALLBACK,
                                List.of()));
            }
        }
        return catalog.values().stream()
                .map(plugin -> PluginMetadataProjection.withDesired(
                        plugin, disabled, plugin.pendingOperation().orElse(null)))
                .sorted(Comparator.comparing(PluginInfo::core).reversed().thenComparing(PluginInfo::id))
                .toList();
    }

    @Override
    public Optional<PluginDetails> details(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) return Optional.empty();
        final PluginInfo plugin = plugins().stream()
                .filter(candidate -> candidate.id().equals(pluginId))
                .findFirst()
                .orElse(null);
        if (plugin == null) return Optional.empty();
        if (plugin.core()) return Optional.of(PluginMetadataProjection.coreDetails(plugin));
        return installedArchive(pluginId)
                .flatMap(path -> PluginArchiveMetadata.read(path, metadataLocale.get(), metadataDiagnostics))
                .map(metadata -> details(plugin, metadata))
                .or(() -> Optional.of(PluginDetails.summary(plugin)));
    }

    @Override
    public OperationResult install() {
        if (pending.recoveryRequired()) return pendingRecoveryRequired();
        return stage(synchronousPackageChooser.get());
    }

    @Override
    public void requestInstall(final Consumer<OperationResult> completion) {
        installOrchestrator.requestInstall(completion);
    }

    @Override
    public void requestInstallPath(final Path packagePath, final Consumer<OperationResult> completion) {
        requestInstallPaths(packagePath == null ? List.of() : List.of(packagePath), completion);
    }

    @Override
    public void requestInstallPaths(final List<Path> packagePaths, final Consumer<OperationResult> completion) {
        installOrchestrator.requestInstallPaths(packagePaths, completion);
    }

    static boolean isSupportedLocalPackagePath(final Path path) {
        return PluginInstallOrchestrator.isSupportedLocalPackagePath(path);
    }

    private OperationResult stage(final Optional<Path> selected) {
        if (selected.isEmpty()) {
            return OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Plugin installation was cancelled.");
        }
        final Path chosen = selected.orElseThrow();
        if (PythonPluginZipInstaller.isZipFile(chosen)) {
            return installPythonZip(chosen);
        }
        return installLocalJar(chosen);
    }

    OperationResult installLocalJar(final Path jarPath) {
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) {
                    return pendingRecoveryRequired();
                }
                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                final Path packagesDir = stagingRoot.resolve("packages");
                final LocalPluginJarPreparer.Preparation prep =
                        new LocalPluginJarPreparer().prepare(jarPath, packagesDir);
                if (prep instanceof LocalPluginJarPreparer.PreparationRejected rejected) {
                    return OperationResult.rejected(rejected.code(), "Plugin package was rejected safely.");
                }
                final PreparedPluginJar prepared = ((LocalPluginJarPreparer.Prepared) prep).value();
                final String pluginId = prepared.descriptor().id();
                final String version = prepared.descriptor().version();

                if (CORE_PLUGIN_ID.equals(pluginId)) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return OperationResult.rejected("PLUGIN_RESERVED_ID", "Core plugin ID is reserved.");
                }

                final VersionRange apiRange;
                try {
                    apiRange = VersionRange.parse(prepared.descriptor().turboismApi());
                } catch (IllegalArgumentException invalid) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return OperationResult.rejected(
                            "PLUGIN_META_BAD_VERSION_RANGE",
                            "Plugin declares an invalid Turboism API version range: "
                                    + prepared.descriptor().turboismApi());
                }
                if (!apiRange.contains(FrameworkBuildInfo.current().apiVersion())) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return OperationResult.rejected(
                            "TURBOISM_API_INCOMPATIBLE",
                            "Plugin requires Turboism API "
                                    + prepared.descriptor().turboismApi());
                }

                final LocalDependencyCheck depCheck = LocalDependencyCheck.evaluate(prepared.descriptor(), plugins());
                if (!depCheck.satisfied()) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return depCheck.rejection();
                }

                boolean pendingForPlugin = false;
                try {
                    for (PendingPluginOperations.Operation operation : pending.operations()) {
                        if (!operation.pluginId().equals(pluginId)) {
                            continue;
                        }
                        if (PendingPluginOperations.TYPE_UNINSTALL.equals(operation.type())) {
                            pending.discardIfUnreferenced(prepared.stagedJar());
                            return OperationResult.rejected(
                                    "PLUGIN_PENDING_CONFLICT",
                                    "Plugin has a pending uninstall operation; restart before applying another change.");
                        }
                        pendingForPlugin = true;
                    }
                } catch (RuntimeException invalid) {
                    pendingForPlugin = true;
                }

                InstalledPluginResolver.ResolvedInstallation resolved;
                try {
                    resolved = InstalledPluginResolver.resolve(confinedFiles, pluginsDirectory, pluginId);
                } catch (IOException | RuntimeException resolutionFailure) {
                    resolved = null;
                }
                final Path canonicalTarget = pluginsDirectory.resolve(pluginId + ".jar");
                final Optional<Path> existingJar =
                        resolved != null ? resolved.singleTargetFor(false) : Optional.empty();
                final Path targetPath = existingJar.orElse(canonicalTarget);
                final boolean targetExists = existingJar.isPresent();
                final boolean otherArtifactExists = resolved == null || resolved.hasOtherArtifactType(false);
                final boolean hotEligible = hotReloadCoordinator != null
                        && resolved != null
                        && prepared.descriptor().hotReload()
                        && !depCheck.requiresRestartForDependency()
                        && !pendingForPlugin
                        && pending.canHotApply(pluginId, false)
                        && !otherArtifactExists;
                if (hotEligible) {
                    try {
                        if (hotReloadCoordinator.isHotReloadSafe(prepared.stagedJar())) {
                            Files.createDirectories(pluginsDirectory);
                            final PluginHotReloadPort.HotReloadResult hotResult;
                            if (targetExists) {
                                hotResult = hotReloadCoordinator.hotReplace(pluginId, prepared.stagedJar(), targetPath);
                            } else {
                                UpdateFileSupport.copyAtomic(prepared.stagedJar(), targetPath);
                                hotResult = hotReloadCoordinator.hotLoad(targetPath);
                                if (!hotResult.succeeded()) {
                                    Files.deleteIfExists(targetPath);
                                }
                            }
                            if (hotResult.succeeded()) {
                                installedSummaryCache.clear();
                                pending.completeHotApply(prepared);
                                return OperationResult.accepted(
                                        "PLUGIN_HOT_APPLIED",
                                        "Plugin " + pluginId + " (" + version
                                                + ") was installed and enabled immediately.");
                            }
                            if (hotResult.rolledBack() && "HOT_RELOAD_FAILED".equals(hotResult.code())) {
                                installedSummaryCache.clear();
                                pending.completeHotApply(prepared);
                                return OperationResult.rejected(
                                        "PLUGIN_HOT_UPDATE_ROLLED_BACK",
                                        "Plugin " + pluginId + " (" + version
                                                + ") failed to start; previous version restored.");
                            }
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // Fall back to staging for restart.
                    }
                }

                final PendingPluginOperations.StagedInstall staged = pending.stage(prepared);
                if (staged.accepted()) {
                    return OperationResult.accepted(
                            staged.code(), "Plugin installation is pending; restart Cubism to apply it.");
                }
                pending.discardIfUnreferenced(prepared.stagedJar());
                return staged.code().equals("PLUGIN_PENDING_RECOVERY_REQUIRED")
                        ? pendingRecoveryRequired()
                        : OperationResult.rejected(staged.code(), "Plugin package was rejected safely.");
            }
        }
    }

    OperationResult installPythonZip(final Path zipPath) {
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                beforePythonZipInstall.run();
                if (pending.recoveryRequired()) {
                    return pendingRecoveryRequired();
                }
                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                final Path packagesDir = stagingRoot.resolve("packages");
                final PythonPluginZipInstaller.PreparationResult prep =
                        PythonPluginZipInstaller.prepareZip(zipPath, packagesDir, home);
                if (!prep.accepted() || prep.prepared() == null) {
                    return OperationResult.rejected(prep.code(), prep.message());
                }
                final PreparedPluginJar prepared = prep.prepared();
                final String pluginId = prepared.descriptor().id();
                final String version = prepared.descriptor().version();
                if (!VersionRange.parse(prepared.descriptor().turboismApi())
                        .contains(FrameworkBuildInfo.current().apiVersion())) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return OperationResult.rejected(
                            "TURBOISM_API_INCOMPATIBLE",
                            "Plugin requires Turboism API "
                                    + prepared.descriptor().turboismApi());
                }
                InstalledPluginResolver.ResolvedInstallation resolved;
                try {
                    resolved = InstalledPluginResolver.resolve(confinedFiles, pluginsDirectory, pluginId);
                } catch (IOException | RuntimeException resolutionFailure) {
                    resolved = null;
                }
                final Path canonicalDir = pluginsDirectory.resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId));
                final Optional<Path> existingPythonDir =
                        resolved != null ? resolved.singleTargetFor(true) : Optional.empty();
                final Path targetDir = existingPythonDir.orElse(canonicalDir);
                final boolean targetExists = existingPythonDir.isPresent();
                final boolean otherJarExists = resolved == null || resolved.hasOtherArtifactType(true);
                final boolean hotEligible = hotReloadCoordinator != null
                        && resolved != null
                        && prepared.descriptor().hotReload()
                        && !hasPendingOperation(pluginId)
                        && pending.canHotApply(pluginId, true)
                        && !otherJarExists;
                if (hotEligible) {
                    Path extractTempDir = null;
                    try {
                        Files.createDirectories(stagingRoot);
                        extractTempDir = Files.createTempDirectory(stagingRoot, ".py-hot-extract-");
                        final Path candidateRoot =
                                PythonPluginZipInstaller.extractToDirectory(prepared.stagedJar(), extractTempDir);
                        if (hotReloadCoordinator.isHotReloadSafe(candidateRoot)) {
                            Files.createDirectories(pluginsDirectory);
                            final dev.turboism.core.plugin.PluginHotReloadPort.HotReloadResult hotResult;
                            if (targetExists) {
                                hotResult = hotReloadCoordinator.hotReplace(pluginId, candidateRoot, targetDir);
                            } else {
                                UpdateFileSupport.replaceDirectoryAtomic(candidateRoot, targetDir);
                                hotResult = hotReloadCoordinator.hotLoad(targetDir);
                                if (!hotResult.succeeded()) {
                                    UpdateFileSupport.deleteDirectoryTree(targetDir);
                                }
                            }
                            if (hotResult.succeeded()) {
                                installedSummaryCache.clear();
                                pending.discardIfUnreferenced(prepared.stagedJar());
                                return OperationResult.accepted(
                                        "PLUGIN_HOT_APPLIED",
                                        "Python plugin " + pluginId + " (" + version
                                                + ") was installed and enabled immediately.");
                            }
                            if (hotResult.rolledBack() && "HOT_RELOAD_FAILED".equals(hotResult.code())) {
                                installedSummaryCache.clear();
                                pending.discardIfUnreferenced(prepared.stagedJar());
                                return OperationResult.rejected(
                                        "PLUGIN_HOT_UPDATE_ROLLED_BACK",
                                        "Python plugin " + pluginId + " (" + version
                                                + ") failed to start; previous version restored.");
                            }
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // Fall back to staging for restart
                    } finally {
                        if (extractTempDir != null) {
                            try {
                                UpdateFileSupport.deleteDirectoryTree(extractTempDir);
                            } catch (IOException ignored) {
                                // Best-effort cleanup of temporary extraction directory.
                            }
                        }
                    }
                }
                final PendingPluginOperations.StagedInstall staged = pending.stage(prepared);
                if (staged.accepted()) {
                    return OperationResult.accepted(
                            staged.code(),
                            "Python plugin " + pluginId + " (" + version
                                    + ") installation is pending; restart Cubism to apply it.");
                }
                pending.discardIfUnreferenced(prepared.stagedJar());
                return staged.code().equals("PLUGIN_PENDING_RECOVERY_REQUIRED")
                        ? pendingRecoveryRequired()
                        : OperationResult.rejected(staged.code(), "Plugin package was rejected safely.");
            }
        }
    }

    private static OperationResult pendingRecoveryRequired() {
        return PluginInstallOrchestrator.pendingRecoveryRequired();
    }

    private boolean hasPendingOperation(final String pluginId) {
        try {
            return pending.operations().stream()
                    .anyMatch(operation -> operation.pluginId().equals(pluginId));
        } catch (RuntimeException invalid) {
            return true;
        }
    }

    @Override
    public OperationResult uninstall(final String pluginId) {
        if (CORE_PLUGIN_ID.equals(pluginId)) {
            return OperationResult.rejected(
                    "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be uninstalled.");
        }
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) return pendingRecoveryRequired();
                return uninstallSingleLocked(pluginId);
            }
        }
    }

    @Override
    public OperationResult uninstallBatch(final java.util.Collection<String> pluginIds) {
        final BatchTargets targets = BatchTargets.collectNonCore(pluginIds);
        if (targets.ids().isEmpty()) {
            return targets.sawCore()
                    ? OperationResult.rejected(
                            "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be uninstalled.")
                    : OperationResult.rejected("PLUGIN_BATCH_EMPTY", "No plugins were selected.");
        }
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) return pendingRecoveryRequired();
                return batchLifecycleCoordinator.uninstallBatchLocked(targets, this::uninstallSingleLocked);
            }
        }
    }

    private OperationResult uninstallSingleLocked(final String pluginId) {
        final List<Path> archives = installedPaths(pluginId);
        if (archives.isEmpty()) {
            return OperationResult.rejected("PLUGIN_NOT_INSTALLED", "Plugin is not installed.");
        }
        final boolean hotEligible = archives.size() == 1 && !hasPendingOperation(pluginId);
        if (hotEligible && hotReloadCoordinator != null) {
            boolean hotUnloaded = false;
            try {
                if (hotReloadCoordinator.isLoaded(pluginId)) {
                    hotUnloaded = hotReloadCoordinator.hotUnload(pluginId).succeeded();
                }
            } catch (RuntimeException ignored) {
                // Fall back to staging uninstall for restart.
            }
            if (hotUnloaded) {
                final Path installedPath = archives.get(0);
                try {
                    if (PythonPluginZipInstaller.isPythonPluginDirectory(installedPath)) {
                        if (PythonPluginZipInstaller.uninstallById(pluginsDirectory, pluginId)
                                && !Files.exists(installedPath, LinkOption.NOFOLLOW_LINKS)) {
                            clearCrashFaultQuietly(pluginId);
                            installedSummaryCache.clear();
                            return OperationResult.accepted(
                                    "PLUGIN_HOT_APPLIED", "Plugin was uninstalled and applied immediately.");
                        }
                    } else {
                        Files.deleteIfExists(installedPath);
                        clearCrashFaultQuietly(pluginId);
                        installedSummaryCache.remove(installedPath);
                        return OperationResult.accepted(
                                "PLUGIN_HOT_APPLIED", "Plugin was uninstalled and applied immediately.");
                    }
                } catch (IOException | RuntimeException locked) {
                    // File or directory locked; fall back to staging
                }
            }
        }
        final PendingPluginOperations.StagedUninstall result = pending.stageUninstall(pluginId);
        if (result.accepted()) {
            return OperationResult.accepted(result.code(), "Plugin uninstall is pending; restart Cubism to apply it.");
        }
        return result.code().equals("PLUGIN_PENDING_RECOVERY_REQUIRED")
                ? pendingRecoveryRequired()
                : OperationResult.rejected(result.code(), "Plugin uninstall could not be staged.");
    }

    @Override
    public OperationResult disableAll() {
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) return pendingRecoveryRequired();
            return batchLifecycleCoordinator.disableAllLocked();
        }
    }

    @Override
    public RestrictedModeStatus restrictedModeStatus() {
        return restrictedModeCoordinator.status();
    }

    @Override
    public OperationResult setRestrictedMode(final boolean enabled) {
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) {
                return pendingRecoveryRequired();
            }
            return enabled ? restrictedModeCoordinator.enableLocked() : restrictedModeCoordinator.disableLocked();
        }
    }

    @Override
    public OperationResult setEnabled(final String pluginId, final boolean enabled) {
        if (CORE_PLUGIN_ID.equals(pluginId)) {
            return OperationResult.rejected(
                    "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be disabled.");
        }
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) return pendingRecoveryRequired();
            final Optional<Path> archive = installedArchive(pluginId);
            if (archive.isEmpty()) {
                return OperationResult.rejected("PLUGIN_NOT_INSTALLED", "Plugin is not installed.");
            }
            try {
                config.setPluginEnabled(pluginId, enabled);
                if (hotReloadCoordinator != null) {
                    if (!enabled && hotReloadCoordinator.isLoaded(pluginId)) {
                        final var unloadResult = hotReloadCoordinator.hotUnload(pluginId);
                        if (unloadResult.succeeded()) {
                            return OperationResult.accepted(
                                    "PLUGIN_HOT_APPLIED", "Plugin was disabled and applied immediately.");
                        }
                    } else if (enabled && !hotReloadCoordinator.isLoaded(pluginId)) {
                        final var loadResult = hotReloadCoordinator.hotLoad(archive.get());
                        if (loadResult.succeeded()) {
                            return OperationResult.accepted(
                                    "PLUGIN_HOT_APPLIED", "Plugin was enabled and applied immediately.");
                        }
                    }
                }
                return OperationResult.accepted(
                        enabled ? "PLUGIN_ENABLE_PENDING" : "PLUGIN_DISABLE_PENDING",
                        (enabled ? "Enable" : "Disable") + " is pending; restart Cubism to apply it.");
            } catch (RuntimeException failure) {
                return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Plugin state was not changed.");
            }
        }
    }

    @Override
    public OperationResult setEnabledBatch(final java.util.Collection<String> pluginIds, final boolean enabled) {
        final BatchTargets targets = BatchTargets.collectNonCore(pluginIds);
        if (targets.ids().isEmpty()) {
            return targets.sawCore()
                    ? OperationResult.rejected(
                            "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be disabled.")
                    : OperationResult.rejected("PLUGIN_BATCH_EMPTY", "No plugins were selected.");
        }
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) return pendingRecoveryRequired();
            return batchLifecycleCoordinator.setEnabledBatchLocked(targets, enabled);
        }
    }

    private void clearCrashFaultQuietly(final String pluginId) {
        final dev.turboism.core.plugin.PluginHotReloadPort coordinator = hotReloadCoordinator;
        if (coordinator == null) {
            return;
        }
        try {
            coordinator.clearCrashFault(pluginId);
        } catch (RuntimeException ignored) {
            // Best-effort cleanup after plugin archive removal.
        }
    }

    /**
     * Applies any journalled install/uninstall operations for the given home directory. Intended to run
     * during startup before plugins are loaded, since install and uninstall never take effect in the
     * running session.
     *
     * @param home Turboism home directory whose pending journal should be applied
     * @return the apply outcome; failures are reported as a status rather than thrown
     */
    public static PendingPluginOperations.ApplyResult applyPending(final Path home) {
        return new PendingPluginOperations(home).apply();
    }

    @Override
    public PendingChanges pendingChanges() {
        if (!active.get()) return new PendingChanges("", "PLUGIN_PENDING_UNAVAILABLE", List.of());
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            return new PendingChanges("", "PLUGIN_PENDING_WORKER_REQUIRED", List.of());
        }
        synchronized (PluginUpdateGate.rootLock(home)) {
            final PendingChanges snapshot = pending.pendingChanges();
            return frameworkRecoveryPending()
                    ? new PendingChanges(snapshot.snapshot(), "PLUGIN_FRAMEWORK_RECOVERY_PENDING", snapshot.changes())
                    : snapshot;
        }
    }

    @Override
    public OperationResult discardPendingChanges(final String expectedSnapshot) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            return OperationResult.rejected("PLUGIN_PENDING_WORKER_REQUIRED", "Use the background worker.");
        }
        final Optional<PluginUpdateGate.Lease> lease = PluginUpdateGate.acquireLease(home);
        if (lease.isEmpty()) {
            return OperationResult.rejected("PLUGIN_PENDING_BUSY", "Another update operation is active.");
        }
        try (PluginUpdateGate.Lease owned = lease.orElseThrow()) {
            synchronized (PluginUpdateGate.rootLock(home)) {
                if (!active.get())
                    return OperationResult.rejected("PLUGIN_PENDING_UNAVAILABLE", "Plugin management is closed.");
                if (frameworkRecoveryPending()) {
                    return OperationResult.rejected(
                            "PLUGIN_FRAMEWORK_RECOVERY_PENDING",
                            "Restart through the managed launcher to finish framework recovery before cancelling plugin intent.");
                }
                return pending.discardPendingChanges(expectedSnapshot);
            }
        }
    }

    private boolean frameworkRecoveryPending() {
        final Path work = dev.turboism.update.FrameworkUpdateHealth.workDirectory(home);
        for (String name : List.of("pending.json", "journal.json")) {
            try {
                Files.readAttributes(
                        work.resolve(name),
                        java.nio.file.attribute.BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS);
                return true;
            } catch (java.nio.file.NoSuchFileException absent) {
                // Neither queued framework intent nor a health/rollback transaction may be cancelled here.
            } catch (IOException | RuntimeException uncertain) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void close() {
        if (!active.compareAndSet(true, false)) return;
        RuntimeException closeFailure = null;
        try {
            autoUpdater.close();
        } catch (RuntimeException failure) {
            closeFailure = failure;
        }
        try {
            if (marketService != null) marketService.close();
        } catch (RuntimeException failure) {
            if (closeFailure == null) closeFailure = failure;
            else closeFailure.addSuppressed(failure);
        }
        closeFailure = installOrchestrator.close(closeFailure);
        if (closeFailure != null) throw closeFailure;
    }

    private List<PluginInfo> installed() {
        return installedSummaryCache.installed();
    }

    private Optional<Path> installedArchive(final String pluginId) {
        return installedSummaryCache.installedArchive(pluginId);
    }

    private List<Path> installedPaths(final String pluginId) {
        return installedSummaryCache.installedPaths(pluginId);
    }

    private static Map<String, String> safeMap(final Supplier<Map<String, String>> supplier) {
        final Map<String, String> values = supplier.get();
        return values == null ? Map.of() : values;
    }

    private static PluginDetails details(final PluginInfo plugin, final PluginArchiveMetadata metadata) {
        return new PluginDetails(
                plugin,
                metadata.turboismApi(),
                metadata.authors(),
                metadata.license(),
                metadata.website(),
                metadata.dependencies(),
                metadata.permissions(),
                metadata.capabilities(),
                metadata.requiresCubism(),
                metadata.ui(),
                metadata.entrypoints(),
                metadata.resources(),
                metadata.i18nBaseName(),
                metadata.locales(),
                metadata.eventExports(),
                metadata.eventImports(),
                metadata.readme(),
                metadata.hotReload(),
                metadata.cubismCompatibility());
    }

    static void configurePluginJarChooser(final JFileChooser chooser) {
        dev.turboism.pluginmanagement.install.SwingPackageChooser.configurePluginJarChooser(chooser);
    }

    interface PackageChooser extends dev.turboism.pluginmanagement.install.PackageChooser {}

    static final class SwingPackageChooser extends dev.turboism.pluginmanagement.install.SwingPackageChooser
            implements PackageChooser {
        SwingPackageChooser() {
            super();
        }

        SwingPackageChooser(
                final Supplier<JFileChooser> chooserFactory,
                final Runnable afterInitialActiveCheck,
                final Runnable afterCloseDeactivated) {
            super(chooserFactory, afterInitialActiveCheck, afterCloseDeactivated);
        }
    }
}
