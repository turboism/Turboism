package dev.turboism.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.PathLocks;
import dev.turboism.core.io.RecoveryBackups;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.function.Consumer;

/** Atomic file replacement and bounded, symlink-rejecting update state IO. */
public final class UpdateFileSupport {
    static final ObjectMapper JSON = RuntimeJson.strict();
    static final int STREAM_BUFFER_BYTES = 65536;
    private static final long MAX_FILE_BYTES = 1024L * 1024L;

    /**
     * Update state keeps the pre-migration tolerance for file systems that refuse
     * {@code ATOMIC_MOVE} (removable and network Turboism homes) and inherits the home directory's
     * permission model.
     */
    private static final WriteOptions STATE_WRITE =
            WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED);

    /**
     * Suffix of the single bounded recovery image kept when a document can no longer be read as the
     * current schema. Retention is exactly one image.
     */
    static final String UNREADABLE_SUFFIX = RecoveryBackups.SUFFIX;

    /** Shared Wine mount-boundary error reason delegated to {@link ConfinedPaths}. */
    static final String WINE_MOUNT_POINT_REASON = ConfinedPaths.WINE_MOUNT_POINT_REASON;

    interface AncestorProbe extends ConfinedPaths.AncestorProbe {}

    private UpdateFileSupport() {}

    static Path normalizeHome(final Path requestedHome) {
        return ConfinedPaths.normalize(Objects.requireNonNull(requestedHome, "home"));
    }

    static Object lockFor(final Path path) {
        return PathLocks.forPath(path);
    }

    /**
     * Reads ancestor attributes without following links, accepting non-redirecting Unix mount
     * boundaries under Wine via {@link ConfinedPaths}.
     */
    static BasicFileAttributes ancestorAttributesIfPresent(final Path path) throws IOException {
        return ConfinedPaths.ancestorAttributesIfPresent(path);
    }

    static BasicFileAttributes ancestorAttributesIfPresent(final Path path, final AncestorProbe probe)
            throws IOException {
        return ConfinedPaths.ancestorAttributesIfPresent(path, probe);
    }

    static ObjectNode readObject(final Path home, final Path path) throws IOException {
        return readObject(home, path, ConfinedPaths.SYSTEM_PROBE);
    }

    static ObjectNode readObject(final Path home, final Path path, final ConfinedPaths.AncestorProbe probe)
            throws IOException {
        rejectSymlinkChain(home, path, probe);
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_FILE_BYTES) {
            throw new IOException("update state file rejected");
        }
        final byte[] bytes = Files.readAllBytes(path);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("update state file rejected");
        final JsonNode parsed = JSON.readTree(bytes);
        if (!(parsed instanceof ObjectNode object)) throw new IOException("update state is not an object");
        return object;
    }

    static void writeAtomic(final Path home, final Path path, final ObjectNode object) throws IOException {
        writeAtomic(home, path, object, ConfinedPaths.SYSTEM_PROBE, null);
    }

    static void writeAtomic(
            final Path home,
            final Path path,
            final ObjectNode object,
            final ConfinedPaths.AncestorProbe probe,
            final ConfinedPaths.AttributeReader attributeReader)
            throws IOException {
        Objects.requireNonNull(object, "object");
        final byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(object);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("update state is too large");
        writeAtomic(home, path, bytes, probe, attributeReader);
    }

    private static void writeAtomic(
            final Path home,
            final Path path,
            final byte[] bytes,
            final ConfinedPaths.AncestorProbe probe,
            final ConfinedPaths.AttributeReader attributeReader)
            throws IOException {
        final Path normalizedHome = normalizeHome(home);
        final Path confined = ConfinedPaths.confine(normalizedHome, path);
        final Path parent = confined.getParent();
        if (parent == null) throw new IOException("update path escaped home");
        ConfinedPaths.rejectSymlinkChain(normalizedHome, parent, probe);
        Files.createDirectories(parent);
        final ConfinedPaths.ParentIdentity parentIdentity = attributeReader == null
                ? ConfinedPaths.captureParent(normalizedHome, parent, probe)
                : ConfinedPaths.captureParent(normalizedHome, parent, attributeReader);
        if (Files.exists(confined, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(confined)) {
            throw new IOException("update state file is symbolic link");
        }
        // The chain and parent identity are re-checked while the previous state file is still
        // visible and again after publication.
        DurableFile.at(confined)
                .withOptions(STATE_WRITE)
                .guardedBy(ConfinedPaths.publishGuard(parentIdentity))
                .replace(bytes);
    }

    /** Returns the bounded recovery image path for {@code path}. */
    static Path unreadableSibling(final Path path) {
        return RecoveryBackups.siblingOf(path);
    }

    /**
     * Keeps one copy of a stored document that the current reader cannot accept, before the caller
     * replaces it.
     */
    static void preserveUnreadable(final Path home, final Path path) {
        RecoveryBackups.preserveUnreadable(home, path, MAX_FILE_BYTES, STATE_WRITE);
    }

    /** Copies a file via a temporary sibling, preserving the source for recovery. */
    public static void copyAtomic(final Path source, final Path target) throws IOException {
        try (InputStream input = Files.newInputStream(source)) {
            writeAtomic(target, input);
        }
    }

    /**
     * Streams {@code source} to a new {@code target} file while computing its SHA-256 hex digest in
     * a single pass, enforcing exact byte length and interrupt checks.
     *
     * @param source readable regular file path
     * @param target destination path that must not already exist
     * @param expectedBytes exact expected byte length
     * @return lowercase hex SHA-256 digest of the copied bytes
     * @throws IOException on read/write error or length mismatch
     * @throws InterruptedException if the calling thread is interrupted
     */
    static String copyAndHash(final Path source, final Path target, final long expectedBytes)
            throws IOException, InterruptedException {
        final MessageDigest digest = Sha256.digest();
        long copied = 0L;
        try (InputStream input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS);
                OutputStream output = Files.newOutputStream(
                        target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
            for (int read; (read = input.read(buffer)) != -1; ) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("File copy and hash cancelled");
                }
                if (read > expectedBytes - copied) {
                    throw new IOException("Source file grew beyond expected length");
                }
                output.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                copied += read;
            }
        }
        if (copied != expectedBytes) {
            throw new IOException("Source file length mismatch during copy");
        }
        return Sha256.hex(digest);
    }

    /** Replaces a file from a stream via a temporary sibling; does not close the stream. */
    public static void writeAtomic(final Path target, final InputStream input) throws IOException {
        DurableFile.at(target).withOptions(STATE_WRITE).replaceStreaming(out -> input.transferTo(out));
    }

    static void rejectSymlinkChain(final Path home, final Path requested) throws IOException {
        rejectSymlinkChain(home, requested, ConfinedPaths.SYSTEM_PROBE);
    }

    static void rejectSymlinkChain(final Path home, final Path requested, final ConfinedPaths.AncestorProbe probe)
            throws IOException {
        ConfinedPaths.rejectSymlinkChain(home, requested, probe);
    }

    static void report(final Consumer<String> diagnostic, final String code) {
        try {
            diagnostic.accept(code);
        } catch (RuntimeException ignored) {
            // Diagnostics are best effort and never change fail-closed state handling.
        }
    }
}
