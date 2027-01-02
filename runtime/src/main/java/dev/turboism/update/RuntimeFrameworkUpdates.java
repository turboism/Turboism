package dev.turboism.update;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.update.apply.FrameworkRuntimeArtifact;
import dev.turboism.update.state.FrameworkUpdatePaths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Asynchronous product-to-UI adapter. Receipt loading and all admission IO stay off the caller's thread. */
public final class RuntimeFrameworkUpdates implements CoreFrameworkUpdates, AutoCloseable {
    @FunctionalInterface
    interface PreparedDownload {
        CompletableFuture<FrameworkUpdateCoordinator.Status> start();
    }

    @FunctionalInterface
    interface Admission {
        PreparedDownload prepare(String version) throws Exception;
    }

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.framework-updates";

    private record SnapshotEvent(RuntimeFrameworkUpdates source, Snapshot snapshot) implements EventBus.TurboismEvent {}

    private record ListenerBinding(long id, Consumer<Snapshot> listener, Registration registration) {}

    private final FrameworkUpdateCoordinator coordinator;
    private final Executor io;
    private final Admission admission;
    private final Runnable unsubscribe;
    private final Object gate = new Object();
    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextListenerId;
    private volatile Snapshot state = new Snapshot(Phase.IDLE, "", 0, 0, "");
    private CompletableFuture<Snapshot> pending;
    private long generation;
    private boolean closed;
    private java.util.function.BooleanSupplier capability = () -> true;
    private Registration discoverySubscription = () -> {};
    private Runnable ownedShutdown = () -> {};
    private volatile Consumer<String> diagnosticSink = ignored -> {};

    /**
     * Creates a new {@code RuntimeFrameworkUpdates} instance.
     *
     * @param discovery the discovery
     * @param receipt the receipt
     * @param downloader the downloader
     * @param coordinator the coordinator
     * @param io the io
     */
    public RuntimeFrameworkUpdates(
            final RuntimeUpdateService discovery,
            final FrameworkInstallationReceiptLoader receipt,
            final FrameworkUpdateDownloader downloader,
            final FrameworkUpdateCoordinator coordinator,
            final Executor io) {
        this(coordinator, io, version -> {
            final var request = discovery.incrementalRequest(receipt, version);
            return () -> request.downloadWith(coordinator, downloader);
        });
        capability = () -> !discovery.installableVersions().isEmpty();
        final AtomicReference<String> observedChannel = new AtomicReference<>(discovery.updateChannel());
        discoverySubscription = discovery.subscribe(s -> {
            final String activeChannel = discovery.updateChannel();
            if (!activeChannel.equals(observedChannel.getAndSet(activeChannel))) {
                final var current = coordinator.status().state();
                if (current == FrameworkUpdateCoordinator.State.STAGED
                        || current == FrameworkUpdateCoordinator.State.FAILED
                        || current == FrameworkUpdateCoordinator.State.CANCELLED) {
                    coordinator.reset();
                    return;
                }
            }
            publish(state);
        });
    }

    RuntimeFrameworkUpdates(
            final FrameworkUpdateCoordinator coordinator, final Executor io, final Admission admission) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.io = Objects.requireNonNull(io, "io");
        this.admission = Objects.requireNonNull(admission, "admission");
        unsubscribe = coordinator.subscribe(s -> publish(convert(s)));
    }

    @Override
    public Snapshot snapshot() {
        final Snapshot current = state;
        return current.phase() == Phase.IDLE && !capability.getAsBoolean()
                ? new Snapshot(Phase.UNAVAILABLE, "", 0, 0, "")
                : current;
    }

    private static final String DISABLED_IN_BUILD_REASON = "Framework self-update is disabled in this build";
    private static final String DIAGNOSTIC_PREFIX = "FRAMEWORK_INSTALL_UNAVAILABLE: ";
    private static final String FAILURE_DIAGNOSTIC_PREFIX = "FRAMEWORK_UPDATE_FAILED: ";
    private static final String RESOURCES_DIRECTORY = "resources";
    private static final String STAGES_DIRECTORY = "stages";
    private static final String EPHEMERAL_DIRECTORY = "ephemeral";
    private static final String TEMP_AREA_DIRECTORY = "turboism-self-update";
    private static final String TEMP_EPHEMERAL_DIRECTORY = "turboism-self-update-ephemeral";
    private static final String EPHEMERAL_RUN_PREFIX = "run-";
    private static final String TEMP_DIR_PROPERTY = "java.io.tmpdir";
    private static final int DOWNLOAD_IO_WORKERS = 4;
    private static final int DOWNLOAD_IO_QUEUE_CAPACITY = 64;

    /**
     * Production startup seam: absence of release activation or dedicated keys leaves installation unavailable.
     *
     * @param home the home
     * @param discovery the discovery
     * @param diagnostic the diagnostic
     * @return the created configured
     */
    public static CoreFrameworkUpdates createConfigured(
            final java.nio.file.Path home, final RuntimeUpdateService discovery, final Consumer<String> diagnostic) {
        java.util.concurrent.ExecutorService worker = null;
        java.util.concurrent.ExecutorService downloadIo = null;
        java.util.concurrent.ScheduledExecutorService timer = null;
        try {
            final var policy = FrameworkUpdateClientPolicy.bundled();
            if (!policy.enabled()) return CoreFrameworkUpdates.unavailable(DISABLED_IN_BUILD_REASON);
            final var keys = FrameworkUpdateTrust.bundled().activeKeys();
            if (keys.isEmpty()) throw new java.io.IOException("Framework signing authority is not provisioned");
            final var info = dev.turboism.core.FrameworkBuildInfo.current();
            final java.nio.file.Path root = home.toAbsolutePath().normalize();
            final java.nio.file.Path agent = FrameworkRuntimeArtifact.resolve();
            final boolean standardCi = !info.dirty()
                    && info.buildKind().equals("ci")
                    && info.buildNumber().isPresent();
            final boolean standardLocal = info.isLocalBuild()
                    && info.buildNumber().isEmpty()
                    && info.channel() != dev.turboism.core.FrameworkBuildInfo.Channel.UNKNOWN;
            if (!root.resolve("turboism-agent.jar").equals(agent) || (!standardCi && !standardLocal)) {
                throw new java.io.IOException("Numbered source-bound standard installation required");
            }
            final java.nio.file.Path area = prepareSelfUpdateArea(root);
            sweepStaleEphemeralCaches(area);
            worker = RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-framework-update"));
            downloadIo = RuntimeThreads.fixedLane(
                    DOWNLOAD_IO_WORKERS,
                    DOWNLOAD_IO_QUEUE_CAPACITY,
                    RuntimeThreads.daemonThreads("turboism-framework-update-io"));
            timer = RuntimeThreads.serialTimer(
                    RuntimeThreads.daemonThreadsWithFixedName("turboism-framework-update-timeout"));
            final var verifier = new UpdateManifestVerifier(keys);
            final var downloader = FrameworkUpdateDownloader.withEphemeralFallback(
                    area.resolve(RESOURCES_DIRECTORY),
                    policy.source(),
                    verifier,
                    downloadIo,
                    timer,
                    installation -> ephemeralFallbackCandidates(area, installation));
            final var coordinator = new FrameworkUpdateCoordinator(
                    root,
                    area.resolve(STAGES_DIRECTORY),
                    FrameworkUpdateHealth.workDirectory(root),
                    agent,
                    FrameworkUpdatePaths.launcher(),
                    worker,
                    null,
                    () -> ProcessHandle.current().pid());
            final var result = new RuntimeFrameworkUpdates(
                    discovery, new FrameworkInstallationReceiptLoader(root, verifier), downloader, coordinator, worker);
            if (diagnostic != null) {
                result.diagnosticSink = diagnostic;
            }
            final var ownedWorker = worker;
            final var ownedDownloadIo = downloadIo;
            final var ownedTimer = timer;
            result.ownedShutdown = () -> {
                ownedWorker.shutdownNow();
                ownedDownloadIo.shutdownNow();
                ownedTimer.shutdownNow();
                downloader.cleanupEphemeralCaches();
            };
            return result;
        } catch (Exception unavailable) {
            if (worker != null) worker.shutdownNow();
            if (downloadIo != null) downloadIo.shutdownNow();
            if (timer != null) timer.shutdownNow();
            final String reason = describeFailure(unavailable);
            diagnostic.accept(DIAGNOSTIC_PREFIX + unavailable.getClass().getSimpleName() + ": " + reason);
            return CoreFrameworkUpdates.unavailable(reason);
        }
    }

    @Override
    public CompletableFuture<Snapshot> download() {
        return download("");
    }

    @Override
    public CompletableFuture<Snapshot> download(final String version) {
        final String requested = version == null ? "" : version.strip();
        final long token;
        final CompletableFuture<Snapshot> result;
        synchronized (gate) {
            if (closed
                    || state.phase() == Phase.APPLY_PENDING
                    || state.phase() == Phase.STAGED
                    || !capability.getAsBoolean()) {
                return CompletableFuture.completedFuture(snapshot());
            }
            if (pending != null && !pending.isDone()) return pending;
            token = ++generation;
            result = new CompletableFuture<>();
            pending = result;
            publish(new Snapshot(Phase.DOWNLOADING, "", 0, 0, ""));
        }
        try {
            io.execute(() -> {
                try {
                    // May hash the complete installed payload. Never hold gate while doing that IO.
                    final PreparedDownload prepared = admission.prepare(requested);
                    final CompletableFuture<FrameworkUpdateCoordinator.Status> transfer;
                    synchronized (gate) {
                        if (closed || token != generation) {
                            result.complete(state);
                            return;
                        }
                        transfer = prepared.start();
                    }
                    transfer.whenComplete((status, failure) -> finish(token, result, failure));
                } catch (Exception failure) {
                    finish(token, result, failure);
                }
            });
        } catch (RuntimeException rejected) {
            finish(token, result, rejected);
        }
        return result;
    }

    @Override
    public void reset() {
        final CompletableFuture<Snapshot> abandoned;
        synchronized (gate) {
            if (closed || state.phase() == Phase.APPLY_PENDING) return;
            ++generation;
            abandoned = pending;
            pending = null;
            if (state.phase() == Phase.DOWNLOADING) coordinator.cancel();
            coordinator.reset();
            publish(new Snapshot(Phase.IDLE, "", 0, 0, ""));
        }
        if (abandoned != null && !abandoned.isDone()) abandoned.complete(state);
    }

    private void finish(final long token, final CompletableFuture<Snapshot> result, final Throwable failure) {
        synchronized (gate) {
            if (!closed && token == generation && failure != null) {
                publish(new Snapshot(Phase.FAILED, state.version(), 0, 0, describeFailure(failure)));
            }
            result.complete(state);
        }
    }

    private static String describeFailure(final Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof java.util.concurrent.CompletionException
                        || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        final String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    /**
     * Attaches the session event broker used to dispatch framework update snapshots and coordinator
     * status transitions. Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        coordinator.attachEventBroker(target);
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (gate) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (ListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.id(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    @Override
    public void cancel() {
        final Snapshot cancelled;
        final CompletableFuture<Snapshot> pendingToComplete;
        synchronized (gate) {
            if (closed || state.phase() != Phase.DOWNLOADING) return;
            ++generation;
            cancelled = new Snapshot(Phase.CANCELLED, state.version(), 0, 0, "");
            pendingToComplete = pending;
        }
        coordinator.cancel();
        publish(cancelled);
        if (pendingToComplete != null) pendingToComplete.complete(state);
    }

    @Override
    public CompletableFuture<Snapshot> installOnExit() {
        synchronized (gate) {
            if (closed || state.phase() != Phase.STAGED) return CompletableFuture.completedFuture(state);
        }
        return coordinator.applyOnExit().thenApply(RuntimeFrameworkUpdates::convert);
    }

    @Override
    public Registration subscribe(final Consumer<Snapshot> listener) {
        final Consumer<Snapshot> target = Objects.requireNonNull(listener, "listener");
        final long id;
        synchronized (gate) {
            if (closed) {
                id = -1L;
            } else {
                id = ++nextListenerId;
                listenerBindings.add(bindListenerLocked(id, target));
            }
        }
        target.accept(snapshot());
        if (id < 0L) {
            return () -> {};
        }
        return () -> removeListener(id);
    }

    private ListenerBinding bindListenerLocked(final long id, final Consumer<Snapshot> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, SnapshotEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == this) {
                        listener.accept(event.snapshot());
                    }
                });
        return new ListenerBinding(id, listener, registration);
    }

    private void removeListener(final long id) {
        Registration toClose = null;
        synchronized (gate) {
            for (int i = 0; i < listenerBindings.size(); i++) {
                if (listenerBindings.get(i).id() == id) {
                    toClose = listenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private void publish(final Snapshot next) {
        final Snapshot previous = state;
        state = next;
        if (next.phase() == Phase.FAILED
                && (previous.phase() != Phase.FAILED || !next.detail().equals(previous.detail()))) {
            emitFailureDiagnostic(next);
        }
        final RuntimeEventBroker broker;
        synchronized (gate) {
            broker = eventBroker;
        }
        broker.publishRuntimeSync(new SnapshotEvent(this, snapshot()));
    }

    private void emitFailureDiagnostic(final Snapshot failed) {
        try {
            final String version = failed.version().isBlank() ? "unknown" : failed.version();
            final String detail = failed.detail().isBlank() ? "unknown" : failed.detail();
            diagnosticSink.accept(FAILURE_DIAGNOSTIC_PREFIX + "version=" + version + " reason=" + detail);
        } catch (RuntimeException ignored) {
            // Diagnostics must never interrupt state publication.
        }
    }

    private static Snapshot convert(final FrameworkUpdateCoordinator.Status status) {
        return new Snapshot(
                Phase.valueOf(status.state().name()),
                status.version(),
                status.bytesVerified(),
                status.bytesTotal(),
                status.bytesDownloaded(),
                status.bytesToDownload(),
                status.message().orElse(""));
    }

    @Override
    public void close() {
        cancel();
        final List<Registration> toClose = new ArrayList<>();
        synchronized (gate) {
            closed = true;
            ++generation;
            for (ListenerBinding binding : listenerBindings) {
                toClose.add(binding.registration());
            }
            listenerBindings.clear();
        }
        unsubscribe.run();
        discoverySubscription.close();
        try {
            coordinator.close();
        } finally {
            ownedShutdown.run();
        }
        for (Registration registration : toClose) {
            registration.close();
        }
    }

    /** Prepares the preferred self-update area, falling back to system temp if the home cache is unwritable. */
    private static java.nio.file.Path prepareSelfUpdateArea(final java.nio.file.Path installationRoot)
            throws java.io.IOException {
        final java.nio.file.Path preferred = FrameworkUpdatePaths.selfUpdateArea();
        if (preferred.startsWith(installationRoot) || installationRoot.startsWith(preferred)) {
            throw new java.io.IOException("Update cache must be outside the installation");
        }
        try {
            java.nio.file.Files.createDirectories(preferred);
            return preferred;
        } catch (java.io.IOException primaryFailure) {
            final java.nio.file.Path fallback = resolveTempDirectory().resolve(TEMP_AREA_DIRECTORY);
            if (fallback.startsWith(installationRoot) || installationRoot.startsWith(fallback)) {
                throw primaryFailure;
            }
            try {
                java.nio.file.Files.createDirectories(fallback);
                return fallback;
            } catch (java.io.IOException fallbackFailure) {
                primaryFailure.addSuppressed(fallbackFailure);
                throw primaryFailure;
            }
        }
    }

    /** Returns ordered ephemeral cache root candidates when the persistent resource cache is unavailable. */
    private static java.util.List<java.nio.file.Path> ephemeralFallbackCandidates(
            final java.nio.file.Path area, final java.nio.file.Path installationRoot) {
        final String runName = EPHEMERAL_RUN_PREFIX + java.util.UUID.randomUUID();
        final java.util.List<java.nio.file.Path> candidates = new java.util.ArrayList<>(2);
        addRealCandidate(candidates, area, EPHEMERAL_DIRECTORY, runName, installationRoot);
        final String tempDir = System.getProperty(TEMP_DIR_PROPERTY);
        if (tempDir != null && !tempDir.isBlank()) {
            addRealCandidate(
                    candidates, java.nio.file.Path.of(tempDir), TEMP_EPHEMERAL_DIRECTORY, runName, installationRoot);
        }
        return java.util.List.copyOf(candidates);
    }

    private static void addRealCandidate(
            final java.util.List<java.nio.file.Path> candidates,
            final java.nio.file.Path base,
            final String bucket,
            final String runName,
            final java.nio.file.Path installationRoot) {
        try {
            final java.nio.file.Path normalized = base.toAbsolutePath().normalize();
            final java.nio.file.Path resolvedBase =
                    java.nio.file.Files.exists(normalized) ? normalized.toRealPath() : normalized;
            final java.nio.file.Path candidate = resolvedBase
                    .resolve(bucket)
                    .resolve(runName)
                    .toAbsolutePath()
                    .normalize();
            if (!candidate.startsWith(installationRoot)
                    && !installationRoot.startsWith(candidate)
                    && !candidates.contains(candidate)) {
                candidates.add(candidate);
            }
        } catch (java.io.IOException ignored) {
            // Skip unreachable candidate bases so later candidates can still succeed.
        }
    }

    private static java.nio.file.Path resolveTempDirectory() throws java.io.IOException {
        final String tempDir = System.getProperty(TEMP_DIR_PROPERTY);
        if (tempDir == null || tempDir.isBlank()) {
            throw new java.io.IOException("System temporary directory is unavailable");
        }
        final java.nio.file.Path base =
                java.nio.file.Path.of(tempDir).toAbsolutePath().normalize();
        return java.nio.file.Files.exists(base) ? base.toRealPath() : base;
    }

    private static void sweepStaleEphemeralCaches(final java.nio.file.Path area) {
        FrameworkUpdateCache.deleteTreeQuietly(area.resolve(EPHEMERAL_DIRECTORY));
    }
}
