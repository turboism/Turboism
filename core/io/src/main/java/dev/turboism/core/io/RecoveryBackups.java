package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Best-effort single-image {@code .corrupt.bak} preservation before overwriting an unreadable or
 * forward-schema state document.
 *
 * <p>The backup sibling is named {@code <filename>.corrupt.bak} and published atomically via
 * {@link DurableFile} under the caller's {@link WriteOptions}, maximum byte limit, and confinement
 * root. Rewriting the same sibling path keeps retention at exactly one image. Failures are
 * swallowed (and optionally reported to a callback) so recovery capture never blocks the primary
 * write.</p>
 */
public final class RecoveryBackups {

    /** Suffix of the single bounded recovery image kept next to a state file. */
    public static final String SUFFIX = ".corrupt.bak";

    /** Predicate deciding whether the existing bytes on disk are already readable by this build. */
    @FunctionalInterface
    public interface ByteValidator {
        /**
         * Returns {@code true} if {@code bytes} represent a valid readable document.
         *
         * @param bytes the bytes
         * @return {@code true} if is readable
         * @throws java.lang.Exception if an error occurs
         */
        boolean isReadable(byte[] bytes) throws Exception;
    }

    private RecoveryBackups() {}

    /**
     * Returns the bounded recovery sibling path ({@code <filename>.corrupt.bak}) for {@code path}.
     *
     * @param path the path
     * @return the sibling of
     */
    public static Path siblingOf(final Path path) {
        Objects.requireNonNull(path, "path");
        final Path fileName = path.getFileName();
        if (fileName == null) {
            throw new IllegalArgumentException("path has no file name: " + path);
        }
        return path.resolveSibling(fileName + SUFFIX);
    }

    /**
     * Preserves an already-known-unreadable regular file as its single {@code .corrupt.bak}
     * sibling, best effort.
     *
     * @return {@code true} if a recovery image was written, {@code false} otherwise
     * @param confinementRoot the confinement root
     * @param source the source
     * @param maxBytes the max bytes
     * @param options the options
     */
    public static boolean preserveUnreadable(
            final Path confinementRoot, final Path source, final long maxBytes, final WriteOptions options) {
        return preserveIfUnreadable(confinementRoot, source, maxBytes, options, bytes -> false, null);
    }

    /**
     * Preserves {@code source} as its single {@code .corrupt.bak} sibling only when
     * {@code validator} reports the existing bytes as unreadable (returns {@code false} or throws),
     * best effort.
     *
     * @return {@code true} if a recovery image was written, {@code false} otherwise
     * @param confinementRoot the confinement root
     * @param source the source
     * @param maxBytes the max bytes
     * @param options the options
     * @param validator the validator
     */
    public static boolean preserveIfUnreadable(
            final Path confinementRoot,
            final Path source,
            final long maxBytes,
            final WriteOptions options,
            final ByteValidator validator) {
        return preserveIfUnreadable(confinementRoot, source, maxBytes, options, validator, null);
    }

    /**
     * Preserves {@code source} as its single {@code .corrupt.bak} sibling only when
     * {@code validator} reports the existing bytes as unreadable (returns {@code false} or throws),
     * invoking {@code onFailure} if reading or writing fails, best effort.
     *
     * @return {@code true} if a recovery image was written, {@code false} otherwise
     * @param confinementRoot the confinement root
     * @param source the source
     * @param maxBytes the max bytes
     * @param options the options
     * @param validator the validator
     * @param onFailure the on failure
     */
    public static boolean preserveIfUnreadable(
            final Path confinementRoot,
            final Path source,
            final long maxBytes,
            final WriteOptions options,
            final ByteValidator validator,
            final Consumer<Throwable> onFailure) {
        Objects.requireNonNull(confinementRoot, "confinementRoot");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(validator, "validator");
        if (maxBytes < 0L) {
            throw new IllegalArgumentException("maxBytes must be non-negative: " + maxBytes);
        }
        final Path normalizedRoot = ConfinedPaths.normalize(confinementRoot);
        final byte[] bytes;
        final Path confinedSource;
        try {
            confinedSource = ConfinedPaths.rejectSymlinkChain(normalizedRoot, source);
            if (Files.isSymbolicLink(confinedSource)
                    || !Files.isRegularFile(confinedSource, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            if (Files.size(confinedSource) > maxBytes) {
                return false;
            }
            bytes = Files.readAllBytes(confinedSource);
            if (bytes.length > maxBytes) {
                return false;
            }
        } catch (IOException | RuntimeException unavailable) {
            notifyFailure(onFailure, unavailable);
            return false;
        }
        try {
            if (validator.isReadable(bytes)) {
                return false;
            }
        } catch (Exception unreadable) {
            // Fall through: unreadable bytes are what must be preserved.
        }
        try {
            final Path backup = siblingOf(confinedSource);
            final Path parentDir = backup.getParent();
            if (parentDir == null) {
                return false;
            }
            final ConfinedPaths.ParentIdentity parent = ConfinedPaths.captureParent(normalizedRoot, parentDir);
            DurableFile.at(backup)
                    .withOptions(options)
                    .guardedBy(ConfinedPaths.publishGuard(parent))
                    .replace(bytes);
            return true;
        } catch (IOException | RuntimeException unwritable) {
            notifyFailure(onFailure, unwritable);
            return false;
        }
    }

    private static void notifyFailure(final Consumer<Throwable> onFailure, final Throwable failure) {
        if (onFailure == null) {
            return;
        }
        try {
            onFailure.accept(failure);
        } catch (RuntimeException ignored) {
            // Best effort by contract: diagnostics must never break the caller's primary write.
        }
    }
}
