package dev.turboism.mapping.verification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.Map;

/** Reuses measured host fingerprints only while their canonical file identity is unchanged. */
public final class HostArtifactDigestCache {
    private static final HostArtifactDigestCache SHARED = new HostArtifactDigestCache();

    private final Map<Path, Entry> entries = new HashMap<>();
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
        this.reader = reader;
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
     * Returns the digest of a host artifact, and measures the file only when its identity changed.
     *
     * @param artifact file to digest
     * @return its byte length and lowercase hex SHA-256
     * @throws IOException if the file cannot be read, or if it changes during the measurement
     */
    public synchronized HostArtifactDigest digest(final Path artifact) throws IOException {
        final Path path = artifact.toRealPath();
        final FileStamp before = FileStamp.from(path);
        final Entry cached = entries.get(path);
        if (cached != null && cached.stamp().equals(before)) {
            return cached.digest();
        }
        entries.remove(path);
        final HostArtifactDigest digest = reader.read(path);
        if (digest.size() != before.size() || !before.equals(FileStamp.from(path))) {
            throw new IOException("host artifact changed during fingerprinting");
        }
        entries.put(path, new Entry(before, digest));
        return digest;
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

    private record Entry(FileStamp stamp, HostArtifactDigest digest) {}

    private record FileStamp(long size, FileTime modified, FileTime created, Object fileKey, FileTime changed) {
        private static final String UNIX_ATTRIBUTE_VIEW = "unix";
        private static final String UNIX_CTIME_ATTRIBUTE = "unix:ctime";

        static FileStamp from(final Path path) throws IOException {
            final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            // Read Unix ctime to detect in-place rewrites that restore mtime.
            final FileTime changed =
                    path.getFileSystem().supportedFileAttributeViews().contains(UNIX_ATTRIBUTE_VIEW)
                            ? (FileTime) Files.getAttribute(path, UNIX_CTIME_ATTRIBUTE)
                            : null;
            return new FileStamp(
                    attributes.size(),
                    attributes.lastModifiedTime(),
                    attributes.creationTime(),
                    attributes.fileKey(),
                    changed);
        }
    }
}
