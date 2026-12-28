package dev.turboism.pluginmanagement;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.i18n.LocalizationDiagnosticSink;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.update.UpdateFileSupport;
import java.awt.Component;
import java.awt.HeadlessException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;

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
    private final PackageChooser packageChooser;
    private final Supplier<List<PluginInfo>> runtimePlugins;
    private final MetadataLocaleProvider metadataLocale;
    private final RuntimeConfigRepository config;
    private final PendingPluginOperations pending;
    private final PluginCatalogStateStore catalogState;
    private final ExecutorService installExecutor;
    private final PluginMarketService marketService;
    private final AtomicReference<InstallRequest> currentInstall = new AtomicReference<>();
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final LocalizationDiagnosticSink metadataDiagnostics;
    private volatile PluginAutoUpdateControl autoUpdater = PluginAutoUpdateControl.unavailable();
    private volatile dev.turboism.core.plugin.PluginHotReloadPort hotReloadCoordinator;
    private volatile Supplier<Optional<String>> cubismVersion = Optional::empty;
    private volatile Supplier<Map<String, String>> loadFailures = Map::of;
    private volatile Supplier<Map<String, String>> loadFailureCodes = Map::of;
    private volatile Supplier<Optional<StartupSummary>> startupSummarySupplier = Optional::empty;
    private volatile java.util.function.ToIntFunction<String> quarantinedEventRouteResetter;
    private volatile boolean sessionSafeMode;
    private volatile boolean sessionRestrictedReleased;
    private volatile Set<String> postExitRestartRequiredIds = Set.of();
    private final Object mutationLock = new Object();
    private final Map<Path, CachedInstalledSummary> installedSummaryCache = new ConcurrentHashMap<>();
    volatile Runnable beforePythonZipInstall = () -> {};

    private record CachedInstalledSummary(
            long lastModifiedMillis, long sizeBytes, Locale locale, Optional<PluginInfo> info) {}

    public RuntimePluginManagementService(final Path home, final Supplier<List<PluginInfo>> runtimePlugins) {
        this(
                home,
                RuntimePluginManagementService::choosePluginPackage,
                new SwingPackageChooser(),
                runtimePlugins,
                () -> Locale.getDefault(Locale.Category.DISPLAY));
    }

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

    /** Production factory: metadata i18n diagnostics reach the supplied runtime log sink. */
    public static RuntimePluginManagementService withMetadataLocale(
            final Path home,
            final Supplier<List<PluginInfo>> runtimePlugins,
            final MetadataLocaleProvider metadataLocale,
            final Consumer<String> diagnostics) {
        return new RuntimePluginManagementService(
                home,
                RuntimePluginManagementService::choosePluginPackage,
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
        this.packageChooser = java.util.Objects.requireNonNull(packageChooser, "packageChooser");
        this.runtimePlugins = java.util.Objects.requireNonNull(runtimePlugins, "runtimePlugins");
        this.metadataLocale = java.util.Objects.requireNonNull(metadataLocale, "metadataLocale");
        final Consumer<String> diagnostic = java.util.Objects.requireNonNull(diagnostics, "diagnostics");
        this.metadataDiagnostics = value -> diagnostic.accept(value.code() + ": " + value.message());
        config = new RuntimeConfigRepository(normalized, ignored -> {});
        pending = new PendingPluginOperations(normalized);
        catalogState = new PluginCatalogStateStore(normalized, diagnostic);
        this.installExecutor = java.util.Objects.requireNonNull(installExecutor, "installExecutor");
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

    /** Binds the hot-reload coordinator for immediate runtime lifecycle operations. */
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
        this.sessionSafeMode = active;
        this.sessionRestrictedReleased = false;
    }

    /** Binds the host Cubism version provider. */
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

    /** Returns the installation home directory path. */
    public Path homeDirectory() {
        return home;
    }

    /** Returns the pending operations journal for startup staging. */
    public PendingPluginOperations pendingOperations() {
        return pending;
    }

    /** Returns the supplier of the current host Cubism version. */
    public Supplier<Optional<String>> cubismVersionSupplier() {
        return cubismVersion;
    }

    /** Returns the market service for in-app catalog browsing and installs. */
    public PluginMarketService marketService() {
        return marketService;
    }

    PluginHotReloadPort hotReloadPort() {
        return hotReloadCoordinator;
    }

    Optional<Path> installedArchiveFor(final String pluginId) {
        return installedArchive(pluginId);
    }

    dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome setEnabledForDev(
            final String pluginId, final boolean enabled, final String protectedCallerId) {
        if (CORE_PLUGIN_ID.equals(pluginId)) {
            return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                    "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be modified.");
        }
        if (RuntimePluginDevReloadService.isProtectedPlugin(pluginId, protectedCallerId)) {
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
                result.accepted(),
                result.code(),
                false,
                generation,
                Optional.of(pluginId),
                version,
                result.message());
    }

    dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome hotReloadLocalPackage(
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
                    if (RuntimePluginDevReloadService.isProtectedPlugin(pluginId, protectedCallerId)) {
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
                    final LocalDependencyCheck depCheck = checkLocalRequiredDependencies(prepared.descriptor());
                    if (!depCheck.satisfied()) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                depCheck.rejection().code(), depCheck.rejection().message());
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
                                "HOT_RELOAD_ARTIFACT_CONFLICT",
                                "Installed artifact layout prevents safe hot reload.");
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
                    if (RuntimePluginDevReloadService.isProtectedPlugin(pluginId, protectedCallerId)) {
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
                    final LocalDependencyCheck depCheck = checkLocalRequiredDependencies(prepared.descriptor());
                    if (!depCheck.satisfied()) {
                        return dev.turboism.sdk.runtime.PluginDevReloadService.HotReloadOutcome.rejected(
                                depCheck.rejection().code(), depCheck.rejection().message());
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
                                "HOT_RELOAD_ARTIFACT_CONFLICT",
                                "Installed artifact layout prevents safe hot reload.");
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
                false,
                hotResult.code(),
                false,
                generation,
                Optional.of(pluginId),
                Optional.of(version),
                safeMessage);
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

    /** Binds the background official-plugin auto-updater owned by this management service. */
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
                .forEach(plugin ->
                        catalog.putIfAbsent(plugin.id(), withLoadFailureState(plugin, failureCodes, failures)));
        final PluginInfo loadedCore = catalog.get(CORE_PLUGIN_ID);
        catalog.put(CORE_PLUGIN_ID, loadedCore == null ? corePlugin() : withCoreFlag(loadedCore));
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
            if (existing != null) catalog.put(existing.id(), withDesired(existing, disabled, pendingLabel));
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
                .map(plugin ->
                        withDesired(plugin, disabled, plugin.pendingOperation().orElse(null)))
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
        if (plugin.core()) return Optional.of(coreDetails(plugin));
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
        final Consumer<OperationResult> requested = java.util.Objects.requireNonNull(completion, "completion");
        if (!active.get()) {
            requested.accept(cancelledInstall());
            return;
        }
        if (pending.recoveryRequired()) {
            requested.accept(pendingRecoveryRequired());
            return;
        }
        final InstallRequest request = new InstallRequest(requested);
        if (!currentInstall.compareAndSet(null, request)) {
            requested.accept(OperationResult.rejected(
                    "PLUGIN_INSTALL_BUSY", "Another plugin installation is already in progress."));
            return;
        }
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            packageChooser.choose(selection -> selected(selection, request));
        } catch (RuntimeException failure) {
            request.settle(cancelledInstall());
        }
    }

    @Override
    public void requestInstallPath(final Path packagePath, final Consumer<OperationResult> completion) {
        requestInstallPaths(packagePath == null ? List.of() : List.of(packagePath), completion);
    }

    @Override
    public void requestInstallPaths(final List<Path> packagePaths, final Consumer<OperationResult> completion) {
        final Consumer<OperationResult> requested = java.util.Objects.requireNonNull(completion, "completion");
        if (!active.get()) {
            requested.accept(cancelledInstall());
            return;
        }
        if (pending.recoveryRequired()) {
            requested.accept(pendingRecoveryRequired());
            return;
        }
        if (packagePaths == null || packagePaths.isEmpty()) {
            requested.accept(cancelledInstall());
            return;
        }
        final List<Path> paths = new ArrayList<>(packagePaths.size());
        for (final Path candidate : packagePaths) {
            if (!isSupportedLocalPackagePath(candidate)) {
                requested.accept(OperationResult.rejected(
                        "PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", "Only .jar and .zip plugin packages are supported."));
                return;
            }
            paths.add(candidate);
        }
        final InstallRequest request = new InstallRequest(requested);
        if (!currentInstall.compareAndSet(null, request)) {
            requested.accept(OperationResult.rejected(
                    "PLUGIN_INSTALL_BUSY", "Another plugin installation is already in progress."));
            return;
        }
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            installExecutor.execute(() -> {
                if (!active.get()) {
                    request.settle(cancelledInstall());
                    return;
                }
                OperationResult result;
                try {
                    result = installPathsSequentially(paths);
                } catch (RuntimeException failure) {
                    result = failedInstall();
                }
                request.settle(result);
            });
        } catch (RejectedExecutionException closed) {
            request.settle(active.get() ? failedInstall() : cancelledInstall());
        }
    }

    static boolean isSupportedLocalPackagePath(final Path path) {
        if (path == null) {
            return false;
        }
        if (Files.isDirectory(path)) {
            return false;
        }
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return false;
        }
        final String lower = fileName.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".zip");
    }

    private OperationResult installPathsSequentially(final List<Path> paths) {
        if (paths.size() == 1) {
            return stage(Optional.of(paths.get(0)));
        }
        int hotApplied = 0;
        int stagedPending = 0;
        int failed = 0;
        OperationResult firstFailure = null;
        for (final Path path : paths) {
            if (!active.get()) {
                return cancelledInstall();
            }
            final OperationResult single = stage(Optional.of(path));
            if (single.accepted()) {
                if ("PLUGIN_HOT_APPLIED".equals(single.code())) {
                    hotApplied++;
                } else {
                    stagedPending++;
                }
            } else {
                failed++;
                if (firstFailure == null) {
                    firstFailure = single;
                }
            }
        }
        final int succeeded = hotApplied + stagedPending;
        if (failed == 0) {
            if (stagedPending == 0) {
                return OperationResult.accepted(
                        "PLUGIN_HOT_APPLIED",
                        "Installed and enabled " + hotApplied + " plugin package(s) immediately.");
            }
            return OperationResult.accepted(
                    "PLUGIN_INSTALL_PENDING",
                    "Installed " + succeeded + " plugin package(s); restart Cubism to apply pending changes.");
        }
        if (succeeded == 0 && firstFailure != null) {
            return firstFailure;
        }
        return OperationResult.rejected(
                "PLUGIN_BATCH_PARTIAL_FAILED",
                "Installed " + succeeded + " of " + paths.size() + " plugin package(s); " + failed + " failed.");
    }

    private void selected(final Optional<Path> selection, final InstallRequest request) {
        if (!active.get()) {
            request.settle(cancelledInstall());
            return;
        }
        final Optional<Path> selected = selection == null ? Optional.empty() : selection;
        if (selected.isEmpty()) {
            request.settle(cancelledInstall());
            return;
        }
        try {
            installExecutor.execute(() -> {
                if (!active.get()) {
                    request.settle(cancelledInstall());
                    return;
                }
                OperationResult result;
                try {
                    result = stage(selected);
                } catch (RuntimeException failure) {
                    result = failedInstall();
                }
                request.settle(result);
            });
        } catch (RejectedExecutionException closed) {
            request.settle(active.get() ? failedInstall() : cancelledInstall());
        }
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

                final LocalDependencyCheck depCheck = checkLocalRequiredDependencies(prepared.descriptor());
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

    private record LocalDependencyCheck(
            boolean satisfied, boolean requiresRestartForDependency, OperationResult rejection) {}

    private LocalDependencyCheck checkLocalRequiredDependencies(final PluginDescriptor descriptor) {
        final List<PluginDescriptor.DependencyRef> deps = descriptor.dependencies();
        if (deps == null || deps.isEmpty()) {
            return new LocalDependencyCheck(true, false, null);
        }
        final List<PluginInfo> installed = plugins();
        final Map<String, PluginInfo> byId = new HashMap<>();
        for (final PluginInfo info : installed) {
            byId.put(info.id(), info);
        }
        boolean pendingDep = false;
        for (final PluginDescriptor.DependencyRef dep : deps) {
            if (!"required".equalsIgnoreCase(dep.type())) {
                continue;
            }
            final VersionRange range;
            try {
                range = VersionRange.parse(dep.version());
            } catch (IllegalArgumentException invalid) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Plugin declares an invalid required dependency version range for " + dep.id() + ": "
                                        + dep.version()));
            }
            final PluginInfo present = byId.get(dep.id());
            if (present == null) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_MISSING",
                                "Missing required dependency " + dep.id() + " " + dep.version()
                                        + ". Install it from the Plugin Market first."));
            }
            final PluginVersion presentVersion;
            try {
                presentVersion = PluginVersion.parse(present.version());
            } catch (IllegalArgumentException invalid) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Required dependency " + dep.id() + " has an unparsable version " + present.version()));
            }
            if (!range.contains(presentVersion)) {
                return new LocalDependencyCheck(
                        false,
                        false,
                        OperationResult.rejected(
                                "PLUGIN_DEPENDENCY_INCOMPATIBLE",
                                "Required dependency " + dep.id() + " " + dep.version()
                                        + " is not satisfied by installed version " + presentVersion
                                        + ". Update it in the Plugin Market first."));
            }
            if ("NOT_INSTALLED".equalsIgnoreCase(present.effectiveState())) {
                pendingDep = true;
            }
        }
        return new LocalDependencyCheck(true, pendingDep, null);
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

    private static OperationResult cancelledInstall() {
        return OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Plugin installation was cancelled.");
    }

    private static OperationResult failedInstall() {
        return OperationResult.rejected("PLUGIN_INSTALL_FAILED", "Plugin package was rejected safely.");
    }

    private static OperationResult pendingRecoveryRequired() {
        return OperationResult.rejected(
                "PLUGIN_PENDING_RECOVERY_REQUIRED",
                "Plugin changes are blocked until the pending operations journal is recovered.");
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
        final BatchTargets targets = collectNonCoreTargets(pluginIds);
        if (targets.ids().isEmpty()) {
            return targets.sawCore()
                    ? OperationResult.rejected(
                            "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be uninstalled.")
                    : OperationResult.rejected("PLUGIN_BATCH_EMPTY", "No plugins were selected.");
        }
        synchronized (PluginUpdateGate.rootLock(home)) {
            synchronized (mutationLock) {
                if (pending.recoveryRequired()) return pendingRecoveryRequired();
                int appliedCount = 0;
                int pendingCount = 0;
                int failedCount = 0;
                for (final String pluginId : targets.ids()) {
                    final OperationResult item = uninstallSingleLocked(pluginId);
                    if (!item.accepted()) {
                        if ("PLUGIN_PENDING_RECOVERY_REQUIRED".equals(item.code())) {
                            return item;
                        }
                        failedCount++;
                    } else if ("PLUGIN_HOT_APPLIED".equals(item.code())) {
                        appliedCount++;
                    } else {
                        pendingCount++;
                    }
                }
                final String summary = formatBatchSummary("Uninstall", appliedCount, pendingCount, failedCount);
                if (appliedCount == 0 && pendingCount == 0) {
                    return OperationResult.rejected("PLUGIN_BATCH_UNINSTALL_FAILED", summary);
                }
                if (failedCount > 0) {
                    return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_PARTIAL", summary);
                }
                if (pendingCount == 0) {
                    return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_APPLIED", summary);
                }
                return OperationResult.accepted("PLUGIN_BATCH_UNINSTALL_PENDING", summary);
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
            final java.util.LinkedHashSet<String> targetIds = new java.util.LinkedHashSet<>();
            for (final PluginInfo plugin : installed()) {
                if (!CORE_PLUGIN_ID.equals(plugin.id())) {
                    targetIds.add(plugin.id());
                }
            }
            for (final PluginInfo plugin : runtimePlugins.get()) {
                if (!CORE_PLUGIN_ID.equals(plugin.id())) {
                    targetIds.add(plugin.id());
                }
            }
            if (targetIds.isEmpty()) {
                return OperationResult.accepted("PLUGIN_DISABLE_ALL_NONE", "No third-party plugins are installed.");
            }
            final Set<String> alreadyDisabled = config.disabledPlugins();
            final List<String> toDisable = targetIds.stream()
                    .filter(id -> !alreadyDisabled.contains(id)
                            || (hotReloadCoordinator != null && hotReloadCoordinator.isLoaded(id)))
                    .toList();
            if (toDisable.isEmpty()) {
                return OperationResult.accepted(
                        "PLUGIN_DISABLE_ALL_NONE", "All third-party plugins are already disabled.");
            }
            try {
                config.disablePlugins(toDisable);
                boolean pendingRestart = false;
                if (hotReloadCoordinator != null) {
                    for (final String pluginId : toDisable) {
                        if (hotReloadCoordinator.isLoaded(pluginId)) {
                            final var unloadResult = hotReloadCoordinator.hotUnload(pluginId);
                            if (!unloadResult.succeeded()) {
                                pendingRestart = true;
                            }
                        }
                    }
                }
                if (!pendingRestart) {
                    return OperationResult.accepted(
                            "PLUGIN_DISABLE_ALL_APPLIED", "All third-party plugins were disabled.");
                }
                return OperationResult.accepted(
                        "PLUGIN_DISABLE_ALL_PENDING",
                        "All third-party plugins were disabled; restart Cubism to apply remaining changes.");
            } catch (RuntimeException failure) {
                return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Plugin state was not changed.");
            }
        }
    }

    @Override
    public RestrictedModeStatus restrictedModeStatus() {
        final boolean persistedSafeMode;
        final Set<String> disabled;
        try {
            persistedSafeMode = config.safeMode();
            disabled = config.disabledPlugins();
        } catch (RuntimeException invalidConfig) {
            return new RestrictedModeStatus(true, sessionSafeMode && !sessionRestrictedReleased, true, 0, 0);
        }
        final boolean sessionOverrideActive = sessionSafeMode && !sessionRestrictedReleased;
        final boolean restrictedActive = persistedSafeMode || sessionOverrideActive;
        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final java.util.LinkedHashSet<String> installedThirdParty = new java.util.LinkedHashSet<>();
        for (final PluginInfo plugin : installed()) {
            if (!CORE_PLUGIN_ID.equals(plugin.id())) {
                installedThirdParty.add(plugin.id());
            }
        }
        final java.util.LinkedHashSet<String> loadedThirdParty = new java.util.LinkedHashSet<>();
        for (final String id : installedThirdParty) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedThirdParty.add(id);
            }
        }
        for (final String id : runtimeLoaded) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedThirdParty.add(id);
            }
        }
        if (restrictedActive) {
            int pausedCount = 0;
            for (final String id : installedThirdParty) {
                if (!disabled.contains(id) && !loadedThirdParty.contains(id)) {
                    pausedCount++;
                }
            }
            return new RestrictedModeStatus(
                    persistedSafeMode, sessionOverrideActive, true, pausedCount, loadedThirdParty.size());
        }
        int restartRequired = 0;
        for (final String id : postExitRestartRequiredIds) {
            if (installedThirdParty.contains(id) && !disabled.contains(id) && !loadedThirdParty.contains(id)) {
                restartRequired++;
            }
        }
        return new RestrictedModeStatus(false, false, false, 0, restartRequired);
    }

    @Override
    public OperationResult setRestrictedMode(final boolean enabled) {
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) {
                return pendingRecoveryRequired();
            }
            return enabled ? enableRestrictedModeLocked() : disableRestrictedModeLocked();
        }
    }

    private OperationResult enableRestrictedModeLocked() {
        try {
            config.setSafeMode(true);
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Restricted mode state was not changed.");
        }
        sessionRestrictedReleased = false;
        postExitRestartRequiredIds = Set.of();

        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final java.util.LinkedHashMap<String, Path> loadedTargets = new java.util.LinkedHashMap<>();
        for (final PluginInfo plugin : installed()) {
            final String id = plugin.id();
            if (!CORE_PLUGIN_ID.equals(id) && isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedTargets.put(id, installedArchive(id).orElse(null));
            }
        }
        for (final String id : runtimeLoaded) {
            if (isCurrentlyLoaded(id, runtimeLoaded)) {
                loadedTargets.putIfAbsent(id, installedArchive(id).orElse(null));
            }
        }
        if (loadedTargets.isEmpty()) {
            return OperationResult.accepted(
                    "PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED",
                    "Restricted mode enabled; no active third-party plugins needed unloading.");
        }
        final List<String> unloadOrder = topologicalUnloadOrder(loadedTargets);
        int appliedCount = 0;
        int pendingCount = 0;
        for (final String pluginId : unloadOrder) {
            if (hotReloadCoordinator == null) {
                pendingCount++;
                continue;
            }
            try {
                if (!hotReloadCoordinator.isLoaded(pluginId)) {
                    appliedCount++;
                } else if (hotReloadCoordinator.hotUnload(pluginId).succeeded()) {
                    appliedCount++;
                } else {
                    pendingCount++;
                }
            } catch (RuntimeException ignored) {
                pendingCount++;
            }
        }
        final String summary = formatBatchSummary("Restricted mode enable", appliedCount, pendingCount, 0);
        if (pendingCount == 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED", summary);
        }
        if (appliedCount > 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_PARTIAL", summary);
        }
        return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_ENABLED_PENDING", summary);
    }

    private OperationResult disableRestrictedModeLocked() {
        final boolean persistedSafeMode;
        final Set<String> disabled;
        try {
            persistedSafeMode = config.safeMode();
            if (persistedSafeMode) {
                config.setSafeMode(false);
            }
            disabled = config.disabledPlugins();
        } catch (RuntimeException failure) {
            return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Restricted mode state was not changed.");
        }
        sessionRestrictedReleased = true;

        final Set<String> runtimeLoaded = collectRuntimeLoadedThirdPartyIds();
        final java.util.LinkedHashMap<String, Path> loadTargets = new java.util.LinkedHashMap<>();
        for (final PluginInfo plugin : installed()) {
            final String id = plugin.id();
            if (CORE_PLUGIN_ID.equals(id) || disabled.contains(id) || isCurrentlyLoaded(id, runtimeLoaded)) {
                continue;
            }
            installedArchive(id).ifPresent(path -> loadTargets.put(id, path));
        }
        if (loadTargets.isEmpty()) {
            postExitRestartRequiredIds = Set.of();
            return OperationResult.accepted(
                    "PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED",
                    "Restricted mode disabled; enabled third-party plugins are active.");
        }
        final List<String> loadOrder = topologicalLoadOrder(loadTargets);
        int appliedCount = 0;
        final java.util.LinkedHashSet<String> pendingIds = new java.util.LinkedHashSet<>();
        for (final String pluginId : loadOrder) {
            final Path archive = loadTargets.get(pluginId);
            if (hotReloadCoordinator == null || archive == null) {
                pendingIds.add(pluginId);
                continue;
            }
            try {
                if (hotReloadCoordinator.isLoaded(pluginId)) {
                    appliedCount++;
                } else if (hotReloadCoordinator.hotLoad(archive).succeeded()) {
                    appliedCount++;
                } else {
                    pendingIds.add(pluginId);
                }
            } catch (RuntimeException ignored) {
                pendingIds.add(pluginId);
            }
        }
        postExitRestartRequiredIds = Set.copyOf(pendingIds);
        final String summary = formatBatchSummary("Restricted mode exit", appliedCount, pendingIds.size(), 0);
        if (pendingIds.isEmpty()) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", summary);
        }
        if (appliedCount > 0) {
            return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_PARTIAL", summary);
        }
        return OperationResult.accepted("PLUGIN_RESTRICTED_MODE_DISABLED_PENDING", summary);
    }

    private Set<String> collectRuntimeLoadedThirdPartyIds() {
        final java.util.LinkedHashSet<String> loadedIds = new java.util.LinkedHashSet<>();
        for (final PluginInfo plugin : runtimePlugins.get()) {
            if (!plugin.core()
                    && !CORE_PLUGIN_ID.equals(plugin.id())
                    && ("ENABLED".equals(plugin.effectiveState()) || "LOADED".equals(plugin.effectiveState()))) {
                loadedIds.add(plugin.id());
            }
        }
        return loadedIds;
    }

    private boolean isCurrentlyLoaded(final String pluginId, final Set<String> runtimeLoaded) {
        final PluginHotReloadPort coordinator = this.hotReloadCoordinator;
        if (coordinator != null) {
            return coordinator.isLoaded(pluginId);
        }
        return runtimeLoaded.contains(pluginId);
    }

    private List<String> topologicalUnloadOrder(final Map<String, Path> targets) {
        final List<String> reversed = new ArrayList<>(topologicalLoadOrder(targets));
        java.util.Collections.reverse(reversed);
        return reversed;
    }

    private List<String> topologicalLoadOrder(final Map<String, Path> targets) {
        if (targets.size() <= 1) {
            return List.copyOf(targets.keySet());
        }
        final Locale locale = metadataLocale.get();
        final Map<String, Set<String>> dependentsByDependency = new HashMap<>();
        final Map<String, Integer> inDegree = new HashMap<>();
        for (final String id : targets.keySet()) {
            dependentsByDependency.put(id, new java.util.LinkedHashSet<>());
            inDegree.put(id, 0);
        }
        for (final var entry : targets.entrySet()) {
            final String pluginId = entry.getKey();
            final Path archive = entry.getValue();
            if (archive == null) {
                continue;
            }
            final Optional<PluginArchiveMetadata> metadata =
                    PluginArchiveMetadata.readSummary(archive, locale, metadataDiagnostics);
            if (metadata.isEmpty()) {
                continue;
            }
            for (final Dependency dep : metadata.get().dependencies()) {
                final String depId = dep.id();
                if (targets.containsKey(depId) && !pluginId.equals(depId)) {
                    if (dependentsByDependency.get(depId).add(pluginId)) {
                        inDegree.put(pluginId, inDegree.get(pluginId) + 1);
                    }
                }
            }
        }
        final java.util.PriorityQueue<String> ready = new java.util.PriorityQueue<>();
        for (final var entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        final List<String> ordered = new ArrayList<>(targets.size());
        while (!ready.isEmpty()) {
            final String next = ready.poll();
            ordered.add(next);
            for (final String dependent : dependentsByDependency.get(next)) {
                final int remaining = inDegree.get(dependent) - 1;
                inDegree.put(dependent, remaining);
                if (remaining == 0) {
                    ready.add(dependent);
                }
            }
        }
        if (ordered.size() < targets.size()) {
            targets.keySet().stream()
                    .filter(id -> !ordered.contains(id))
                    .sorted()
                    .forEach(ordered::add);
        }
        return ordered;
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
        final BatchTargets targets = collectNonCoreTargets(pluginIds);
        if (targets.ids().isEmpty()) {
            return targets.sawCore()
                    ? OperationResult.rejected(
                            "PLUGIN_CORE_PROTECTED", "The Turboism framework component cannot be disabled.")
                    : OperationResult.rejected("PLUGIN_BATCH_EMPTY", "No plugins were selected.");
        }
        synchronized (mutationLock) {
            if (pending.recoveryRequired()) return pendingRecoveryRequired();
            final java.util.LinkedHashMap<String, Path> installedTargets = new java.util.LinkedHashMap<>();
            int failedCount = 0;
            for (final String pluginId : targets.ids()) {
                final Optional<Path> archive = installedArchive(pluginId);
                if (archive.isPresent()) {
                    installedTargets.put(pluginId, archive.get());
                } else {
                    failedCount++;
                }
            }
            if (installedTargets.isEmpty()) {
                return OperationResult.rejected("PLUGIN_NOT_INSTALLED", "No selected plugins are installed.");
            }
            try {
                config.setPluginsEnabled(installedTargets.keySet(), enabled);
            } catch (RuntimeException failure) {
                return OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Plugin state was not changed.");
            }
            int appliedCount = 0;
            int pendingCount = 0;
            for (final var entry : installedTargets.entrySet()) {
                final String pluginId = entry.getKey();
                final Path archive = entry.getValue();
                if (hotReloadCoordinator != null) {
                    try {
                        if (!enabled) {
                            if (!hotReloadCoordinator.isLoaded(pluginId)) {
                                appliedCount++;
                            } else if (hotReloadCoordinator.hotUnload(pluginId).succeeded()) {
                                appliedCount++;
                            } else {
                                pendingCount++;
                            }
                        } else {
                            if (hotReloadCoordinator.isLoaded(pluginId)) {
                                appliedCount++;
                            } else if (hotReloadCoordinator.hotLoad(archive).succeeded()) {
                                appliedCount++;
                            } else {
                                pendingCount++;
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // Config change already succeeded; fall back to pending restart for this plugin.
                        pendingCount++;
                    }
                } else {
                    pendingCount++;
                }
            }
            final String summary =
                    formatBatchSummary(enabled ? "Enable" : "Disable", appliedCount, pendingCount, failedCount);
            if (failedCount > 0) {
                return OperationResult.accepted(
                        enabled ? "PLUGIN_BATCH_ENABLE_PARTIAL" : "PLUGIN_BATCH_DISABLE_PARTIAL", summary);
            }
            if (pendingCount == 0) {
                return OperationResult.accepted(
                        enabled ? "PLUGIN_BATCH_ENABLE_APPLIED" : "PLUGIN_BATCH_DISABLE_APPLIED", summary);
            }
            return OperationResult.accepted(
                    enabled ? "PLUGIN_BATCH_ENABLE_PENDING" : "PLUGIN_BATCH_DISABLE_PENDING", summary);
        }
    }

    private record BatchTargets(Set<String> ids, boolean sawCore) {}

    private static BatchTargets collectNonCoreTargets(final java.util.Collection<String> pluginIds) {
        if (pluginIds == null || pluginIds.isEmpty()) {
            return new BatchTargets(Set.of(), false);
        }
        final java.util.LinkedHashSet<String> targetIds = new java.util.LinkedHashSet<>();
        boolean sawCore = false;
        for (final String pluginId : pluginIds) {
            if (pluginId == null || pluginId.isBlank()) {
                continue;
            }
            if (CORE_PLUGIN_ID.equals(pluginId)) {
                sawCore = true;
                continue;
            }
            targetIds.add(pluginId);
        }
        return new BatchTargets(targetIds, sawCore);
    }

    private static String formatBatchSummary(
            final String verb, final int appliedCount, final int pendingCount, final int failedCount) {
        final List<String> parts = new ArrayList<>();
        if (appliedCount > 0) {
            parts.add(appliedCount + " applied immediately");
        }
        if (pendingCount > 0) {
            parts.add(pendingCount + " pending restart");
        }
        if (failedCount > 0) {
            parts.add(failedCount + " failed");
        }
        return verb + " batch completed: " + String.join(", ", parts) + ".";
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
        try {
            packageChooser.close();
        } catch (RuntimeException failure) {
            if (closeFailure == null) closeFailure = failure;
            else closeFailure.addSuppressed(failure);
        }
        final InstallRequest request = currentInstall.get();
        if (request != null) {
            try {
                request.settle(cancelledInstall());
            } catch (RuntimeException failure) {
                if (closeFailure == null) closeFailure = failure;
                else closeFailure.addSuppressed(failure);
            }
        }
        installExecutor.shutdownNow();
        try {
            if (!installExecutor.awaitTermination(5L, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Plugin installation did not quiesce before core scope close");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while closing plugin installation", interrupted);
        }
        if (closeFailure != null) throw closeFailure;
    }

    private List<PluginInfo> installed() {
        if (!Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            installedSummaryCache.clear();
            return List.of();
        }
        final List<PluginInfo> result = new ArrayList<>();
        final Locale locale = metadataLocale.get();
        final List<Path> entries = listInstalledCandidates();
        installedSummaryCache.keySet().retainAll(Set.copyOf(entries));
        for (Path path : entries) {
            final Optional<PluginInfo> summary = readCachedInstalledSummary(path, locale);
            summary.ifPresent(result::add);
        }
        return result;
    }

    private List<Path> listInstalledCandidates() {
        try (var files = Files.list(pluginsDirectory)) {
            return files.filter(candidate -> (Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)
                                    && candidate.getFileName().toString().endsWith(".jar"))
                            || PythonPluginZipInstaller.isPythonPluginDirectory(candidate))
                    .sorted()
                    .toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /**
     * Reuses parsed plugin archive summaries when file timestamp, byte size, and locale stay
     * unchanged to avoid reopening every plugin JAR across repeated startup and UI queries.
     */
    private Optional<PluginInfo> readCachedInstalledSummary(final Path path, final Locale locale) {
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException unreadable) {
            installedSummaryCache.remove(path);
            return Optional.empty();
        }
        final long mtime = attributes.lastModifiedTime().toMillis();
        final long size = attributes.size();
        final CachedInstalledSummary cached = installedSummaryCache.get(path);
        if (cached != null
                && cached.lastModifiedMillis() == mtime
                && cached.sizeBytes() == size
                && Objects.equals(cached.locale(), locale)) {
            return cached.info();
        }
        final Optional<PluginArchiveMetadata> metadata =
                PluginArchiveMetadata.readSummary(path, locale, metadataDiagnostics);
        final Optional<PluginInfo> parsed = metadata.filter(value -> !CORE_PLUGIN_ID.equals(value.id()))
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
                        value.authors()));
        installedSummaryCache.put(path, new CachedInstalledSummary(mtime, size, locale, parsed));
        return parsed;
    }

    private Optional<Path> installedArchive(final String pluginId) {
        return installedPaths(pluginId).stream().findFirst();
    }

    private List<Path> installedPaths(final String pluginId) {
        if (!Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
            installedSummaryCache.clear();
            return List.of();
        }
        final Locale locale = metadataLocale.get();
        final List<Path> entries = listInstalledCandidates();
        final List<Path> matches = new ArrayList<>();
        for (Path candidate : entries) {
            final Optional<PluginInfo> summary = readCachedInstalledSummary(candidate, locale);
            if (summary.isPresent() && pluginId.equals(summary.get().id())) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private static Map<String, String> safeMap(final Supplier<Map<String, String>> supplier) {
        final Map<String, String> values = supplier.get();
        return values == null ? Map.of() : values;
    }

    private static PluginInfo withLoadFailureState(
            final PluginInfo plugin, final Map<String, String> failureCodes, final Map<String, String> failures) {
        final String code = failureCodes.get(plugin.id());
        final String resolvedState;
        if (code != null && !code.isBlank()) {
            resolvedState = code.strip();
        } else {
            final String detail = failures.get(plugin.id());
            if (detail == null || detail.isBlank()) {
                return plugin;
            }
            resolvedState = PluginLifecycleState.LOAD_FAILED.name();
        }
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                resolvedState,
                plugin.desiredState(),
                plugin.core(),
                plugin.pendingOperation(),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics());
    }

    private static PluginInfo withDesired(
            final PluginInfo plugin, final Set<String> disabled, final String pendingOperation) {
        final String desired = plugin.core() || !disabled.contains(plugin.id()) ? "ENABLED" : "DISABLED";
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                plugin.effectiveState(),
                desired,
                plugin.core(),
                Optional.ofNullable(pendingOperation),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics());
    }

    private static PluginInfo withCoreFlag(final PluginInfo plugin) {
        return new PluginInfo(
                plugin.id(),
                plugin.name(),
                plugin.version(),
                plugin.description(),
                plugin.effectiveState(),
                plugin.desiredState(),
                true,
                plugin.pendingOperation(),
                plugin.category(),
                plugin.tags(),
                plugin.authors(),
                plugin.startupMetrics());
    }

    private static PluginInfo corePlugin() {
        final dev.turboism.sdk.plugin.PluginDescriptor shell = dev.turboism.core.descriptor.ShellManifest.descriptor();
        return new PluginInfo(
                shell.id(),
                shell.name(),
                shell.version(),
                shell.description(),
                PluginLifecycleState.ENABLED.name(),
                "ENABLED",
                true,
                Optional.empty(),
                shell.category().orElse("system"),
                shell.tags(),
                shell.authors().stream()
                        .map(author -> new Author(author.name(), author.email()))
                        .toList());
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

    private PluginDetails coreDetails(final PluginInfo plugin) {
        final dev.turboism.sdk.plugin.PluginDescriptor shell = dev.turboism.core.descriptor.ShellManifest.descriptor();
        return new PluginDetails(
                plugin,
                shell.turboismApi(),
                shell.authors().stream()
                        .map(author -> new Author(author.name(), author.email()))
                        .toList(),
                shell.license(),
                shell.website(),
                shell.dependencies().stream()
                        .map(dependency -> new Dependency(
                                dependency.id(),
                                dependency.type(),
                                dependency.version(),
                                dependency.ordering(),
                                dependency.reason()))
                        .toList(),
                shell.permissions().stream()
                        .map(permission -> new Permission(permission.id(), permission.scope(), permission.reason()))
                        .toList(),
                List.copyOf(shell.capabilities()),
                shell.environment().requiresCubism(),
                shell.environment().ui(),
                List.copyOf(shell.entrypoints()),
                List.copyOf(shell.resources()),
                shell.i18n().baseName(),
                List.copyOf(shell.i18n().locales()),
                shell.eventExports().stream()
                        .map(exported ->
                                new EventExport(exported.id(), exported.contractVersion(), exported.eventType()))
                        .toList(),
                shell.eventImports().stream()
                        .map(imported -> new EventImport(
                                imported.providerId(),
                                imported.eventId(),
                                imported.contractVersion(),
                                imported.eventType(),
                                imported.required()))
                        .toList(),
                Optional.empty(),
                false);
    }

    static void configurePluginJarChooser(final JFileChooser chooser) {
        chooser.setDialogTitle("Install Turboism plugin");
        chooser.resetChoosableFileFilters();
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("Turboism plugin (*.jar, *.zip)", "jar", "zip"));
    }

    private static Optional<Path> choosePluginPackage() {
        final AtomicReference<JFileChooser> active = new AtomicReference<>();
        try {
            return EdtDispatch.call(
                    "plugin-package chooser",
                    EdtDispatch.DEFAULT_ACCEPT_TIMEOUT,
                    () -> {
                        final JFileChooser chooser = new TurboismFileChooser();
                        active.set(chooser);
                        configurePluginJarChooser(chooser);
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            return Optional.of(chooser.getSelectedFile().toPath());
                        }
                        return Optional.<Path>empty();
                    },
                    () -> {
                        // Post-start interrupt: cancelSelection releases the modal pump so the
                        // caller stops waiting instead of leaving an orphaned chooser behind.
                        final JFileChooser chooser = active.get();
                        if (chooser != null) {
                            chooser.cancelSelection();
                        }
                    });
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    private final class InstallRequest {
        private final Consumer<OperationResult> completion;
        private final AtomicBoolean settled = new AtomicBoolean();

        private InstallRequest(final Consumer<OperationResult> completion) {
            this.completion = completion;
        }

        private void settle(final OperationResult result) {
            if (!settled.compareAndSet(false, true)) return;
            currentInstall.compareAndSet(this, null);
            completion.accept(result);
        }
    }

    interface PackageChooser extends AutoCloseable {
        void choose(Consumer<Optional<Path>> completion);

        @Override
        default void close() {}
    }

    static final class SwingPackageChooser implements PackageChooser {
        private final Object lifecycleLock = new Object();
        private final Supplier<JFileChooser> chooserFactory;
        private final Runnable afterInitialActiveCheck;
        private final Runnable afterCloseDeactivated;
        private boolean active = true;
        private Consumer<Optional<Path>> pending;
        private JFileChooser visible;

        SwingPackageChooser() {
            this(TurboismFileChooser::new, () -> {}, () -> {});
        }

        SwingPackageChooser(
                final Supplier<JFileChooser> chooserFactory,
                final Runnable afterInitialActiveCheck,
                final Runnable afterCloseDeactivated) {
            this.chooserFactory = java.util.Objects.requireNonNull(chooserFactory, "chooserFactory");
            this.afterInitialActiveCheck =
                    java.util.Objects.requireNonNull(afterInitialActiveCheck, "afterInitialActiveCheck");
            this.afterCloseDeactivated =
                    java.util.Objects.requireNonNull(afterCloseDeactivated, "afterCloseDeactivated");
        }

        @Override
        public void choose(final Consumer<Optional<Path>> completion) {
            final Consumer<Optional<Path>> requested = java.util.Objects.requireNonNull(completion, "completion");
            synchronized (lifecycleLock) {
                if (!active) {
                    requested.accept(Optional.empty());
                    return;
                }
                pending = requested;
            }
            final Runnable choose = () -> {
                synchronized (lifecycleLock) {
                    if (!active) return;
                }
                afterInitialActiveCheck.run();
                final JFileChooser chooser;
                synchronized (lifecycleLock) {
                    if (!active) return;
                    chooser = chooserFactory.get();
                    visible = chooser;
                }
                configurePluginJarChooser(chooser);
                final Optional<Path> selected = chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION
                        ? Optional.of(chooser.getSelectedFile().toPath())
                        : Optional.empty();
                final Consumer<Optional<Path>> terminal;
                synchronized (lifecycleLock) {
                    visible = null;
                    terminal = pending;
                    pending = null;
                }
                if (terminal != null) terminal.accept(selected);
            };
            EdtDispatch.post("plugin file chooser", choose);
        }

        @Override
        public void close() {
            final Consumer<Optional<Path>> terminal;
            synchronized (lifecycleLock) {
                if (!active) return;
                active = false;
                terminal = pending;
                pending = null;
            }
            afterCloseDeactivated.run();
            // Cleanup semantics: the cancel must not be dropped on acceptance timeout —
            // it stays queued and runs when the EDT drains, while close() returns promptly.
            EdtDispatch.runEventually("plugin-package-chooser close", () -> {
                final JFileChooser chooser;
                synchronized (lifecycleLock) {
                    chooser = visible;
                }
                if (chooser != null) chooser.cancelSelection();
            });
            if (terminal != null) terminal.accept(Optional.empty());
        }
    }

    /** JFileChooser whose dialog carries the Turboism window icon. */
    private static final class TurboismFileChooser extends JFileChooser {
        @Override
        protected JDialog createDialog(final Component parent) throws HeadlessException {
            final JDialog dialog = super.createDialog(parent);
            TurboismWindowFactory.style(dialog);
            return dialog;
        }
    }

    private static final class InstallThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(final Runnable work) {
            return RuntimeThreads.daemonThreadsWithFixedName("turboism-plugin-install")
                    .newThread(work);
        }
    }
}
