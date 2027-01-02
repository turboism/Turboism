package dev.turboism.psd;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.io.TempFiles;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.Optional;

/**
 * Bounded worker-side staging for a runtime-allocated PSD, not a public path grant.
 *
 * <p>One streamed copy computes the SHA-256 digest while bracketed by live file attribute checks.
 * Metadata and byte count must agree. This detects ordinary concurrent saves, but is not a
 * filesystem lock or a proof against hostile same-user path races. The coordinator must still
 * debounce, authorize, parse, and revalidate the stage before native admission. Failed and
 * superseded stages remain in the OS temporary directory; this class never deletes them.</p>
 */
final class PsdStableSnapshot {
    static final long MAX_BYTES = 512L * 1024 * 1024;
    private static final int BUFFER_BYTES = 64 * 1024;

    private PsdStableSnapshot() {}

    static Snapshot capture(final PsdTemporaryFile allocation) throws IOException {
        return capture(allocation, MAX_BYTES);
    }

    /**
     * Reads only the allocation's file identity and modification metadata without opening a data
     * channel or hashing any bytes.
     */
    static FileMetadata metadataOf(final PsdTemporaryFile allocation) throws IOException {
        Objects.requireNonNull(allocation, "allocation");
        return FileMetadata.from(inspect(allocation.validatedPath(), MAX_BYTES));
    }

    /**
     * Metadata-gated whole-file digest of the live allocation without copying it. Compares
     * {@code (fileKey, size, lastModifiedTime)} against {@code lastVerified} and skips opening the
     * file channel and computing SHA-256 when metadata is unchanged.
     */
    static Optional<VerifiedDigest> digestIfMetadataChanged(
            final PsdTemporaryFile allocation, final FileMetadata lastVerified) throws IOException {
        return digestIfMetadataChanged(allocation, lastVerified, () -> {});
    }

    /** Package-private test seam invoked only when metadata changed and a file read is about to run. */
    static Optional<VerifiedDigest> digestIfMetadataChanged(
            final PsdTemporaryFile allocation, final FileMetadata lastVerified, final Runnable onBeforeRead)
            throws IOException {
        Objects.requireNonNull(allocation, "allocation");
        Objects.requireNonNull(onBeforeRead, "onBeforeRead");
        final Path live = allocation.validatedPath();
        final BasicFileAttributes before = inspect(live, MAX_BYTES);
        final FileMetadata beforeMetadata = FileMetadata.from(before);
        if (beforeMetadata.equals(lastVerified)) {
            return Optional.empty();
        }
        onBeforeRead.run();
        final Digest digest = read(live, null, MAX_BYTES);
        final BasicFileAttributes after = inspect(allocation.validatedPath(), MAX_BYTES);
        requireSame(before, after);
        if (digest.size() != before.size()) {
            throw new IOException("PSD changed while hashing; observe again");
        }
        return Optional.of(new VerifiedDigest(beforeMetadata, digest.sha256(), digest.size()));
    }

    /**
     * Bounded whole-file digest of the live allocation without copying it. Identity is checked
     * around the read, so an ordinary concurrent save surfaces as a failure and the caller simply
     * observes again. No stage file is created.
     */
    static String digestOf(final PsdTemporaryFile allocation) throws IOException {
        return digestIfMetadataChanged(allocation, null)
                .orElseThrow(() -> new IOException("PSD digest unavailable"))
                .sha256();
    }

    /**
     * Metadata-gated single-pass snapshot capture of the live allocation. Compares
     * {@code (fileKey, size, lastModifiedTime)} against {@code lastVerified} and returns
     * {@link Optional#empty()} without creating a temporary stage file or opening a data channel
     * when metadata is unchanged.
     */
    static Optional<Snapshot> captureIfMetadataChanged(
            final PsdTemporaryFile allocation, final FileMetadata lastVerified) throws IOException {
        return captureIfMetadataChanged(allocation, lastVerified, MAX_BYTES, () -> {});
    }

    /** Smaller bounds support tests; callers cannot increase the approved workflow limit. */
    static Optional<Snapshot> captureIfMetadataChanged(
            final PsdTemporaryFile allocation, final FileMetadata lastVerified, final long limit) throws IOException {
        return captureIfMetadataChanged(allocation, lastVerified, limit, () -> {});
    }

    /** Package-private test seam invoked only when metadata changed and staging is about to run. */
    static Optional<Snapshot> captureIfMetadataChanged(
            final PsdTemporaryFile allocation, final FileMetadata lastVerified, final Runnable onBeforeRead)
            throws IOException {
        return captureIfMetadataChanged(allocation, lastVerified, MAX_BYTES, onBeforeRead);
    }

    /** Package-private test seam invoked only when metadata changed and staging is about to run. */
    static Optional<Snapshot> captureIfMetadataChanged(
            final PsdTemporaryFile allocation,
            final FileMetadata lastVerified,
            final long limit,
            final Runnable onBeforeRead)
            throws IOException {
        Objects.requireNonNull(allocation, "allocation");
        Objects.requireNonNull(onBeforeRead, "onBeforeRead");
        if (limit <= 0 || limit > MAX_BYTES) throw new IllegalArgumentException("invalid PSD snapshot limit");
        final Path live = allocation.validatedPath();
        final BasicFileAttributes before = inspect(live, limit);
        final FileMetadata beforeMetadata = FileMetadata.from(before);
        if (beforeMetadata.equals(lastVerified)) {
            return Optional.empty();
        }
        onBeforeRead.run();
        return Optional.of(captureStaged(allocation, live, before, beforeMetadata, limit));
    }

    /** Smaller bounds support tests; callers cannot increase the approved workflow limit. */
    static Snapshot capture(final PsdTemporaryFile allocation, final long limit) throws IOException {
        Objects.requireNonNull(allocation, "allocation");
        if (limit <= 0 || limit > MAX_BYTES) throw new IllegalArgumentException("invalid PSD snapshot limit");
        final Path live = allocation.validatedPath();
        final BasicFileAttributes before = inspect(live, limit);
        return captureStaged(allocation, live, before, FileMetadata.from(before), limit);
    }

    private static Snapshot captureStaged(
            final PsdTemporaryFile allocation,
            final Path live,
            final BasicFileAttributes before,
            final FileMetadata beforeMetadata,
            final long limit)
            throws IOException {
        final Path revisionDirectory = TempFiles.createPrivateDirectoryIn(live.getParent(), "revision-");
        final Path liveFileName = live.getFileName();
        final String safeStageName = PsdFileNames.safePsdName(
                liveFileName == null ? null : liveFileName.toString(), PsdFileNames.DEFAULT_EXTERNAL_EDIT_NAME);
        final Path stage = TempFiles.createPrivateFileIn(revisionDirectory, safeStageName);
        // Revalidate the allocation after stage allocation, before opening either data stream.
        allocation.validatedPath();
        final Digest copied;
        try (FileChannel output = FileChannel.open(stage, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            copied = read(live, output, limit);
        }
        final BasicFileAttributes after = inspect(allocation.validatedPath(), limit);
        requireSame(before, after);
        if (copied.size() != before.size()) {
            throw new IOException("PSD changed while staging; retry before any native mutation");
        }
        TempFiles.syncLastModifiedTimeQuietly(stage, before.lastModifiedTime());
        final BasicFileAttributes staged = inspect(stage, limit);
        if (staged.size() != copied.size() || !stage.toRealPath().equals(stage)) {
            throw new IOException("PSD stage identity or size changed");
        }
        return new Snapshot(stage, copied.sha256(), copied.size(), beforeMetadata);
    }

    private static Digest read(final Path path, final FileChannel output, final long limit) throws IOException {
        final MessageDigest hash = Sha256.digest();
        final ByteBuffer buffer = ByteBuffer.allocate(BUFFER_BYTES);
        long total = 0;
        try (FileChannel input = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count == 0) continue;
                total += count;
                if (total > limit) throw new IOException("PSD exceeds snapshot limit");
                buffer.flip();
                hash.update(buffer.asReadOnlyBuffer());
                if (output != null) {
                    while (buffer.hasRemaining()) output.write(buffer);
                }
                buffer.clear();
            }
        }
        return new Digest(Sha256.hex(hash), total);
    }

    private static BasicFileAttributes inspect(final Path path, final long limit) throws IOException {
        final BasicFileAttributes value =
                Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!value.isRegularFile() || value.size() <= 0 || value.size() > limit) {
            throw new IOException("PSD snapshot input must be a non-empty bounded regular file");
        }
        return value;
    }

    private static void requireSame(final BasicFileAttributes first, final BasicFileAttributes last)
            throws IOException {
        if (!Objects.equals(first.fileKey(), last.fileKey())
                || first.size() != last.size()
                || !first.lastModifiedTime().equals(last.lastModifiedTime())) {
            throw new IOException("PSD changed while staging; retry before any native mutation");
        }
    }

    /** Point-in-time file identity and modification metadata used to gate whole-file hashing. */
    record FileMetadata(Object fileKey, long size, FileTime lastModifiedTime) {
        FileMetadata {
            Objects.requireNonNull(lastModifiedTime, "lastModifiedTime");
        }

        static FileMetadata from(final BasicFileAttributes attributes) {
            return new FileMetadata(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime());
        }
    }

    /** Verified whole-file digest paired with the live metadata observed around the read. */
    record VerifiedDigest(FileMetadata metadata, String sha256, long size) {}

    /** Runtime-only artifact; no PSD validity, authorization or applied outcome is implied. */
    record Snapshot(Path path, String sha256, long size, FileMetadata sourceMetadata) {
        Snapshot(final Path path, final String sha256, final long size) {
            this(path, sha256, size, null);
        }
    }

    private record Digest(String sha256, long size) {}
}
