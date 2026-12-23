package dev.turboism.mapping.verification;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

/**
 * Scoped archive cache that shares open {@link JarFile} handles and per-artifact verification
 * state across a startup phase and its worker threads without leaking file descriptors.
 */
public final class ArtifactJarSession implements AutoCloseable {

    private static final int MIN_VERIFICATION_WORKERS = 2;
    private static final int MAX_VERIFICATION_WORKERS = 4;
    private static final int VERIFICATION_QUEUE_CAPACITY = 256;
    private static final long LANE_SHUTDOWN_TIMEOUT_SECONDS = 30L;

    private static final ThreadLocal<Binding> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<SessionState> LANE_WORKER = new ThreadLocal<>();

    private final SessionState state;
    private final Binding previousBinding;
    private final boolean ownsState;
    private boolean closed;

    private ArtifactJarSession(final SessionState state, final Binding previousBinding, final boolean ownsState) {
        this.state = state;
        this.previousBinding = previousBinding;
        this.ownsState = ownsState;
    }

    /**
     * Opens or joins the current thread's archive session.
     *
     * @return a session handle that releases every cached archive when the outermost scope closes
     */
    public static ArtifactJarSession open() {
        final Binding existing = CURRENT.get();
        if (existing != null) {
            existing.depth++;
            return new ArtifactJarSession(existing.state, null, false);
        }
        final SessionState created = new SessionState();
        CURRENT.set(new Binding(created));
        return new ArtifactJarSession(created, null, true);
    }

    /**
     * Captures the active session state so worker threads can share open archives and caches.
     *
     * @return opaque scope token, or {@code null} when no session is active on the calling thread
     */
    public static Scope capture() {
        final Binding existing = CURRENT.get();
        return existing == null ? null : new Scope(existing.state);
    }

    /**
     * Binds a captured parent session onto the calling worker thread, or opens a local session when
     * {@code scope} is {@code null}.
     *
     * <p>Closing a joined handle detaches the worker thread without closing parent-owned archives.</p>
     *
     * @param scope captured parent scope, or {@code null}
     * @return closeable session binding for the calling thread
     */
    public static ArtifactJarSession join(final Scope scope) {
        if (scope == null) {
            return open();
        }
        final Binding previous = CURRENT.get();
        CURRENT.set(new Binding(scope.state));
        return new ArtifactJarSession(scope.state, previous, false);
    }

    /**
     * Returns an open, non-verifying {@link JarFile} handle for {@code artifact}.
     *
     * <p>When a session is active on this thread, the returned handle borrows the session's cached
     * archive as long as the file stamp stays unchanged. Outside a session, closing the returned
     * handle closes the underlying archive immediately.</p>
     *
     * @param artifact JAR path to open
     * @return a closeable handle to the open archive
     * @throws IOException when the archive cannot be resolved or opened
     */
    public static JarHandle openJar(final Path artifact) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final Binding active = CURRENT.get();
        if (active == null) {
            return new JarHandle(new JarFile(artifact.toFile(), false), true);
        }
        final CachedArchive cached = active.state.acquire(artifact);
        return new JarHandle(cached.jar, false);
    }

    /**
     * Returns the lazily created, bounded verification worker lane owned by the active session,
     * or {@code null} when no session is active on the calling thread.
     *
     * <p>The lane is shut down automatically when the outermost {@link ArtifactJarSession} closes.
     * Callers must never shut down the returned executor.</p>
     *
     * @return the shared session worker lane, or {@code null} outside a session
     */
    public static ExecutorService verificationLane() {
        final Binding active = CURRENT.get();
        return active == null ? null : active.state.verificationLane();
    }

    /**
     * Reports whether the calling thread is already executing on a worker of the active session's
     * verification lane, so nested verification steps run inline instead of deadlocking the pool.
     *
     * @return {@code true} when already running on the active session's verification lane
     */
    public static boolean isVerificationLaneWorker() {
        final Binding active = CURRENT.get();
        return active != null && LANE_WORKER.get() == active.state;
    }

    /**
     * Returns the session-scoped class-metadata map for {@code artifact}, or a fresh map when no
     * session is active.
     */
    static Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache(final Path artifact) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return new HashMap<>();
        }
        return active.state.acquire(artifact).metadataCache;
    }

    /**
     * Returns the session-scoped attested-owner set for {@code artifact} and {@code hostClassLoader},
     * or {@code null} when no session is active.
     */
    static Set<String> attestedOwners(final Path artifact, final ClassLoader hostClassLoader) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return null;
        }
        final CachedArchive cached = active.state.acquire(artifact);
        return cached.attestedOwners(hostClassLoader);
    }

    /**
     * Reports whether {@code ownerInternalName} already passed attestation for {@code artifact}
     * and {@code hostClassLoader} in the active session.
     */
    static boolean isOwnerAttested(
            final Path artifact, final ClassLoader hostClassLoader, final String ownerInternalName) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return false;
        }
        final CachedArchive cached = active.state.acquire(artifact);
        final Set<String> attested = cached.attestedOwnersByLoader.get(hostClassLoader);
        return attested != null && attested.contains(ownerInternalName);
    }

    /**
     * Records a successful owner attestation inside the active session so sibling slices skip
     * redundant byte comparisons against the same archive snapshot.
     */
    static void markOwnerAttested(
            final Path artifact, final ClassLoader hostClassLoader, final String ownerInternalName) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return;
        }
        final CachedArchive cached = active.state.acquire(artifact);
        cached.attestedOwners(hostClassLoader).add(ownerInternalName);
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        if (!ownsState) {
            final Binding current = CURRENT.get();
            if (current != null && current.state == state && previousBinding == null && current.depth > 1) {
                current.depth--;
                return;
            }
            if (previousBinding == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previousBinding);
            }
            return;
        }
        CURRENT.remove();
        state.closeAll();
    }

    /** Opaque handle representing a parent thread's active archive session. */
    public static final class Scope {
        private final SessionState state;

        private Scope(final SessionState state) {
            this.state = state;
        }
    }

    /** Closeable wrapper around a borrowed or standalone {@link JarFile}. */
    public static final class JarHandle implements AutoCloseable {
        private final JarFile jar;
        private final boolean closeUnderlying;
        private boolean closed;

        private JarHandle(final JarFile jar, final boolean closeUnderlying) {
            this.jar = jar;
            this.closeUnderlying = closeUnderlying;
        }

        /** @return the open archive */
        public JarFile jar() {
            return jar;
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            if (closeUnderlying) {
                jar.close();
            }
        }
    }

    private static final class Binding {
        private final SessionState state;
        private int depth = 1;

        private Binding(final SessionState state) {
            this.state = state;
        }
    }

    private static final class SessionState {
        private final Map<Path, CachedArchive> archives = new ConcurrentHashMap<>();
        private final Object lifecycleLock = new Object();
        private ExecutorService verificationLane;
        private boolean closed;

        private ExecutorService verificationLane() {
            synchronized (lifecycleLock) {
                if (closed) {
                    throw new IllegalStateException("ArtifactJarSession is closed");
                }
                if (verificationLane == null) {
                    final int workers = Math.max(
                            MIN_VERIFICATION_WORKERS,
                            Math.min(
                                    MAX_VERIFICATION_WORKERS,
                                    Runtime.getRuntime().availableProcessors()));
                    final ThreadFactory base =
                            RuntimeThreads.daemonThreads("turboism-verify", () -> LANE_WORKER.set(this));
                    final ClassLoader contextLoader = RuntimeThreads.contextClassLoader(ArtifactJarSession.class);
                    final ThreadFactory threadFactory = runnable -> {
                        final Thread thread = base.newThread(runnable);
                        thread.setContextClassLoader(contextLoader);
                        return thread;
                    };
                    verificationLane = RuntimeThreads.fixedLane(workers, VERIFICATION_QUEUE_CAPACITY, threadFactory);
                }
                return verificationLane;
            }
        }

        private CachedArchive acquire(final Path artifact) throws IOException {
            final Path realPath = artifact.toRealPath();
            final ArchiveStamp stamp = ArchiveStamp.from(realPath);
            final CachedArchive fast = archives.get(realPath);
            if (fast != null && fast.stamp.equals(stamp)) {
                return fast;
            }
            synchronized (lifecycleLock) {
                final CachedArchive existing = archives.get(realPath);
                if (existing != null && existing.stamp.equals(stamp)) {
                    return existing;
                }
                if (existing != null) {
                    archives.remove(realPath);
                    existing.close();
                }
                final CachedArchive opened = new CachedArchive(stamp, new JarFile(realPath.toFile(), false));
                archives.put(realPath, opened);
                return opened;
            }
        }

        private void closeAll() throws IOException {
            Throwable failure = null;
            final ExecutorService laneToShutdown;
            synchronized (lifecycleLock) {
                closed = true;
                laneToShutdown = verificationLane;
                verificationLane = null;
            }
            if (laneToShutdown != null) {
                try {
                    shutdownLane(laneToShutdown);
                } catch (RuntimeException | Error error) {
                    // @containment-exempt: cached archives still close before rethrowing with fatal prioritized
                    failure = FatalErrors.mergeForCleanup(failure, error);
                }
            }
            synchronized (lifecycleLock) {
                for (final CachedArchive archive : archives.values()) {
                    try {
                        archive.close();
                    } catch (IOException | RuntimeException | Error error) {
                        // @containment-exempt: every cached archive closes before rethrowing with fatal prioritized
                        failure = FatalErrors.mergeForCleanup(failure, error);
                    }
                }
                archives.clear();
            }
            if (failure != null) {
                if (failure instanceof IOException ioe) {
                    throw ioe;
                }
                if (failure instanceof Error err) {
                    throw err;
                }
                throw (RuntimeException) failure;
            }
        }

        private static void shutdownLane(final ExecutorService lane) {
            lane.shutdown();
            try {
                if (!lane.awaitTermination(LANE_SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    lane.shutdownNow();
                }
            } catch (InterruptedException interrupted) {
                lane.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class CachedArchive implements AutoCloseable {
        private final ArchiveStamp stamp;
        private final JarFile jar;
        private final Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache = new ConcurrentHashMap<>();
        private final Map<ClassLoader, Set<String>> attestedOwnersByLoader =
                Collections.synchronizedMap(new IdentityHashMap<>());

        private CachedArchive(final ArchiveStamp stamp, final JarFile jar) {
            this.stamp = stamp;
            this.jar = jar;
        }

        private Set<String> attestedOwners(final ClassLoader hostClassLoader) {
            synchronized (attestedOwnersByLoader) {
                return attestedOwnersByLoader.computeIfAbsent(
                        hostClassLoader, ignored -> ConcurrentHashMap.newKeySet());
            }
        }

        @Override
        public void close() throws IOException {
            try {
                jar.close();
            } finally {
                metadataCache.clear();
                attestedOwnersByLoader.clear();
            }
        }
    }

    private record ArchiveStamp(long size, FileTime modified, Object fileKey) {
        private static ArchiveStamp from(final Path path) throws IOException {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            return new ArchiveStamp(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
        }
    }
}
