package dev.turboism.update;

import com.fasterxml.jackson.databind.node.ArrayNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;

/**
 * Download session: authenticates documents before planning or streaming framework resources.
 * Staged observations always require fresh recovery before future apply.
 * Caller owns executor/scheduler lifecycle; this class creates no threads or global pools.
 */
public final class FrameworkUpdateDownloader {
    /**
     * Progress phase reported while a staged download advances.
     *
     * <p>{@code RECEIVING} streams bytes, {@code RETRYING} is a bounded retry of a failed request,
     * {@code VERIFIED} confirms a resource against the manifest hash, and {@code TASK} reports staged-task
     * durability. {@code RESTARTING} means the server refused a resumable continuation (status, range or
     * ETag mismatch), so the resource is discarded and downloaded again from byte zero within the restart
     * budget.</p>
     */
    public enum Phase {
        /** Receiving. */
        RECEIVING,
        /** Restarting. */
        RESTARTING,
        /** Verified. */
        VERIFIED,
        /** Retrying. */
        RETRYING,
        /** Task. */
        TASK
    }

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int REQUEST_DEADLINE_SECONDS = 30;
    private static final int MAX_CONCURRENT_TRANSFERS = 4;
    private static final int STREAM_BUFFER_BYTES = 32768;
    private static final int MAX_TRANSIENT_RETRIES = 2;
    private static final int MAX_FETCH_ATTEMPTS = 4;
    private static final int MAX_RESOURCE_RESTARTS = 1;
    private static final long BASE_RETRY_BACKOFF_MILLIS = 100L;
    private static final long MAX_RETRY_DELAY_MILLIS = 2000L;
    private static final long RETRY_WAIT_GRACE_MILLIS = 250L;
    private static final long MILLIS_PER_SECOND = 1000L;
    private static final int MAX_ETAG_LENGTH = 512;
    private static final long MAX_SESSION_EXPANDED_BYTES = 1024L * 1024 * 1024;
    private static final Duration DEFAULT_SESSION_DEADLINE = Duration.ofMinutes(10);
    private static final long PROGRESS_EMIT_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final long PROGRESS_EMIT_MIN_DELTA_BYTES = 262_144L;
    private static final Pattern STRONG_ETAG_PATTERN = Pattern.compile("\"[\\x21\\x23-\\x7E]*\"");
    private static final String JAR_SUFFIX = ".jar";
    private static final String OBJECT_KIND = "object";
    private static final int HTTP_OK = 200;
    private static final int HTTP_PARTIAL_CONTENT = 206;
    private static final int HTTP_REQUEST_TIMEOUT = 408;
    private static final int HTTP_RANGE_NOT_SATISFIABLE = 416;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;
    private static final int HTTP_BAD_GATEWAY = 502;
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;
    private static final int HTTP_GATEWAY_TIMEOUT = 504;
    private static final Set<Integer> TRANSIENT_HTTP_STATUSES = Set.of(
            HTTP_REQUEST_TIMEOUT,
            HTTP_TOO_MANY_REQUESTS,
            HTTP_INTERNAL_SERVER_ERROR,
            HTTP_BAD_GATEWAY,
            HTTP_SERVICE_UNAVAILABLE,
            HTTP_GATEWAY_TIMEOUT);

    /**
     * Per-resource extent plus verified target bytes and network delta progress; totals are zero until plan validation.
     *
     * @param phase the phase
     * @param sha256 the sha256
     * @param received the received
     * @param total the total
     * @param verified the verified
     * @param taskVerified the task verified
     * @param taskTotal the task total
     * @param downloadReceived the download received
     * @param downloadTotal the download total
     */
    public record Progress(
            Phase phase,
            String sha256,
            long received,
            long total,
            long verified,
            long taskVerified,
            long taskTotal,
            long downloadReceived,
            long downloadTotal) {}

    /**
     * A verified staging observation, never installation or future apply authority.
     *
     * @param id the id
     * @param directoryDurabilityConfirmed whether directory durability confirmed is enabled
     */
    public record StagedTask(String id, boolean directoryDurabilityConfirmed) {}

    /**
     * Verified, staged download result. Holding one is evidence about staged bytes only; it carries no
     * installation or future-apply authority, and the helper revalidates everything before applying.
     *
     * @param manifest on-disk copy of the authenticated manifest
     * @param envelope on-disk copy of the signature envelope that authenticated it
     * @param plan delta plan computed against the installed files
     * @param objects manifest entry hash to the verified staged object that holds its bytes
     * @param staged staged-task observation when the caller asked for one
     * @param downloadedBytes total network bytes planned and transferred for this download
     */
    public record Downloaded(
            Path manifest,
            Path envelope,
            FrameworkDeltaPlanner.Plan plan,
            Map<String, Path> objects,
            Optional<StagedTask> staged,
            long downloadedBytes) {
        /**
         * Creates a new {@code Downloaded} instance.
         *
         * @param manifest the manifest
         * @param envelope the envelope
         * @param plan the plan
         * @param objects the objects
         * @param staged the staged
         */
        public Downloaded(
                final Path manifest,
                final Path envelope,
                final FrameworkDeltaPlanner.Plan plan,
                final Map<String, Path> objects,
                final Optional<StagedTask> staged) {
            this(manifest, envelope, plan, objects, staged, plan.bytesToDownload());
        }

        /**
         * Creates a new {@code Downloaded} instance.
         *
         * @param manifest the manifest
         * @param envelope the envelope
         * @param plan the plan
         * @param objects the objects
         * @param staged the staged
         * @param downloadedBytes the downloaded bytes
         */
        public Downloaded {
            objects = Map.copyOf(objects);
        }
    }

    @FunctionalInterface
    interface EphemeralCacheSupplier {
        /** Returns candidate ephemeral cache roots outside {@code installation} in priority order. */
        List<Path> candidates(Path installation) throws IOException;
    }

    private final Path cacheRoot;
    private final FrameworkUpdateSource source;
    private final UpdateManifestVerifier verifier;
    private final ExecutorService io;
    private final int transferConcurrency;
    private final ScheduledExecutorService timer;
    private final Duration deadline;
    private final long quota;
    private final FrameworkUpdateCache.Faults faults;
    private final EphemeralCacheSupplier fallbackCaches;
    private final java.util.concurrent.CopyOnWriteArrayList<Path> ephemeralRoots =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Creates a new {@code FrameworkUpdateDownloader} instance.
     *
     * @param cacheRoot the cache root
     * @param source the source
     * @param verifier the verifier
     * @param io the io
     * @param timer the timer
     */
    public FrameworkUpdateDownloader(
            final Path cacheRoot,
            final FrameworkUpdateSource source,
            final UpdateManifestVerifier verifier,
            final ExecutorService io,
            final ScheduledExecutorService timer) {
        this(cacheRoot, source, verifier, io, timer, DEFAULT_SESSION_DEADLINE);
    }

    static FrameworkUpdateDownloader withEphemeralFallback(
            final Path cacheRoot,
            final FrameworkUpdateSource source,
            final UpdateManifestVerifier verifier,
            final ExecutorService io,
            final ScheduledExecutorService timer,
            final EphemeralCacheSupplier fallbackCaches) {
        return new FrameworkUpdateDownloader(
                cacheRoot,
                source,
                verifier,
                io,
                timer,
                DEFAULT_SESSION_DEADLINE,
                FrameworkUpdateCache.DEFAULT_QUOTA,
                ignored -> {},
                Objects.requireNonNull(fallbackCaches, "fallbackCaches"));
    }

    FrameworkUpdateDownloader(
            final Path cacheRoot,
            final FrameworkUpdateSource source,
            final UpdateManifestVerifier verifier,
            final ExecutorService io,
            final ScheduledExecutorService timer,
            final Duration deadline) {
        this(cacheRoot, source, verifier, io, timer, deadline, FrameworkUpdateCache.DEFAULT_QUOTA, ignored -> {});
    }

    FrameworkUpdateDownloader(
            final Path cacheRoot,
            final FrameworkUpdateSource source,
            final UpdateManifestVerifier verifier,
            final ExecutorService io,
            final ScheduledExecutorService timer,
            final Duration deadline,
            final long quota,
            final FrameworkUpdateCache.Faults faults) {
        this(cacheRoot, source, verifier, io, timer, deadline, quota, faults, null);
    }

    private FrameworkUpdateDownloader(
            final Path cacheRoot,
            final FrameworkUpdateSource source,
            final UpdateManifestVerifier verifier,
            final ExecutorService io,
            final ScheduledExecutorService timer,
            final Duration deadline,
            final long quota,
            final FrameworkUpdateCache.Faults faults,
            final EphemeralCacheSupplier fallbackCaches) {
        this.quota = quota;
        this.faults = Objects.requireNonNull(faults, "faults");
        this.cacheRoot = cacheRoot.toAbsolutePath().normalize();
        this.source = Objects.requireNonNull(source, "source");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.io = Objects.requireNonNull(io, "io");
        this.transferConcurrency = transferConcurrency(io);
        this.timer = Objects.requireNonNull(timer, "timer");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.fallbackCaches = fallbackCaches;
        if (deadline.isZero() || deadline.isNegative() || deadline.compareTo(DEFAULT_SESSION_DEADLINE) > 0) {
            throw new IllegalArgumentException("Invalid session deadline");
        }
    }

    /** Deletes ephemeral fallback cache directories created during this downloader's lifetime. */
    void cleanupEphemeralCaches() {
        for (final Path root : List.copyOf(ephemeralRoots)) {
            ephemeralRoots.remove(root);
            FrameworkUpdateCache.deleteTreeQuietly(root);
        }
    }

    /** Context installation hashes must originate in authenticated installation evidence, never a scan. */
    CompletableFuture<Downloaded> download(
            final UpdateDiscovery.Candidate candidate,
            final UpdateVerificationContext context,
            final Path installationRoot,
            final Consumer<Progress> progress) {
        return operation(candidate, context, installationRoot, progress, false, false, null);
    }

    /** Downloads and atomically publishes an untrusted STAGED record after complete revalidation. */
    CompletableFuture<Downloaded> stage(
            final UpdateDiscovery.Candidate candidate,
            final UpdateVerificationContext context,
            final Path installationRoot,
            final Consumer<Progress> progress) {
        return operation(candidate, context, installationRoot, progress, true, false, null);
    }

    /** Cache-only recovery; fresh caller authority is mandatory, and missing resources never trigger network IO. */
    CompletableFuture<Downloaded> recover(
            final String taskId,
            final UpdateDiscovery.Candidate candidate,
            final UpdateVerificationContext context,
            final Path installationRoot,
            final Consumer<Progress> progress) {
        return operation(candidate, context, installationRoot, progress, true, true, taskId);
    }

    /**
     * Explicitly releases a task's pins. Does not delete resources still referenced by other tasks.
     *
     * @param taskId the task id
     * @return the discard
     */
    public CompletableFuture<Void> discard(final String taskId) {
        return CompletableFuture.runAsync(
                () -> {
                    try (FrameworkUpdateCache cache = new FrameworkUpdateCache(cacheRoot, quota, faults)) {
                        FrameworkUpdateTaskStore.discard(cache, taskId);
                    } catch (IOException failure) {
                        throw new java.io.UncheckedIOException(failure);
                    }
                },
                io);
    }

    private CompletableFuture<Downloaded> operation(
            final UpdateDiscovery.Candidate candidate,
            final UpdateVerificationContext context,
            final Path installationRoot,
            final Consumer<Progress> progress,
            final boolean persist,
            final boolean recovery,
            final String taskId) {
        final UpdateIncrementalDiscovery capability = candidate.incremental().orElseThrow();
        if (!capability.version().equals(context.expectedVersion())
                || !capability.channel().equals(context.expectedChannel())
                || capability.buildNumber() != context.expectedBuildNumber()
                || !capability.sourceRevision().equals(context.expectedSourceRevision())) {
            throw new IllegalArgumentException("Candidate/context identity mismatch");
        }
        final Path installation = installationRoot.toAbsolutePath().normalize();
        if (cacheRoot.startsWith(installation) || installation.startsWith(cacheRoot)) {
            throw new IllegalArgumentException("Resource cache must be separate from installation");
        }
        final FrameworkUpdateTaskStore task =
                persist ? new FrameworkUpdateTaskStore(capability, context, installation) : null;
        if (recovery && !task.id.equals(taskId)) throw new IllegalArgumentException("Task authority/binding changed");
        return new Operation(
                        capability, context, installation, Objects.requireNonNull(progress, "progress"), task, recovery)
                .start();
    }

    private final class Operation {
        private final UpdateIncrementalDiscovery capability;
        private final UpdateVerificationContext context;
        private final Path installation;
        private final Consumer<Progress> progress;
        private final Object control = new Object();
        private final Object progressLock = new Object();
        private final Semaphore helperSlots = new Semaphore(Math.max(0, transferConcurrency - 1));
        private final Result result = new Result();
        private volatile boolean cancelled;
        private volatile boolean committing;
        private volatile boolean published;
        private boolean durable;
        private Downloaded completed;
        private final FrameworkUpdateTaskStore task;
        private final boolean recovery;
        private final Set<String> verifiedObjects = new HashSet<>();
        private final Map<String, Long> nonReuseBytesByHash = new HashMap<>();
        private final Map<String, Long> plannedDownloadBytes = new LinkedHashMap<>();
        private final Set<String> completedDownloads = new HashSet<>();
        private final Map<String, Long> activeDownloadReceivedByHash = new HashMap<>();
        private final Map<String, Long> lastEmittedReceivingBytesByHash = new HashMap<>();
        private final Map<String, Long> lastEmittedReceivingNanosByHash = new HashMap<>();
        private FrameworkDeltaPlanner.Plan targetPlan;
        private long taskTotal;
        private long reusedBytes;
        private long verifiedNonReuseBytes;
        private long completedDownloadBytes;
        private long totalDownloadBytes;
        private long maxEmittedDownloadReceived;
        private int unresolvedDeltas;
        private Future<?> worker;
        private ScheduledFuture<?> timeout;
        private final Set<Future<?>> childWorkers = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<ActiveTransfer> activeTransfers = Collections.newSetFromMap(new IdentityHashMap<>());

        private Operation(
                final UpdateIncrementalDiscovery capability,
                final UpdateVerificationContext context,
                final Path installation,
                final Consumer<Progress> progress,
                final FrameworkUpdateTaskStore task,
                final boolean recovery) {
            this.task = task;
            this.recovery = recovery;
            this.capability = capability;
            this.context = context;
            this.installation = installation;
            this.progress = progress;
        }

        private CompletableFuture<Downloaded> start() {
            synchronized (control) {
                try {
                    // ast-grep-ignore: no-self-rescheduling-timer (single-shot download session deadline timeout)
                    timeout = timer.schedule(() -> stop(true), deadline.toNanos(), TimeUnit.NANOSECONDS);
                    worker = io.submit(this::run);
                } catch (RuntimeException failure) {
                    if (timeout != null) timeout.cancel(false);
                    result.completeExceptionally(failure);
                }
            }
            return result;
        }

        private void run() {
            try {
                if (SwingUtilities.isEventDispatchThread()) throw new IOException("Download IO cannot run on EDT");
                active();
                context.revalidate();
                FrameworkUpdateCache.installationAncestors(installation);
                final Downloaded downloaded = runWithOptionalFallback();
                synchronized (control) {
                    active();
                    result.complete(downloaded);
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (published) result.complete(stagedResult());
                else if (!result.isDone()) result.completeExceptionally(failure);
            } finally {
                if (timeout != null) timeout.cancel(false);
                closeAllTransfers();
            }
        }

        private Downloaded runWithOptionalFallback()
                throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
            boolean primaryOpened = false;
            try {
                FrameworkUpdateCache.pruneEmptyManagedRoot(cacheRoot);
                try (FrameworkUpdateCache cache = new FrameworkUpdateCache(cacheRoot, quota, faults)) {
                    primaryOpened = true;
                    return executeInCache(cache, task != null);
                }
            } catch (IOException primaryFailure) {
                if (!shouldFallback(primaryFailure, primaryOpened)) {
                    throw primaryFailure;
                }
                return runOnEphemeralFallback(primaryFailure);
            }
        }

        private boolean shouldFallback(final IOException failure, final boolean primaryOpened) {
            if (fallbackCaches == null || recovery || cancelled || published) {
                return false;
            }
            if (FrameworkUpdateCache.isActiveWriterFailure(failure)) {
                return false;
            }
            return !primaryOpened || FrameworkUpdateCache.isCacheUnavailableFailure(failure);
        }

        private Downloaded runOnEphemeralFallback(final IOException primaryFailure)
                throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
            final List<Path> candidates;
            try {
                candidates = fallbackCaches.candidates(installation);
            } catch (IOException supplierFailure) {
                primaryFailure.addSuppressed(supplierFailure);
                throw primaryFailure;
            }
            for (final Path rawCandidate : candidates) {
                active();
                if (rawCandidate == null) {
                    continue;
                }
                final Path candidate = rawCandidate.toAbsolutePath().normalize();
                if (candidate.startsWith(installation) || installation.startsWith(candidate)) {
                    continue;
                }
                resetAttemptState();
                try {
                    final Path parent = candidate.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    try (FrameworkUpdateCache cache = new FrameworkUpdateCache(candidate, quota, faults)) {
                        final Downloaded downloaded = executeInCache(cache, false);
                        ephemeralRoots.add(candidate);
                        return downloaded;
                    }
                } catch (IOException fallbackFailure) {
                    FrameworkUpdateCache.deleteTreeQuietly(candidate);
                    if (!FrameworkUpdateCache.isCacheUnavailableFailure(fallbackFailure)) {
                        fallbackFailure.addSuppressed(primaryFailure);
                        throw fallbackFailure;
                    }
                    primaryFailure.addSuppressed(fallbackFailure);
                } catch (InterruptedException
                        | UpdateManifestVerifier.UpdateManifestVerificationException
                        | RuntimeException
                        | Error abort) {
                    FrameworkUpdateCache.deleteTreeQuietly(candidate);
                    throw abort;
                }
            }
            throw primaryFailure;
        }

        private void resetAttemptState() {
            closeAllTransfers();
            synchronized (progressLock) {
                verifiedObjects.clear();
                nonReuseBytesByHash.clear();
                plannedDownloadBytes.clear();
                completedDownloads.clear();
                activeDownloadReceivedByHash.clear();
                lastEmittedReceivingBytesByHash.clear();
                lastEmittedReceivingNanosByHash.clear();
                targetPlan = null;
                taskTotal = 0L;
                reusedBytes = 0L;
                verifiedNonReuseBytes = 0L;
                completedDownloadBytes = 0L;
                totalDownloadBytes = 0L;
                maxEmittedDownloadReceived = 0L;
                unresolvedDeltas = 0;
            }
            completed = null;
            durable = false;
            published = false;
            committing = false;
        }

        private Downloaded executeInCache(final FrameworkUpdateCache cache, final boolean persistTask)
                throws IOException, InterruptedException, UpdateManifestVerifier.UpdateManifestVerificationException {
            cache.pin("document", capability.manifest().sha256());
            cache.pin("document", capability.envelope().sha256());
            if (persistTask) task.begin(cache, recovery);
            validateInstalledEvidence();
            final Path[] documents = fetchDocumentsConcurrently(cache);
            final Path manifest = documents[0];
            final Path envelope = documents[1];
            active();
            final TrustedUpdateManifest trusted = verifier.verify(
                    documentBytes(manifest, capability.manifest().bytes()),
                    documentBytes(envelope, capability.envelope().bytes()),
                    context,
                    Instant.now());
            final Map<String, Long> closure = new java.util.TreeMap<>();
            long total = 0;
            for (final UpdateManifestEntry entry : trusted.entries()) {
                total += entry.bytes();
                final Long old = closure.putIfAbsent(entry.sha256(), entry.bytes());
                if (old != null && old != entry.bytes()) throw new IOException("Conflicting object lengths");
            }
            if (total > MAX_SESSION_EXPANDED_BYTES)
                throw new IOException("Manifest expanded size exceeds session budget");
            final ArrayNode inventory = UpdateFileSupport.JSON.createArrayNode();
            closure.forEach(
                    (hash, bytes) -> inventory.addObject().put("bytes", bytes).put("sha256", hash));
            if (!Sha256.hex(UpdateFileSupport.JSON.writeValueAsBytes(inventory)).equals(capability.objectsSha256())) {
                throw new IOException("Discovery object closure mismatch");
            }
            closure.keySet().forEach(hash -> cache.pin("object", hash));
            if (persistTask) task.references(cache, closure);
            final FrameworkDeltaPlanner.Plan plan = FrameworkDeltaPlanner.plan(installation, trusted);
            final Map<String, Long> needed = new LinkedHashMap<>();
            final Map<String, LocalCopySource> localCopies = new LinkedHashMap<>();
            final Map<String, String> deltaBasePaths = new LinkedHashMap<>();
            synchronized (progressLock) {
                targetPlan = plan;
                taskTotal = total;
                reusedBytes = 0L;
                verifiedNonReuseBytes = 0L;
                completedDownloadBytes = 0L;
                totalDownloadBytes = 0L;
                maxEmittedDownloadReceived = 0L;
                unresolvedDeltas = 0;
                nonReuseBytesByHash.clear();
                activeDownloadReceivedByHash.clear();
                for (final FrameworkDeltaPlanner.Decision decision : plan.decisions()) {
                    final UpdateManifestEntry entry = decision.entry();
                    if (decision.action() == FrameworkDeltaPlanner.Action.REUSE) {
                        reusedBytes += entry.bytes();
                    } else {
                        nonReuseBytesByHash.merge(entry.sha256(), entry.bytes(), Long::sum);
                    }
                    if (decision.action() == FrameworkDeltaPlanner.Action.DOWNLOAD) {
                        needed.put(entry.sha256(), entry.bytes());
                        if (entry.relativePath().endsWith(JAR_SUFFIX)
                                && context.installedFrameworkHashes().containsKey(entry.relativePath())) {
                            deltaBasePaths.putIfAbsent(entry.sha256(), entry.relativePath());
                        }
                    } else if (decision.action() == FrameworkDeltaPlanner.Action.COPY_LOCAL) {
                        localCopies.putIfAbsent(
                                entry.sha256(),
                                new LocalCopySource(
                                        entry.bytes(),
                                        decision.sourceRelativePath().orElseThrow()));
                    }
                }
                plannedDownloadBytes.putAll(needed);
            }
            emit(Phase.TASK, "", 0, 0);
            final Map<String, Long> requiredObjects = new LinkedHashMap<>();
            localCopies.forEach((hash, sourceItem) -> requiredObjects.put(hash, sourceItem.bytes()));
            requiredObjects.putAll(needed);
            final Map<String, Path> objects = new ConcurrentHashMap<>();
            long growth = 0;
            for (final var item : requiredObjects.entrySet()) {
                final String hash = item.getKey();
                final long size = item.getValue();
                final Path verified = cache.path(OBJECT_KIND, hash, "verified");
                if (cache.verified(verified, size, hash)) {
                    objects.put(hash, verified);
                    synchronized (progressLock) {
                        plannedDownloadBytes.remove(hash);
                    }
                    emit(Phase.VERIFIED, hash, size, size);
                } else {
                    growth += additional(cache, OBJECT_KIND, hash, size);
                }
            }
            cache.preflight(growth);
            for (final var item : localCopies.entrySet()) {
                final String hash = item.getKey();
                synchronized (progressLock) {
                    plannedDownloadBytes.remove(hash);
                }
                if (!objects.containsKey(hash)) {
                    objects.put(
                            hash,
                            seedLocalObject(
                                    cache,
                                    hash,
                                    item.getValue().bytes(),
                                    item.getValue().sourceRelativePath()));
                }
            }
            final ConcurrentLinkedQueue<ObjectTransfer> transferQueue = new ConcurrentLinkedQueue<>();
            int pendingDeltas = 0;
            for (final var item : deltaBasePaths.entrySet()) {
                final String hash = item.getKey();
                if (objects.containsKey(hash)) continue;
                final long size = needed.get(hash);
                if (recovery) {
                    transferQueue.offer(new ObjectTransfer(hash, size, null));
                } else {
                    transferQueue.offer(new ObjectTransfer(hash, size, item.getValue()));
                    pendingDeltas++;
                }
            }
            for (final var item : needed.entrySet()) {
                final String hash = item.getKey();
                if (objects.containsKey(hash) || deltaBasePaths.containsKey(hash)) continue;
                transferQueue.offer(new ObjectTransfer(hash, item.getValue(), null));
            }
            synchronized (progressLock) {
                unresolvedDeltas = pendingDeltas;
                if (unresolvedDeltas == 0) {
                    recomputeDownloadTotalLocked();
                }
            }
            if (pendingDeltas == 0) {
                emit(Phase.TASK, "", 0, 0);
            }
            if (!transferQueue.isEmpty()) {
                final int maxHelpers = Math.min(transferQueue.size() - 1, Math.max(0, transferConcurrency - 1));
                runQueuedTasks(transferQueue, maxHelpers, item -> {
                    if (item.deltaBasePath() != null) {
                        final Optional<Path> deltaPath =
                                tryFetchObjectDelta(cache, item.hash(), item.size(), item.deltaBasePath());
                        if (deltaPath.isPresent()) {
                            objects.put(item.hash(), deltaPath.get());
                        } else {
                            // Delta fell back: enqueue full fetch on the pool without blocking other workers.
                            transferQueue.offer(new ObjectTransfer(item.hash(), item.size(), null));
                        }
                    } else {
                        objects.put(item.hash(), fetch(cache, OBJECT_KIND, item.hash(), item.size()));
                    }
                });
            }
            synchronized (progressLock) {
                unresolvedDeltas = 0;
                recomputeDownloadTotalLocked();
            }
            emit(Phase.TASK, "", 0, 0);
            final Map<String, Path> orderedObjects = new LinkedHashMap<>();
            // Rehash every result before returning; no local status marker can bypass this.
            for (final var item : requiredObjects.entrySet()) {
                active();
                final Path verified = objects.get(item.getKey());
                if (verified == null || !cache.verified(verified, item.getValue(), item.getKey())) {
                    throw new IOException("Cached object changed during session");
                }
                orderedObjects.put(item.getKey(), verified);
            }
            active();
            emit(Phase.TASK, "", 0, 0);
            final long finalDownloadedBytes;
            synchronized (progressLock) {
                finalDownloadedBytes = totalDownloadBytes;
            }
            completed =
                    new Downloaded(manifest, envelope, plan, orderedObjects, Optional.empty(), finalDownloadedBytes);
            if (persistTask) {
                // Rebuild everything from exact documents/current installation, never serialized actions or
                // paths.
                final TrustedUpdateManifest finalTrusted = verifier.verify(
                        documentBytes(manifest, capability.manifest().bytes()),
                        documentBytes(envelope, capability.envelope().bytes()),
                        context,
                        Instant.now());
                if (!cache.verified(
                                manifest,
                                capability.manifest().bytes(),
                                capability.manifest().sha256())
                        || !cache.verified(
                                envelope,
                                capability.envelope().bytes(),
                                capability.envelope().sha256())
                        || !FrameworkDeltaPlanner.plan(installation, finalTrusted)
                                .equals(plan)) {
                    throw new IOException("Documents or installation changed before staging");
                }
                faults.hit("before-stage-prepare");
                final Path prepared = task.prepare(cache);
                faults.hit("before-commit-claim");
                if (!cache.verified(
                                manifest,
                                capability.manifest().bytes(),
                                capability.manifest().sha256())
                        || !cache.verified(
                                envelope,
                                capability.envelope().bytes(),
                                capability.envelope().sha256())) {
                    throw new IOException("Signed documents changed during commit preparation");
                }
                validateInstalledEvidence();
                if (!FrameworkDeltaPlanner.plan(installation, finalTrusted).equals(plan)) {
                    throw new IOException("Installation changed during commit preparation");
                }
                for (final var item : requiredObjects.entrySet()) {
                    if (!cache.verified(objects.get(item.getKey()), item.getValue(), item.getKey())) {
                        throw new IOException("Object changed during commit preparation");
                    }
                }
                context.revalidate();
                context.claimCommit(() -> {
                    synchronized (control) {
                        active();
                        committing = true; // Admission/cancellation claim; filesystem visibility is rename below.
                    }
                });
                cache.replace(prepared, FrameworkUpdateTaskStore.path(cache, task.id, false), () -> published = true);
                durable = true;
                completed = stagedResult();
            }
            return completed;
        }

        private void validateInstalledEvidence() throws IOException, InterruptedException {
            for (final var entry : context.installedFrameworkHashes().entrySet()) {
                active();
                final Path path = installation.resolve(entry.getKey());
                FrameworkUpdateCache.installationAncestors(path.getParent());
                final var attributes = FrameworkUpdateCache.attributes(path);
                if (attributes == null
                        || !attributes.isRegularFile()
                        || attributes.isSymbolicLink()
                        || attributes.isOther()
                        || attributes.size() > UpdateManifest.MAX_FILE_BYTES
                        || !FrameworkUpdateCache.singleLink(path)
                        || !FrameworkUpdateCache.hash(path, attributes.size()).equals(entry.getValue())) {
                    throw new IOException("Trusted old installation evidence no longer matches");
                }
            }
        }

        private Downloaded stagedResult() {
            return new Downloaded(
                    completed.manifest(),
                    completed.envelope(),
                    completed.plan(),
                    completed.objects(),
                    Optional.of(new StagedTask(task.id, durable)),
                    completed.downloadedBytes());
        }

        private void recomputeDownloadTotalLocked() {
            long sum = 0L;
            for (final long bytes : plannedDownloadBytes.values()) sum += bytes;
            totalDownloadBytes = sum;
        }

        private void markDeltaResolvedLocked() {
            if (unresolvedDeltas > 0 && --unresolvedDeltas == 0) {
                recomputeDownloadTotalLocked();
            }
        }

        private Path[] fetchDocumentsConcurrently(final FrameworkUpdateCache cache)
                throws IOException, InterruptedException {
            final Path[] documents = new Path[2];
            final ConcurrentLinkedQueue<Integer> queue = new ConcurrentLinkedQueue<>();
            queue.offer(0);
            queue.offer(1);
            final int maxHelpers = transferConcurrency > 1 ? 1 : 0;
            runQueuedTasks(queue, maxHelpers, index -> {
                if (index == 0) {
                    documents[0] = fetch(
                            cache,
                            "document",
                            capability.manifest().sha256(),
                            capability.manifest().bytes());
                } else {
                    documents[1] = fetch(
                            cache,
                            "document",
                            capability.envelope().sha256(),
                            capability.envelope().bytes());
                }
            });
            return documents;
        }

        private void runRangeTasks(final List<ZipRangeDeltaAssembler.RangeTask> tasks)
                throws IOException, InterruptedException {
            if (tasks.isEmpty()) return;
            if (tasks.size() == 1 || transferConcurrency <= 1) {
                for (final ZipRangeDeltaAssembler.RangeTask task : tasks) {
                    active();
                    task.run();
                }
                return;
            }
            final ConcurrentLinkedQueue<ZipRangeDeltaAssembler.RangeTask> queue = new ConcurrentLinkedQueue<>(tasks);
            final int maxHelpers = Math.min(tasks.size() - 1, Math.max(0, transferConcurrency - 1));
            runQueuedTasks(queue, maxHelpers, ZipRangeDeltaAssembler.RangeTask::run);
        }

        private <T> void runQueuedTasks(
                final ConcurrentLinkedQueue<T> queue, final int maxHelpers, final TaskAction<T> action)
                throws IOException, InterruptedException {
            final AtomicBoolean failed = new AtomicBoolean();
            final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
            final List<ChildHandle> submitted = new ArrayList<>();
            final Runnable workerLoop = () -> {
                try {
                    while (!failed.get()) {
                        active();
                        final T item = queue.poll();
                        if (item == null) {
                            return;
                        }
                        action.run(item);
                    }
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (firstFailure.compareAndSet(null, failure)) {
                        failed.set(true);
                    }
                }
            };
            try {
                for (int i = 0; i < maxHelpers; i++) {
                    if (!helperSlots.tryAcquire()) {
                        break;
                    }
                    final AtomicBoolean started = new AtomicBoolean();
                    final AtomicBoolean released = new AtomicBoolean();
                    final CountDownLatch done = new CountDownLatch(1);
                    boolean handedOff = false;
                    try {
                        final Future<?> child = io.submit(() -> {
                            if (!started.compareAndSet(false, true)) {
                                return;
                            }
                            try {
                                workerLoop.run();
                            } finally {
                                done.countDown();
                                if (released.compareAndSet(false, true)) {
                                    helperSlots.release();
                                }
                            }
                        });
                        handedOff = true;
                        registerChildWorker(child);
                        submitted.add(new ChildHandle(child, started, released, done));
                    } catch (RejectedExecutionException ignored) {
                        break;
                    } finally {
                        if (!handedOff && released.compareAndSet(false, true)) {
                            helperSlots.release();
                        }
                    }
                }
                workerLoop.run();
            } finally {
                final boolean aborting = failed.get() || cancelled;
                for (final ChildHandle handle : submitted) {
                    if (aborting) {
                        handle.future().cancel(true);
                    } else if (queue.isEmpty()) {
                        handle.future().cancel(false);
                    }
                }
                joinChildWorkers(submitted);
            }
            final Throwable failure = firstFailure.get();
            if (failure != null) {
                rethrowTransferFailure(failure);
            }
        }

        private void registerChildWorker(final Future<?> child) {
            boolean cancelImmediately;
            synchronized (control) {
                cancelImmediately = cancelled;
                if (!cancelImmediately) {
                    childWorkers.add(child);
                }
            }
            if (cancelImmediately) {
                child.cancel(true);
            }
        }

        private void joinChildWorkers(final List<ChildHandle> handles) {
            boolean interrupted = false;
            for (final ChildHandle handle : handles) {
                try {
                    while (true) {
                        try {
                            handle.future().get();
                            break;
                        } catch (InterruptedException e) {
                            interrupted = true;
                        } catch (ExecutionException | CancellationException ignored) {
                            break;
                        }
                    }
                    if (!handle.started().compareAndSet(false, true)) {
                        while (true) {
                            try {
                                handle.done().await();
                                break;
                            } catch (InterruptedException e) {
                                interrupted = true;
                            }
                        }
                    }
                } finally {
                    if (handle.released().compareAndSet(false, true)) {
                        helperSlots.release();
                    }
                    synchronized (control) {
                        childWorkers.remove(handle.future());
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        private static void rethrowTransferFailure(final Throwable failure) throws IOException, InterruptedException {
            if (failure instanceof IOException ioFailure) throw ioFailure;
            if (failure instanceof InterruptedException interruptedFailure) throw interruptedFailure;
            if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
            if (failure instanceof Error errorFailure) throw errorFailure;
            throw new IOException("Transfer failed", failure);
        }

        /** Seeds an unchanged renamed file into the content-addressed cache without network IO. */
        private Path seedLocalObject(
                final FrameworkUpdateCache cache, final String hash, final long size, final String sourceRelativePath)
                throws IOException, InterruptedException {
            active();
            cache.pin(OBJECT_KIND, hash);
            final Path verified = cache.path(OBJECT_KIND, hash, "verified");
            if (cache.verified(verified, size, hash)) {
                emit(Phase.VERIFIED, hash, size, size);
                return verified;
            }
            if (recovery) throw new IOException("Recovery resource missing or corrupt");
            cache.remove(verified);
            final Path sourceFile = installation.resolve(sourceRelativePath).normalize();
            if (!sourceFile.startsWith(installation)) {
                throw new IOException("Local reuse path escapes installation");
            }
            FrameworkUpdateCache.installationAncestors(sourceFile.getParent());
            final var attrs = FrameworkUpdateCache.attributes(sourceFile);
            if (attrs == null
                    || !attrs.isRegularFile()
                    || attrs.isSymbolicLink()
                    || attrs.isOther()
                    || attrs.size() != size
                    || !FrameworkUpdateCache.singleLink(sourceFile)) {
                throw new IOException("Local reuse source is missing or invalid: " + sourceRelativePath);
            }
            final Path part = cache.path(OBJECT_KIND, hash, "part");
            final Path validator = cache.path(OBJECT_KIND, hash, "etag");
            cache.remove(part);
            cache.remove(validator);
            cache.preflight(size);
            cache.create(part);
            final var digest = Sha256.digest();
            long count = 0L;
            try (InputStream input = Files.newInputStream(sourceFile, LinkOption.NOFOLLOW_LINKS);
                    OutputStream output =
                            Files.newOutputStream(part, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
                for (int read; (read = input.read(buffer)) != -1; ) {
                    active();
                    if (read > size - count) {
                        throw new IOException("Local reuse source grew beyond expected length");
                    }
                    output.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    count += read;
                }
            } catch (IOException | RuntimeException failure) {
                cache.remove(part);
                throw failure;
            }
            if (count != size || !Sha256.hex(digest).equals(hash) || !cache.verified(part, size, hash)) {
                cache.remove(part);
                throw new IOException("Local reuse digest mismatch: " + sourceRelativePath);
            }
            cache.replace(part, verified);
            emit(Phase.VERIFIED, hash, size, size);
            return verified;
        }

        private Optional<Path> tryFetchObjectDelta(
                final FrameworkUpdateCache cache,
                final String hash,
                final long size,
                final String localBaseRelativePath)
                throws IOException, InterruptedException {
            active();
            if (recovery || size < ZipRangeDeltaAssembler.MIN_DELTA_OBJECT_BYTES) {
                synchronized (progressLock) {
                    plannedDownloadBytes.put(hash, size);
                    markDeltaResolvedLocked();
                }
                return Optional.empty();
            }
            final Path part = cache.path(OBJECT_KIND, hash, "part");
            if (cache.present(part) && Files.size(part) > 0L) {
                synchronized (progressLock) {
                    plannedDownloadBytes.put(hash, size);
                    markDeltaResolvedLocked();
                }
                return Optional.empty();
            }
            return tryFetchZipRangeDelta(
                    cache,
                    hash,
                    size,
                    installation.resolve(localBaseRelativePath),
                    cache.path(OBJECT_KIND, hash, "verified"));
        }

        private Optional<Path> tryFetchZipRangeDelta(
                final FrameworkUpdateCache cache,
                final String hash,
                final long size,
                final Path localBase,
                final Path verified)
                throws IOException, InterruptedException {
            final Path part = cache.path(OBJECT_KIND, hash, "part");
            final Path validator = cache.path(OBJECT_KIND, hash, "etag");
            cache.remove(verified);
            cache.remove(part);
            cache.remove(validator);
            cache.preflight(size);
            cache.create(part);
            try {
                final Optional<ZipRangeDeltaAssembler.Result> assembled = ZipRangeDeltaAssembler.assemble(
                        localBase,
                        size,
                        hash,
                        part,
                        (start, end, expectedEtag) -> fetchBoundedRangeBytes(hash, size, start, end, expectedEtag),
                        (start, end, expectedEtag, sink) ->
                                streamBoundedRange(hash, size, start, end, expectedEtag, sink),
                        new ZipRangeDeltaAssembler.ProgressListener() {
                            @Override
                            public void onPlan(final long totalNetworkBytes) {
                                synchronized (progressLock) {
                                    plannedDownloadBytes.put(hash, totalNetworkBytes);
                                }
                            }

                            @Override
                            public void onNetworkProgress(
                                    final long receivedNetworkBytes, final long totalNetworkBytes) {
                                emit(Phase.RECEIVING, hash, receivedNetworkBytes, totalNetworkBytes);
                            }
                        },
                        this::active,
                        this::runRangeTasks);
                if (assembled.isPresent() && cache.verified(part, size, hash)) {
                    cache.replace(part, verified);
                    cache.remove(validator);
                    final long networkBytes = assembled.get().networkBytes();
                    synchronized (progressLock) {
                        plannedDownloadBytes.put(hash, networkBytes);
                        markDeltaResolvedLocked();
                    }
                    emit(Phase.VERIFIED, hash, networkBytes, networkBytes);
                    return Optional.of(verified);
                }
            } catch (CancellationException | InterruptedException cancellation) {
                cache.remove(part);
                cache.remove(validator);
                throw cancellation;
            } catch (IOException fallbackFailure) {
                // Any range-protocol incompatibility or transient delta fault falls back cleanly to full fetch.
            }
            cache.remove(part);
            cache.remove(validator);
            synchronized (progressLock) {
                plannedDownloadBytes.put(hash, size);
                activeDownloadReceivedByHash.remove(hash);
                markDeltaResolvedLocked();
            }
            return Optional.empty();
        }

        private Optional<ZipRangeDeltaAssembler.RangeChunk> fetchBoundedRangeBytes(
                final String hash,
                final long totalSize,
                final long start,
                final long endInclusive,
                final String expectedEtag)
                throws IOException, InterruptedException {
            final long expectedLength = endInclusive - start + 1L;
            if (expectedLength <= 0L || expectedLength > ZipRangeDeltaAssembler.MAX_CENTRAL_DIRECTORY_BYTES) {
                return Optional.empty();
            }
            final byte[] resultBytes = new byte[Math.toIntExact(expectedLength)];
            final String[] returnedEtag = new String[1];
            final int[] written = {0};
            final boolean ok = executeBoundedRange(
                    hash,
                    totalSize,
                    start,
                    endInclusive,
                    expectedEtag,
                    etag -> {
                        returnedEtag[0] = etag;
                        written[0] = 0;
                    },
                    (buf, off, len) -> {
                        System.arraycopy(buf, off, resultBytes, written[0], len);
                        written[0] += len;
                    });
            if (!ok || written[0] != expectedLength || returnedEtag[0] == null) {
                return Optional.empty();
            }
            return Optional.of(new ZipRangeDeltaAssembler.RangeChunk(resultBytes, returnedEtag[0]));
        }

        private boolean streamBoundedRange(
                final String hash,
                final long totalSize,
                final long start,
                final long endInclusive,
                final String expectedEtag,
                final ZipRangeDeltaAssembler.ChunkSink sink)
                throws IOException, InterruptedException {
            return executeBoundedRange(hash, totalSize, start, endInclusive, expectedEtag, ignored -> {}, sink);
        }

        private boolean executeBoundedRange(
                final String hash,
                final long totalSize,
                final long start,
                final long endInclusive,
                final String expectedEtag,
                final Consumer<String> onValidatedResponse,
                final ZipRangeDeltaAssembler.ChunkSink sink)
                throws IOException, InterruptedException {
            final long expectedLength = endInclusive - start + 1L;
            final String expectedContentRange = "bytes " + start + "-" + endInclusive + "/" + totalSize;
            int retries = 0;
            for (int attempt = 0; attempt <= MAX_TRANSIENT_RETRIES; attempt++) {
                active();
                final HttpURLConnection opened = source.open(OBJECT_KIND, hash);
                final ActiveTransfer transfer = registerTransfer(opened);
                final long requestEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(REQUEST_DEADLINE_SECONDS);
                final ScheduledFuture<?> requestTimeout =
                        // ast-grep-ignore: no-self-rescheduling-timer (single-shot range request deadline timeout)
                        timer.schedule(() -> stop(true), REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS);
                boolean streamedAnyBytes = false;
                boolean completedCleanly = false;
                try {
                    opened.setInstanceFollowRedirects(false);
                    opened.setUseCaches(false);
                    opened.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    opened.setReadTimeout(READ_TIMEOUT_MS);
                    opened.setRequestMethod("GET");
                    opened.setRequestProperty("Accept-Encoding", "identity");
                    opened.setRequestProperty("Range", "bytes=" + start + "-" + endInclusive);
                    if (expectedEtag != null) {
                        opened.setRequestProperty("If-Range", expectedEtag);
                    }
                    active();
                    final int status;
                    try {
                        status = opened.getResponseCode();
                    } catch (IOException failure) {
                        throw transientNetwork(failure);
                    }
                    active();
                    final String encoding = opened.getHeaderField("Content-Encoding");
                    if (encoding != null && !"identity".equalsIgnoreCase(encoding)) {
                        return false;
                    }
                    if (TRANSIENT_HTTP_STATUSES.contains(status)) {
                        throw new TransientFailure(
                                "Temporary HTTP status " + status, retryAfter(opened.getHeaderField("Retry-After")));
                    }
                    final String returnedEtag = opened.getHeaderField("ETag");
                    if (status != HTTP_PARTIAL_CONTENT
                            || !strong(returnedEtag)
                            || (expectedEtag != null && !expectedEtag.equals(returnedEtag))
                            || !expectedContentRange.equals(opened.getHeaderField("Content-Range"))
                            || opened.getContentLengthLong() != expectedLength) {
                        return false;
                    }
                    final InputStream input;
                    try {
                        input = opened.getInputStream();
                    } catch (IOException failure) {
                        throw transientNetwork(failure);
                    }
                    attachResponseBody(transfer, input);
                    onValidatedResponse.accept(returnedEtag);
                    final boolean[] receivedBytes = {false};
                    try (input) {
                        final boolean exact = ZipRangeDeltaAssembler.copyStreamExact(
                                input,
                                expectedLength,
                                requestEnd,
                                (buf, off, len) -> {
                                    receivedBytes[0] = true;
                                    sink.write(buf, off, len);
                                },
                                this::active);
                        streamedAnyBytes = receivedBytes[0];
                        completedCleanly = exact;
                        return exact;
                    } catch (IOException failure) {
                        streamedAnyBytes = receivedBytes[0];
                        if (!streamedAnyBytes) throw transientNetwork(failure);
                        return false;
                    }
                } catch (TransientFailure failure) {
                    requestTimeout.cancel(false);
                    closeTransfer(transfer);
                    if (streamedAnyBytes || ++retries > MAX_TRANSIENT_RETRIES || attempt == MAX_TRANSIENT_RETRIES) {
                        return false;
                    }
                    backoff(Math.max(BASE_RETRY_BACKOFF_MILLIS << (retries - 1), failure.delayMillis));
                } finally {
                    requestTimeout.cancel(false);
                    if (completedCleanly && !cancelled) {
                        detachTransfer(transfer);
                    } else {
                        closeTransfer(transfer);
                    }
                }
            }
            return false;
        }

        private long additional(final FrameworkUpdateCache cache, final String kind, final String hash, final long size)
                throws IOException, InterruptedException {
            final Path part = cache.path(kind, hash, "part");
            if (cache.present(part) && strong(cache.etag(cache.path(kind, hash, "etag"))) && Files.size(part) <= size) {
                return size - Files.size(part);
            }
            return size;
        }

        private Path fetch(final FrameworkUpdateCache cache, final String kind, final String hash, final long size)
                throws IOException, InterruptedException {
            active();
            cache.pin(kind, hash);
            final Path verified = cache.path(kind, hash, "verified");
            if (cache.verified(verified, size, hash)) {
                emit(Phase.VERIFIED, hash, size, size);
                return verified;
            }
            if (recovery) throw new IOException("Recovery resource missing or corrupt");
            cache.remove(verified);
            final Path part = cache.path(kind, hash, "part");
            final Path validator = cache.path(kind, hash, "etag");
            int restarts = 0;
            int retries = 0;
            for (int attempt = 0; attempt < MAX_FETCH_ATTEMPTS; attempt++) {
                active();
                long offset = cache.present(part) ? Files.size(part) : 0;
                String etag = cache.etag(validator);
                if (offset > size || !strong(etag)) {
                    cache.remove(part);
                    cache.remove(validator);
                    offset = 0;
                    etag = null;
                }
                if (offset == size && cache.verified(part, size, hash)) {
                    cache.replace(part, verified);
                    cache.remove(validator);
                    emit(Phase.VERIFIED, hash, size, size);
                    return verified;
                }
                if (offset == size) { // Corrupt complete partial must never become an HTTP range authority.
                    cache.remove(part);
                    cache.remove(validator);
                    offset = 0;
                    etag = null;
                }
                final HttpURLConnection opened = source.open(kind, hash);
                final ActiveTransfer transfer = registerTransfer(opened);
                final long requestEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(REQUEST_DEADLINE_SECONDS);
                final ScheduledFuture<?> requestTimeout =
                        // ast-grep-ignore: no-self-rescheduling-timer (single-shot resource request deadline timeout)
                        timer.schedule(() -> stop(true), REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS);
                boolean completedCleanly = false;
                try {
                    opened.setInstanceFollowRedirects(false);
                    opened.setUseCaches(false);
                    opened.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    opened.setReadTimeout(READ_TIMEOUT_MS);
                    opened.setRequestMethod("GET");
                    opened.setRequestProperty("Accept-Encoding", "identity");
                    if (offset > 0) {
                        opened.setRequestProperty("Range", "bytes=" + offset + "-");
                        opened.setRequestProperty("If-Range", etag);
                    }
                    active();
                    final int status;
                    try {
                        status = opened.getResponseCode();
                    } catch (IOException failure) {
                        throw transientNetwork(failure);
                    }
                    active();
                    if (opened.getHeaderField("Content-Encoding") != null
                            && !"identity".equalsIgnoreCase(opened.getHeaderField("Content-Encoding"))) {
                        throw new IOException("Encoded framework response rejected");
                    }
                    if (TRANSIENT_HTTP_STATUSES.contains(status)) {
                        throw new TransientFailure(
                                "Temporary HTTP status " + status, retryAfter(opened.getHeaderField("Retry-After")));
                    }
                    final String returnedEtag = opened.getHeaderField("ETag");
                    if (offset > 0
                            && (status == HTTP_OK
                                    || status == HTTP_RANGE_NOT_SATISFIABLE
                                    || (status == HTTP_PARTIAL_CONTENT && !Objects.equals(etag, returnedEtag)))) {
                        if (++restarts > MAX_RESOURCE_RESTARTS) {
                            throw new IOException("Resource restart budget exhausted");
                        }
                        cache.remove(part);
                        cache.remove(validator);
                        emit(Phase.RESTARTING, hash, 0, size);
                        continue; // Shares the four-request budget with transient retries.
                    }
                    if (offset > 0) {
                        if (status != HTTP_PARTIAL_CONTENT
                                || !("bytes " + offset + "-" + (size - 1) + "/" + size)
                                        .equals(opened.getHeaderField("Content-Range"))) {
                            throw new IOException("Invalid resumed response range");
                        }
                    } else if (status != HTTP_OK || opened.getHeaderField("Content-Range") != null) {
                        throw new IOException("Unexpected framework response status/range");
                    }
                    if (opened.getContentLengthLong() != size - offset)
                        throw new IOException("Resource length mismatch");
                    if (!cache.present(part)) cache.create(part);
                    if (strong(returnedEtag)) cache.etag(validator, returnedEtag);
                    else cache.remove(validator);
                    cache.preflight(size - offset);
                    final InputStream input;
                    try {
                        input = opened.getInputStream();
                    } catch (IOException failure) {
                        throw transientNetwork(failure);
                    }
                    attachResponseBody(transfer, input);
                    emit(Phase.RECEIVING, hash, offset, size);
                    try (input;
                            OutputStream output =
                                    Files.newOutputStream(part, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
                        final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
                        long count = offset;
                        for (int read; ; ) {
                            try {
                                read = input.read(buffer);
                            } catch (IOException failure) {
                                throw transientNetwork(failure);
                            }
                            if (read == -1) break;
                            active();
                            if (System.nanoTime() >= requestEnd)
                                throw new IOException("Resource request deadline exceeded");
                            if (read > size - count) {
                                cache.remove(validator);
                                throw new IOException("Resource exceeds expected length");
                            }
                            output.write(buffer, 0, read);
                            count += read;
                            emit(Phase.RECEIVING, hash, count, size);
                        }
                        if (count != size) throw new TransientFailure("Resource ended early; partial retained", 0);
                        completedCleanly = true;
                    }
                    active();
                    if (!cache.verified(part, size, hash)) {
                        cache.remove(part);
                        cache.remove(validator);
                        throw new IOException("Resource digest mismatch");
                    }
                    cache.replace(part, verified);
                    cache.remove(validator);
                    emit(Phase.VERIFIED, hash, size, size);
                    return verified;
                } catch (TransientFailure failure) {
                    requestTimeout.cancel(false);
                    closeTransfer(transfer);
                    if (++retries > MAX_TRANSIENT_RETRIES || attempt == MAX_FETCH_ATTEMPTS - 1) throw failure;
                    emit(Phase.RETRYING, hash, cache.present(part) ? Files.size(part) : 0, size);
                    backoff(Math.max(BASE_RETRY_BACKOFF_MILLIS << (retries - 1), failure.delayMillis));
                } finally {
                    requestTimeout.cancel(false);
                    if (completedCleanly && !cancelled) {
                        detachTransfer(transfer);
                    } else {
                        closeTransfer(transfer);
                    }
                }
            }
            throw new IOException("Resource restart budget exhausted");
        }

        private void backoff(final long millis) throws IOException, InterruptedException {
            active();
            final long clampedMillis = Math.min(MAX_RETRY_DELAY_MILLIS, millis);
            // ast-grep-ignore: no-self-rescheduling-timer (bounded retry backoff timer for update downloads)
            final Future<?> wait = timer.schedule(() -> {}, clampedMillis, TimeUnit.MILLISECONDS);
            try {
                wait.get(clampedMillis + RETRY_WAIT_GRACE_MILLIS, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | TimeoutException | CancellationException failure) {
                throw new IOException("Retry timer unavailable", failure);
            } finally {
                wait.cancel(false);
            }
            active();
        }

        private void emit(final Phase phase, final String hash, final long received, final long total) {
            active();
            final long safeTotal = Math.max(0L, total);
            final long safeReceived = Math.min(Math.max(0L, received), safeTotal);
            synchronized (progressLock) {
                active();
                if (phase == Phase.VERIFIED && targetPlan != null && verifiedObjects.add(hash)) {
                    verifiedNonReuseBytes += nonReuseBytesByHash.getOrDefault(hash, 0L);
                }
                if (plannedDownloadBytes.containsKey(hash)) {
                    final long planned = plannedDownloadBytes.get(hash);
                    if (phase == Phase.VERIFIED) {
                        if (completedDownloads.add(hash)) {
                            completedDownloadBytes += planned;
                        }
                        activeDownloadReceivedByHash.remove(hash);
                    } else if (phase == Phase.RECEIVING) {
                        final long clamped = Math.min(safeReceived, planned);
                        activeDownloadReceivedByHash.merge(hash, clamped, Math::max);
                    } else if (phase == Phase.RESTARTING || phase == Phase.RETRYING) {
                        activeDownloadReceivedByHash.put(hash, Math.min(safeReceived, planned));
                    }
                }
                if (phase == Phase.RECEIVING && safeReceived > 0L && safeReceived < safeTotal) {
                    final Long previousBytes = lastEmittedReceivingBytesByHash.get(hash);
                    if (previousBytes != null && previousBytes > 0L) {
                        final long now = System.nanoTime();
                        final long previousNanos = lastEmittedReceivingNanosByHash.getOrDefault(hash, 0L);
                        if (now - previousNanos < PROGRESS_EMIT_INTERVAL_NANOS
                                && safeReceived - previousBytes < PROGRESS_EMIT_MIN_DELTA_BYTES) {
                            return;
                        }
                        lastEmittedReceivingNanosByHash.put(hash, now);
                        lastEmittedReceivingBytesByHash.put(hash, safeReceived);
                    } else {
                        lastEmittedReceivingBytesByHash.put(hash, safeReceived);
                        lastEmittedReceivingNanosByHash.put(hash, System.nanoTime());
                    }
                } else if (phase == Phase.RECEIVING) {
                    lastEmittedReceivingBytesByHash.put(hash, safeReceived);
                    lastEmittedReceivingNanosByHash.put(hash, System.nanoTime());
                } else {
                    lastEmittedReceivingBytesByHash.remove(hash);
                    lastEmittedReceivingNanosByHash.remove(hash);
                }
                final long verified = targetPlan == null ? 0L : reusedBytes + verifiedNonReuseBytes;
                long downloaded = completedDownloadBytes;
                for (final var entry : activeDownloadReceivedByHash.entrySet()) {
                    final String activeHash = entry.getKey();
                    if (!completedDownloads.contains(activeHash)) {
                        downloaded += Math.min(entry.getValue(), plannedDownloadBytes.getOrDefault(activeHash, 0L));
                    }
                }
                downloaded = Math.min(downloaded, totalDownloadBytes);
                if (downloaded < maxEmittedDownloadReceived) {
                    downloaded = Math.min(maxEmittedDownloadReceived, totalDownloadBytes);
                } else {
                    maxEmittedDownloadReceived = downloaded;
                }
                progress.accept(new Progress(
                        phase,
                        hash,
                        safeReceived,
                        safeTotal,
                        phase == Phase.VERIFIED ? safeTotal : 0,
                        verified,
                        taskTotal,
                        downloaded,
                        totalDownloadBytes));
            }
            active();
        }

        private void active() {
            if (timer.isShutdown() && !published) throw new IllegalStateException("Download timer shut down");
            if (cancelled || Thread.currentThread().isInterrupted())
                throw new CancellationException("Framework download cancelled");
        }

        private boolean stop(final boolean timedOut) {
            synchronized (control) {
                if (result.isDone() || committing) return false;
                cancelled = true;
                if (timedOut) result.completeExceptionally(new IOException("Download deadline exceeded"));
                else result.cancelResult();
                if (worker != null) worker.cancel(true);
                for (final Future<?> child : childWorkers) {
                    child.cancel(true);
                }
                if (timeout != null) timeout.cancel(false);
            }
            // The worker owns transport teardown after its bounded connect/read returns. Closing
            // concurrently here can make it wait on the JDK keep-alive cleaner's second socket read,
            // and blocking teardown on the caller's timer delays other deadlines as well.
            return true;
        }

        private ActiveTransfer registerTransfer(final HttpURLConnection opened) {
            final ActiveTransfer transfer = new ActiveTransfer(opened);
            synchronized (control) {
                if (cancelled) {
                    opened.disconnect();
                    active();
                }
                activeTransfers.add(transfer);
            }
            return transfer;
        }

        private void attachResponseBody(final ActiveTransfer transfer, final InputStream input) {
            synchronized (control) {
                if (cancelled) {
                    try {
                        input.close();
                    } catch (IOException ignored) {
                        /* Best-effort transport teardown. */
                    }
                    active();
                }
                transfer.responseBody = input;
            }
        }

        /** Releases active references without closing a drained keep-alive socket. */
        private void detachTransfer(final ActiveTransfer transfer) {
            synchronized (control) {
                activeTransfers.remove(transfer);
            }
        }

        private void closeTransfer(final ActiveTransfer transfer) {
            final InputStream input;
            synchronized (control) {
                activeTransfers.remove(transfer);
                input = transfer.responseBody;
                transfer.responseBody = null;
            }
            transfer.connection.disconnect();
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                    /* Best-effort transport teardown. */
                }
            }
        }

        private void closeAllTransfers() {
            final List<ActiveTransfer> snapshot;
            synchronized (control) {
                snapshot = List.copyOf(activeTransfers);
                activeTransfers.clear();
            }
            for (final ActiveTransfer transfer : snapshot) {
                transfer.connection.disconnect();
                final InputStream input = transfer.responseBody;
                transfer.responseBody = null;
                if (input != null) {
                    try {
                        input.close();
                    } catch (IOException ignored) {
                        /* Best-effort transport teardown. */
                    }
                }
            }
        }

        private final class Result extends CompletableFuture<Downloaded> {
            @Override
            public boolean cancel(final boolean mayInterruptIfRunning) {
                return stop(false);
            }

            private void cancelResult() {
                super.cancel(true);
            }
        }
    }

    private static int transferConcurrency(final ExecutorService executor) {
        if (executor instanceof ThreadPoolExecutor pool) {
            return Math.max(1, Math.min(MAX_CONCURRENT_TRANSFERS, pool.getMaximumPoolSize()));
        }
        return 1;
    }

    @FunctionalInterface
    private interface TaskAction<T> {
        void run(T item) throws IOException, InterruptedException;
    }

    private record ObjectTransfer(String hash, long size, String deltaBasePath) {}

    private record ChildHandle(Future<?> future, AtomicBoolean started, AtomicBoolean released, CountDownLatch done) {}

    private static final class ActiveTransfer {
        private final HttpURLConnection connection;
        private volatile InputStream responseBody;

        private ActiveTransfer(final HttpURLConnection connection) {
            this.connection = connection;
        }
    }

    private record LocalCopySource(long bytes, String sourceRelativePath) {}

    private static final class TransientFailure extends IOException {
        private final long delayMillis;

        private TransientFailure(final String message, final long delayMillis) {
            super(message);
            this.delayMillis = delayMillis;
        }
    }

    private static IOException transientNetwork(final IOException failure) {
        if (failure instanceof SocketException
                || failure instanceof SocketTimeoutException
                || failure instanceof EOFException) {
            return new TransientFailure("Temporary network failure", 0);
        }
        return failure;
    }

    private static long retryAfter(final String header) {
        if (header == null) return 0;
        try {
            return Math.min(
                    MAX_RETRY_DELAY_MILLIS, Math.max(0, Math.multiplyExact(Long.parseLong(header), MILLIS_PER_SECOND)));
        } catch (NumberFormatException | ArithmeticException ignored) {
            try {
                final Instant date = java.time.ZonedDateTime.parse(
                                header, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant();
                return Math.min(
                        MAX_RETRY_DELAY_MILLIS,
                        Math.max(0, Duration.between(Instant.now(), date).toMillis()));
            } catch (java.time.DateTimeException failure) {
                return 0;
            }
        }
    }

    private static byte[] documentBytes(final Path path, final long size) throws IOException {
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] bytes = input.readNBytes(Math.toIntExact(size) + 1);
            if (bytes.length != size) throw new IOException("Cached document length changed");
            return bytes;
        }
    }

    private static boolean strong(final String etag) {
        return etag != null
                && etag.length() <= MAX_ETAG_LENGTH
                && STRONG_ETAG_PATTERN.matcher(etag).matches();
    }
}
