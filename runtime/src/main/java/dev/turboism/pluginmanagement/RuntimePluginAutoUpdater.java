package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.descriptor.CubismVersionSidecar.Read;
import dev.turboism.core.descriptor.DescriptorParseException;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.PluginAutoUpdatePlanner.PlannedUpdate;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient.CatalogFetchResult;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.PluginCatalogVerificationException;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.update.UpdateFileSupport;
import dev.turboism.update.UpdatePreferencesStore;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Background automatic update service for installed first-party official plugins.
 *
 * <p>Runs 15 seconds after startup, repeats every 24 hours, and supports on-demand checks.
 * Downloads verified artifacts from approved GitHub Release hosts, cross-checks embedded
 * descriptors and {@code cubism-versions.json}, and stages updates via
 * {@link PendingPluginOperations#stage(Path)} for atomic application at the next launch
 * without modifying {@code disabledPlugins}.</p>
 */
public final class RuntimePluginAutoUpdater implements PluginAutoUpdateControl {

    /** Delay after shell startup before the first automatic plugin update check runs. */
    public static final Duration STARTUP_DELAY = Duration.ofSeconds(15);

    /** Interval between recurring background plugin update checks within a session. */
    public static final Duration AUTOMATIC_INTERVAL = Duration.ofHours(24);

    static volatile Runnable testBeforeStageHook;
    static volatile Runnable testBetweenStageAndHotApplyHook;
    static final int MAX_CONCURRENT_DOWNLOADS = 4;

    private static final String DESCRIPTOR_ENTRY = "META-INF/turboism/plugin.json";
    private static final String JAR_SUFFIX = ".jar";
    private static final long DOWNLOAD_THREAD_KEEP_ALIVE_SECONDS = 30L;
    private static final AtomicLong INSTALLED_DIRECTORY_SCAN_COUNT = new AtomicLong();

    private final Path home;
    private final Path pluginsDirectory;
    private final ConfinedPluginFiles confinedFiles;
    private final RuntimeScheduler scheduler;
    private final RuntimeSettingsService runtimeSettings;
    private final PluginCatalogClient client;
    private final PluginCatalogVerifier verifier;
    private final Clock clock;
    private final Supplier<FrameworkBuildInfo.Channel> channelSupplier;
    private final Supplier<Optional<String>> cubismVersion;
    private final PluginVersion turboismApiVersion;
    private final Duration startupDelay;
    private final Duration automaticInterval;
    private final Consumer<String> diagnostic;
    private final UpdatePreferencesStore preferencesStore;
    private final PluginCatalogStateStore stateStore;
    private final PendingPluginOperations pending;
    private final ExecutorService executor;
    private final ThreadPoolExecutor downloadExecutor;
    private static final String INTERNAL_OWNER_ID = "turboism.runtime.plugin-auto-updater";

    private record SnapshotEvent(RuntimePluginAutoUpdater source, Snapshot snapshot, long expectedGeneration)
            implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private record ListenerBinding(Consumer<Snapshot> listener, Registration registration) {}

    private final Object lock = new Object();
    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private final List<PluginCatalogClient.DownloadControl> activeDownloadControls = new ArrayList<>();
    private dev.turboism.core.event.RuntimeEventBroker eventBroker =
            dev.turboism.core.event.RuntimeEventBroker.synchronousOnly();
    private dev.turboism.core.event.PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);

    private volatile dev.turboism.core.plugin.PluginHotReloadPort hotReloadCoordinator;
    private volatile boolean sessionSafeMode;
    private boolean automaticEnabled;
    private Snapshot snapshot = Snapshot.idle();
    private RuntimeTimerHandle automaticTimer;
    private CompletableFuture<Snapshot> inFlight;
    private boolean inFlightAutomatic;
    private boolean inFlightUserInitiated;
    private String lastRemindedSignature = "";
    private long generation;
    private boolean started;
    private boolean closed;

    /**
     * Creates a production plugin auto-updater for the given home, scheduler, settings, and host version source.
     *
     * @param home the home
     * @param scheduler the scheduler
     * @param runtimeSettings the runtime settings
     * @param cubismVersion the cubism version
     * @param diagnostic the diagnostic
     */
    public RuntimePluginAutoUpdater(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeSettingsService runtimeSettings,
            final Supplier<Optional<String>> cubismVersion,
            final Consumer<String> diagnostic) {
        this(
                home,
                scheduler,
                runtimeSettings,
                () -> UpdatePreferencesStore.effectiveFrameworkChannel(
                        home, FrameworkBuildInfo.current().channel()),
                cubismVersion,
                diagnostic);
    }

    /**
     * Creates a production plugin auto-updater driven by a live framework channel supplier.
     *
     * @param home Turboism home directory
     * @param scheduler runtime scheduler
     * @param runtimeSettings runtime settings service
     * @param channelSupplier active update channel supplier
     * @param cubismVersion attached host Cubism version supplier
     * @param diagnostic diagnostic sink
     */
    public RuntimePluginAutoUpdater(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeSettingsService runtimeSettings,
            final Supplier<FrameworkBuildInfo.Channel> channelSupplier,
            final Supplier<Optional<String>> cubismVersion,
            final Consumer<String> diagnostic) {
        this(
                home,
                scheduler,
                runtimeSettings,
                new PluginCatalogClient(),
                new PluginCatalogVerifier(),
                Clock.systemUTC(),
                channelSupplier,
                cubismVersion,
                PluginAutoUpdatePlanner.DEFAULT_TURBOISM_API_VERSION,
                STARTUP_DELAY,
                AUTOMATIC_INTERVAL,
                diagnostic);
    }

    /**
     * Full deterministic construction seam used by unit tests.
     *
     * @param home the home
     * @param scheduler the scheduler
     * @param runtimeSettings the runtime settings
     * @param client the client
     * @param verifier the verifier
     * @param clock the clock
     * @param channel the channel
     * @param cubismVersion the cubism version
     * @param turboismApiVersion the turboism api version
     * @param startupDelay the startup delay
     * @param automaticInterval the automatic interval
     * @param diagnostic the diagnostic
     */
    public RuntimePluginAutoUpdater(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeSettingsService runtimeSettings,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final Clock clock,
            final FrameworkBuildInfo.Channel channel,
            final Supplier<Optional<String>> cubismVersion,
            final PluginVersion turboismApiVersion,
            final Duration startupDelay,
            final Duration automaticInterval,
            final Consumer<String> diagnostic) {
        this(
                home,
                scheduler,
                runtimeSettings,
                client,
                verifier,
                clock,
                () -> Objects.requireNonNull(channel, "channel"),
                cubismVersion,
                turboismApiVersion,
                startupDelay,
                automaticInterval,
                diagnostic);
        Objects.requireNonNull(channel, "channel");
    }

    /**
     * Full deterministic construction seam with a dynamic update channel supplier.
     *
     * @param home the home
     * @param scheduler the scheduler
     * @param runtimeSettings the runtime settings
     * @param client the client
     * @param verifier the verifier
     * @param clock the clock
     * @param channelSupplier the channel supplier
     * @param cubismVersion the cubism version
     * @param turboismApiVersion the turboism api version
     * @param startupDelay the startup delay
     * @param automaticInterval the automatic interval
     * @param diagnostic the diagnostic
     */
    public RuntimePluginAutoUpdater(
            final Path home,
            final RuntimeScheduler scheduler,
            final RuntimeSettingsService runtimeSettings,
            final PluginCatalogClient client,
            final PluginCatalogVerifier verifier,
            final Clock clock,
            final Supplier<FrameworkBuildInfo.Channel> channelSupplier,
            final Supplier<Optional<String>> cubismVersion,
            final PluginVersion turboismApiVersion,
            final Duration startupDelay,
            final Duration automaticInterval,
            final Consumer<String> diagnostic) {
        this.home = Objects.requireNonNull(home, "home").toAbsolutePath().normalize();
        this.pluginsDirectory = this.home.resolve("plugins");
        this.confinedFiles = new ConfinedPluginFiles(this.home);
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.runtimeSettings = Objects.requireNonNull(runtimeSettings, "runtimeSettings");
        this.client = Objects.requireNonNull(client, "client");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.channelSupplier = Objects.requireNonNull(channelSupplier, "channelSupplier");
        this.cubismVersion = Objects.requireNonNull(cubismVersion, "cubismVersion");
        this.turboismApiVersion = Objects.requireNonNull(turboismApiVersion, "turboismApiVersion");
        this.startupDelay = requireNonNegative(startupDelay, "startupDelay");
        this.automaticInterval = requirePositive(automaticInterval, "automaticInterval");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.preferencesStore = new UpdatePreferencesStore(this.home, this.diagnostic);
        this.stateStore = new PluginCatalogStateStore(this.home, this.diagnostic);
        this.pending = new PendingPluginOperations(this.home);
        this.automaticEnabled = preferencesStore.automaticPluginUpdatesEnabled();
        this.executor = RuntimeThreads.serialLane(new PluginUpdaterThreadFactory());
        this.downloadExecutor = createDownloadExecutor();
    }

    static long installedDirectoryScanCount() {
        return INSTALLED_DIRECTORY_SCAN_COUNT.get();
    }

    private static ThreadPoolExecutor createDownloadExecutor() {
        final ThreadPoolExecutor lane = RuntimeThreads.fixedLane(
                MAX_CONCURRENT_DOWNLOADS,
                new LinkedBlockingQueue<>(),
                RuntimeThreads.daemonThreads("turboism-plugin-auto-updater-download"));
        lane.setKeepAliveTime(DOWNLOAD_THREAD_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
        lane.allowCoreThreadTimeOut(true);
        return lane;
    }

    /**
     * Binds the runtime hot-reload coordinator to apply updates without restart when safe.
     *
     * @param coordinator the coordinator
     */
    public void bindHotReloadCoordinator(final dev.turboism.core.plugin.PluginHotReloadPort coordinator) {
        this.hotReloadCoordinator = coordinator;
    }

    @Override
    public boolean autoUpdateAvailable() {
        return true;
    }

    @Override
    public Snapshot pluginUpdateSnapshot() {
        synchronized (lock) {
            return snapshot;
        }
    }

    @Override
    public boolean automaticPluginUpdatesEnabled() {
        synchronized (lock) {
            return automaticEnabled;
        }
    }

    @Override
    public CoreUpdateService.PreferenceSaveResult saveAutomaticPluginUpdatesEnabled(final boolean enabled) {
        Snapshot toDeliver = null;
        long deliveryGeneration = -1L;
        List<PluginCatalogClient.DownloadControl> downloadsToCancel = List.of();
        synchronized (lock) {
            if (closed) {
                return CoreUpdateService.PreferenceSaveResult.failed("Automatic plugin updates are closed.");
            }
            final CoreUpdateService.PreferenceSaveResult saved =
                    preferencesStore.saveAutomaticPluginUpdatesEnabled(enabled);
            if (!saved.saved()) {
                return saved;
            }
            automaticEnabled = enabled;
            if (!enabled) {
                cancelAutomaticTimerLocked();
                if (inFlight != null && inFlightAutomatic && !inFlightUserInitiated) {
                    generation++;
                    final CompletableFuture<Snapshot> cancelled = inFlight;
                    inFlight = null;
                    inFlightAutomatic = false;
                    inFlightUserInitiated = false;
                    downloadsToCancel = detachActiveDownloadsLocked();
                    final Snapshot disabled = new Snapshot(Status.DISABLED, Map.of(), false, false);
                    snapshot = disabled;
                    cancelled.complete(disabled);
                    toDeliver = disabled;
                    deliveryGeneration = generation;
                } else if (inFlight != null && inFlightUserInitiated) {
                    inFlightAutomatic = false;
                } else {
                    generation++;
                    final Snapshot disabled = new Snapshot(Status.DISABLED, Map.of(), false, false);
                    snapshot = disabled;
                    toDeliver = disabled;
                    deliveryGeneration = generation;
                }
            } else if (started && !safeModeLocked()) {
                if (snapshot.status() == Status.DISABLED) {
                    generation++;
                    snapshot = Snapshot.idle();
                    toDeliver = snapshot;
                    deliveryGeneration = generation;
                }
                if (automaticTimer == null && inFlight == null) {
                    scheduleAutomaticLocked(startupDelay);
                }
            }
        }
        cancelDownloads(downloadsToCancel);
        deliver(toDeliver, deliveryGeneration);
        return CoreUpdateService.PreferenceSaveResult.success();
    }

    @Override
    public void startPluginAutoUpdater() {
        Snapshot toDeliver = null;
        long deliveryGeneration = -1L;
        synchronized (lock) {
            if (closed || started) return;
            started = true;
            if (safeModeLocked()) {
                generation++;
                snapshot = new Snapshot(Status.UNAVAILABLE, Map.of(), false, false);
                toDeliver = snapshot;
                deliveryGeneration = generation;
            } else if (!automaticEnabled) {
                generation++;
                snapshot = new Snapshot(Status.DISABLED, Map.of(), false, false);
                toDeliver = snapshot;
                deliveryGeneration = generation;
            } else {
                scheduleAutomaticLocked(startupDelay);
            }
        }
        deliver(toDeliver, deliveryGeneration);
    }

    @Override
    public CompletionStage<Snapshot> checkForPluginUpdates() {
        return request(true);
    }

    /**
     * Attaches the session event broker used to dispatch plugin auto-updater snapshots.
     * Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        final dev.turboism.core.event.RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (closed || eventBroker == target) {
                return;
            }
            final dev.turboism.core.event.PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (ListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    @Override
    public Registration subscribePluginUpdates(final Consumer<Snapshot> listener) {
        final Consumer<Snapshot> target = Objects.requireNonNull(listener, "listener");
        synchronized (lock) {
            if (closed) {
                return () -> {};
            }
            for (ListenerBinding existing : listenerBindings) {
                if (existing.listener().equals(target)) {
                    final AtomicBoolean removed = new AtomicBoolean();
                    return () -> {
                        if (removed.compareAndSet(false, true)) {
                            removeListener(target);
                        }
                    };
                }
            }
            listenerBindings.add(bindListenerLocked(target));
        }
        final AtomicBoolean removed = new AtomicBoolean();
        return () -> {
            if (removed.compareAndSet(false, true)) {
                removeListener(target);
            }
        };
    }

    @Override
    public void close() {
        CompletableFuture<Snapshot> pendingFuture = null;
        final List<PluginCatalogClient.DownloadControl> downloadsToCancel;
        final List<Registration> registrationsToClose = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            closed = true;
            generation++;
            cancelAutomaticTimerLocked();
            downloadsToCancel = detachActiveDownloadsLocked();
            for (ListenerBinding binding : listenerBindings) {
                registrationsToClose.add(binding.registration());
            }
            listenerBindings.clear();
            final Snapshot closedSnapshot = new Snapshot(Status.CLOSED, Map.of(), false, false);
            if (inFlight != null) {
                pendingFuture = inFlight;
                inFlight = null;
                inFlightAutomatic = false;
                inFlightUserInitiated = false;
                pendingFuture.complete(closedSnapshot);
            }
            snapshot = closedSnapshot;
        }
        for (Registration registration : registrationsToClose) {
            registration.close();
        }
        cancelDownloads(downloadsToCancel);
        executor.shutdownNow();
        downloadExecutor.shutdownNow();
    }

    private CompletionStage<Snapshot> request(final boolean manual) {
        CompletableFuture<Snapshot> result;
        Snapshot toDeliver = null;
        long deliveryGeneration = -1L;
        boolean launch = false;
        long operationGeneration = -1L;
        synchronized (lock) {
            if (closed) {
                return CompletableFuture.completedFuture(new Snapshot(Status.CLOSED, Map.of(), false, false));
            }
            if (safeModeLocked()) {
                generation++;
                snapshot = new Snapshot(Status.UNAVAILABLE, Map.of(), manual, false);
                toDeliver = snapshot;
                deliveryGeneration = generation;
                result = CompletableFuture.completedFuture(toDeliver);
            } else if (!manual && !automaticEnabled) {
                generation++;
                snapshot = new Snapshot(Status.DISABLED, Map.of(), false, false);
                toDeliver = snapshot;
                deliveryGeneration = generation;
                result = CompletableFuture.completedFuture(toDeliver);
            } else if (inFlight != null) {
                if (!manual) {
                    inFlightAutomatic = true;
                }
                if (manual && !inFlightUserInitiated) {
                    inFlightUserInitiated = true;
                    generation++;
                    snapshot = new Snapshot(Status.CHECKING, snapshot.stagedUpdates(), true, false);
                    toDeliver = snapshot;
                    deliveryGeneration = generation;
                }
                result = inFlight;
            } else {
                result = new CompletableFuture<>();
                inFlight = result;
                inFlightAutomatic = !manual;
                inFlightUserInitiated = manual;
                generation++;
                operationGeneration = generation;
                snapshot = new Snapshot(Status.CHECKING, snapshot.stagedUpdates(), manual, false);
                toDeliver = snapshot;
                deliveryGeneration = generation;
                launch = true;
            }
        }
        deliver(toDeliver, deliveryGeneration);
        if (launch) {
            final CompletableFuture<Snapshot> submitted = result;
            final long submittedGeneration = operationGeneration;
            try {
                executor.execute(() -> performUpdateCycle(submittedGeneration, submitted));
            } catch (RuntimeException rejected) {
                finishCycle(submittedGeneration, submitted, Outcome.unavailable("PLUGIN_UPDATE_WORK_UNAVAILABLE"));
            }
        }
        return result;
    }

    private void performUpdateCycle(final long operationGeneration, final CompletableFuture<Snapshot> future) {
        synchronized (lock) {
            if (closed || generation != operationGeneration || inFlight != future) return;
            if (!inFlightUserInitiated && (!automaticEnabled || safeModeLocked())) return;
        }
        Outcome outcome;
        try {
            outcome = executeUpdateCycle(operationGeneration, future);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            outcome = Outcome.unavailable("PLUGIN_UPDATE_UNEXPECTED_FAILURE");
        }
        finishCycle(operationGeneration, future, outcome);
    }

    private Outcome executeUpdateCycle(final long operationGeneration, final CompletableFuture<Snapshot> future) {
        if (PluginUpdateGate.isAutoUpdateBlocked(home)) {
            report("PLUGIN_UPDATE_GATE_LOCKED");
            return Outcome.unavailable("PLUGIN_UPDATE_GATE_LOCKED");
        }
        if (pending.recoveryRequired()) {
            report("PLUGIN_PENDING_RECOVERY_REQUIRED");
            return Outcome.unavailable("PLUGIN_PENDING_RECOVERY_REQUIRED");
        }
        final InstalledState installedState = readInstalledState();
        if (installedState == null) {
            return Outcome.unavailable("PLUGIN_INSTALLED_SCAN_FAILED");
        }

        final PluginCatalogStateStore.State currentState = stateStore.read();
        final Instant now = clock.instant();
        stateStore.save(currentState.withLastAutomaticAttempt(now));

        final CatalogFetchResult fetchResult;
        try {
            fetchResult = client.fetchCatalog(currentState.etag());
        } catch (IOException networkFailure) {
            report("PLUGIN_CATALOG_NETWORK_UNAVAILABLE");
            return Outcome.unavailable("PLUGIN_CATALOG_NETWORK_UNAVAILABLE");
        }
        if (!isOperationCurrent(operationGeneration, future)) {
            return Outcome.cancelled();
        }

        final PluginCatalog catalog;
        try {
            if (fetchResult instanceof CatalogFetchResult.NotModified notModified) {
                if (currentState.cachedCatalogBytes().isEmpty()
                        || currentState.cachedSignatureBytes().isEmpty()) {
                    report("PLUGIN_CATALOG_CACHE_MISSING_FOR_304");
                    return Outcome.unavailable("PLUGIN_CATALOG_CACHE_MISSING_FOR_304");
                }
                catalog = verifier.verify(
                        currentState.cachedCatalogBytes().orElseThrow(),
                        currentState.cachedSignatureBytes().orElseThrow());
                stateStore.save(stateStore.read().withEtag(notModified.etag()));
            } else if (fetchResult instanceof CatalogFetchResult.Fetched fetched) {
                catalog = verifier.verifyAndAdvance(
                        fetched.catalogBytes(), fetched.signatureBytes(), stateStore, fetched.etag());
            } else {
                throw new IllegalStateException("unexpected CatalogFetchResult");
            }
        } catch (PluginCatalogVerificationException rejected) {
            report(rejected.code());
            return Outcome.unavailable(rejected.code());
        } catch (RuntimeException invalid) {
            report("PLUGIN_CATALOG_INVALID");
            return Outcome.unavailable("PLUGIN_CATALOG_INVALID");
        }

        if (installedState.effectiveVersions().isEmpty()) {
            return Outcome.upToDate(installedState.alreadyStagedUpdates());
        }

        final Optional<String> activeCubism = normalizeCubismVersion(cubismVersion.get());
        final FrameworkBuildInfo.Channel activeChannel = Objects.requireNonNull(channelSupplier.get(), "channel");
        final PluginAutoUpdatePlanner planner =
                new PluginAutoUpdatePlanner(activeChannel, activeCubism, turboismApiVersion);

        final Map<String, PluginVersion> workingVersions = new HashMap<>(installedState.effectiveVersions());
        final Map<String, String> stagedUpdates = new LinkedHashMap<>(installedState.alreadyStagedUpdates());
        final Set<String> excludedReleaseKeys = new HashSet<>();
        final Set<String> finalizedPluginIds = new HashSet<>();

        while (isOperationCurrent(operationGeneration, future)) {
            final Map<String, PluginVersion> remainingTargets = new HashMap<>(workingVersions);
            finalizedPluginIds.forEach(remainingTargets::remove);
            if (remainingTargets.isEmpty()) {
                break;
            }
            final List<PlannedUpdate> planned =
                    planner
                            .plan(catalog, workingVersions, installedState.pendingUninstallIds(), excludedReleaseKeys)
                            .stream()
                            .filter(update -> !finalizedPluginIds.contains(update.pluginId()))
                            .toList();
            if (planned.isEmpty()) {
                break;
            }
            final List<PlannedUpdate> readyWave = planned.stream()
                    .filter(update -> dependenciesSatisfied(update.release(), workingVersions))
                    .toList();
            if (readyWave.isEmpty()) {
                excludedReleaseKeys.add(planned.get(0).releaseKey());
                continue;
            }
            if (PluginUpdateGate.isAutoUpdateBlocked(home)) {
                report("PLUGIN_UPDATE_GATE_LOCKED");
                break;
            }
            final List<DownloadedCandidate> waveResults =
                    downloadWave(readyWave, activeCubism, operationGeneration, future);
            boolean gateLocked = false;
            try {
                for (DownloadedCandidate candidate : waveResults) {
                    if (!isOperationCurrent(operationGeneration, future)) {
                        break;
                    }
                    if (candidate.diagnosticCode() != null) {
                        report(candidate.diagnosticCode());
                    }
                    final PlannedUpdate update = candidate.update();
                    if (candidate.status() == DownloadStatus.CANCELLED) {
                        break;
                    }
                    if (candidate.status() == DownloadStatus.FALLBACK_RELEASE) {
                        excludedReleaseKeys.add(update.releaseKey());
                        continue;
                    }
                    if (candidate.status() == DownloadStatus.FAILED) {
                        finalizedPluginIds.add(update.pluginId());
                        continue;
                    }
                    if (PluginUpdateGate.isAutoUpdateBlocked(home)) {
                        report("PLUGIN_UPDATE_GATE_LOCKED");
                        gateLocked = true;
                        break;
                    }
                    final StageAttempt attempt = stageAndHotApply(candidate);
                    if (attempt == StageAttempt.GATE_LOCKED) {
                        gateLocked = true;
                        break;
                    }
                    finalizedPluginIds.add(update.pluginId());
                    if (attempt == StageAttempt.HOT_APPLIED) {
                        workingVersions.put(update.pluginId(), update.targetVersion());
                    } else if (attempt == StageAttempt.STAGED) {
                        workingVersions.put(update.pluginId(), update.targetVersion());
                        stagedUpdates.put(update.pluginId(), update.release().version());
                        stateStore.recordStagedUpdate(
                                update.pluginId(), update.release().version());
                    }
                }
            } finally {
                for (DownloadedCandidate candidate : waveResults) {
                    deleteTempFileQuietly(candidate.tempFile());
                }
            }
            if (gateLocked) {
                break;
            }
        }

        if (!isOperationCurrent(operationGeneration, future)) {
            return Outcome.cancelled();
        }
        return stagedUpdates.isEmpty() ? Outcome.upToDate(Map.of()) : Outcome.staged(stagedUpdates);
    }

    private List<DownloadedCandidate> downloadWave(
            final List<PlannedUpdate> readyWave,
            final Optional<String> activeCubism,
            final long operationGeneration,
            final CompletableFuture<Snapshot> future) {
        final List<PluginCatalogClient.DownloadControl> waveControls = new ArrayList<>(readyWave.size());
        for (int i = 0; i < readyWave.size(); i++) {
            waveControls.add(new PluginCatalogClient.DownloadControl());
        }
        synchronized (lock) {
            if (closed || generation != operationGeneration || inFlight != future) {
                return List.of();
            }
            activeDownloadControls.addAll(waveControls);
        }
        final List<CompletableFuture<DownloadedCandidate>> tasks = new ArrayList<>(readyWave.size());
        try {
            if (readyWave.size() == 1) {
                return List.of(downloadAndVerify(
                        readyWave.get(0), activeCubism, waveControls.get(0), operationGeneration, future));
            }
            for (int i = 0; i < readyWave.size(); i++) {
                final PlannedUpdate update = readyWave.get(i);
                final PluginCatalogClient.DownloadControl control = waveControls.get(i);
                tasks.add(CompletableFuture.supplyAsync(
                        () -> downloadAndVerify(update, activeCubism, control, operationGeneration, future),
                        downloadExecutor));
            }
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).get();
            final List<DownloadedCandidate> results = new ArrayList<>(tasks.size());
            for (CompletableFuture<DownloadedCandidate> task : tasks) {
                results.add(task.join());
            }
            return results;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            abortWaveTasks(waveControls, tasks);
            return List.of();
        } catch (ExecutionException | RuntimeException failure) {
            abortWaveTasks(waveControls, tasks);
            return List.of();
        } finally {
            synchronized (lock) {
                activeDownloadControls.removeAll(waveControls);
            }
        }
    }

    private DownloadedCandidate downloadAndVerify(
            final PlannedUpdate update,
            final Optional<String> activeCubism,
            final PluginCatalogClient.DownloadControl control,
            final long operationGeneration,
            final CompletableFuture<Snapshot> future) {
        if (control.isCancelled()
                || Thread.currentThread().isInterrupted()
                || !isOperationCurrent(operationGeneration, future)
                || PluginUpdateGate.isAutoUpdateBlocked(home)) {
            return DownloadedCandidate.cancelled(update);
        }
        final CatalogArtifact artifact = update.release().artifact();
        final boolean isZip = artifact.isZip();
        Path tempFile = null;
        boolean handoff = false;
        try {
            tempFile = createPrivateTempFile(isZip ? ".zip" : JAR_SUFFIX);
            client.downloadArtifact(artifact, tempFile, control, ignored -> {});
            if (control.isCancelled()
                    || Thread.currentThread().isInterrupted()
                    || !isOperationCurrent(operationGeneration, future)) {
                return DownloadedCandidate.cancelled(update);
            }
            final JarCheckResult check = isZip
                    ? inspectDownloadedZip(update, tempFile, activeCubism, home)
                    : inspectDownloadedJar(update, tempFile, activeCubism);
            if (check == JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE) {
                return DownloadedCandidate.fallback(update, "PLUGIN_UPDATE_CUBISM_SIDECAR_INCOMPATIBLE");
            }
            if (check != JarCheckResult.VALID) {
                return DownloadedCandidate.failed(
                        update, isZip ? "PLUGIN_UPDATE_ZIP_REJECTED" : "PLUGIN_UPDATE_JAR_REJECTED");
            }
            handoff = true;
            return DownloadedCandidate.ready(update, tempFile);
        } catch (PluginCatalogClient.DownloadFailure failure) {
            if (control.isCancelled() || "PLUGIN_DOWNLOAD_CANCELLED".equals(failure.code())) {
                return DownloadedCandidate.cancelled(update);
            }
            return DownloadedCandidate.failed(update, "PLUGIN_UPDATE_DOWNLOAD_FAILED");
        } catch (IOException | RuntimeException failure) {
            if (control.isCancelled() || Thread.currentThread().isInterrupted()) {
                return DownloadedCandidate.cancelled(update);
            }
            return DownloadedCandidate.failed(update, "PLUGIN_UPDATE_DOWNLOAD_FAILED");
        } finally {
            if (!handoff) {
                deleteTempFileQuietly(tempFile);
            }
        }
    }

    private StageAttempt stageAndHotApply(final DownloadedCandidate candidate) {
        final PlannedUpdate update = candidate.update();
        final CatalogArtifact artifact = update.release().artifact();
        final boolean isZip = artifact.isZip();
        final Path tempFile = candidate.tempFile();
        try {
            final Runnable hook = testBeforeStageHook;
            if (hook != null) {
                hook.run();
            }
            // Staging, journaling and the optional hot apply share the root lock: a framework task holding
            // PluginUpdateGate must be honoured before anything is staged (the cycle-level check can race),
            // and a manual installer must not interleave between the stage and the hot apply.
            synchronized (PluginUpdateGate.rootLock(home)) {
                if (PluginUpdateGate.isAutoUpdateBlocked(home)) {
                    report("PLUGIN_UPDATE_GATE_LOCKED");
                    return StageAttempt.GATE_LOCKED;
                }
                final InstalledState current = readInstalledState();
                if (current == null
                        || current.pendingUninstallIds().contains(update.pluginId())
                        || !update.installedVersion()
                                .equals(current.effectiveVersions().get(update.pluginId()))) {
                    report("PLUGIN_UPDATE_TARGET_CHANGED");
                    return StageAttempt.FAILED;
                }
                final PendingPluginOperations.StagedInstall staged;
                if (isZip) {
                    final Path packagesDir = home.resolve("state/runtime/plugin-management/packages");
                    final PythonPluginZipInstaller.PreparationResult pyPrep =
                            PythonPluginZipInstaller.prepareZip(tempFile, packagesDir, home);
                    if (!pyPrep.accepted() || pyPrep.prepared() == null) {
                        report(pyPrep.code());
                        return StageAttempt.FAILED;
                    }
                    staged = pending.stage(pyPrep.prepared());
                } else {
                    staged = pending.stage(tempFile);
                }
                if (!staged.accepted() || staged.prepared() == null) {
                    report(staged.code());
                    return StageAttempt.FAILED;
                }
                final byte[] expectedDescHash = java.util.HexFormat.of().parseHex(artifact.descriptorSha256());
                final byte[] actualDescHash =
                        java.util.HexFormat.of().parseHex(staged.prepared().descriptorSha256());
                if (!MessageDigest.isEqual(expectedDescHash, actualDescHash)) {
                    report("PLUGIN_UPDATE_DESCRIPTOR_HASH_MISMATCH");
                    return StageAttempt.FAILED;
                }
                final Runnable betweenHook = testBetweenStageAndHotApplyHook;
                if (betweenHook != null) {
                    betweenHook.run();
                }
                if (update.release().hotReload() && hotReloadCoordinator != null) {
                    final InstalledPluginResolver.ResolvedInstallation resolved =
                            current.installation(update.pluginId());
                    final Optional<Path> resolvedTarget = pending.canHotApply(update.pluginId(), isZip, resolved)
                                    && !resolved.hasOtherArtifactType(isZip)
                            ? resolved.singleTargetFor(isZip)
                            : Optional.empty();
                    if (resolvedTarget.isPresent()) {
                        final Path target = resolvedTarget.orElseThrow();
                        Path extractTempDir = null;
                        try {
                            final Path candidateArtifact;
                            if (isZip) {
                                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                                Files.createDirectories(stagingRoot);
                                extractTempDir = Files.createTempDirectory(stagingRoot, ".py-hot-extract-");
                                candidateArtifact = PythonPluginZipInstaller.extractToDirectory(
                                        staged.prepared().stagedJar(), extractTempDir);
                            } else {
                                candidateArtifact = staged.prepared().stagedJar();
                            }
                            if (hotReloadCoordinator.isHotReloadSafe(candidateArtifact)) {
                                // The coordinator owns close-old -> atomic replace -> reload and restores the
                                // installed generation on failure (including Windows file locks), so this path keeps
                                // no backup/copy logic of its own.
                                final var reloadRes =
                                        hotReloadCoordinator.hotReplace(update.pluginId(), candidateArtifact, target);
                                if (reloadRes.succeeded()) {
                                    // Consume exactly this staged intent: a successful hot apply must not leave a
                                    // pending journal entry or the staged artifact behind.
                                    pending.completeHotApply(staged.prepared());
                                    return StageAttempt.HOT_APPLIED;
                                }
                                if (reloadRes.rolledBack() && "HOT_RELOAD_FAILED".equals(reloadRes.code())) {
                                    // Installed bytes are restored: consume the staged intent (a rollback must not
                                    // leave pending work that retries forever) and report the failed attempt.
                                    pending.completeHotApply(staged.prepared());
                                    report("PLUGIN_UPDATE_HOT_ROLLED_BACK");
                                    return StageAttempt.FAILED;
                                }
                            }
                        } catch (IOException | RuntimeException hotFailure) {
                            // Staged update is already journalled; fall back to restart application.
                            report("PLUGIN_UPDATE_HOT_APPLY_DEFERRED");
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
                }
                return StageAttempt.STAGED;
            }
        } catch (RuntimeException failure) {
            report("PLUGIN_UPDATE_DOWNLOAD_FAILED");
            return StageAttempt.FAILED;
        } finally {
            deleteTempFileQuietly(tempFile);
        }
    }

    private List<PluginCatalogClient.DownloadControl> detachActiveDownloadsLocked() {
        if (activeDownloadControls.isEmpty()) {
            return List.of();
        }
        final List<PluginCatalogClient.DownloadControl> snapshotControls = List.copyOf(activeDownloadControls);
        activeDownloadControls.clear();
        return snapshotControls;
    }

    private static void cancelDownloads(final List<PluginCatalogClient.DownloadControl> controls) {
        for (PluginCatalogClient.DownloadControl control : controls) {
            control.cancel();
        }
    }

    private static void abortWaveTasks(
            final List<PluginCatalogClient.DownloadControl> waveControls,
            final List<CompletableFuture<DownloadedCandidate>> tasks) {
        cancelDownloads(waveControls);
        for (CompletableFuture<DownloadedCandidate> task : tasks) {
            task.cancel(true);
            task.whenComplete((candidate, error) -> {
                if (candidate != null) {
                    deleteTempFileQuietly(candidate.tempFile());
                }
            });
        }
    }

    private static void deleteTempFileQuietly(final Path tempFile) {
        if (tempFile != null) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp artifact.
            }
        }
    }

    static JarCheckResult inspectDownloadedZip(
            final PlannedUpdate update, final Path tempZip, final Optional<String> activeCubism) {
        return inspectDownloadedZip(update, tempZip, activeCubism, null);
    }

    static JarCheckResult inspectDownloadedZip(
            final PlannedUpdate update, final Path tempZip, final Optional<String> activeCubism, final Path home) {
        return inspectDownloadedZipDetailed(update, tempZip, activeCubism, home).check();
    }

    static ZipInspectionResult inspectDownloadedZipDetailed(
            final PlannedUpdate update, final Path tempZip, final Optional<String> activeCubism, final Path home) {
        final CatalogRelease release = update.release();
        final CatalogArtifact artifact = release.artifact();
        try {
            if (Files.size(tempZip) != artifact.size()) {
                return new ZipInspectionResult(JarCheckResult.INVALID, null);
            }
            final PythonPluginZipInstaller.InspectionResult inspected = PythonPluginZipInstaller.inspectZip(tempZip);
            if (!inspected.valid() || inspected.value() == null) {
                return new ZipInspectionResult(JarCheckResult.INVALID, null);
            }
            final PythonPluginZipInstaller.ValidatedPythonZip validated = inspected.value();
            final byte[] actualDescHash = java.util.HexFormat.of().parseHex(validated.descriptorSha256());
            final byte[] expectedDescHash = java.util.HexFormat.of().parseHex(artifact.descriptorSha256());
            if (!MessageDigest.isEqual(expectedDescHash, actualDescHash)) {
                return new ZipInspectionResult(JarCheckResult.INVALID, null);
            }
            final PluginDescriptor descriptor = validated.descriptor();
            if (!descriptor.id().equals(update.pluginId())
                    || !descriptor.version().equals(release.version())
                    || !descriptor.category().orElse("").equals(release.category())
                    || !descriptor.tags().equals(release.tags())
                    || !descriptor.turboismApi().equals(release.turboismApi())
                    || descriptor.environment().requiresCubism() != release.requiresCubism()
                    || !VersionRange.parse(descriptor.turboismApi())
                            .contains(FrameworkBuildInfo.current().apiVersion())) {
                return new ZipInspectionResult(JarCheckResult.INVALID, null);
            }
            if (release.requiresCubism()) {
                if (activeCubism.isEmpty()) {
                    return new ZipInspectionResult(JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE, null);
                }
                final Read sidecar = validated.cubismSidecar();
                if (sidecar instanceof Read.Malformed) {
                    return new ZipInspectionResult(JarCheckResult.INVALID, null);
                }
                if (sidecar instanceof Read.Declared declared
                        && !declared.declaration().supportedVersions().contains(activeCubism.orElseThrow())) {
                    return new ZipInspectionResult(JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE, null);
                }
            }
            if (validated.requiresPython().isPresent()) {
                final PythonInterpreterPreflight.CheckResult pyCheck =
                        PythonInterpreterPreflight.checkRequiresPython(home, validated.requiresPython());
                if (!pyCheck.compatible()) {
                    return new ZipInspectionResult(JarCheckResult.INVALID, null);
                }
            }
            return new ZipInspectionResult(JarCheckResult.VALID, validated);
        } catch (IOException | RuntimeException failure) {
            return new ZipInspectionResult(JarCheckResult.INVALID, null);
        }
    }

    static JarCheckResult verifyInspectedJar(
            final PlannedUpdate update,
            final Path tempJar,
            final PluginDescriptor descriptor,
            final String actualDescriptorSha256,
            final Read cubismSidecar,
            final Optional<String> activeCubism) {
        final CatalogRelease release = update.release();
        final CatalogArtifact artifact = release.artifact();
        try {
            if (Files.size(tempJar) != artifact.size()) {
                return JarCheckResult.INVALID;
            }
            final byte[] actualDescHash = java.util.HexFormat.of().parseHex(actualDescriptorSha256);
            final byte[] expectedDescHash = java.util.HexFormat.of().parseHex(artifact.descriptorSha256());
            if (!MessageDigest.isEqual(expectedDescHash, actualDescHash)) {
                return JarCheckResult.INVALID;
            }
            if (!descriptor.id().equals(update.pluginId())
                    || !descriptor.version().equals(release.version())
                    || !descriptor.category().orElse("").equals(release.category())
                    || !descriptor.tags().equals(release.tags())
                    || !descriptor.turboismApi().equals(release.turboismApi())
                    || descriptor.environment().requiresCubism() != release.requiresCubism()) {
                return JarCheckResult.INVALID;
            }
            if (release.requiresCubism()) {
                if (activeCubism.isEmpty()) {
                    return JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE;
                }
                if (cubismSidecar instanceof Read.Malformed) {
                    return JarCheckResult.INVALID;
                }
                if (cubismSidecar instanceof Read.Declared declared
                        && !declared.declaration().supportedVersions().contains(activeCubism.orElseThrow())) {
                    return JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE;
                }
            }
            return JarCheckResult.VALID;
        } catch (IOException | RuntimeException failure) {
            return JarCheckResult.INVALID;
        }
    }

    static JarCheckResult inspectDownloadedJar(
            final PlannedUpdate update, final Path tempJar, final Optional<String> activeCubism) {
        final CatalogRelease release = update.release();
        final CatalogArtifact artifact = release.artifact();
        try {
            if (Files.size(tempJar) != artifact.size()) {
                return JarCheckResult.INVALID;
            }
            try (JarFile jar = new JarFile(tempJar.toFile())) {
                final JarEntry descriptorEntry = jar.getJarEntry(DESCRIPTOR_ENTRY);
                if (descriptorEntry == null || descriptorEntry.isDirectory()) {
                    return JarCheckResult.INVALID;
                }
                final byte[] descriptorBytes;
                try (InputStream stream = jar.getInputStream(descriptorEntry)) {
                    descriptorBytes = stream.readAllBytes();
                }
                final byte[] actualDescHash = Sha256.bytes(descriptorBytes);
                final byte[] expectedDescHash = java.util.HexFormat.of().parseHex(artifact.descriptorSha256());
                if (!MessageDigest.isEqual(expectedDescHash, actualDescHash)) {
                    return JarCheckResult.INVALID;
                }
                final PluginDescriptor descriptor =
                        new PluginDescriptorParser().parse(new java.io.ByteArrayInputStream(descriptorBytes));
                if (!descriptor.id().equals(update.pluginId())
                        || !descriptor.version().equals(release.version())
                        || !descriptor.category().orElse("").equals(release.category())
                        || !descriptor.tags().equals(release.tags())
                        || !descriptor.turboismApi().equals(release.turboismApi())
                        || descriptor.environment().requiresCubism() != release.requiresCubism()) {
                    return JarCheckResult.INVALID;
                }
                try {
                    PluginJarContract.validate(descriptor, entryNames(jar), tempJar.toString());
                } catch (PluginJarContract.PluginJarContractException contractViolation) {
                    return JarCheckResult.INVALID;
                }
                if (release.requiresCubism()) {
                    if (activeCubism.isEmpty()) {
                        return JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE;
                    }
                    final Read sidecar = CubismVersionSidecar.read(jar, update.pluginId());
                    if (sidecar instanceof Read.Malformed) {
                        return JarCheckResult.INVALID;
                    }
                    if (sidecar instanceof Read.Declared declared
                            && !declared.declaration().supportedVersions().contains(activeCubism.orElseThrow())) {
                        return JarCheckResult.CUBISM_SIDECAR_INCOMPATIBLE;
                    }
                }
            }
            return JarCheckResult.VALID;
        } catch (IOException | DescriptorParseException | RuntimeException failure) {
            return JarCheckResult.INVALID;
        }
    }

    private static List<String> entryNames(final JarFile jar) {
        final List<String> names = new ArrayList<>();
        final Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            final JarEntry entry = entries.nextElement();
            if (!entry.isDirectory()) {
                names.add(entry.getName());
            }
        }
        return names;
    }

    private InstalledState readInstalledState() {
        try {
            confinedFiles.rejectLinks(home);
            final Map<String, PluginVersion> installedVersions = new LinkedHashMap<>();
            final Map<String, List<Path>> allById = new LinkedHashMap<>();
            final Map<String, List<Path>> jarsById = new LinkedHashMap<>();
            final Map<String, List<Path>> pythonDirsById = new LinkedHashMap<>();
            if (Files.isDirectory(pluginsDirectory, LinkOption.NOFOLLOW_LINKS)) {
                confinedFiles.rejectLinks(pluginsDirectory);
                INSTALLED_DIRECTORY_SCAN_COUNT.incrementAndGet();
                try (var entries = Files.list(pluginsDirectory)) {
                    for (Path entry : entries.sorted().toList()) {
                        final String pluginId;
                        final String version;
                        final boolean isJar;
                        if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)
                                && entry.getFileName().toString().endsWith(JAR_SUFFIX)) {
                            final Optional<PluginArchiveMetadata.Identity> identity =
                                    PluginArchiveMetadata.readIdentity(entry);
                            if (identity.isEmpty()) continue;
                            pluginId = identity.orElseThrow().id();
                            version = identity.orElseThrow().version();
                            isJar = true;
                        } else if (PythonPluginZipInstaller.isPythonPluginDirectory(entry)) {
                            final Optional<PluginArchiveMetadata> metadata =
                                    PythonPluginZipInstaller.readMetadata(entry, Locale.ROOT, false);
                            if (metadata.isEmpty()) continue;
                            pluginId = metadata.orElseThrow().id();
                            version = metadata.orElseThrow().version();
                            isJar = false;
                        } else {
                            continue;
                        }
                        allById.computeIfAbsent(pluginId, ignored -> new ArrayList<>())
                                .add(entry);
                        if (isJar) {
                            jarsById.computeIfAbsent(pluginId, ignored -> new ArrayList<>())
                                    .add(entry);
                        } else {
                            pythonDirsById
                                    .computeIfAbsent(pluginId, ignored -> new ArrayList<>())
                                    .add(entry);
                        }
                        try {
                            final PluginVersion parsedVersion = PluginVersion.parse(version);
                            installedVersions.merge(
                                    pluginId,
                                    parsedVersion,
                                    (existing, candidate) -> candidate.compareTo(existing) > 0 ? candidate : existing);
                        } catch (IllegalArgumentException ignored) {
                            // Ignore non-strict local version strings during auto-update scan.
                        }
                    }
                }
            }
            final Map<String, InstalledPluginResolver.ResolvedInstallation> installations = new LinkedHashMap<>();
            for (Map.Entry<String, List<Path>> entry : allById.entrySet()) {
                final String id = entry.getKey();
                installations.put(
                        id,
                        new InstalledPluginResolver.ResolvedInstallation(
                                List.copyOf(entry.getValue()),
                                List.copyOf(pythonDirsById.getOrDefault(id, List.of())),
                                List.copyOf(jarsById.getOrDefault(id, List.of()))));
            }
            final Set<String> pendingUninstalls = new HashSet<>();
            final Map<String, String> alreadyStaged = new LinkedHashMap<>();
            final Map<String, String> persistedStaged = stateStore.read().stagedUpdates();
            for (PendingPluginOperations.Operation operation : pending.operations()) {
                if (PendingPluginOperations.TYPE_UNINSTALL.equals(operation.type())) {
                    pendingUninstalls.add(operation.pluginId());
                } else if (PendingPluginOperations.TYPE_INSTALL.equals(operation.type())) {
                    try {
                        final PluginVersion stagedVersion = PluginVersion.parse(operation.version());
                        final PluginVersion current = installedVersions.get(operation.pluginId());
                        if (current != null && stagedVersion.compareTo(current) > 0) {
                            installedVersions.put(operation.pluginId(), stagedVersion);
                        }
                        if (persistedStaged.containsKey(operation.pluginId())) {
                            alreadyStaged.put(operation.pluginId(), operation.version());
                        }
                    } catch (IllegalArgumentException ignored) {
                        // Ignore non-strict pending version.
                    }
                }
            }
            return new InstalledState(installedVersions, pendingUninstalls, alreadyStaged, installations);
        } catch (IOException | RuntimeException failure) {
            report("PLUGIN_INSTALLED_SCAN_FAILED");
            return null;
        }
    }

    private void finishCycle(
            final long operationGeneration, final CompletableFuture<Snapshot> future, final Outcome outcome) {
        Snapshot result = null;
        long deliveryGeneration = -1L;
        synchronized (lock) {
            if (closed || generation != operationGeneration || inFlight != future) return;
            final boolean automatic = inFlightAutomatic;
            final boolean userInitiated = inFlightUserInitiated;
            inFlight = null;
            inFlightAutomatic = false;
            inFlightUserInitiated = false;
            generation++;
            deliveryGeneration = generation;
            result = switch (outcome.kind()) {
                case STAGED -> {
                    final String sig = outcome.stagedUpdates().toString();
                    final boolean reminder = !sig.equals(lastRemindedSignature);
                    if (reminder) {
                        lastRemindedSignature = sig;
                    }
                    yield new Snapshot(Status.UPDATES_STAGED, outcome.stagedUpdates(), userInitiated, reminder);
                }
                case UP_TO_DATE -> new Snapshot(Status.UP_TO_DATE, outcome.stagedUpdates(), userInitiated, false);
                case UNAVAILABLE -> new Snapshot(Status.UNAVAILABLE, snapshot.stagedUpdates(), userInitiated, false);
                case CANCELLED ->
                    automaticEnabled
                            ? new Snapshot(Status.IDLE, snapshot.stagedUpdates(), userInitiated, false)
                            : new Snapshot(Status.DISABLED, Map.of(), false, false);
            };
            snapshot = result;
            future.complete(result);
            if (automatic && automaticEnabled && !safeModeLocked()) {
                scheduleAutomaticLocked(automaticInterval);
            }
        }
        deliver(result, deliveryGeneration);
    }

    private boolean isOperationCurrent(final long operationGeneration, final CompletableFuture<Snapshot> future) {
        synchronized (lock) {
            return !closed && generation == operationGeneration && inFlight == future;
        }
    }

    private void scheduleAutomaticLocked(final Duration delay) {
        cancelAutomaticTimerLocked();
        if (closed || !started || !automaticEnabled || safeModeLocked()) return;
        final RuntimeTimerSubmission submission;
        try {
            // ast-grep-ignore: no-self-rescheduling-timer (periodic background plugin update check schedule)
            submission = scheduler.schedule(delay, () -> request(false));
        } catch (RuntimeException rejected) {
            report("PLUGIN_UPDATE_TIMER_REJECTED");
            return;
        }
        if (submission.accepted()) {
            automaticTimer = submission.handle();
        } else {
            report("PLUGIN_UPDATE_TIMER_REJECTED");
        }
    }

    private void cancelAutomaticTimerLocked() {
        final RuntimeTimerHandle timer = automaticTimer;
        automaticTimer = null;
        if (timer != null) {
            try {
                timer.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort timer cancellation.
            }
        }
    }

    /**
     * Binds whether the current session was started with a session-only Safe Mode override.
     *
     * @param active {@code true} when automatic plugin updates must be suppressed for this session
     */
    public void bindSessionSafeMode(final boolean active) {
        sessionSafeMode = active;
    }

    private boolean safeModeLocked() {
        if (sessionSafeMode) {
            return true;
        }
        try {
            return runtimeSettings.read().safeMode();
        } catch (RuntimeException failure) {
            report("PLUGIN_UPDATE_SETTINGS_UNAVAILABLE");
            return true;
        }
    }

    private ListenerBinding bindListenerLocked(final Consumer<Snapshot> listener) {
        final Registration registration = eventBroker.subscribeInternal(
                internalOwner, SnapshotEvent.class, dev.turboism.sdk.event.EventPriority.NORMAL, event -> {
                    if (event.source() != this) {
                        return;
                    }
                    synchronized (lock) {
                        if (!isCurrentSnapshotLocked(event.snapshot(), event.expectedGeneration())) {
                            return;
                        }
                    }
                    listener.accept(event.snapshot());
                });
        return new ListenerBinding(listener, registration);
    }

    private void removeListener(final Consumer<Snapshot> listener) {
        Registration toClose = null;
        synchronized (lock) {
            for (int i = 0; i < listenerBindings.size(); i++) {
                if (listenerBindings.get(i).listener().equals(listener)) {
                    toClose = listenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    // Snapshot reference identity ensures delivery aborts if a newer snapshot superseded it.
    @SuppressWarnings("ReferenceEquality")
    private boolean isCurrentSnapshotLocked(final Snapshot candidate, final long expectedGeneration) {
        return !closed && generation == expectedGeneration && snapshot == candidate;
    }

    private void deliver(final Snapshot candidate, final long expectedGeneration) {
        if (candidate == null) return;
        final dev.turboism.core.event.RuntimeEventBroker broker;
        synchronized (lock) {
            if (!isCurrentSnapshotLocked(candidate, expectedGeneration)) return;
            broker = eventBroker;
        }
        broker.publishRuntimeSync(new SnapshotEvent(this, candidate, expectedGeneration));
    }

    private void report(final String code) {
        FatalErrors.reportSafely(diagnostic, code);
    }

    private static boolean dependenciesSatisfied(
            final CatalogRelease release, final Map<String, PluginVersion> availableVersions) {
        return PluginReleaseCompatibility.evaluateDependencies(release, availableVersions)
                .compatible();
    }

    private static Path createPrivateTempFile(final String suffix) throws IOException {
        try {
            return Files.createTempFile(
                    "turboism-plugin-update-",
                    suffix,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException ignored) {
            return Files.createTempFile("turboism-plugin-update-", suffix);
        }
    }

    private static Optional<String> normalizeCubismVersion(final Optional<String> raw) {
        if (raw == null || raw.isEmpty()) return Optional.empty();
        final String trimmed = raw.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    private static Duration requireNonNegative(final Duration duration, final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) throw new IllegalArgumentException(name + " must not be negative");
        return duration;
    }

    private static Duration requirePositive(final Duration duration, final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private enum StageAttempt {
        STAGED,
        HOT_APPLIED,
        GATE_LOCKED,
        FAILED
    }

    private enum DownloadStatus {
        READY,
        FALLBACK_RELEASE,
        FAILED,
        CANCELLED
    }

    private record DownloadedCandidate(
            PlannedUpdate update, DownloadStatus status, Path tempFile, String diagnosticCode) {
        static DownloadedCandidate ready(final PlannedUpdate update, final Path tempFile) {
            return new DownloadedCandidate(update, DownloadStatus.READY, tempFile, null);
        }

        static DownloadedCandidate fallback(final PlannedUpdate update, final String diagnosticCode) {
            return new DownloadedCandidate(update, DownloadStatus.FALLBACK_RELEASE, null, diagnosticCode);
        }

        static DownloadedCandidate failed(final PlannedUpdate update, final String diagnosticCode) {
            return new DownloadedCandidate(update, DownloadStatus.FAILED, null, diagnosticCode);
        }

        static DownloadedCandidate cancelled(final PlannedUpdate update) {
            return new DownloadedCandidate(update, DownloadStatus.CANCELLED, null, null);
        }
    }

    enum JarCheckResult {
        VALID,
        CUBISM_SIDECAR_INCOMPATIBLE,
        INVALID
    }

    record ZipInspectionResult(JarCheckResult check, PythonPluginZipInstaller.ValidatedPythonZip validated) {}

    private record InstalledState(
            Map<String, PluginVersion> effectiveVersions,
            Set<String> pendingUninstallIds,
            Map<String, String> alreadyStagedUpdates,
            Map<String, InstalledPluginResolver.ResolvedInstallation> installations) {
        InstalledPluginResolver.ResolvedInstallation installation(final String pluginId) {
            return installations.getOrDefault(pluginId, InstalledPluginResolver.ResolvedInstallation.EMPTY);
        }
    }

    private record Outcome(Kind kind, Map<String, String> stagedUpdates, String code) {
        enum Kind {
            STAGED,
            UP_TO_DATE,
            UNAVAILABLE,
            CANCELLED
        }

        static Outcome staged(final Map<String, String> updates) {
            return new Outcome(Kind.STAGED, Map.copyOf(updates), "PLUGIN_UPDATES_STAGED");
        }

        static Outcome upToDate(final Map<String, String> existingStaged) {
            return new Outcome(Kind.UP_TO_DATE, Map.copyOf(existingStaged), "PLUGIN_UPDATES_UP_TO_DATE");
        }

        static Outcome unavailable(final String code) {
            return new Outcome(Kind.UNAVAILABLE, Map.of(), code);
        }

        static Outcome cancelled() {
            return new Outcome(Kind.CANCELLED, Map.of(), "PLUGIN_UPDATES_CANCELLED");
        }
    }

    private static final class PluginUpdaterThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(final Runnable runnable) {
            return RuntimeThreads.daemonThreadsWithFixedName("turboism-plugin-auto-updater")
                    .newThread(runnable);
        }
    }
}
