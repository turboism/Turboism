package dev.turboism.psd;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Per-plugin event-driven save observation hub backed by one shared {@link WatchService} and a
 * bounded non-timer verification worker pool.
 *
 * <p>Each active {@link PsdTemporaryFile} registers its private directory for {@code ENTRY_CREATE},
 * {@code ENTRY_MODIFY}, and {@code OVERFLOW}. Events are filtered to the handle's exact target
 * {@link PsdTemporaryFile#fileName()} or {@code OVERFLOW}, so staged {@code revision-*.psd} copies
 * written in the same directory never trigger self-referential checks. When no handles have pending
 * quiet windows, the watch thread blocks in {@link WatchService#take()} with zero disk reads and
 * zero hashing. Burst events coalesce per handle via {@link WatchService#poll(long, TimeUnit)}
 * until the 750ms quiet window expires, then dispatch to a bounded {@link RuntimeThreads#fixedLane}
 * worker pool with per-handle serialization so two checks for one handle never interleave and
 * hashing a large PSD never starves other open handles.</p>
 *
 * <p>This hub never deletes files, never imports anything, and never uses polling timers.</p>
 */
final class PsdWatchHub implements AutoCloseable {
    static final int DEFAULT_WORKER_COUNT = 2;
    static final int DEFAULT_QUEUE_CAPACITY = PsdEditRegistry.MAX_HANDLES * 2;
    static final Duration DEFAULT_QUIET_WINDOW = PsdSaveDebouncer.DEFAULT_QUIET_WINDOW;
    static final int MAX_TRANSIENT_IO_RETRIES = 5;
    static final Duration INITIAL_RETRY_BACKOFF = Duration.ofMillis(500);
    static final Duration MAX_RETRY_BACKOFF = Duration.ofSeconds(4);

    private static final long INITIAL_RETRY_BACKOFF_NANOS = INITIAL_RETRY_BACKOFF.toNanos();
    private static final long MAX_RETRY_BACKOFF_NANOS = MAX_RETRY_BACKOFF.toNanos();
    private static final int MAX_BACKOFF_SHIFT = 30;

    private final String pluginId;
    private final WatchServiceFactory watchServiceFactory;
    private final DirectoryRegistrar directoryRegistrar;
    private final LongSupplier nanoClock;
    private final long quietNanos;
    private final ExecutorService verificationPool;
    private final boolean ownsVerificationPool;
    private final DigestChecker digestChecker;
    private final SnapshotCapturer snapshotCapturer;

    private final Object lifecycleLock = new Object();
    private final Object watchLock = new Object();
    private final IdentityHashMap<WatchKey, HandleWatch> watchesByKey = new IdentityHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private WatchService watchService;
    private volatile Thread watchThread;
    // Guarded by watchLock.
    private boolean retryWakeRequested;

    PsdWatchHub(final String pluginId) {
        this(
                pluginId,
                directory -> directory.getFileSystem().newWatchService(),
                PsdWatchHub::defaultRegister,
                System::nanoTime,
                DEFAULT_QUIET_WINDOW,
                RuntimeThreads.fixedLane(
                        DEFAULT_WORKER_COUNT,
                        DEFAULT_QUEUE_CAPACITY,
                        new PsdVerifyThreadFactory(Requirements.text(pluginId, "pluginId"))),
                true,
                PsdStableSnapshot::digestIfMetadataChanged,
                PsdStableSnapshot::capture);
    }

    /** Test-only composition seam for deterministic fake WatchService and clock injection. */
    PsdWatchHub(
            final String pluginId,
            final WatchServiceFactory watchServiceFactory,
            final DirectoryRegistrar directoryRegistrar,
            final LongSupplier nanoClock,
            final Duration quietWindow,
            final ExecutorService verificationPool,
            final boolean ownsVerificationPool,
            final DigestChecker digestChecker,
            final SnapshotCapturer snapshotCapturer) {
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.watchServiceFactory = Objects.requireNonNull(watchServiceFactory, "watchServiceFactory");
        this.directoryRegistrar = Objects.requireNonNull(directoryRegistrar, "directoryRegistrar");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.quietNanos = Objects.requireNonNull(quietWindow, "quietWindow").toNanos();
        if (this.quietNanos <= 0L) {
            throw new IllegalArgumentException("quietWindow must be positive");
        }
        this.verificationPool = Objects.requireNonNull(verificationPool, "verificationPool");
        this.ownsVerificationPool = ownsVerificationPool;
        this.digestChecker = Objects.requireNonNull(digestChecker, "digestChecker");
        this.snapshotCapturer = Objects.requireNonNull(snapshotCapturer, "snapshotCapturer");
    }

    /**
     * Registers one handle's private directory with the shared {@link WatchService} and dispatches
     * one immediate metadata-gated verification pass to catch pre-registration saves.
     */
    WatchRegistration register(
            final PsdTemporaryFile allocation,
            final String baselineDigest,
            final PsdStableSnapshot.FileMetadata baselineMetadata,
            final Publisher publisher)
            throws IOException {
        Objects.requireNonNull(allocation, "allocation");
        requireDigest(baselineDigest);
        Objects.requireNonNull(publisher, "publisher");
        if (closed.get()) {
            throw new IllegalStateException("PSD watch hub is closed");
        }
        final Path directory = allocation.validatedDirectory();
        final WatchService service = ensureWatchServiceStarted(directory);
        final WatchKey key = directoryRegistrar.register(directory, service);
        final HandleWatch entry = new HandleWatch(allocation, key, baselineDigest, baselineMetadata, publisher);
        synchronized (watchLock) {
            if (closed.get()) {
                key.cancel();
                throw new IllegalStateException("PSD watch hub is closed");
            }
            watchesByKey.put(key, entry);
        }
        // Catch any save that landed between baseline capture and directory registration.
        entry.requestVerification();
        return () -> unregister(entry);
    }

    /**
     * Stops watching all handles, closes the shared {@link WatchService}, and shuts down the
     * verification pool without deleting any temporary or staged files.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final List<HandleWatch> activeWatches;
        synchronized (watchLock) {
            activeWatches = new ArrayList<>(watchesByKey.values());
            watchesByKey.clear();
        }
        for (final HandleWatch entry : activeWatches) {
            entry.close();
            entry.key.cancel();
        }
        final WatchService serviceToClose;
        synchronized (lifecycleLock) {
            serviceToClose = watchService;
            watchService = null;
        }
        closeQuietly(serviceToClose);
        if (ownsVerificationPool) {
            verificationPool.shutdown();
        }
    }

    private WatchService ensureWatchServiceStarted(final Path directory) throws IOException {
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new IllegalStateException("PSD watch hub is closed");
            }
            if (watchService == null) {
                final WatchService created =
                        Objects.requireNonNull(watchServiceFactory.open(directory), "watchServiceFactory result");
                watchService = created;
                final ThreadFactory factory = new PsdWatchThreadFactory(pluginId);
                watchThread = factory.newThread(() -> watchLoop(created));
                watchThread.start();
            }
            return watchService;
        }
    }

    private void unregister(final HandleWatch entry) {
        entry.close();
        synchronized (watchLock) {
            watchesByKey.remove(entry.key, entry);
        }
        entry.key.cancel();
    }

    private void watchLoop(final WatchService service) {
        try {
            while (!closed.get()) {
                try {
                    WatchKey ready;
                    while (!closed.get() && (ready = service.poll()) != null) {
                        processKey(ready);
                    }
                    final long waitNanos = dispatchSettledAndComputeWaitNanos();
                    if (closed.get()) {
                        break;
                    }
                    final WatchKey key;
                    if (waitNanos < 0L) {
                        key = service.take();
                    } else if (waitNanos == 0L) {
                        continue;
                    } else {
                        key = service.poll(waitNanos, TimeUnit.NANOSECONDS);
                    }
                    if (key != null) {
                        processKey(key);
                    }
                } catch (InterruptedException interrupted) {
                    final boolean wakeForRetry;
                    synchronized (watchLock) {
                        wakeForRetry = !closed.get() && retryWakeRequested;
                        if (wakeForRetry) {
                            retryWakeRequested = false;
                            Thread.interrupted();
                        }
                    }
                    if (!wakeForRetry) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        } catch (ClosedWatchServiceException expectedOnClose) {
            // Expected when close() terminates the shared WatchService.
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    "psd-watch",
                    "PSD watch loop stopped safely ("
                            + failure.getClass().getSimpleName()
                            + "): "
                            + failure.getMessage());
        }
    }

    private void processKey(final WatchKey key) {
        final HandleWatch entry;
        synchronized (watchLock) {
            entry = watchesByKey.get(key);
        }
        final List<WatchEvent<?>> events = key.pollEvents();
        if (entry != null && !entry.isClosed() && matchesTargetOrOverflow(events, entry.targetFileName)) {
            final long deadline = nanoClock.getAsLong() + quietNanos;
            synchronized (watchLock) {
                if (!entry.isClosed() && watchesByKey.get(key) == entry) {
                    entry.pending = true;
                    entry.deadlineNanos = deadline;
                    entry.transientRetryAttempts = 0;
                }
            }
        }
        if (!key.reset()) {
            synchronized (watchLock) {
                if (entry != null) {
                    watchesByKey.remove(key, entry);
                } else {
                    watchesByKey.remove(key);
                }
            }
        }
    }

    private long dispatchSettledAndComputeWaitNanos() {
        final long now = nanoClock.getAsLong();
        final List<HandleWatch> due = new ArrayList<>();
        boolean hasPending = false;
        long minRemaining = Long.MAX_VALUE;
        synchronized (watchLock) {
            if (retryWakeRequested) {
                retryWakeRequested = false;
                Thread.interrupted();
            }
            for (final HandleWatch entry : watchesByKey.values()) {
                if (entry.isClosed() || !entry.pending) {
                    continue;
                }
                final long remaining = entry.deadlineNanos - now;
                if (remaining <= 0L) {
                    entry.pending = false;
                    due.add(entry);
                } else {
                    hasPending = true;
                    if (remaining < minRemaining) {
                        minRemaining = remaining;
                    }
                }
            }
        }
        for (final HandleWatch entry : due) {
            entry.requestVerification();
        }
        return hasPending ? minRemaining : -1L;
    }

    static long retryBackoffNanos(final int attemptIndex) {
        final long multiplier = 1L << Math.min(attemptIndex, MAX_BACKOFF_SHIFT);
        final long scaled = INITIAL_RETRY_BACKOFF_NANOS * multiplier;
        return scaled <= 0L ? MAX_RETRY_BACKOFF_NANOS : Math.min(scaled, MAX_RETRY_BACKOFF_NANOS);
    }

    private static boolean matchesTargetOrOverflow(final List<WatchEvent<?>> events, final String targetFileName) {
        for (final WatchEvent<?> event : events) {
            if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                return true;
            }
            final Object context = event.context();
            if (context instanceof Path changed) {
                final Path fileName = changed.getFileName();
                if (fileName != null && targetFileName.equals(fileName.toString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static WatchKey defaultRegister(final Path directory, final WatchService watchService) throws IOException {
        return directory.register(
                watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.OVERFLOW);
    }

    private static void closeQuietly(final WatchService service) {
        if (service == null) {
            return;
        }
        try {
            service.close();
        } catch (IOException ignored) {
            // Best-effort cleanup on shutdown; never delete any files.
        }
    }

    private static void requireDigest(final String digest) {
        Objects.requireNonNull(digest, "baselineDigest");
        if (!digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("baseline digest must be a lowercase SHA-256 digest");
        }
    }

    private final class HandleWatch {
        private final PsdTemporaryFile allocation;
        private final String targetFileName;
        private final WatchKey key;
        private final Publisher publisher;
        private final AtomicBoolean handleClosed = new AtomicBoolean(false);

        // Guarded by watchLock.
        private boolean pending;
        private long deadlineNanos;
        private int transientRetryAttempts;

        // Guarded by this (HandleWatch monitor) for per-handle serialization.
        private boolean running;
        private boolean rerunRequested;

        // Accessed exclusively from the serialized per-handle verification worker.
        private String lastNotifiedDigest;
        private PsdStableSnapshot.FileMetadata lastVerifiedMetadata;

        private HandleWatch(
                final PsdTemporaryFile allocation,
                final WatchKey key,
                final String baselineDigest,
                final PsdStableSnapshot.FileMetadata baselineMetadata,
                final Publisher publisher) {
            this.allocation = allocation;
            this.targetFileName = allocation.fileName();
            this.key = key;
            this.lastNotifiedDigest = baselineDigest;
            this.lastVerifiedMetadata = baselineMetadata;
            this.publisher = publisher;
        }

        private boolean isClosed() {
            return handleClosed.get() || closed.get();
        }

        private void close() {
            handleClosed.set(true);
            synchronized (watchLock) {
                pending = false;
                transientRetryAttempts = 0;
            }
            synchronized (this) {
                rerunRequested = false;
            }
        }

        private void resetTransientRetries() {
            synchronized (watchLock) {
                transientRetryAttempts = 0;
            }
        }

        /**
         * Arms one bounded backoff retry on transient I/O locks so external editors that release a
         * file lock without emitting another OS modify event still publish once readable.
         */
        private void scheduleTransientRetry() {
            final long now = nanoClock.getAsLong();
            synchronized (watchLock) {
                if (isClosed() || watchesByKey.get(key) != this) {
                    return;
                }
                if (transientRetryAttempts >= MAX_TRANSIENT_IO_RETRIES) {
                    return;
                }
                final int attemptIndex = transientRetryAttempts++;
                final long retryDeadline = now + retryBackoffNanos(attemptIndex);
                if (!pending || retryDeadline < deadlineNanos) {
                    pending = true;
                    deadlineNanos = retryDeadline;
                }
                final Thread targetThread = watchThread;
                if (targetThread != null && targetThread != Thread.currentThread()) {
                    retryWakeRequested = true;
                    targetThread.interrupt();
                }
            }
        }

        private void requestVerification() {
            synchronized (this) {
                if (isClosed()) {
                    return;
                }
                if (running) {
                    rerunRequested = true;
                    return;
                }
                running = true;
            }
            try {
                verificationPool.execute(this::runSerialized);
            } catch (RejectedExecutionException rejected) {
                synchronized (this) {
                    running = false;
                    rerunRequested = false;
                }
            }
        }

        private void runSerialized() {
            boolean completedNormally = false;
            try {
                while (true) {
                    if (isClosed()) {
                        return;
                    }
                    verifyOnce();
                    synchronized (this) {
                        if (isClosed() || !rerunRequested) {
                            running = false;
                            rerunRequested = false;
                            completedNormally = true;
                            return;
                        }
                        rerunRequested = false;
                    }
                }
            } finally {
                if (!completedNormally) {
                    synchronized (this) {
                        running = false;
                        rerunRequested = false;
                    }
                }
            }
        }

        private void verifyOnce() {
            final Optional<PsdStableSnapshot.VerifiedDigest> changed;
            try {
                changed = digestChecker.check(allocation, lastVerifiedMetadata);
            } catch (IOException transientObservationFailure) {
                // External PSD editors on Windows can hold an exclusive file lock past the quiet
                // window and close without another OS modify event; retry with bounded backoff.
                scheduleTransientRetry();
                return;
            } catch (RuntimeException observationFailure) {
                // Non-I/O observation failures keep last verified state unchanged until a later event.
                return;
            }
            if (changed.isEmpty() || isClosed()) {
                resetTransientRetries();
                return;
            }
            final PsdStableSnapshot.VerifiedDigest verified = changed.get();
            if (lastNotifiedDigest.equals(verified.sha256())) {
                // Content matches the last published digest (e.g. touch or identical re-save):
                // update metadata gate so repeated unchanged notifications skip SHA-256.
                lastVerifiedMetadata = verified.metadata();
                resetTransientRetries();
                return;
            }
            final PsdStableSnapshot.Snapshot snapshot;
            try {
                snapshot = snapshotCapturer.capture(allocation);
            } catch (IOException transientStagingFailure) {
                // File moved or stayed locked while staging; retry with bounded backoff.
                scheduleTransientRetry();
                return;
            } catch (RuntimeException stagingFailure) {
                return;
            }
            if (isClosed()) {
                resetTransientRetries();
                return;
            }
            if (lastNotifiedDigest.equals(snapshot.sha256())) {
                lastVerifiedMetadata = snapshot.sourceMetadata();
                resetTransientRetries();
                return;
            }
            try {
                publisher.publish(snapshot);
                lastNotifiedDigest = snapshot.sha256();
                lastVerifiedMetadata = snapshot.sourceMetadata();
                resetTransientRetries();
            } catch (IOException | RuntimeException publishFailure) {
                // Revoked handle or transient publication failure: leave state unconfirmed so
                // future events can retry; never delete the staged file.
            }
        }
    }

    /** Publishes one staged stable revision; the handle owns authorization and token issuance. */
    @FunctionalInterface
    interface Publisher {
        void publish(PsdStableSnapshot.Snapshot snapshot) throws IOException;
    }

    /** Cancels one handle's directory watch without closing the shared hub or deleting any files. */
    @FunctionalInterface
    interface WatchRegistration extends AutoCloseable {
        @Override
        void close();
    }

    /** Opens the shared {@link WatchService} for this hub; injectable in tests. */
    @FunctionalInterface
    interface WatchServiceFactory {
        WatchService open(Path directory) throws IOException;
    }

    /** Registers a handle's private directory on the hub's {@link WatchService}; injectable in tests. */
    @FunctionalInterface
    interface DirectoryRegistrar {
        WatchKey register(Path directory, WatchService watchService) throws IOException;
    }

    /** Metadata-gated digest check seam; injectable in tests. */
    @FunctionalInterface
    interface DigestChecker {
        Optional<PsdStableSnapshot.VerifiedDigest> check(
                PsdTemporaryFile allocation, PsdStableSnapshot.FileMetadata lastVerified) throws IOException;
    }

    /** Bounded snapshot staging seam; injectable in tests. */
    @FunctionalInterface
    interface SnapshotCapturer {
        PsdStableSnapshot.Snapshot capture(PsdTemporaryFile allocation) throws IOException;
    }

    private static final class PsdWatchThreadFactory implements ThreadFactory {
        private final ThreadFactory delegate;

        private PsdWatchThreadFactory(final String pluginId) {
            this.delegate = RuntimeThreads.daemonThreadsWithFixedName(
                    "turboism.psd-watch." + RuntimeThreads.sanitizeNameFragment(pluginId));
        }

        @Override
        public Thread newThread(final Runnable task) {
            return delegate.newThread(task);
        }
    }

    private static final class PsdVerifyThreadFactory implements ThreadFactory {
        private final ThreadFactory delegate;

        private PsdVerifyThreadFactory(final String pluginId) {
            this.delegate = RuntimeThreads.daemonThreads(
                    "turboism.psd-verify." + RuntimeThreads.sanitizeNameFragment(pluginId));
        }

        @Override
        public Thread newThread(final Runnable task) {
            return delegate.newThread(task);
        }
    }
}
