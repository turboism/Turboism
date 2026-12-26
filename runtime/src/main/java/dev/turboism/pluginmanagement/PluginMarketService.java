package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginDetails;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.kernel.PluginHotReloadCoordinator;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient.CatalogFetchResult;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadFailure;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadProgress;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.PluginCatalogVerificationException;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.update.UpdateFileSupport;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Service for browsing the verified Plugin Directory catalog v2, checking compatibility,
 * and performing verified installs and updates.
 */
public final class PluginMarketService implements AutoCloseable {

    /** Default bounded queue capacity for market executor submissions. */
    private static final int DEFAULT_QUEUE_CAPACITY = 64;

    private static final int READ_WORKERS = 2;
    private static final String READ_THREAD_PREFIX = "Turboism-PluginMarketRead";
    private static final int METRICS_WORKERS = 2;
    private static final int METRICS_QUEUE_CAPACITY = 16;
    private static final String METRICS_THREAD_PREFIX = "Turboism-PluginMetrics";
    private static final int REMOTE_README_CACHE_CAPACITY = 128;

    private static final String JAR_SUFFIX = ".jar";

    /** Installation, compatibility and load status category of a catalog plugin. */
    public enum StatusType {
        NOT_INSTALLED,
        INSTALLED,
        UPDATE_AVAILABLE,
        INCOMPATIBLE,
        LOAD_FAILED
    }

    /**
     * Point-in-time market status for one plugin against the local runtime installation.
     *
     * @param type status category
     * @param installedVersion currently installed version string when present
     * @param targetRelease target release offered for installation or update
     * @param reason human-readable diagnostic explanation when the plugin is incompatible or failed to load
     * @param compatibleReleases all compatible active catalog releases sorted from newest to oldest
     * @param compatibilityDetail structured incompatibility metadata for localized UI rendering
     */
    public record PluginMarketStatus(
            StatusType type,
            Optional<String> installedVersion,
            Optional<CatalogRelease> targetRelease,
            Optional<String> reason,
            List<CatalogRelease> compatibleReleases,
            Optional<PluginReleaseCompatibility.CompatibilityDetail> compatibilityDetail) {

        public PluginMarketStatus {
            compatibleReleases = compatibleReleases == null ? List.of() : List.copyOf(compatibleReleases);
            compatibilityDetail = compatibilityDetail == null ? Optional.empty() : compatibilityDetail;
        }

        /**
         * Backwards-compatible constructor omitting structured incompatibility metadata.
         *
         * @param type status category
         * @param installedVersion currently installed version string when present
         * @param targetRelease target release offered for installation or update
         * @param reason human-readable diagnostic explanation when the plugin is incompatible or failed to load
         * @param compatibleReleases all compatible active catalog releases sorted from newest to oldest
         */
        public PluginMarketStatus(
                final StatusType type,
                final Optional<String> installedVersion,
                final Optional<CatalogRelease> targetRelease,
                final Optional<String> reason,
                final List<CatalogRelease> compatibleReleases) {
            this(type, installedVersion, targetRelease, reason, compatibleReleases, Optional.empty());
        }

        /**
         * Creates a market status without an explicit compatible release history list or structured detail.
         *
         * @param type status category
         * @param installedVersion currently installed version string when present
         * @param targetRelease target release offered for installation or update
         * @param reason human-readable diagnostic explanation when the plugin is incompatible or failed to load
         */
        public PluginMarketStatus(
                final StatusType type,
                final Optional<String> installedVersion,
                final Optional<CatalogRelease> targetRelease,
                final Optional<String> reason) {
            this(type, installedVersion, targetRelease, reason, List.of(), Optional.empty());
        }
    }

    /** A single local installation read shared by all rows of a market refresh. */
    public record MarketSnapshot(
            PluginCatalog catalog, List<PluginInfo> installed, Map<String, PluginMarketStatus> statuses) {
        public MarketSnapshot {
            Objects.requireNonNull(catalog, "catalog");
            installed = List.copyOf(installed);
            statuses = Map.copyOf(statuses);
        }
    }

    /**
     * One ordered step in a resolved market installation plan.
     *
     * @param plugin catalog plugin to install or update
     * @param release compatible catalog release selected for this plugin
     * @param dependency {@code true} when automatically added to satisfy a required dependency
     */
    public record PlannedInstall(CatalogPlugin plugin, CatalogRelease release, boolean dependency) {
        /**
         * Validates that {@code plugin} and {@code release} are non-null.
         *
         * @param plugin catalog plugin to install or update
         * @param release compatible catalog release selected for this plugin
         * @param dependency {@code true} when automatically added to satisfy a required dependency
         */
        public PlannedInstall {
            Objects.requireNonNull(plugin, "plugin");
            Objects.requireNonNull(release, "release");
        }
    }

    /**
     * Outcome of resolving required dependencies for a target catalog release.
     *
     * @param steps topologically ordered installs (dependencies first, target last); empty when unresolvable
     * @param failureDetail structured incompatibility metadata when resolution failed
     * @param failureMessage diagnostic explanation when resolution failed
     */
    public record InstallPlan(
            List<PlannedInstall> steps,
            Optional<PluginReleaseCompatibility.CompatibilityDetail> failureDetail,
            Optional<String> failureMessage) {
        /**
         * Normalizes nullable fields into immutable defaults.
         *
         * @param steps topologically ordered installs
         * @param failureDetail structured incompatibility metadata when resolution failed
         * @param failureMessage diagnostic explanation when resolution failed
         */
        public InstallPlan {
            steps = steps == null ? List.of() : List.copyOf(steps);
            failureDetail = failureDetail == null ? Optional.empty() : failureDetail;
            failureMessage = failureMessage == null ? Optional.empty() : failureMessage;
        }

        /**
         * Returns whether all required dependencies were resolved without cycles or conflicts.
         *
         * @return {@code true} when the plan is resolvable
         */
        public boolean resolvable() {
            return failureDetail.isEmpty();
        }

        /**
         * Returns a resolvable install plan with topologically ordered steps.
         *
         * @param steps topologically ordered planned installs
         * @return a resolvable {@link InstallPlan}
         */
        public static InstallPlan resolved(final List<PlannedInstall> steps) {
            return new InstallPlan(steps, Optional.empty(), Optional.empty());
        }

        /**
         * Returns an unresolvable install plan carrying structured compatibility detail.
         *
         * @param detail structured compatibility failure detail
         * @param message diagnostic failure message
         * @return an unresolvable {@link InstallPlan}
         */
        public static InstallPlan failed(
                final PluginReleaseCompatibility.CompatibilityDetail detail, final String message) {
            return new InstallPlan(
                    List.of(), Optional.of(Objects.requireNonNull(detail, "detail")), Optional.ofNullable(message));
        }
    }

    private static final class MarketFuture<T> extends CompletableFuture<T> {
        private volatile MarketTask<T> task;

        void setTask(final MarketTask<T> task) {
            this.task = task;
            whenComplete((ignoredResult, ignoredError) -> {
                this.task = null;
            });
        }

        void clearTask() {
            this.task = null;
        }

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            if (isCancelled()) {
                return true;
            }
            final MarketTask<T> t = this.task;
            if (t != null) {
                if (!t.cancelQueued()) {
                    return false;
                }
            }
            final boolean c = super.cancel(mayInterruptIfRunning);
            if (c) {
                this.task = null;
            }
            return c;
        }
    }

    private final Path home;
    private final Path pluginsDirectory;
    private final Path stagingPackages;
    private final ConfinedPluginFiles confinedFiles;
    private final PluginCatalogClient client;
    private final PluginMetricsClient metricsClient;
    private final PluginCatalogVerifier verifier;
    private volatile String cachedMetricsClientId;
    private final PluginCatalogStateStore stateStore;
    private final PendingPluginOperations pending;
    private final RuntimePluginManagementService managementService;
    private final Supplier<Optional<String>> cubismVersionSupplier;
    private final PluginVersion turboismApiVersion;
    private volatile Supplier<FrameworkBuildInfo.Channel> frameworkChannelSupplier;
    private final Consumer<String> logSink;
    private final ExecutorService marketExecutor;
    private final ExecutorService readExecutor;
    private final ExecutorService metricsExecutor;
    private final BlockingQueue<Runnable> taskQueue;
    private final BlockingQueue<Runnable> readQueue;

    private final Object lifecycleLock = new Object();
    private final Object catalogLoadLock = new Object();
    private boolean closed = false;
    private MarketTask<?> runningTask = null;
    private final Map<String, Optional<String>> remoteReadmeCache =
            java.util.Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<String, Optional<String>> eldest) {
                    return size() > REMOTE_README_CACHE_CAPACITY;
                }
            });

    private volatile PluginHotReloadCoordinator hotReloadCoordinator;
    private volatile PluginCatalog currentCatalog;
    /** Runtime load failures by plugin id; empty until the runtime binds its report. */
    private volatile Supplier<Map<String, String>> loadFailures = Map::of;

    public PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final Consumer<String> logSink) {
        this(
                home,
                client,
                verifier,
                stateStore,
                pending,
                managementService,
                cubismVersionSupplier,
                turboismApiVersion,
                () -> dev.turboism.update.UpdatePreferencesStore.effectiveFrameworkChannel(
                        home, FrameworkBuildInfo.current().channel()),
                logSink,
                DEFAULT_QUEUE_CAPACITY);
    }

    PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final Consumer<String> logSink,
            final PluginMetricsClient metricsClient) {
        this(
                home,
                client,
                verifier,
                stateStore,
                pending,
                managementService,
                cubismVersionSupplier,
                turboismApiVersion,
                () -> dev.turboism.update.UpdatePreferencesStore.effectiveFrameworkChannel(
                        home, FrameworkBuildInfo.current().channel()),
                logSink,
                DEFAULT_QUEUE_CAPACITY,
                metricsClient);
    }

    PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final FrameworkBuildInfo.Channel frameworkChannel,
            final Consumer<String> logSink) {
        this(
                home,
                client,
                verifier,
                stateStore,
                pending,
                managementService,
                cubismVersionSupplier,
                turboismApiVersion,
                () -> Objects.requireNonNull(frameworkChannel, "frameworkChannel"),
                logSink,
                DEFAULT_QUEUE_CAPACITY);
        Objects.requireNonNull(frameworkChannel, "frameworkChannel");
    }

    PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final FrameworkBuildInfo.Channel frameworkChannel,
            final Consumer<String> logSink,
            final int queueCapacity) {
        this(
                home,
                client,
                verifier,
                stateStore,
                pending,
                managementService,
                cubismVersionSupplier,
                turboismApiVersion,
                () -> Objects.requireNonNull(frameworkChannel, "frameworkChannel"),
                logSink,
                queueCapacity);
        Objects.requireNonNull(frameworkChannel, "frameworkChannel");
    }

    PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final Supplier<FrameworkBuildInfo.Channel> frameworkChannelSupplier,
            final Consumer<String> logSink,
            final int queueCapacity) {
        this(
                home,
                client,
                verifier,
                stateStore,
                pending,
                managementService,
                cubismVersionSupplier,
                turboismApiVersion,
                frameworkChannelSupplier,
                logSink,
                queueCapacity,
                new PluginMetricsClient());
    }

    PluginMarketService(
            final Path home,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final PluginCatalogStateStore stateStore,
            final PendingPluginOperations pending,
            final RuntimePluginManagementService managementService,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final PluginVersion turboismApiVersion,
            final Supplier<FrameworkBuildInfo.Channel> frameworkChannelSupplier,
            final Consumer<String> logSink,
            final int queueCapacity,
            final PluginMetricsClient metricsClient) {
        this.home = Objects.requireNonNull(home, "home").toAbsolutePath().normalize();
        this.pluginsDirectory = this.home.resolve("plugins");
        this.stagingPackages = this.home.resolve("state/runtime/plugin-management/packages");
        this.confinedFiles = new ConfinedPluginFiles(this.home);
        this.client = Objects.requireNonNull(client, "client");
        this.metricsClient = Objects.requireNonNull(metricsClient, "metricsClient");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
        this.pending = Objects.requireNonNull(pending, "pending");
        this.managementService = Objects.requireNonNull(managementService, "managementService");
        this.cubismVersionSupplier = Objects.requireNonNull(cubismVersionSupplier, "cubismVersionSupplier");
        this.turboismApiVersion = Objects.requireNonNull(turboismApiVersion, "turboismApiVersion");
        this.frameworkChannelSupplier = Objects.requireNonNull(frameworkChannelSupplier, "frameworkChannelSupplier");
        this.logSink = Objects.requireNonNull(logSink, "logSink");
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("queueCapacity must be positive: " + queueCapacity);
        }
        this.taskQueue = RuntimeThreads.arrayQueue(queueCapacity);
        this.marketExecutor = RuntimeThreads.serialLane(
                this.taskQueue, RuntimeThreads.daemonThreadsWithFixedName("Turboism-PluginMarket"));
        this.readQueue = RuntimeThreads.arrayQueue(queueCapacity);
        this.readExecutor = RuntimeThreads.fixedLane(
                READ_WORKERS, this.readQueue, RuntimeThreads.daemonThreads(READ_THREAD_PREFIX));
        this.metricsExecutor = RuntimeThreads.fixedLane(
                METRICS_WORKERS, METRICS_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(METRICS_THREAD_PREFIX));
    }

    /** Returns the number of tasks currently waiting in the write executor queue. */
    int queueSize() {
        return taskQueue.size();
    }

    /** Returns the number of tasks currently waiting in the read executor queue. */
    int readQueueSize() {
        return readQueue.size();
    }

    /**
     * Binds the runtime hot-reload coordinator to apply compatible releases without restarting.
     *
     * @param coordinator the active hot-reload coordinator
     */
    public void bindHotReloadCoordinator(final PluginHotReloadCoordinator coordinator) {
        this.hotReloadCoordinator = coordinator;
    }

    /**
     * Overrides the active framework channel supplier used for release filtering.
     *
     * @param supplier supplier returning the active framework channel
     */
    public void bindChannelSupplier(final Supplier<FrameworkBuildInfo.Channel> supplier) {
        this.frameworkChannelSupplier = Objects.requireNonNull(supplier, "supplier");
    }

    /**
     * @return the most recently verified catalog instance, or {@code null} if none loaded yet
     */
    public PluginCatalog currentCatalog() {
        return currentCatalog;
    }

    /** Loads the catalog and resolves local state without doing filesystem work on the caller thread. */
    public CompletionStage<MarketSnapshot> loadSnapshot(final boolean forceRefresh) {
        return loadCatalog(forceRefresh).thenCompose(this::snapshot);
    }

    /** Refreshes local installation state once, then resolves every row from that immutable snapshot. */
    public CompletionStage<MarketSnapshot> snapshot(final PluginCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog");
        return submitReadTask(() -> executeSnapshot(catalog));
    }

    private MarketSnapshot executeSnapshot(final PluginCatalog catalog) {
        final List<PluginInfo> installed = List.copyOf(managementService.plugins());
        final Map<String, PluginInfo> byId = new LinkedHashMap<>();
        installed.forEach(plugin -> byId.put(plugin.id(), plugin));
        final Optional<String> activeCubism = cubismVersionSupplier.get();
        final Map<String, PluginVersion> catalogTargets = catalogTargets(catalog, activeCubism);
        final Map<String, PluginMarketStatus> statuses = new LinkedHashMap<>();
        for (CatalogPlugin plugin : catalog.plugins()) {
            statuses.put(
                    plugin.id(), resolveStatus(plugin, byId.get(plugin.id()), installed, catalogTargets, activeCubism));
        }
        return new MarketSnapshot(catalog, installed, statuses);
    }

    /** Reads bundled or remote documentation off the UI thread, only when a plugin is selected. */
    public CompletionStage<Optional<String>> loadReadme(final String pluginId) {
        return loadReadme(pluginId, null, Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * Reads documentation off the UI thread for the given plugin and optional target version.
     *
     * <p>Uses the locally installed plugin's bundled README when {@code version} is absent or matches
     * the installed version, and otherwise fetches and caches the remote versioned Markdown README
     * from the Plugin Directory over HTTPS.
     *
     * @param pluginId dotted plugin identifier
     * @param version optional target catalog release version
     * @param locale preferred display locale
     * @return completion stage yielding Markdown text when available
     */
    public CompletionStage<Optional<String>> loadReadme(
            final String pluginId, final String version, final Locale locale) {
        final PluginCatalog catalog = currentCatalog;
        return loadReadme(catalog != null ? catalog.catalogVersion() : 0L, pluginId, version, locale);
    }

    /**
     * Reads documentation off the UI thread for a specific catalog plugin release and generation.
     *
     * @param catalogVersion verified catalog generation number ({@code >= 1} for remote fetch)
     * @param plugin catalog plugin entry
     * @param release target catalog release
     * @param locale preferred display locale
     * @return completion stage yielding Markdown text when available
     */
    public CompletionStage<Optional<String>> loadReadme(
            final long catalogVersion, final CatalogPlugin plugin, final CatalogRelease release, final Locale locale) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(release, "release");
        return loadReadme(catalogVersion, plugin.id(), release.version(), locale);
    }

    /**
     * Reads documentation off the UI thread using an explicit catalog generation version for remote lookup.
     *
     * @param catalogVersion verified catalog generation number ({@code >= 1} for remote fetch)
     * @param pluginId dotted plugin identifier
     * @param version optional target catalog release version
     * @param locale preferred display locale
     * @return completion stage yielding Markdown text when available
     */
    public CompletionStage<Optional<String>> loadReadme(
            final long catalogVersion, final String pluginId, final String version, final Locale locale) {
        Objects.requireNonNull(pluginId, "pluginId");
        final Locale effectiveLocale = locale != null ? locale : Locale.ENGLISH;
        return submitReadTask(() -> executeLoadReadme(catalogVersion, pluginId, version, effectiveLocale));
    }

    private Optional<String> executeLoadReadme(
            final long catalogVersion, final String pluginId, final String version, final Locale locale) {
        final Optional<PluginDetails> localDetails = managementService.details(pluginId);
        final boolean matchesInstalled = localDetails.isPresent()
                && (version == null
                        || version.isBlank()
                        || version.equals(localDetails.get().plugin().version()));
        if (matchesInstalled) {
            final Optional<String> bundled = localDetails.flatMap(PluginDetails::readme);
            if (bundled.isPresent()) {
                return bundled;
            }
        }
        String resolvedVersion = version;
        long effectiveCatalogVersion = catalogVersion;
        final PluginCatalog catalog = currentCatalog;
        if ((resolvedVersion == null || resolvedVersion.isBlank() || effectiveCatalogVersion < 1L) && catalog != null) {
            if (effectiveCatalogVersion < 1L) {
                effectiveCatalogVersion = catalog.catalogVersion();
            }
            if (resolvedVersion == null || resolvedVersion.isBlank()) {
                resolvedVersion = catalog.findPlugin(pluginId)
                        .flatMap(p -> p.releases().stream()
                                .filter(CatalogRelease::isActive)
                                .max(Comparator.comparing(r -> PluginVersion.parse(r.version())))
                                .map(CatalogRelease::version))
                        .orElse(null);
            }
        }
        if (effectiveCatalogVersion >= 1L && resolvedVersion != null && !resolvedVersion.isBlank()) {
            final String lang = locale.getLanguage();
            final String cacheKey = effectiveCatalogVersion + "::" + pluginId + "::" + resolvedVersion + "::" + lang;
            final Optional<String> cached = remoteReadmeCache.get(cacheKey);
            if (cached != null) {
                return cached.isPresent() ? cached : localDetails.flatMap(PluginDetails::readme);
            }
            try {
                final Optional<String> fetched =
                        client.fetchCatalogReadme(effectiveCatalogVersion, pluginId, resolvedVersion, locale);
                remoteReadmeCache.put(cacheKey, fetched);
                if (fetched.isPresent()) {
                    return fetched;
                }
            } catch (IOException failure) {
                logSink.accept("Remote README fetch failed for " + pluginId + "@" + resolvedVersion + ": "
                        + failure.getMessage());
            }
        }
        return localDetails.flatMap(PluginDetails::readme);
    }

    /**
     * Loads aggregate download and like counts plus desktop-client liked plugin IDs.
     * Network failures complete exceptionally so callers can keep their last snapshot.
     */
    public CompletionStage<PluginMetricsClient.MetricsSnapshot> loadMetrics() {
        return submitMetrics(() -> {
            try {
                return metricsClient.fetchMetrics(resolveMetricsClientId());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    /** Toggles like state for one plugin on behalf of the current desktop installation. */
    public CompletionStage<PluginMetricsClient.LikeToggleResult> toggleLike(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return submitMetrics(() -> {
            try {
                return metricsClient.toggleLike(pluginId, resolveMetricsClientId());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    private <T> CompletionStage<T> submitMetrics(final Supplier<T> task) {
        try {
            return CompletableFuture.supplyAsync(task, metricsExecutor);
        } catch (RejectedExecutionException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    private synchronized String resolveMetricsClientId() {
        String id = cachedMetricsClientId;
        if (id == null) {
            id = PluginMetricsClient.loadOrCreateClientId(home);
            cachedMetricsClientId = id;
        }
        return id;
    }

    private void reportDownloadAsync(final String pluginId) {
        try {
            CompletableFuture.runAsync(
                    () -> {
                        try {
                            metricsClient.recordDownload(pluginId);
                        } catch (IOException | RuntimeException ignored) {
                            // Metrics reporting must never fail or delay plugin installation.
                        }
                    },
                    metricsExecutor);
        } catch (RejectedExecutionException ignored) {
            // A saturated or closed metrics lane drops reports instead of affecting installs.
        }
    }

    /** Persists the desired enabled state off the UI thread. */
    public CompletionStage<OperationResult> setEnabled(final String pluginId, final boolean enabled) {
        Objects.requireNonNull(pluginId, "pluginId");
        return submitWriteTask(() -> managementService.setEnabled(pluginId, enabled), null);
    }

    /** Stages removal off the UI thread. */
    public CompletionStage<OperationResult> uninstall(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return submitWriteTask(() -> managementService.uninstall(pluginId), null);
    }

    /**
     * Loads the verified v2 catalog: first validates cached state if available,
     * then attempts ETag revalidation over HTTPS. Never yields unverified data.
     */
    public CompletionStage<PluginCatalog> loadCatalog(final boolean forceRefresh) {
        return submitReadTask(() -> executeLoadCatalog(forceRefresh));
    }

    private PluginCatalog executeLoadCatalog(final boolean forceRefresh) {
        synchronized (catalogLoadLock) {
            final PluginCatalogStateStore.State persisted = stateStore.read();
            if (!forceRefresh
                    && persisted.cachedCatalogBytes().isPresent()
                    && persisted.cachedSignatureBytes().isPresent()) {
                try {
                    final PluginCatalog cached = verifier.verify(
                            persisted.cachedCatalogBytes().get(),
                            persisted.cachedSignatureBytes().get());
                    currentCatalog = cached;
                } catch (PluginCatalogVerificationException e) {
                    logSink.accept("Cached catalog verification failed: " + e.getMessage());
                }
            }

            final boolean hasCachedPair = persisted.cachedCatalogBytes().isPresent()
                    && persisted.cachedSignatureBytes().isPresent();
            final Optional<String> etag = hasCachedPair ? persisted.etag() : Optional.empty();
            final CatalogFetchResult fetch;
            try {
                fetch = client.fetchCatalog(etag);
            } catch (IOException netError) {
                if (!forceRefresh && currentCatalog != null) {
                    return currentCatalog;
                }
                throw new IllegalStateException("Failed to fetch plugin catalog: " + netError.getMessage(), netError);
            }

            final byte[] catalogBytes;
            final byte[] signatureBytes;
            final String newEtag;
            if (fetch instanceof CatalogFetchResult.NotModified notModified) {
                if (persisted.cachedCatalogBytes().isEmpty()
                        || persisted.cachedSignatureBytes().isEmpty()) {
                    throw new IllegalStateException("Catalog 304 response with empty local cache");
                }
                catalogBytes = persisted.cachedCatalogBytes().get();
                signatureBytes = persisted.cachedSignatureBytes().get();
                newEtag = notModified.etag().orElse(persisted.etag().orElse(""));
            } else if (fetch instanceof CatalogFetchResult.Fetched fetched) {
                catalogBytes = fetched.catalogBytes();
                signatureBytes = fetched.signatureBytes();
                newEtag = fetched.etag().orElse("");
            } else {
                throw new IllegalStateException("Unexpected fetch result type");
            }

            try {
                final PluginCatalog verified =
                        verifier.verifyAndAdvance(catalogBytes, signatureBytes, stateStore, Optional.of(newEtag));
                currentCatalog = verified;
                return verified;
            } catch (PluginCatalogVerificationException verifyError) {
                if (currentCatalog != null) {
                    return currentCatalog;
                }
                throw new IllegalStateException(
                        "Catalog verification failed: " + verifyError.getMessage(), verifyError);
            }
        }
    }

    /**
     * Binds the runtime load failures so a plugin that cannot load is reported, not hidden.
     *
     * <p>A failed plugin never reaches the loaded list, so without this binding the market
     * reports it as not installed and offers a fresh install instead of the failure reason.</p>
     *
     * @param supplier supplier of plugin id to human-readable failure detail
     */
    public void bindLoadFailures(final Supplier<Map<String, String>> supplier) {
        this.loadFailures = Objects.requireNonNull(supplier, "loadFailures");
    }

    /**
     * Resolves the market status of a catalog plugin against the currently installed runtime plugins.
     */
    public PluginMarketStatus resolveStatus(final CatalogPlugin plugin) {
        final List<PluginInfo> installedList = managementService.plugins();
        final PluginInfo installed = installedList.stream()
                .filter(p -> p.id().equals(plugin.id()))
                .findFirst()
                .orElse(null);

        return resolveStatus(
                plugin,
                installed,
                installedList,
                currentCatalog == null ? Map.of() : catalogTargets(currentCatalog, cubismVersionSupplier.get()),
                cubismVersionSupplier.get());
    }

    private PluginMarketStatus resolveStatus(
            final CatalogPlugin plugin,
            final PluginInfo installed,
            final List<PluginInfo> installedList,
            final Map<String, PluginVersion> catalogTargets,
            final Optional<String> activeCubism) {
        final PluginMarketStatus status = computeStatus(plugin, installed, installedList, catalogTargets, activeCubism);
        final String failure = loadFailures.get().get(plugin.id());
        if (failure == null) {
            return status;
        }
        return new PluginMarketStatus(
                StatusType.LOAD_FAILED,
                status.installedVersion(),
                status.targetRelease(),
                Optional.of(failure.isBlank() ? StatusType.LOAD_FAILED.name() : failure),
                status.compatibleReleases(),
                status.compatibilityDetail());
    }

    private PluginMarketStatus computeStatus(
            final CatalogPlugin plugin,
            final PluginInfo installed,
            final List<PluginInfo> installedList,
            final Map<String, PluginVersion> catalogTargets,
            final Optional<String> activeCubism) {
        final List<CatalogRelease> activeReleases =
                plugin.releases().stream().filter(CatalogRelease::isActive).toList();
        final List<CatalogRelease> compatibleReleases = activeReleases.stream()
                .filter(r -> isCompatible(plugin, r, installedList, catalogTargets, activeCubism))
                .sorted(Comparator.comparing((CatalogRelease r) -> PluginVersion.parse(r.version()))
                        .reversed())
                .toList();

        if (compatibleReleases.isEmpty()) {
            final CatalogRelease latestActive = activeReleases.stream()
                    .max(Comparator.comparing(r -> PluginVersion.parse(r.version())))
                    .orElse(null);
            final Optional<PluginReleaseCompatibility.Verdict> verdict = latestActive == null
                    ? Optional.empty()
                    : Optional.of(
                            incompatibilityVerdict(plugin, latestActive, installedList, catalogTargets, activeCubism));
            // An installed plugin already runs here, so "no compatible catalog release" describes
            // an unavailable update, not an unusable plugin. Reporting it as incompatible would
            // wrongly condemn a working installation whose only releases are on another channel.
            if (installed != null) {
                return new PluginMarketStatus(
                        StatusType.INSTALLED,
                        Optional.of(installed.version()),
                        Optional.empty(),
                        verdict.map(v -> v.detail().orElse("Release is incompatible")),
                        List.of(),
                        verdict.flatMap(PluginReleaseCompatibility.Verdict::structuredDetail));
            }
            final String reason = verdict.map(v -> v.detail().orElse("Release is incompatible"))
                    .orElse("No compatible releases available");
            return new PluginMarketStatus(
                    StatusType.INCOMPATIBLE,
                    Optional.empty(),
                    Optional.ofNullable(latestActive),
                    Optional.of(reason),
                    List.of(),
                    verdict.flatMap(PluginReleaseCompatibility.Verdict::structuredDetail));
        }

        final CatalogRelease bestRelease = compatibleReleases.get(0);
        if (installed != null) {
            final PluginVersion currentVer = PluginVersion.parse(installed.version());
            final PluginVersion bestVer = PluginVersion.parse(bestRelease.version());
            if (bestVer.compareTo(currentVer) > 0) {
                return new PluginMarketStatus(
                        StatusType.UPDATE_AVAILABLE,
                        Optional.of(installed.version()),
                        Optional.of(bestRelease),
                        Optional.empty(),
                        compatibleReleases);
            }
            return new PluginMarketStatus(
                    StatusType.INSTALLED,
                    Optional.of(installed.version()),
                    Optional.of(bestRelease),
                    Optional.empty(),
                    compatibleReleases);
        }

        return new PluginMarketStatus(
                StatusType.NOT_INSTALLED,
                Optional.empty(),
                Optional.of(bestRelease),
                Optional.empty(),
                compatibleReleases);
    }

    private boolean isCompatible(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final List<PluginInfo> installed,
            final Map<String, PluginVersion> catalogTargets,
            final Optional<String> activeCubism) {
        final FrameworkBuildInfo.Channel activeChannel =
                Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
        if (!PluginReleaseCompatibility.evaluate(release, turboismApiVersion, activeChannel, activeCubism, home)
                .compatible()) {
            return false;
        }
        return PluginReleaseCompatibility.evaluateDependencies(
                        release, postInstallVersions(plugin.id(), release, installed, catalogTargets))
                .compatible();
    }

    private PluginReleaseCompatibility.Verdict incompatibilityVerdict(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final List<PluginInfo> installed,
            final Map<String, PluginVersion> catalogTargets,
            final Optional<String> activeCubism) {
        final FrameworkBuildInfo.Channel activeChannel =
                Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
        final PluginReleaseCompatibility.Verdict environment =
                PluginReleaseCompatibility.evaluate(release, turboismApiVersion, activeChannel, activeCubism, home);
        if (!environment.compatible()) {
            return environment;
        }
        return PluginReleaseCompatibility.evaluateDependencies(
                release, postInstallVersions(plugin.id(), release, installed, catalogTargets));
    }

    private String incompatibilityReason(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final List<PluginInfo> installed,
            final Map<String, PluginVersion> catalogTargets,
            final Optional<String> activeCubism) {
        return incompatibilityVerdict(plugin, release, installed, catalogTargets, activeCubism)
                .detail()
                .orElse("Release is incompatible");
    }

    /**
     * Highest catalog release of each plugin whose environment rules pass in this installation.
     *
     * <p>A required dependency that is absent locally but installable from the market still
     * satisfies the requirement, so users are never blocked from a two-step install.</p>
     */
    private Map<String, PluginVersion> catalogTargets(
            final PluginCatalog catalog, final Optional<String> activeCubism) {
        final FrameworkBuildInfo.Channel activeChannel =
                Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
        final Map<String, PluginVersion> targets = new LinkedHashMap<>();
        for (CatalogPlugin plugin : catalog.plugins()) {
            plugin.releases().stream()
                    .filter(CatalogRelease::isActive)
                    .filter(release -> PluginReleaseCompatibility.evaluate(
                                    release, turboismApiVersion, activeChannel, activeCubism, home)
                            .compatible())
                    .max(Comparator.comparing((CatalogRelease release) -> PluginVersion.parse(release.version())))
                    .ifPresent(release -> targets.put(plugin.id(), PluginVersion.parse(release.version())));
        }
        return targets;
    }

    /**
     * Resolves plugin versions that will be present once {@code release} installs.
     *
     * <p>Installed versions win over catalog targets: a user may keep an older plugin than the
     * catalog offers, and a required dependency must be judged against what will actually run.</p>
     */
    private static Map<String, PluginVersion> postInstallVersions(
            final String ownerId,
            final CatalogRelease release,
            final List<PluginInfo> installed,
            final Map<String, PluginVersion> catalogTargets) {
        final Map<String, PluginVersion> versions = new LinkedHashMap<>(catalogTargets);
        for (PluginInfo entry : installed) {
            try {
                versions.put(entry.id(), PluginVersion.parse(entry.version()));
            } catch (IllegalArgumentException invalid) {
                // An unparsable installed version cannot satisfy any range, so it stays absent.
            }
        }
        versions.put(ownerId, PluginVersion.parse(release.version()));
        return versions;
    }

    /**
     * Resolves required dependencies for {@code targetRelease} off the UI thread using the
     * currently loaded catalog, returning a topologically ordered install plan (dependencies first,
     * target plugin last) or a structured compatibility rejection when a dependency is missing,
     * incompatible, or cyclic.
     *
     * @param targetPlugin target catalog plugin
     * @param targetRelease target catalog release
     * @return completion stage yielding the resolved or failed install plan
     */
    public CompletionStage<InstallPlan> resolveInstallPlan(
            final CatalogPlugin targetPlugin, final CatalogRelease targetRelease) {
        return resolveInstallPlan(currentCatalog, targetPlugin, targetRelease);
    }

    /**
     * Resolves required dependencies for {@code targetRelease} off the UI thread using the
     * supplied catalog snapshot (falling back to {@code currentCatalog} when {@code null}).
     *
     * @param catalog catalog snapshot to search for missing required dependencies
     * @param targetPlugin target catalog plugin
     * @param targetRelease target catalog release
     * @return completion stage yielding the resolved or failed install plan
     */
    public CompletionStage<InstallPlan> resolveInstallPlan(
            final PluginCatalog catalog, final CatalogPlugin targetPlugin, final CatalogRelease targetRelease) {
        Objects.requireNonNull(targetPlugin, "targetPlugin");
        Objects.requireNonNull(targetRelease, "targetRelease");
        final PluginCatalog effectiveCatalog = catalog != null ? catalog : currentCatalog;
        return submitReadTask(() -> computeInstallPlan(effectiveCatalog, targetPlugin, targetRelease));
    }

    private InstallPlan computeInstallPlan(
            final PluginCatalog catalog, final CatalogPlugin targetPlugin, final CatalogRelease targetRelease) {
        final Optional<String> activeCubism = cubismVersionSupplier.get();
        final FrameworkBuildInfo.Channel activeChannel =
                Objects.requireNonNull(frameworkChannelSupplier.get(), "frameworkChannel");
        final PluginReleaseCompatibility.Verdict targetEnv = PluginReleaseCompatibility.evaluate(
                targetRelease, turboismApiVersion, activeChannel, activeCubism, home);
        if (!targetEnv.compatible()) {
            return InstallPlan.failed(
                    targetEnv
                            .structuredDetail()
                            .orElseGet(() -> new PluginReleaseCompatibility.CompatibilityDetail(
                                    targetEnv.rejection().orElse(PluginReleaseCompatibility.Rejection.TURBOISM_API),
                                    targetEnv.rejection().map(Enum::name).orElse("INCOMPATIBLE"),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty())),
                    targetEnv.detail().orElse("Release is incompatible"));
        }

        final Map<String, PluginVersion> installedVersions = new LinkedHashMap<>();
        for (PluginInfo entry : managementService.plugins()) {
            if (StatusType.NOT_INSTALLED.name().equalsIgnoreCase(entry.effectiveState())) {
                continue;
            }
            try {
                installedVersions.put(entry.id(), PluginVersion.parse(entry.version()));
            } catch (IllegalArgumentException ignored) {
                // Unparsable installed version cannot satisfy a version range.
            }
        }

        final Map<String, CatalogPlugin> catalogById = new LinkedHashMap<>();
        if (catalog != null) {
            for (CatalogPlugin plugin : catalog.plugins()) {
                catalogById.put(plugin.id(), plugin);
            }
        }
        catalogById.putIfAbsent(targetPlugin.id(), targetPlugin);

        final Set<String> visiting = new LinkedHashSet<>();
        final Map<String, PlannedInstall> plannedById = new LinkedHashMap<>();

        final InstallPlan failure = collectDependencies(
                targetPlugin,
                targetRelease,
                false,
                catalogById,
                installedVersions,
                visiting,
                plannedById,
                activeChannel,
                activeCubism);
        if (failure != null) {
            return failure;
        }
        return InstallPlan.resolved(List.copyOf(plannedById.values()));
    }

    private InstallPlan collectDependencies(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final boolean isDependency,
            final Map<String, CatalogPlugin> catalogById,
            final Map<String, PluginVersion> installedVersions,
            final Set<String> visiting,
            final Map<String, PlannedInstall> plannedById,
            final FrameworkBuildInfo.Channel activeChannel,
            final Optional<String> activeCubism) {
        visiting.add(plugin.id());
        try {
            for (CatalogDependency dependency : release.dependencies()) {
                if (!dependency.isRequired()) {
                    continue;
                }
                final String depId = dependency.id();
                final VersionRange requiredRange;
                try {
                    requiredRange = VersionRange.parse(dependency.version());
                } catch (IllegalArgumentException invalid) {
                    return InstallPlan.failed(
                            new PluginReleaseCompatibility.CompatibilityDetail(
                                    PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                    "DEPENDENCY_INVALID_RANGE",
                                    Optional.ofNullable(dependency.version()),
                                    Optional.empty(),
                                    Optional.of(depId)),
                            "Dependency " + depId + " declares an invalid range " + dependency.version());
                }

                if (visiting.contains(depId)) {
                    return InstallPlan.failed(
                            new PluginReleaseCompatibility.CompatibilityDetail(
                                    PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                    "DEPENDENCY_CYCLE",
                                    Optional.of(dependency.version()),
                                    Optional.empty(),
                                    Optional.of(depId)),
                            "Circular dependency detected involving " + depId);
                }

                final PlannedInstall alreadyPlanned = plannedById.get(depId);
                if (alreadyPlanned != null) {
                    final PluginVersion plannedVer =
                            PluginVersion.parse(alreadyPlanned.release().version());
                    if (!requiredRange.contains(plannedVer)) {
                        return InstallPlan.failed(
                                new PluginReleaseCompatibility.CompatibilityDetail(
                                        PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                        "DEPENDENCY_VERSION_MISMATCH",
                                        Optional.of(dependency.version()),
                                        Optional.of(plannedVer.toString()),
                                        Optional.of(depId)),
                                "Requires plugin " + depId + " " + dependency.version() + " (planned is " + plannedVer
                                        + ")");
                    }
                    continue;
                }

                final PluginVersion localVersion = installedVersions.get(depId);
                if (localVersion != null && requiredRange.contains(localVersion)) {
                    continue;
                }

                final CatalogPlugin depPlugin = catalogById.get(depId);
                final Optional<CatalogRelease> depRelease = depPlugin == null
                        ? Optional.empty()
                        : depPlugin.releases().stream()
                                .filter(CatalogRelease::isActive)
                                .filter(candidate -> {
                                    try {
                                        return requiredRange.contains(PluginVersion.parse(candidate.version()));
                                    } catch (IllegalArgumentException invalid) {
                                        return false;
                                    }
                                })
                                .filter(candidate -> PluginReleaseCompatibility.evaluate(
                                                candidate, turboismApiVersion, activeChannel, activeCubism, home)
                                        .compatible())
                                .max(Comparator.comparing(candidate -> PluginVersion.parse(candidate.version())));

                if (depRelease.isEmpty()) {
                    if (localVersion != null) {
                        return InstallPlan.failed(
                                new PluginReleaseCompatibility.CompatibilityDetail(
                                        PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                        "DEPENDENCY_VERSION_MISMATCH",
                                        Optional.of(dependency.version()),
                                        Optional.of(localVersion.toString()),
                                        Optional.of(depId)),
                                "Requires plugin " + depId + " " + dependency.version() + " (installed is "
                                        + localVersion + ")");
                    }
                    final Optional<String> highestCatalogVersion = depPlugin == null
                            ? Optional.empty()
                            : depPlugin.releases().stream()
                                    .filter(CatalogRelease::isActive)
                                    .map(CatalogRelease::version)
                                    .max(Comparator.comparing(PluginVersion::parse));
                    if (highestCatalogVersion.isPresent()) {
                        return InstallPlan.failed(
                                new PluginReleaseCompatibility.CompatibilityDetail(
                                        PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                        "DEPENDENCY_VERSION_MISMATCH",
                                        Optional.of(dependency.version()),
                                        highestCatalogVersion,
                                        Optional.of(depId)),
                                "Requires plugin " + depId + " " + dependency.version() + " (latest available is "
                                        + highestCatalogVersion.orElseThrow() + ")");
                    }
                    return InstallPlan.failed(
                            new PluginReleaseCompatibility.CompatibilityDetail(
                                    PluginReleaseCompatibility.Rejection.DEPENDENCY,
                                    "DEPENDENCY_MISSING",
                                    Optional.of(dependency.version()),
                                    Optional.empty(),
                                    Optional.of(depId)),
                            "Requires plugin " + depId + " " + dependency.version());
                }

                final CatalogRelease chosenRelease = depRelease.orElseThrow();
                final InstallPlan nestedFailure = collectDependencies(
                        depPlugin,
                        chosenRelease,
                        true,
                        catalogById,
                        installedVersions,
                        visiting,
                        plannedById,
                        activeChannel,
                        activeCubism);
                if (nestedFailure != null) {
                    return nestedFailure;
                }
            }
        } finally {
            visiting.remove(plugin.id());
        }
        plannedById.put(plugin.id(), new PlannedInstall(plugin, release, isDependency));
        return null;
    }

    /**
     * Checks enabled installed plugins off the UI thread for any required dependency range that
     * would be broken by changing {@code pluginId} to {@code targetVersion}.
     *
     * @param pluginId target plugin identifier
     * @param targetVersion proposed version string
     * @return completion stage yielding human-readable descriptions of affected dependent plugins
     */
    public CompletionStage<List<String>> checkRollbackDependents(final String pluginId, final String targetVersion) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(targetVersion, "targetVersion");
        return submitReadTask(() -> findBrokenDependentsForVersion(pluginId, targetVersion));
    }

    /**
     * Returns descriptions of currently enabled plugins whose required dependency range on
     * {@code pluginId} would not be satisfied by {@code targetVersion}.
     *
     * @param pluginId target plugin identifier
     * @param targetVersion proposed version string
     * @return immutable list of affected dependent plugin descriptions
     */
    public List<String> findBrokenDependentsForVersion(final String pluginId, final String targetVersion) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(targetVersion, "targetVersion");
        final PluginVersion target = PluginVersion.parse(targetVersion);
        final List<String> broken = new ArrayList<>();
        for (PluginInfo info : managementService.plugins()) {
            if (info.id().equals(pluginId) || "DISABLED".equalsIgnoreCase(info.desiredState())) {
                continue;
            }
            final Optional<PluginDetails> details = managementService.details(info.id());
            if (details.isEmpty()) {
                continue;
            }
            for (var dep : details.get().dependencies()) {
                if (!"required".equalsIgnoreCase(dep.type()) || !pluginId.equals(dep.id())) {
                    continue;
                }
                if (dep.version() == null || dep.version().isBlank()) {
                    continue;
                }
                try {
                    if (!VersionRange.parse(dep.version()).contains(target)) {
                        broken.add(info.name() + " (" + info.id() + ") requires " + dep.version());
                    }
                } catch (IllegalArgumentException ignored) {
                    // Ignore unparsable third-party version range in advisory check.
                }
            }
        }
        return List.copyOf(broken);
    }

    /**
     * Downloads, strictly verifies, and installs or updates a catalog release.
     * Uses hot-load/hot-reload where safe, and falls back to staging otherwise.
     */
    public CompletionStage<OperationResult> installOrUpdate(final CatalogPlugin plugin, final CatalogRelease release) {
        return installOrUpdate(plugin, release, new DownloadControl(), ignored -> {}, false);
    }

    /** Installs with download progress and cancellation admitted until the file/journal commit begins. */
    public CompletionStage<OperationResult> installOrUpdate(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress) {
        return installOrUpdate(plugin, release, control, progress, false);
    }

    /**
     * Installs, updates, or (when {@code allowDowngrade} is {@code true}) rolls back a catalog release
     * with download progress and cancellation admitted until the file/journal commit begins.
     *
     * @param plugin verified catalog plugin entry
     * @param release target compatible release from the verified catalog
     * @param control download cancellation control
     * @param progress byte-level progress observer
     * @param allowDowngrade {@code true} only for an explicitly user-confirmed rollback
     * @return completion stage yielding the installation result
     */
    public CompletionStage<OperationResult> installOrUpdate(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress,
            final boolean allowDowngrade) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(progress, "progress");

        return submitWriteTask(
                () -> executeInstallOrUpdate(plugin, release, control, progress, allowDowngrade), control);
    }

    private OperationResult executeInstallOrUpdate(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress,
            final boolean allowDowngrade) {
        if (control.isCancelled()) {
            return cancelledInstall();
        }
        final Optional<String> activeCubism = cubismVersionSupplier.get();
        final List<PluginInfo> installed = managementService.plugins();
        final PluginInfo existingPlugin = installed.stream()
                .filter(info -> info.id().equals(plugin.id())
                        && !StatusType.NOT_INSTALLED.name().equalsIgnoreCase(info.effectiveState()))
                .findFirst()
                .orElse(null);
        if (existingPlugin != null && !allowDowngrade) {
            try {
                final PluginVersion currentVer = PluginVersion.parse(existingPlugin.version());
                final PluginVersion targetVer = PluginVersion.parse(release.version());
                if (targetVer.compareTo(currentVer) < 0) {
                    return OperationResult.rejected(
                            "PLUGIN_DOWNGRADE_NOT_ALLOWED",
                            "Cannot downgrade plugin '" + plugin.id() + "' from " + currentVer + " to " + targetVer
                                    + " without explicit confirmation.");
                }
            } catch (IllegalArgumentException ignored) {
                // Non-semver local version cannot be ordered; continue with compatibility checks.
            }
        }
        final Map<String, PluginVersion> targets =
                currentCatalog == null ? Map.of() : catalogTargets(currentCatalog, activeCubism);
        if (!isCompatible(plugin, release, installed, targets, activeCubism)) {
            return OperationResult.rejected(
                    "PLUGIN_INCOMPATIBLE", incompatibilityReason(plugin, release, installed, targets, activeCubism));
        }

        final Path tempDownload;
        try {
            Files.createDirectories(stagingPackages);
            final String suffix = release.artifact().isZip() ? ".zip" : JAR_SUFFIX;
            tempDownload = Files.createTempFile(stagingPackages, "market-download-", suffix);
        } catch (IOException e) {
            logSink.accept("PLUGIN_DOWNLOAD_IO_FAILED: " + e.getMessage());
            return OperationResult.rejected(
                    "PLUGIN_DOWNLOAD_IO_FAILED", "Cannot create plugin download file: " + e.getMessage());
        }

        try {
            client.downloadArtifact(release.artifact(), tempDownload, control, progress);
            reportDownloadAsync(plugin.id());
        } catch (IOException downloadError) {
            try {
                Files.deleteIfExists(tempDownload);
            } catch (IOException ignored) {
            }
            final String code =
                    downloadError instanceof DownloadFailure failure ? failure.code() : "PLUGIN_DOWNLOAD_FAILED";
            logSink.accept(code + ": " + downloadError.getMessage());
            return OperationResult.rejected(code, "Failed to download plugin package: " + downloadError.getMessage());
        }

        final PreparedPluginJar prepared;
        if (release.artifact().isZip()) {
            final PythonPluginZipInstaller.PreparationResult pyPrep =
                    PythonPluginZipInstaller.prepareZip(tempDownload, stagingPackages, home);
            try {
                Files.deleteIfExists(tempDownload);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
            if (!pyPrep.accepted() || pyPrep.prepared() == null) {
                return OperationResult.rejected(pyPrep.code(), pyPrep.message());
            }
            prepared = pyPrep.prepared();
        } else {
            // Inspect and prepare staged JAR
            final LocalPluginJarPreparer preparer = new LocalPluginJarPreparer();
            final LocalPluginJarPreparer.Preparation prep = preparer.prepare(tempDownload, stagingPackages);
            try {
                Files.deleteIfExists(tempDownload);
            } catch (IOException ignored) {
            }

            if (prep instanceof LocalPluginJarPreparer.PreparationRejected rejected) {
                return OperationResult.rejected(rejected.code(), "Staged package rejected by security preflight");
            }
            prepared = ((LocalPluginJarPreparer.Prepared) prep).value();
        }

        if (control.isCancelled()) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return cancelledInstall();
        }
        if (!prepared.descriptorSha256().equalsIgnoreCase(release.artifact().descriptorSha256())) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return OperationResult.rejected(
                    "DESCRIPTOR_SHA256_MISMATCH", "Embedded descriptor SHA-256 does not match catalog pin");
        }
        if (!prepared.descriptor().id().equals(plugin.id())) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return OperationResult.rejected("PLUGIN_ID_MISMATCH", "Embedded plugin ID does not match catalog plugin");
        }
        if (!prepared.descriptor().version().equals(release.version())) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return OperationResult.rejected(
                    "PLUGIN_VERSION_MISMATCH", "Embedded plugin version does not match catalog release");
        }
        if (prepared.isPythonZip()
                && !VersionRange.parse(prepared.descriptor().turboismApi())
                        .contains(FrameworkBuildInfo.current().apiVersion())) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return OperationResult.rejected(
                    "TURBOISM_API_INCOMPATIBLE",
                    "Plugin requires Turboism API " + prepared.descriptor().turboismApi());
        }

        // Commit gate: begins commit on DownloadControl
        if (Thread.currentThread().isInterrupted() || !control.beginCommit()) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return cancelledInstall();
        }

        final boolean wasInstalled = installed.stream()
                .anyMatch(info -> info.id().equals(plugin.id())
                        && !StatusType.NOT_INSTALLED.name().equalsIgnoreCase(info.effectiveState()));
        synchronized (PluginUpdateGate.rootLock(home)) {
            return commitPrepared(plugin, release, prepared, wasInstalled);
        }
    }

    private OperationResult commitPrepared(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final PreparedPluginJar prepared,
            final boolean wasInstalled) {
        final String pluginId = plugin.id();
        if (pending.recoveryRequired()) {
            return stageForRestart(prepared);
        }
        boolean pendingForPlugin = false;
        try {
            for (PendingPluginOperations.Operation operation : pending.operations()) {
                if (!operation.pluginId().equals(pluginId)) continue;
                if (PendingPluginOperations.TYPE_UNINSTALL.equals(operation.type())) {
                    pending.discardIfUnreferenced(prepared.stagedJar());
                    return OperationResult.rejected(
                            "PLUGIN_PENDING_CONFLICT",
                            "Plugin has a pending uninstall operation; restart before applying another change.");
                }
                pendingForPlugin = true;
            }
        } catch (RuntimeException invalid) {
            return stageForRestart(prepared);
        }
        final boolean isPythonZip = prepared.isPythonZip();
        final InstalledPluginResolver.ResolvedInstallation resolved;
        try {
            resolved = InstalledPluginResolver.resolve(confinedFiles, pluginsDirectory, pluginId);
        } catch (IOException | RuntimeException resolutionFailure) {
            return stageForRestart(prepared);
        }
        final Path canonicalTarget = isPythonZip
                ? pluginsDirectory.resolve(PythonPluginZipInstaller.sanitizeDirName(pluginId))
                : pluginsDirectory.resolve(pluginId + JAR_SUFFIX);
        final Optional<Path> existingTarget = resolved.singleTargetFor(isPythonZip);
        final Path targetPath = existingTarget.orElse(canonicalTarget);
        final boolean targetExists = existingTarget.isPresent();
        final boolean otherArtifactExists = resolved.hasOtherArtifactType(isPythonZip);
        final boolean canHotApply = pending.canHotApply(pluginId, isPythonZip);
        if (wasInstalled && resolved.isEmpty() && canHotApply) {
            pending.discardIfUnreferenced(prepared.stagedJar());
            return OperationResult.rejected(
                    "PLUGIN_NOT_INSTALLED", "Plugin was uninstalled before the update was applied.");
        }
        final boolean hotEligible = release.hotReload()
                && hotReloadCoordinator != null
                && !pendingForPlugin
                && canHotApply
                && !otherArtifactExists;
        if (hotEligible) {
            final boolean updateExisting = wasInstalled || targetExists;
            Path extractTempDir = null;
            try {
                final Path candidateArtifact;
                if (isPythonZip) {
                    Files.createDirectories(stagingPackages.getParent());
                    extractTempDir = Files.createTempDirectory(stagingPackages.getParent(), ".py-hot-extract-");
                    candidateArtifact =
                            PythonPluginZipInstaller.extractToDirectory(prepared.stagedJar(), extractTempDir);
                } else {
                    candidateArtifact = prepared.stagedJar();
                }
                if (hotReloadCoordinator.isHotReloadSafe(candidateArtifact)) {
                    Files.createDirectories(pluginsDirectory);
                    final PluginHotReloadCoordinator.HotReloadResult result;
                    if (updateExisting) {
                        result = hotReloadCoordinator.hotReplace(pluginId, candidateArtifact, targetPath);
                    } else if (isPythonZip) {
                        UpdateFileSupport.replaceDirectoryAtomic(candidateArtifact, targetPath);
                        result = hotReloadCoordinator.hotLoad(targetPath);
                        if (!result.succeeded()) {
                            UpdateFileSupport.deleteDirectoryTree(targetPath);
                        }
                    } else {
                        UpdateFileSupport.copyAtomic(candidateArtifact, targetPath);
                        result = hotReloadCoordinator.hotLoad(targetPath);
                        if (!result.succeeded()) Files.deleteIfExists(targetPath);
                    }
                    if (result.succeeded()) {
                        pending.completeHotApply(prepared);
                        return OperationResult.accepted(
                                "PLUGIN_HOT_APPLIED", "Plugin installed and applied immediately.");
                    }
                    if (result.rolledBack() && "HOT_RELOAD_FAILED".equals(result.code())) {
                        pending.completeHotApply(prepared);
                        return OperationResult.rejected(
                                "PLUGIN_HOT_UPDATE_ROLLED_BACK",
                                "Plugin update failed to start; previous version restored.");
                    }
                    logSink.accept("Hot lifecycle operation deferred: " + result.code() + ": " + result.message());
                }
            } catch (IOException | RuntimeException failure) {
                logSink.accept("Hot lifecycle operation failed; falling back to staging: " + failure.getMessage());
            } finally {
                deleteTempDirectoryQuietly(extractTempDir);
            }
        }
        return stageForRestart(prepared);
    }

    private static void deleteTempDirectoryQuietly(final Path directory) {
        if (directory == null) return;
        try {
            UpdateFileSupport.deleteDirectoryTree(directory);
        } catch (IOException ignored) {
            // Best-effort cleanup of temporary extraction directory.
        }
    }

    private static OperationResult cancelledInstall() {
        return OperationResult.rejected("PLUGIN_DOWNLOAD_CANCELLED", "Plugin installation cancelled before commit.");
    }

    private OperationResult stageForRestart(final PreparedPluginJar prepared) {
        final var staged = pending.stage(prepared);
        if (staged.accepted()) {
            return OperationResult.accepted(
                    staged.code(), "Plugin installation is pending; restart Cubism to apply it.");
        }
        return OperationResult.rejected(staged.code(), "Failed to stage plugin package");
    }

    /**
     * Resolves localized name and summary for the specified catalog plugin using the given display locale.
     */
    public static CatalogPluginLocalized localizePlugin(final CatalogPlugin plugin, final Locale locale) {
        final Map<String, PluginCatalog.CatalogLocalization> locs = plugin.localizations();
        final String tag = locale.toLanguageTag();
        final String lang = locale.getLanguage();

        PluginCatalog.CatalogLocalization found = locs.get(tag);
        if (found == null && "zh".equals(lang)) {
            final String country = locale.getCountry();
            if ("TW".equalsIgnoreCase(country) || "HK".equalsIgnoreCase(country) || "MO".equalsIgnoreCase(country)) {
                found = locs.get("zh-Hant");
            } else {
                found = locs.get("zh-Hans");
            }
        }
        if (found == null) {
            found = locs.get(lang);
        }
        if (found == null) {
            found = locs.get("en");
        }
        final String name = found != null ? found.name() : plugin.name();
        final String summary = found != null ? found.summary() : plugin.summary();
        return new CatalogPluginLocalized(name, summary);
    }

    /**
     * Localized name and summary for presentation in the market UI.
     *
     * @param name localized display name
     * @param summary localized summary description
     */
    public record CatalogPluginLocalized(String name, String summary) {}

    private <T> MarketFuture<T> submitReadTask(final Callable<T> callable) {
        return submitTask(readExecutor, readQueue, callable, null);
    }

    private <T> MarketFuture<T> submitWriteTask(final Callable<T> callable, final DownloadControl downloadControl) {
        return submitTask(marketExecutor, taskQueue, callable, downloadControl);
    }

    private <T> MarketFuture<T> submitTask(
            final ExecutorService executor,
            final BlockingQueue<Runnable> queue,
            final Callable<T> callable,
            final DownloadControl downloadControl) {
        synchronized (lifecycleLock) {
            if (closed) {
                final MarketFuture<T> failed = new MarketFuture<>();
                failed.completeExceptionally(new RejectedExecutionException("PluginMarketService is closed"));
                return failed;
            }
            final MarketFuture<T> future = new MarketFuture<>();
            final MarketTask<T> task = new MarketTask<>(callable, future, queue, downloadControl);
            try {
                executor.execute(task);
                return future;
            } catch (RejectedExecutionException ex) {
                task.cancelled.set(true);
                future.completeExceptionally(new RejectedExecutionException("Market service queue is full", ex));
                return future;
            }
        }
    }

    @Override
    public void close() {
        final List<MarketTask<?>> tasksToCancel = new ArrayList<>();
        final DownloadControl activeDownload;

        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;

            if (runningTask != null) {
                activeDownload = runningTask.downloadControl;
            } else {
                activeDownload = null;
            }

            final List<Runnable> queued = new ArrayList<>();
            taskQueue.drainTo(queued);
            readQueue.drainTo(queued);
            for (Runnable r : queued) {
                if (r instanceof MarketTask<?> task) {
                    task.cancelled.set(true);
                    tasksToCancel.add(task);
                }
            }
        }

        if (activeDownload != null && activeDownload.canCancel()) {
            activeDownload.cancel();
        }

        for (MarketTask<?> task : tasksToCancel) {
            task.future.completeExceptionally(
                    new CancellationException("PluginMarketService closed before task could execute"));
        }

        marketExecutor.shutdown();
        readExecutor.shutdown();
        metricsExecutor.shutdown();
    }

    private final class MarketTask<T> implements Runnable {
        private final Callable<T> callable;
        private final MarketFuture<T> future;
        private final BlockingQueue<Runnable> queue;
        private final DownloadControl downloadControl;
        private final AtomicBoolean started = new AtomicBoolean(false);
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        MarketTask(
                final Callable<T> callable,
                final MarketFuture<T> future,
                final BlockingQueue<Runnable> queue,
                final DownloadControl downloadControl) {
            this.callable = Objects.requireNonNull(callable, "callable");
            this.future = Objects.requireNonNull(future, "future");
            this.queue = Objects.requireNonNull(queue, "queue");
            this.downloadControl = downloadControl;
            this.future.setTask(this);
        }

        boolean cancelQueued() {
            synchronized (lifecycleLock) {
                if (cancelled.get()) {
                    return true;
                }
                if (started.get()) {
                    return false;
                }
                cancelled.set(true);
                queue.remove(this);
                if (downloadControl != null) {
                    downloadControl.cancel();
                }
                return true;
            }
        }

        @Override
        public void run() {
            if (cancelled.get()) {
                return;
            }

            synchronized (lifecycleLock) {
                if (closed || cancelled.get()) {
                    cancelled.set(true);
                    future.clearTask();
                    future.completeExceptionally(
                            new CancellationException("PluginMarketService closed before task could execute"));
                    return;
                }
                started.set(true);
                if (downloadControl != null) {
                    runningTask = this;
                }
            }

            try {
                final T result = callable.call();
                future.clearTask();
                future.complete(result);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                future.clearTask();
                future.completeExceptionally(failure);
            } finally {
                if (!future.isDone()) {
                    close();
                    future.clearTask();
                    future.completeExceptionally(
                            new IllegalStateException("Market task terminated abruptly due to fatal error"));
                }
                synchronized (lifecycleLock) {
                    if (runningTask == this) {
                        runningTask = null;
                    }
                }
            }
        }
    }
}
