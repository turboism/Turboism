package dev.turboism.mapping.verification.jar;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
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
            return new JarHandle(new JarFile(artifact.toFile(), false), null, true);
        }
        final CachedArchive cached = active.state.acquire(artifact);
        return new JarHandle(cached.jar, cached, false);
    }

    /**
     * Reads the uncompressed bytes of {@code entryName} from {@code jar}, reusing the active
     * session's per-archive bytecode cache when {@code jar} belongs to the current
     * {@link ArtifactJarSession}.
     *
     * <p>Returned arrays are defensive copies so callers cannot mutate cached entries. Returns
     * {@code null} when {@code entryName} does not exist in {@code jar}.</p>
     *
     * @param jar open archive to read from
     * @param entryName JAR entry path (e.g. {@code com/example/Foo.class})
     * @return a defensive copy of the entry bytes, or {@code null} if absent
     * @throws IOException when reading the entry from the archive fails
     */
    public static byte[] readClassBytes(final JarFile jar, final String entryName) throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(entryName, "entryName");
        final Binding active = CURRENT.get();
        if (active != null) {
            final CachedArchive cached = active.state.findByJar(jar);
            if (cached != null) {
                return cached.readClassBytes(entryName);
            }
        }
        return readEntryUncached(jar, entryName);
    }

    /**
     * Checks whether {@code entryName} exists in {@code jar} without decompressing or cloning entry
     * bytes.
     *
     * <p>When {@code jar} belongs to the active {@link ArtifactJarSession}, already-cached entries
     * resolve in-memory without touching the archive central directory.</p>
     *
     * @param jar open archive to inspect
     * @param entryName JAR entry path (e.g. {@code com/example/Foo.class})
     * @return {@code true} when {@code entryName} exists in {@code jar}
     * @throws IOException when the cached archive is closed
     */
    public static boolean hasClassEntry(final JarFile jar, final String entryName) throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(entryName, "entryName");
        final Binding active = CURRENT.get();
        if (active != null) {
            final CachedArchive cached = active.state.findByJar(jar);
            if (cached != null) {
                return cached.hasClassEntry(entryName);
            }
        }
        return jar.getJarEntry(entryName) != null;
    }

    /**
     * Read-only zero-copy access to cached entry bytes for trusted verification callers (such as
     * ASM/classfile header parsing, method-shape comparison, and byte attestation) that never
     * mutate the returned array.
     *
     * <p>Callers MUST NOT modify the returned {@code byte[]} or expose it to untrusted or mutating
     * code. Returns {@code null} when {@code entryName} does not exist in {@code jar}.</p>
     *
     * @param jar open archive to read from
     * @param entryName JAR entry path (e.g. {@code com/example/Foo.class})
     * @return read-only entry bytes, or {@code null} if absent
     * @throws IOException when reading the entry from the archive fails
     */
    public static byte[] readClassBytesReadOnly(final JarFile jar, final String entryName) throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(entryName, "entryName");
        final Binding active = CURRENT.get();
        if (active != null) {
            final CachedArchive cached = active.state.findByJar(jar);
            if (cached != null) {
                return cached.readClassBytesRaw(entryName);
            }
        }
        return readEntryUncached(jar, entryName);
    }

    /**
     * Reads the uncompressed bytes of {@code entryName} from {@code artifact}, reusing the active
     * session's per-archive bytecode cache when a session is open on the calling thread.
     *
     * @param artifact JAR path to read from
     * @param entryName JAR entry path (e.g. {@code com/example/Foo.class})
     * @return a defensive copy of the entry bytes, or {@code null} if absent
     * @throws IOException when opening or reading the archive fails
     */
    public static byte[] readClassBytes(final Path artifact, final String entryName) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(entryName, "entryName");
        final Binding active = CURRENT.get();
        if (active == null) {
            try (JarFile standalone = new JarFile(artifact.toFile(), false)) {
                return readEntryUncached(standalone, entryName);
            }
        }
        final CachedArchive cached = active.state.acquire(artifact);
        return cached.readClassBytes(entryName);
    }

    /**
     * Diagnostic helper returning the number of underlying JAR stream reads for {@code artifact}.
     *
     * @param artifact path to the host JAR artifact
     * @return number of stream reads performed in the active session, or {@code 0} outside a session
     * @throws IOException if the artifact cannot be resolved
     */
    public static int classByteStreamReads(final Path artifact) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return 0;
        }
        return active.state.acquire(artifact).streamReadCount.get();
    }

    private static byte[] readEntryUncached(final JarFile jar, final String entryName) throws IOException {
        final JarEntry entry = jar.getJarEntry(entryName);
        if (entry == null) {
            return null;
        }
        try (InputStream input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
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
     * Returns the session-scoped verified digest snapshot for {@code artifact} when a session is
     * active on the calling thread, or {@code null} outside a session.
     *
     * <p>On repeated calls within the same session while {@code ArchiveStamp} is unchanged, this
     * returns the bound {@link HostArtifactDigest} without reopening a {@code FileChannel} for
     * edge-byte sampling.</p>
     *
     * @param artifact path to the host JAR artifact
     * @return the cached artifact digest, or {@code null} outside an active session
     * @throws IOException if the artifact cannot be inspected
     */
    public static HostArtifactDigest cachedDigest(final Path artifact) throws IOException {
        return cachedDigest(artifact, HostArtifactDigestCache.shared());
    }

    /**
     * Test seam allowing deterministic verification with an injected {@link HostArtifactDigestCache}.
     *
     * @param artifact path to the host JAR artifact
     * @param cache digest cache instance to consult
     * @return the cached artifact digest, or {@code null} outside an active session
     * @throws IOException if the artifact cannot be inspected
     */
    public static HostArtifactDigest cachedDigest(final Path artifact, final HostArtifactDigestCache cache)
            throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(cache, "cache");
        final Binding active = CURRENT.get();
        if (active == null) {
            return null;
        }
        return active.state.cachedDigest(artifact, cache);
    }

    /**
     * Returns the verified digest for {@code artifact}, reusing the active session's bound
     * digest snapshot while {@code ArchiveStamp} is unchanged.
     *
     * <p>When no session is active on the calling thread, this delegates directly to
     * {@link HostArtifactDigestCache#digestEntry(Path)} so every outside-session call performs
     * full symlink, attribute, and edge-byte {@code FileStamp} verification.</p>
     *
     * @param artifact path to the host JAR artifact
     * @return the verified artifact digest
     * @throws IOException if the artifact cannot be read or fingerprinted
     */
    public static HostArtifactDigest verifyCachedDigest(final Path artifact) throws IOException {
        return verifyCachedDigest(artifact, HostArtifactDigestCache.shared());
    }

    /**
     * Test seam for session-aware verification against an injected {@link HostArtifactDigestCache}.
     *
     * @param artifact path to the host JAR artifact
     * @param cache digest cache instance to consult
     * @return the verified artifact digest
     * @throws IOException if the artifact cannot be read or fingerprinted
     */
    public static HostArtifactDigest verifyCachedDigest(final Path artifact, final HostArtifactDigestCache cache)
            throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(cache, "cache");
        final Binding active = CURRENT.get();
        if (active != null) {
            return active.state.cachedDigest(artifact, cache);
        }
        return cache.digestEntry(artifact).digest();
    }

    /**
     * Returns the session-scoped thread-safe class-metadata cache for {@code jar}, or a fresh
     * {@link ConcurrentHashMap} when no session is active or {@code jar} is not session-managed.
     *
     * <p>The returned map stores only verified classfile metadata parsed from {@code jar} and does
     * not permit {@code null} keys or values.</p>
     *
     * @param jar open archive whose session metadata cache should be returned
     * @return session-scoped {@link ConcurrentHashMap} of parsed class metadata keyed by internal name
     */
    public static Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache(final JarFile jar) {
        Objects.requireNonNull(jar, "jar");
        final Binding active = CURRENT.get();
        if (active != null) {
            final CachedArchive cached = active.state.findByJar(jar);
            if (cached != null) {
                return cached.metadataCache;
            }
        }
        return new ConcurrentHashMap<>();
    }

    /**
     * Returns the session-scoped class-metadata map for {@code artifact}, or a fresh map when no
     * session is active.
     *
     * @param artifact path to the host JAR artifact
     * @return mutable class-metadata cache for {@code artifact}
     * @throws IOException if the artifact cannot be resolved
     */
    public static Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache(final Path artifact)
            throws IOException {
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
     *
     * @param artifact path to the verified host JAR artifact
     * @param hostClassLoader host class loader being attested
     * @param ownerInternalName JVM internal name of the selector owner class
     * @return {@code true} if the owner is already attested in the active session
     * @throws IOException if the artifact cannot be resolved
     */
    public static boolean isOwnerAttested(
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
     *
     * @param artifact path to the verified host JAR artifact
     * @param hostClassLoader host class loader that was attested
     * @param ownerInternalName JVM internal name of the attested owner class
     * @throws IOException if the artifact cannot be resolved
     */
    public static void markOwnerAttested(
            final Path artifact, final ClassLoader hostClassLoader, final String ownerInternalName) throws IOException {
        final Binding active = CURRENT.get();
        if (active == null) {
            return;
        }
        final CachedArchive cached = active.state.acquire(artifact);
        cached.attestedOwners(hostClassLoader).add(ownerInternalName);
    }

    /**
     * Detaches this session from the calling thread and transfers ownership to a {@link Handoff}
     * token that another thread can claim via {@link Handoff#claim()}, or that can be closed on a
     * rollback path via {@link Handoff#close()}.
     *
     * <p>After this call returns, the calling thread's thread-local binding is restored to its
     * previous state and {@link #close()} on this handle becomes a no-op.</p>
     *
     * @return an unclaimed handoff token carrying this session's state
     * @throws IllegalStateException when this session handle is already closed
     */
    public Handoff detachForHandoff() {
        if (closed) {
            throw new IllegalStateException("ArtifactJarSession is already closed");
        }
        closed = true;
        if (!ownsState) {
            final Binding current = CURRENT.get();
            if (current != null && current.state == state && previousBinding == null && current.depth > 1) {
                current.depth--;
            } else if (previousBinding == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previousBinding);
            }
            return new Handoff(state, false);
        }
        if (previousBinding == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previousBinding);
        }
        return new Handoff(state, true);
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
        if (previousBinding == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previousBinding);
        }
        state.closeAll();
    }

    /**
     * Single-owner handoff token transferring an open {@link ArtifactJarSession} across threads
     * (for example from synchronous {@code premain} to the asynchronous bootstrap thread).
     *
     * <p>Call {@link #claim()} on the receiving thread to take ownership and bind the session to
     * that thread's thread-local, or {@link #close()} on rollback paths if the receiving thread
     * never started. Both operations are atomic and race-safe: closing a handoff after it has been
     * claimed is a no-op so the receiving thread retains exclusive ownership.</p>
     */
    public static final class Handoff implements AutoCloseable {
        private final SessionState state;
        private final boolean ownsState;
        private final AtomicBoolean transferred = new AtomicBoolean(false);

        private Handoff(final SessionState state, final boolean ownsState) {
            this.state = state;
            this.ownsState = ownsState;
        }

        /**
         * Claims this handed-off session on the calling thread.
         *
         * @return an {@link ArtifactJarSession} bound to the calling thread that owns and closes
         *     all cached archives when closed
         * @throws IllegalStateException when this handoff was already claimed or closed
         */
        public ArtifactJarSession claim() {
            if (!transferred.compareAndSet(false, true)) {
                throw new IllegalStateException("ArtifactJarSession handoff has already been claimed or closed");
            }
            final Binding previous = CURRENT.get();
            CURRENT.set(new Binding(state));
            return new ArtifactJarSession(state, previous, ownsState);
        }

        /**
         * Reports whether the underlying session state has been closed.
         *
         * @return {@code true} when all cached archives owned by this session have been closed
         */
        public boolean isClosed() {
            return state.isClosed();
        }

        /**
         * Closes the handed-off session if it has not yet been claimed. Idempotent.
         *
         * @throws IOException when closing a cached archive fails
         */
        @Override
        public void close() throws IOException {
            if (transferred.compareAndSet(false, true) && ownsState) {
                state.closeAll();
            }
        }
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
        private final CachedArchive cachedArchive;
        private final boolean closeUnderlying;
        private boolean closed;

        private JarHandle(final JarFile jar, final CachedArchive cachedArchive, final boolean closeUnderlying) {
            this.jar = jar;
            this.cachedArchive = cachedArchive;
            this.closeUnderlying = closeUnderlying;
        }

        /** @return the open archive */
        public JarFile jar() {
            return jar;
        }

        /**
         * Reads {@code entryName} through this handle, hitting the session bytecode cache when
         * backed by an active {@link ArtifactJarSession}.
         *
         * @param entryName JAR entry path (e.g. {@code com/example/Foo.class})
         * @return a defensive copy of the entry bytes, or {@code null} if absent
         * @throws IOException when reading the entry fails
         */
        public byte[] readClassBytes(final String entryName) throws IOException {
            Objects.requireNonNull(entryName, "entryName");
            if (closed) {
                throw new IOException("JarHandle is closed");
            }
            if (cachedArchive != null) {
                return cachedArchive.readClassBytes(entryName);
            }
            return readEntryUncached(jar, entryName);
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
        private final Map<JarFile, CachedArchive> archivesByJar = new ConcurrentHashMap<>();
        private final Map<Path, Path> realPathByNormalized = new ConcurrentHashMap<>();
        private final Map<Path, BoundDigest> digestSnapshots = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Path, PathLock> digestLocks = new ConcurrentHashMap<>();
        private final Object lifecycleLock = new Object();
        private ExecutorService verificationLane;
        private boolean closed;

        private CachedArchive findByJar(final JarFile jar) {
            return archivesByJar.get(jar);
        }

        private boolean isClosed() {
            synchronized (lifecycleLock) {
                return closed;
            }
        }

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

        private HostArtifactDigest cachedDigest(final Path artifact, final HostArtifactDigestCache cache)
                throws IOException {
            final ResolvedArchive resolved = resolveArchive(artifact);
            final Path realPath = resolved.realPath();
            final ArchiveStamp stamp = resolved.stamp();
            final HostArtifactDigest fast = lookupBoundDigest(realPath, stamp);
            if (fast != null) {
                return fast;
            }
            final PathLock lock = acquireDigestLock(realPath);
            try {
                synchronized (lock) {
                    final HostArtifactDigest existing = lookupBoundDigest(realPath, stamp);
                    if (existing != null) {
                        return existing;
                    }
                    final HostArtifactDigestCache.Entry measured = cache.digestEntry(realPath);
                    final ArchiveStamp boundStamp = ArchiveStamp.from(measured.stamp());
                    final BoundDigest snapshot = new BoundDigest(boundStamp, measured.stamp(), measured.digest());
                    bindDigestSnapshot(measured.realPath(), snapshot);
                    return measured.digest();
                }
            } finally {
                releaseDigestLock(realPath, lock);
            }
        }

        private HostArtifactDigest lookupBoundDigest(final Path realPath, final ArchiveStamp stamp) {
            final CachedArchive archive = archives.get(realPath);
            if (archive != null && archive.stamp.equals(stamp)) {
                final BoundDigest archiveDigest = archive.digestSnapshot;
                if (archiveDigest != null && archiveDigest.archiveStamp().equals(stamp)) {
                    return archiveDigest.digest();
                }
            }
            final BoundDigest snapshot = digestSnapshots.get(realPath);
            if (snapshot != null && snapshot.archiveStamp().equals(stamp)) {
                if (archive != null && archive.stamp.equals(stamp)) {
                    archive.digestSnapshot = snapshot;
                }
                return snapshot.digest();
            }
            return null;
        }

        private void bindDigestSnapshot(final Path realPath, final BoundDigest snapshot) {
            digestSnapshots.put(realPath, snapshot);
            final CachedArchive archive = archives.get(realPath);
            if (archive != null && archive.stamp.equals(snapshot.archiveStamp())) {
                archive.digestSnapshot = snapshot;
            }
        }

        private PathLock acquireDigestLock(final Path realPath) {
            return digestLocks.compute(realPath, (ignored, existing) -> {
                final PathLock lock = existing != null ? existing : new PathLock();
                lock.waiters++;
                return lock;
            });
        }

        private void releaseDigestLock(final Path realPath, final PathLock lock) {
            digestLocks.computeIfPresent(realPath, (ignored, existing) -> {
                if (existing != lock) {
                    return existing;
                }
                existing.waiters--;
                return existing.waiters == 0 ? null : existing;
            });
        }

        private ResolvedArchive resolveArchive(final Path artifact) throws IOException {
            final Path normalized = artifact.toAbsolutePath().normalize();
            final boolean symlink = Files.isSymbolicLink(normalized);
            Path realPath = symlink ? null : realPathByNormalized.get(normalized);
            if (realPath == null) {
                try {
                    realPath = artifact.toRealPath();
                } catch (IOException missing) {
                    realPathByNormalized.remove(normalized);
                    throw missing;
                }
                if (!symlink) {
                    realPathByNormalized.put(normalized, realPath);
                } else {
                    realPathByNormalized.remove(normalized);
                }
                return new ResolvedArchive(realPath, ArchiveStamp.from(realPath));
            }
            ArchiveStamp resolvedStamp = null;
            try {
                resolvedStamp = ArchiveStamp.from(normalized);
            } catch (IOException stalePath) {
                // Path may have been deleted or a parent directory symlink retargeted.
            }
            if (resolvedStamp != null) {
                final CachedArchive fastArchive = archives.get(realPath);
                if (fastArchive != null && fastArchive.stamp.equals(resolvedStamp)) {
                    return new ResolvedArchive(realPath, resolvedStamp);
                }
                final BoundDigest fastDigest = digestSnapshots.get(realPath);
                if (fastDigest != null && fastDigest.archiveStamp().equals(resolvedStamp)) {
                    return new ResolvedArchive(realPath, resolvedStamp);
                }
            }
            // Stamp changed or entry absent: re-resolve in case a parent directory symlink moved.
            final Path refreshedReal;
            try {
                refreshedReal = artifact.toRealPath();
            } catch (IOException missing) {
                realPathByNormalized.remove(normalized);
                throw missing;
            }
            if (!Files.isSymbolicLink(normalized)) {
                realPathByNormalized.put(normalized, refreshedReal);
            } else {
                realPathByNormalized.remove(normalized);
            }
            final ArchiveStamp refreshedStamp = (resolvedStamp != null && refreshedReal.equals(realPath))
                    ? resolvedStamp
                    : ArchiveStamp.from(refreshedReal);
            return new ResolvedArchive(refreshedReal, refreshedStamp);
        }

        private CachedArchive acquire(final Path artifact) throws IOException {
            final ResolvedArchive resolved = resolveArchive(artifact);
            final Path realPath = resolved.realPath();
            final ArchiveStamp stamp = resolved.stamp();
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
                    archivesByJar.remove(existing.jar);
                    final BoundDigest priorDigest = digestSnapshots.get(realPath);
                    if (priorDigest != null && !priorDigest.archiveStamp().equals(stamp)) {
                        digestSnapshots.remove(realPath, priorDigest);
                    }
                    existing.close();
                }
                final JarFile openedJar = new JarFile(realPath.toFile(), false);
                final CachedArchive opened = new CachedArchive(stamp, openedJar);
                final BoundDigest matchingDigest = digestSnapshots.get(realPath);
                if (matchingDigest != null && matchingDigest.archiveStamp().equals(stamp)) {
                    opened.digestSnapshot = matchingDigest;
                }
                archives.put(realPath, opened);
                archivesByJar.put(openedJar, opened);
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
                archivesByJar.clear();
                realPathByNormalized.clear();
                digestSnapshots.clear();
                digestLocks.clear();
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
        private final Map<String, byte[]> classBytesCache = new ConcurrentHashMap<>();
        private final AtomicInteger streamReadCount = new AtomicInteger();
        private final Map<ClassLoader, Set<String>> attestedOwnersByLoader =
                Collections.synchronizedMap(new IdentityHashMap<>());
        private volatile BoundDigest digestSnapshot;
        private volatile boolean closed;

        private CachedArchive(final ArchiveStamp stamp, final JarFile jar) {
            this.stamp = stamp;
            this.jar = jar;
        }

        private boolean hasClassEntry(final String entryName) throws IOException {
            if (closed) {
                throw new IOException("Cached artifact archive is closed");
            }
            if (classBytesCache.containsKey(entryName)) {
                return true;
            }
            return jar.getJarEntry(entryName) != null;
        }

        private byte[] readClassBytes(final String entryName) throws IOException {
            final byte[] raw = readClassBytesRaw(entryName);
            return raw == null ? null : raw.clone();
        }

        private byte[] readClassBytesRaw(final String entryName) throws IOException {
            if (closed) {
                throw new IOException("Cached artifact archive is closed");
            }
            final byte[] cached = classBytesCache.get(entryName);
            if (cached != null) {
                return cached;
            }
            try {
                return classBytesCache.computeIfAbsent(entryName, key -> {
                    if (closed) {
                        throw new UncheckedIOException(new IOException("Cached artifact archive is closed"));
                    }
                    final JarEntry entry = jar.getJarEntry(key);
                    if (entry == null) {
                        return null;
                    }
                    streamReadCount.incrementAndGet();
                    try (InputStream input = jar.getInputStream(entry)) {
                        return input.readAllBytes();
                    } catch (IOException ioe) {
                        throw new UncheckedIOException(ioe);
                    }
                });
            } catch (UncheckedIOException wrapped) {
                throw wrapped.getCause();
            }
        }

        private Set<String> attestedOwners(final ClassLoader hostClassLoader) {
            synchronized (attestedOwnersByLoader) {
                return attestedOwnersByLoader.computeIfAbsent(
                        hostClassLoader, ignored -> ConcurrentHashMap.newKeySet());
            }
        }

        @Override
        public void close() throws IOException {
            closed = true;
            try {
                jar.close();
            } finally {
                metadataCache.clear();
                classBytesCache.clear();
                attestedOwnersByLoader.clear();
                digestSnapshot = null;
            }
        }
    }

    private static final class PathLock {
        private int waiters;
    }

    private record ResolvedArchive(Path realPath, ArchiveStamp stamp) {}

    private record BoundDigest(
            ArchiveStamp archiveStamp, HostArtifactDigestCache.FileStamp fileStamp, HostArtifactDigest digest) {}

    private record ArchiveStamp(long size, FileTime modified, Object fileKey) {
        private static ArchiveStamp from(final Path path) throws IOException {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            return new ArchiveStamp(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
        }

        private static ArchiveStamp from(final HostArtifactDigestCache.FileStamp fileStamp) {
            return new ArchiveStamp(fileStamp.size(), fileStamp.modified(), fileStamp.fileKey());
        }
    }
}
