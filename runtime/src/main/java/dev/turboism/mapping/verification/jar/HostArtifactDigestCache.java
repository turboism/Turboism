package dev.turboism.mapping.verification.jar;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32C;

/** Reuses measured host fingerprints only while their canonical file identity is unchanged. */
public final class HostArtifactDigestCache {
    private static final HostArtifactDigestCache SHARED = new HostArtifactDigestCache();

    private final ConcurrentHashMap<Path, Entry> entries = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Path, Path> realPathByNormalized = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Path, PathLock> pathLocks = new ConcurrentHashMap<>();
    private final AtomicLong contentSampleCount = new AtomicLong();
    private final DigestReader reader;

    /** Creates an independent cache that measures artifacts with {@link HostArtifactDigest#from}. */
    public HostArtifactDigestCache() {
        this(HostArtifactDigest::from);
    }

    /**
     * Creates an independent cache that delegates every measurement to {@code reader}.
     *
     * @param reader measurement strategy, such as a counting or delaying test double
     */
    public HostArtifactDigestCache(final DigestReader reader) {
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    /**
     * Returns the process-wide cache, so one launch measures each host artifact once.
     *
     * @return the cache shared by every hook installer and host profile lookup
     */
    public static HostArtifactDigestCache shared() {
        return SHARED;
    }

    /**
     * Returns the digest of a host artifact from the active session or shared cache.
     *
     * @param artifact file to digest
     * @return its byte length and lowercase hex SHA-256
     * @throws IOException if the file cannot be read, or if it changes during the measurement
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static HostArtifactDigest cached(final Path artifact) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final HostArtifactDigest sessionDigest = ArtifactJarSession.cachedDigest(artifact);
        if (sessionDigest != null) {
            return sessionDigest;
        }
        return SHARED.digest(artifact);
    }

    /**
     * Verifies the digest of a host artifact against its current file identity.
     *
     * @param artifact file to verify
     * @return its current byte length and lowercase hex SHA-256
     * @throws IOException if the file cannot be read, or if it changes during the measurement
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static HostArtifactDigest verifyCached(final Path artifact) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        return ArtifactJarSession.verifyCachedDigest(artifact);
    }

    /**
     * Returns the digest of a host artifact, and measures the file only when its identity changed.
     *
     * @param artifact file to digest
     * @return its byte length and lowercase hex SHA-256
     * @throws IOException if the file cannot be read, or if it changes during the measurement
     */
    public HostArtifactDigest digest(final Path artifact) throws IOException {
        return digestEntry(artifact).digest();
    }

    /**
     * Returns the canonical path, verified {@link FileStamp}, and {@link HostArtifactDigest} for
     * {@code artifact}, using lock-free reads on cache hits and per-canonical-path single-flight
     * computation on misses.
     */
    Entry digestEntry(final Path artifact) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final Path normalized = artifact.toAbsolutePath().normalize();
        final boolean symlink = Files.isSymbolicLink(normalized);
        final Path cachedReal = symlink ? null : realPathByNormalized.get(normalized);
        final Path realPath;
        final FileStamp before;
        if (cachedReal == null) {
            realPath = resolveRealPath(artifact, normalized, symlink);
            final Entry fast = entries.get(realPath);
            if (fast != null) {
                before = readStamp(realPath);
                if (fast.stamp().equals(before)) {
                    return fast;
                }
            } else {
                before = null;
            }
        } else {
            FileStamp candidateStamp = null;
            try {
                candidateStamp = readStamp(normalized);
            } catch (IOException stalePath) {
                // Path may have been deleted or a parent directory symlink retargeted.
            }
            if (candidateStamp != null) {
                final Entry fast = entries.get(cachedReal);
                if (fast != null && fast.stamp().equals(candidateStamp)) {
                    return fast;
                }
            }
            // Stamp changed, path disappeared, or entry absent: re-resolve in case a parent symlink moved.
            realPath = resolveRealPath(artifact, normalized, Files.isSymbolicLink(normalized));
            if (candidateStamp != null && realPath.equals(cachedReal)) {
                before = candidateStamp;
            } else {
                final Entry fast = entries.get(realPath);
                if (fast != null) {
                    before = readStamp(realPath);
                    if (fast.stamp().equals(before)) {
                        return fast;
                    }
                } else {
                    before = null;
                }
            }
        }

        final PathLock lock = acquirePathLock(realPath);
        try {
            synchronized (lock) {
                final FileStamp currentBefore = before != null ? before : readStamp(realPath);
                final Entry existing = entries.get(realPath);
                if (existing != null && existing.stamp().equals(currentBefore)) {
                    return existing;
                }
                entries.remove(realPath);
                final HostArtifactDigest digest = reader.read(realPath);
                if (digest.size() != currentBefore.size() || !currentBefore.equals(readStamp(realPath))) {
                    throw new IOException("host artifact changed during fingerprinting");
                }
                final Entry measured = new Entry(realPath, currentBefore, digest);
                entries.put(realPath, measured);
                return measured;
            }
        } finally {
            releasePathLock(realPath, lock);
        }
    }

    /**
     * Diagnostic counter returning the number of content-sample disk reads performed.
     *
     * @return total number of content-sample disk reads
     */
    public long contentSampleCount() {
        return contentSampleCount.get();
    }

    private Path resolveRealPath(final Path artifact, final Path normalized, final boolean symlink) throws IOException {
        final Path resolved;
        try {
            resolved = artifact.toRealPath();
        } catch (IOException missing) {
            realPathByNormalized.remove(normalized);
            throw missing;
        }
        if (!symlink) {
            realPathByNormalized.put(normalized, resolved);
        } else {
            realPathByNormalized.remove(normalized);
        }
        return resolved;
    }

    private FileStamp readStamp(final Path path) throws IOException {
        final FileStamp stamp = FileStamp.from(path);
        contentSampleCount.incrementAndGet();
        return stamp;
    }

    private PathLock acquirePathLock(final Path realPath) {
        return pathLocks.compute(realPath, (ignored, existing) -> {
            final PathLock lock = existing != null ? existing : new PathLock();
            lock.waiters++;
            return lock;
        });
    }

    private void releasePathLock(final Path realPath, final PathLock lock) {
        pathLocks.computeIfPresent(realPath, (ignored, existing) -> {
            if (existing != lock) {
                return existing;
            }
            existing.waiters--;
            return existing.waiters == 0 ? null : existing;
        });
    }

    /** Measures one artifact; tests replace it to count or delay measurements. */
    @FunctionalInterface
    public interface DigestReader {
        /**
         * Measures the artifact at {@code artifact}.
         *
         * @param artifact file to digest
         * @return its byte length and lowercase hex SHA-256
         * @throws IOException if the file cannot be read
         */
        HostArtifactDigest read(Path artifact) throws IOException;
    }

    private static final class PathLock {
        private int waiters;
    }

    record Entry(Path realPath, FileStamp stamp, HostArtifactDigest digest) {}

    record FileStamp(
            long size, FileTime modified, FileTime created, Object fileKey, FileTime changed, long contentSample) {
        private static final String UNIX_ATTRIBUTE_VIEW = "unix";
        private static final String UNIX_CTIME_ATTRIBUTE = "unix:ctime";
        private static final long FULL_CONTENT_LIMIT = 8192L;
        private static final int EDGE_SAMPLE_BYTES = 4096;

        static FileStamp from(final Path path) throws IOException {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            final FileTime changed =
                    path.getFileSystem().supportedFileAttributeViews().contains(UNIX_ATTRIBUTE_VIEW)
                            ? (FileTime) Files.getAttribute(path, UNIX_CTIME_ATTRIBUTE)
                            : null;
            // Sample edge bytes unconditionally because coarse Unix ctime ticks miss same-tick overwrites.
            final long contentSample = sampleContent(path, attributes.size());
            return new FileStamp(
                    attributes.size(),
                    attributes.lastModifiedTime(),
                    attributes.creationTime(),
                    attributes.fileKey(),
                    changed,
                    contentSample);
        }

        private static long sampleContent(final Path path, final long size) throws IOException {
            final CRC32C checksum = new CRC32C();
            if (size <= FULL_CONTENT_LIMIT) {
                checksum.update(Files.readAllBytes(path));
                return checksum.getValue();
            }
            final ByteBuffer sample = ByteBuffer.allocate(EDGE_SAMPLE_BYTES);
            try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
                readFully(channel, sample, 0L);
                checksum.update(sample.flip());
                sample.clear();
                readFully(channel, sample, size - EDGE_SAMPLE_BYTES);
                checksum.update(sample.flip());
            }
            return checksum.getValue();
        }

        private static void readFully(final FileChannel channel, final ByteBuffer buffer, final long position)
                throws IOException {
            long offset = position;
            while (buffer.hasRemaining()) {
                final int read = channel.read(buffer, offset);
                if (read < 0) {
                    throw new IOException("host artifact changed during fingerprinting");
                }
                offset += read;
            }
        }
    }
}
