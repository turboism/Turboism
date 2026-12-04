package dev.turboism.mapping.verification;

import dev.turboism.core.runtime.work.FatalErrors;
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
import java.util.jar.JarFile;

/**
 * Thread-scoped archive cache that shares open {@link JarFile} handles and per-artifact
 * verification state across one startup phase without leaking file descriptors.
 */
public final class ArtifactJarSession implements AutoCloseable {

    private static final ThreadLocal<SessionState> CURRENT = new ThreadLocal<>();

    private final SessionState state;
    private final boolean ownsState;
    private boolean closed;

    private ArtifactJarSession(final SessionState state, final boolean ownsState) {
        this.state = state;
        this.ownsState = ownsState;
    }

    /**
     * Opens or joins the current thread's archive session.
     *
     * @return a session handle that releases every cached archive when the outermost scope closes
     */
    public static ArtifactJarSession open() {
        final SessionState existing = CURRENT.get();
        if (existing != null) {
            existing.depth++;
            return new ArtifactJarSession(existing, false);
        }
        final SessionState created = new SessionState();
        CURRENT.set(created);
        return new ArtifactJarSession(created, true);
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
        final SessionState active = CURRENT.get();
        if (active == null) {
            return new JarHandle(new JarFile(artifact.toFile(), false), true);
        }
        final CachedArchive cached = active.acquire(artifact);
        return new JarHandle(cached.jar, false);
    }

    /**
     * Returns the session-scoped class-metadata map for {@code artifact}, or a fresh map when no
     * session is active.
     */
    static Map<String, StaticSelectorVerifier.ClassMetadata> metadataCache(final Path artifact) throws IOException {
        final SessionState active = CURRENT.get();
        if (active == null) {
            return new HashMap<>();
        }
        return active.acquire(artifact).metadataCache;
    }

    /**
     * Reports whether {@code ownerInternalName} already passed attestation for {@code artifact}
     * and {@code hostClassLoader} in the active session.
     */
    static boolean isOwnerAttested(
            final Path artifact, final ClassLoader hostClassLoader, final String ownerInternalName) throws IOException {
        final SessionState active = CURRENT.get();
        if (active == null) {
            return false;
        }
        final CachedArchive cached = active.acquire(artifact);
        final Set<String> attested = cached.attestedOwnersByLoader.get(hostClassLoader);
        return attested != null && attested.contains(ownerInternalName);
    }

    /**
     * Records a successful owner attestation inside the active session so sibling slices skip
     * redundant byte comparisons against the same archive snapshot.
     */
    static void markOwnerAttested(
            final Path artifact, final ClassLoader hostClassLoader, final String ownerInternalName) throws IOException {
        final SessionState active = CURRENT.get();
        if (active == null) {
            return;
        }
        final CachedArchive cached = active.acquire(artifact);
        cached.attestedOwnersByLoader
                .computeIfAbsent(hostClassLoader, ignored -> ConcurrentHashMap.newKeySet())
                .add(ownerInternalName);
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        state.depth--;
        if (!ownsState && state.depth > 0) {
            return;
        }
        CURRENT.remove();
        state.closeAll();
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

    private static final class SessionState {
        private final Map<Path, CachedArchive> archives = new HashMap<>();
        private int depth = 1;

        private CachedArchive acquire(final Path artifact) throws IOException {
            final Path realPath = artifact.toRealPath();
            final ArchiveStamp stamp = ArchiveStamp.from(realPath);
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

        private void closeAll() throws IOException {
            Throwable failure = null;
            for (final CachedArchive archive : archives.values()) {
                try {
                    archive.close();
                } catch (IOException | RuntimeException | Error error) {
                    // @containment-exempt: every cached archive closes before rethrowing with fatal prioritized
                    failure = FatalErrors.mergeForCleanup(failure, error);
                }
            }
            archives.clear();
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
