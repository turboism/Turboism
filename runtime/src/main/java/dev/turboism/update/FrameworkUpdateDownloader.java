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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
        RECEIVING,
        RESTARTING,
        VERIFIED,
        RETRYING,
        TASK
    }

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int REQUEST_DEADLINE_SECONDS = 30;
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

    /** Per-resource extent plus verified target bytes and network delta progress; totals are zero until plan validation. */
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

    /** A verified staging observation, never installation or future apply authority. */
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
        public Downloaded(
                final Path manifest,
                final Path envelope,
                final FrameworkDeltaPlanner.Plan plan,
                final Map<String, Path> objects,
                final Optional<StagedTask> staged) {
            this(manifest, envelope, plan, objects, staged, plan.bytesToDownload());
        }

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
    private final ScheduledExecutorService timer;
    private final Duration deadline;
    private final long quota;
    private final FrameworkUpdateCache.Faults faults;
    private final EphemeralCacheSupplier fallbackCaches;
    private final java.util.concurrent.CopyOnWriteArrayList<Path> ephemeralRoots =
            new java.util.concurrent.CopyOnWriteArrayList<>();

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

    /** Explicitly releases a task's pins. Does not delete resources still referenced by other tasks. */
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
        private FrameworkDeltaPlanner.Plan targetPlan;
        private long taskTotal;
        private long reusedBytes;
        private long verifiedNonReuseBytes;
        private long completedDownloadBytes;
        private long totalDownloadBytes;
        private String activeDownloadHash = "";
        private long activeDownloadReceived;
        private String lastEmittedReceivingHash = "";
        private long lastEmittedReceivingBytes = -1L;
        private long lastEmittedReceivingNanos;
        private Future<?> worker;
        private ScheduledFuture<?> timeout;
        private HttpURLConnection connection;
        private InputStream responseBody;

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
                closeResponse();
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
            closeResponse();
            verifiedObjects.clear();
            nonReuseBytesByHash.clear();
            plannedDownloadBytes.clear();
            completedDownloads.clear();
            targetPlan = null;
            taskTotal = 0L;
            reusedBytes = 0L;
            verifiedNonReuseBytes = 0L;
            completedDownloadBytes = 0L;
            totalDownloadBytes = 0L;
            activeDownloadHash = "";
            activeDownloadReceived = 0L;
            lastEmittedReceivingHash = "";
            lastEmittedReceivingBytes = -1L;
            lastEmittedReceivingNanos = 0L;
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
            final Path manifest = fetch(
                    cache,
                    "document",
                    capability.manifest().sha256(),
                    capability.manifest().bytes());
            final Path envelope = fetch(
                    cache,
                    "document",
                    capability.envelope().sha256(),
                    capability.envelope().bytes());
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
            targetPlan = plan;
            taskTotal = total;
            reusedBytes = 0L;
            verifiedNonReuseBytes = 0L;
            completedDownloadBytes = 0L;
            nonReuseBytesByHash.clear();
            final Map<String, Long> needed = new LinkedHashMap<>();
            final Map<String, LocalCopySource> localCopies = new LinkedHashMap<>();
            final Map<String, String> deltaBasePaths = new LinkedHashMap<>();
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
                                    entry.bytes(), decision.sourceRelativePath().orElseThrow()));
                }
            }
            plannedDownloadBytes.putAll(needed);
            emit(Phase.TASK, "", 0, 0);
            final Map<String, Long> requiredObjects = new LinkedHashMap<>();
            localCopies.forEach((hash, sourceItem) -> requiredObjects.put(hash, sourceItem.bytes()));
            requiredObjects.putAll(needed);
            final Map<String, Path> objects = new LinkedHashMap<>();
            long growth = 0;
            for (final var item : requiredObjects.entrySet()) {
                final String hash = item.getKey();
                final long size = item.getValue();
                final Path verified = cache.path(OBJECT_KIND, hash, "verified");
                if (cache.verified(verified, size, hash)) {
                    objects.put(hash, verified);
                    plannedDownloadBytes.remove(hash);
                    emit(Phase.VERIFIED, hash, size, size);
                } else {
                    growth += additional(cache, OBJECT_KIND, hash, size);
                }
            }
            cache.preflight(growth);
            for (final var item : localCopies.entrySet()) {
                final String hash = item.getKey();
                plannedDownloadBytes.remove(hash);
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
            // A delta can fall back to a full object until its reconstructed digest matches.
            for (final var item : deltaBasePaths.entrySet()) {
                final String hash = item.getKey();
                if (objects.containsKey(hash)) continue;
                tryFetchObjectDelta(cache, hash, needed.get(hash), item.getValue())
                        .ifPresent(path -> objects.put(hash, path));
            }
            recomputeDownloadTotal();
            emit(Phase.TASK, "", 0, 0);
            for (final var item : needed.entrySet()) {
                if (!objects.containsKey(item.getKey())) {
                    objects.put(item.getKey(), fetch(cache, OBJECT_KIND, item.getKey(), item.getValue()));
                }
            }
            // Rehash every result before returning; no local status marker can bypass this.
            for (final var item : requiredObjects.entrySet()) {
                active();
                if (!cache.verified(objects.get(item.getKey()), item.getValue(), item.getKey())) {
                    throw new IOException("Cached object changed during session");
                }
            }
            active();
            emit(Phase.TASK, "", 0, 0);
            completed = new Downloaded(manifest, envelope, plan, objects, Optional.empty(), totalDownloadBytes);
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

        private void recomputeDownloadTotal() {
            long sum = 0L;
            for (final long bytes : plannedDownloadBytes.values()) sum += bytes;
            totalDownloadBytes = sum;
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
            if (recovery || size < ZipRangeDeltaAssembler.MIN_DELTA_OBJECT_BYTES) return Optional.empty();
            final Path part = cache.path(OBJECT_KIND, hash, "part");
            if (cache.present(part) && Files.size(part) > 0L) return Optional.empty();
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
                                plannedDownloadBytes.put(hash, totalNetworkBytes);
                            }

                            @Override
                            public void onNetworkProgress(
                                    final long receivedNetworkBytes, final long totalNetworkBytes) {
                                emit(Phase.RECEIVING, hash, receivedNetworkBytes, totalNetworkBytes);
                            }
                        },
                        this::active);
                if (assembled.isPresent() && cache.verified(part, size, hash)) {
                    cache.replace(part, verified);
                    cache.remove(validator);
                    final long networkBytes = assembled.get().networkBytes();
                    plannedDownloadBytes.put(hash, networkBytes);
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
            plannedDownloadBytes.put(hash, size);
            if (hash.equals(activeDownloadHash)) {
                activeDownloadHash = "";
                activeDownloadReceived = 0L;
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
                synchronized (control) {
                    if (cancelled) {
                        opened.disconnect();
                        active();
                    }
                    connection = opened;
                }
                final long requestEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(REQUEST_DEADLINE_SECONDS);
                final ScheduledFuture<?> requestTimeout =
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
                    synchronized (control) {
                        if (cancelled) {
                            input.close();
                            active();
                        }
                        responseBody = input;
                    }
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
                    closeResponse();
                    if (streamedAnyBytes || ++retries > MAX_TRANSIENT_RETRIES || attempt == MAX_TRANSIENT_RETRIES) {
                        return false;
                    }
                    backoff(Math.max(BASE_RETRY_BACKOFF_MILLIS << (retries - 1), failure.delayMillis));
                } finally {
                    requestTimeout.cancel(false);
                    if (completedCleanly) {
                        detachResponse();
                    } else {
                        closeResponse();
                        opened.disconnect();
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
                synchronized (control) {
                    if (cancelled) {
                        opened.disconnect();
                        active();
                    }
                    connection = opened;
                }
                final long requestEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(REQUEST_DEADLINE_SECONDS);
                final ScheduledFuture<?> requestTimeout =
                        timer.schedule(() -> stop(true), REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS);
                try {
                    opened.setInstanceFollowRedirects(false);
                    opened.setUseCaches(false);
                    opened.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    opened.setReadTimeout(READ_TIMEOUT_MS);
                    opened.setRequestMethod("GET");
                    opened.setRequestProperty("Accept-Encoding", "identity");
                    // Each request is single-use. Teardown stays worker-owned even if the server
                    // does not echo this header and the JDK still creates a keep-alive stream.
                    opened.setRequestProperty("Connection", "close");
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
                    synchronized (control) {
                        if (cancelled) {
                            input.close();
                            active();
                        }
                        responseBody = input;
                    }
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
                    closeResponse();
                    if (++retries > MAX_TRANSIENT_RETRIES || attempt == MAX_FETCH_ATTEMPTS - 1) throw failure;
                    emit(Phase.RETRYING, hash, cache.present(part) ? Files.size(part) : 0, size);
                    backoff(Math.max(BASE_RETRY_BACKOFF_MILLIS << (retries - 1), failure.delayMillis));
                } finally {
                    requestTimeout.cancel(false);
                    closeResponse();
                    // Cancellation may have detached this connection before a blocked operation returned.
                    opened.disconnect();
                }
            }
            throw new IOException("Resource restart budget exhausted");
        }

        private void backoff(final long millis) throws IOException, InterruptedException {
            active();
            final long clampedMillis = Math.min(MAX_RETRY_DELAY_MILLIS, millis);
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
            if (phase == Phase.VERIFIED && targetPlan != null && verifiedObjects.add(hash)) {
                verifiedNonReuseBytes += nonReuseBytesByHash.getOrDefault(hash, 0L);
            }
            if (plannedDownloadBytes.containsKey(hash)) {
                final long planned = plannedDownloadBytes.get(hash);
                if (phase == Phase.VERIFIED) {
                    if (completedDownloads.add(hash)) {
                        completedDownloadBytes += planned;
                    }
                    if (hash.equals(activeDownloadHash)) {
                        activeDownloadHash = "";
                        activeDownloadReceived = 0L;
                    }
                } else if (phase == Phase.RECEIVING || phase == Phase.RESTARTING || phase == Phase.RETRYING) {
                    activeDownloadHash = hash;
                    activeDownloadReceived = Math.min(Math.max(0L, received), planned);
                }
            }
            if (phase == Phase.RECEIVING
                    && received > 0L
                    && received < total
                    && hash.equals(lastEmittedReceivingHash)
                    && lastEmittedReceivingBytes > 0L) {
                final long now = System.nanoTime();
                if (now - lastEmittedReceivingNanos < PROGRESS_EMIT_INTERVAL_NANOS
                        && received - lastEmittedReceivingBytes < PROGRESS_EMIT_MIN_DELTA_BYTES) {
                    return;
                }
                lastEmittedReceivingNanos = now;
                lastEmittedReceivingBytes = received;
            } else if (phase == Phase.RECEIVING) {
                lastEmittedReceivingHash = hash;
                lastEmittedReceivingBytes = received;
                lastEmittedReceivingNanos = System.nanoTime();
            } else {
                lastEmittedReceivingHash = "";
                lastEmittedReceivingBytes = -1L;
            }
            final long verified = targetPlan == null ? 0L : reusedBytes + verifiedNonReuseBytes;
            long downloaded = completedDownloadBytes;
            if (!activeDownloadHash.isEmpty() && !completedDownloads.contains(activeDownloadHash)) {
                downloaded +=
                        Math.min(activeDownloadReceived, plannedDownloadBytes.getOrDefault(activeDownloadHash, 0L));
            }
            downloaded = Math.min(downloaded, totalDownloadBytes);
            progress.accept(new Progress(
                    phase,
                    hash,
                    received,
                    total,
                    phase == Phase.VERIFIED ? total : 0,
                    verified,
                    taskTotal,
                    downloaded,
                    totalDownloadBytes));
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
                if (timeout != null) timeout.cancel(false);
            }
            // The worker owns transport teardown after its bounded connect/read returns. Closing
            // concurrently here can make it wait on the JDK keep-alive cleaner's second socket read,
            // and blocking teardown on the caller's timer delays other deadlines as well.
            return true;
        }

        /** Releases active references without closing a drained keep-alive socket. */
        private void detachResponse() {
            synchronized (control) {
                responseBody = null;
                connection = null;
            }
        }

        private void closeResponse() {
            final InputStream input;
            final HttpURLConnection opened;
            synchronized (control) {
                input = responseBody;
                opened = connection;
                responseBody = null;
                connection = null;
            }
            if (opened != null) opened.disconnect();
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                    /* Best-effort transport teardown. */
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
