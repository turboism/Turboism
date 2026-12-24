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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

    private static final int METRICS_WORKERS = 2;
    private static final int METRICS_QUEUE_CAPACITY = 16;
    private static final String METRICS_THREAD_PREFIX = "Turboism-PluginMetrics";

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
     * @param reason human-readable explanation when the plugin is incompatible or failed to load
     */
    public record PluginMarketStatus(
            StatusType type,
            Optional<String> installedVersion,
            Optional<CatalogRelease> targetRelease,
            Optional<String> reason) {}

    /** A single local installation read shared by all rows of a market refresh. */
    public record MarketSnapshot(
            PluginCatalog catalog, List<PluginInfo> installed, Map<String, PluginMarketStatus> statuses) {
        public MarketSnapshot {
            Objects.requireNonNull(catalog, "catalog");
            installed = List.copyOf(installed);
            statuses = Map.copyOf(statuses);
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
    private final ExecutorService metricsExecutor;
    private final BlockingQueue<Runnable> taskQueue;

    private final Object lifecycleLock = new Object();
    private boolean closed = false;
    private MarketTask<?> runningTask = null;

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
        this.metricsExecutor = RuntimeThreads.fixedLane(
                METRICS_WORKERS, METRICS_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(METRICS_THREAD_PREFIX));
    }

    /** Returns the number of tasks currently waiting in the executor queue. */
    int queueSize() {
        return taskQueue.size();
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
        return submitTask(() -> executeSnapshot(catalog), null);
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

    /** Reads bundled documentation off the UI thread, only when a plugin is selected. */
    public CompletionStage<Optional<String>> loadReadme(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return submitTask(() -> managementService.details(pluginId).flatMap(PluginDetails::readme), null);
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
        return submitTask(() -> managementService.setEnabled(pluginId, enabled), null);
    }

    /** Stages removal off the UI thread. */
    public CompletionStage<OperationResult> uninstall(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return submitTask(() -> managementService.uninstall(pluginId), null);
    }

    /**
     * Loads the verified v2 catalog: first validates cached state if available,
     * then attempts ETag revalidation over HTTPS. Never yields unverified data.
     */
    public CompletionStage<PluginCatalog> loadCatalog(final boolean forceRefresh) {
        return submitTask(() -> executeLoadCatalog(forceRefresh), null);
    }

    private PluginCatalog executeLoadCatalog(final boolean forceRefresh) {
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
            throw new IllegalStateException("Catalog verification failed: " + verifyError.getMessage(), verifyError);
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
                Optional.of(failure.isBlank() ? StatusType.LOAD_FAILED.name() : failure));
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
            // An installed plugin already runs here, so "no compatible catalog release" describes
            // an unavailable update, not an unusable plugin. Reporting it as incompatible would
            // wrongly condemn a working installation whose only releases are on another channel.
            if (installed != null) {
                return new PluginMarketStatus(
                        StatusType.INSTALLED,
                        Optional.of(installed.version()),
                        Optional.empty(),
                        latestActive == null
                                ? Optional.empty()
                                : Optional.of(incompatibilityReason(
                                        plugin, latestActive, installedList, catalogTargets, activeCubism)));
            }
            final String reason = latestActive != null
                    ? incompatibilityReason(plugin, latestActive, installedList, catalogTargets, activeCubism)
                    : "No compatible releases available";
            return new PluginMarketStatus(
                    StatusType.INCOMPATIBLE, Optional.empty(), Optional.ofNullable(latestActive), Optional.of(reason));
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
                        Optional.empty());
            }
            return new PluginMarketStatus(
                    StatusType.INSTALLED, Optional.of(installed.version()), Optional.of(bestRelease), Optional.empty());
        }

        return new PluginMarketStatus(
                StatusType.NOT_INSTALLED, Optional.empty(), Optional.of(bestRelease), Optional.empty());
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

    private String incompatibilityReason(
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
            return environment.detail().orElse("Release is incompatible");
        }
        return PluginReleaseCompatibility.evaluateDependencies(
                        release, postInstallVersions(plugin.id(), release, installed, catalogTargets))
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
     * Downloads, strictly verifies, and installs or updates a catalog release.
     * Uses hot-load/hot-reload where safe, and falls back to staging otherwise.
     */
    public CompletionStage<OperationResult> installOrUpdate(final CatalogPlugin plugin, final CatalogRelease release) {
        return installOrUpdate(plugin, release, new DownloadControl(), ignored -> {});
    }

    /** Installs with download progress and cancellation admitted until the file/journal commit begins. */
    public CompletionStage<OperationResult> installOrUpdate(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(progress, "progress");

        return submitTask(() -> executeInstallOrUpdate(plugin, release, control, progress), control);
    }

    private OperationResult executeInstallOrUpdate(
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final DownloadControl control,
            final Consumer<DownloadProgress> progress) {
        if (control.isCancelled()) {
            return cancelledInstall();
        }
        final Optional<String> activeCubism = cubismVersionSupplier.get();
        final List<PluginInfo> installed = managementService.plugins();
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

    private <T> MarketFuture<T> submitTask(final Callable<T> callable, final DownloadControl downloadControl) {
        synchronized (lifecycleLock) {
            if (closed) {
                final MarketFuture<T> failed = new MarketFuture<>();
                failed.completeExceptionally(new RejectedExecutionException("PluginMarketService is closed"));
                return failed;
            }
            final MarketFuture<T> future = new MarketFuture<>();
            final MarketTask<T> task = new MarketTask<>(callable, future, downloadControl);
            try {
                marketExecutor.execute(task);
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
        metricsExecutor.shutdown();
    }

    private final class MarketTask<T> implements Runnable {
        private final Callable<T> callable;
        private final MarketFuture<T> future;
        private final DownloadControl downloadControl;
        private final AtomicBoolean started = new AtomicBoolean(false);
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        MarketTask(final Callable<T> callable, final MarketFuture<T> future, final DownloadControl downloadControl) {
            this.callable = Objects.requireNonNull(callable, "callable");
            this.future = Objects.requireNonNull(future, "future");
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
                taskQueue.remove(this);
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
                    future.completeExceptionally(
                            new CancellationException("PluginMarketService closed before task could execute"));
                    return;
                }
                started.set(true);
                runningTask = this;
            }

            try {
                final T result = callable.call();
                future.complete(result);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                future.completeExceptionally(failure);
            } finally {
                if (!future.isDone()) {
                    close();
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
