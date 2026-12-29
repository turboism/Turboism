package dev.turboism.mapping.verification;

import dev.turboism.core.io.Sha256;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Version-independent size and SHA-256 digest of a local host artifact.
 *
 * @param size the size
 * @param sha256 the sha256
 */
public record HostArtifactDigest(long size, String sha256) {

    private static final int STREAM_BUFFER_BYTES = 131_072;

    /**
     * Creates a new {@code HostArtifactDigest} instance.
     *
     * @param size the size
     * @param sha256 the sha256
     */
    public HostArtifactDigest {
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative");
        }
        sha256 = requireSha256(sha256);
    }

    /**
     * Measures a file on disk, streaming it so artifact size does not bound
     * memory.
     *
     * @param artifact file to digest
     * @return its byte length and lowercase hex SHA-256
     * @throws IOException if the file cannot be read
     * @throws IllegalStateException if SHA-256 is unavailable in this JVM
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static HostArtifactDigest from(final Path artifact) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final MessageDigest digest = Sha256.digest();
        try (InputStream input = Files.newInputStream(artifact)) {
            final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
        }
        return new HostArtifactDigest(Files.size(artifact), HexFormat.of().formatHex(digest.digest()));
    }

    /**
     * Returns the digest of a host artifact from the shared cache.
     *
     * <p>Use this method for identity lookups that repeat during one launch. Use {@link #from}
     * when a caller must measure the bytes again, for example a before-and-after comparison.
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
        return HostArtifactDigestCache.shared().digest(artifact);
    }

    /**
     * Verifies the digest of a host artifact against its current file identity.
     *
     * <p>When an {@link ArtifactJarSession} is active on the calling thread and the underlying
     * archive attributes and resolved path are unchanged, this reuses the session's verified
     * snapshot without repeating {@code FileChannel} edge-byte sampling; any attribute change or
     * symlink retargeting immediately invalidates the snapshot and re-verifies through
     * {@link HostArtifactDigestCache}.</p>
     *
     * <p>When no {@link ArtifactJarSession} is active, every call delegates directly to
     * {@link HostArtifactDigestCache} to perform full symlink resolution, file-attribute checks,
     * and head/tail 4 KiB edge-byte sampling, immediately detecting same-size, same-timestamp
     * in-place overwrites. Callers that require an unconditional full re-read regardless of an
     * active session should use {@link #from(Path)} or re-verify after closing the session.</p>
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

    private static String requireSha256(final String value) {
        Objects.requireNonNull(value, "sha256");
        final String normalized = value.toLowerCase(Locale.ROOT);
        if (!Sha256.isHex(normalized)) {
            throw new IllegalArgumentException("sha256 must be 64 lowercase hexadecimal characters");
        }
        return normalized;
    }
}
