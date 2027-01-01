package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;
import java.util.Set;

/**
 * Controlled temporary file allocation with normalized paths, optional owner-only POSIX
 * permissions, and scoped auto-cleanup handles.
 */
public final class TempFiles {

    private static final Set<PosixFilePermission> OWNER_ONLY_PERMISSIONS = PosixFilePermissions.fromString("rw-------");

    private TempFiles() {}

    /**
     * Creates a temporary file in the default system temporary directory wrapped in an
     * auto-deleting {@link Handle}.
     *
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return scoped handle that deletes the file on {@link Handle#close()} unless retained
     * @throws IOException if the temporary file cannot be created
     */
    public static Handle create(final String prefix, final String suffix) throws IOException {
        return new Handle(createPath(prefix, suffix));
    }

    /**
     * Creates a temporary file in {@code directory} wrapped in an auto-deleting {@link Handle}.
     *
     * @param directory parent directory in which to create the temporary file
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return scoped handle that deletes the file on {@link Handle#close()} unless retained
     * @throws IOException if the temporary file cannot be created
     */
    public static Handle createIn(final Path directory, final String prefix, final String suffix) throws IOException {
        return new Handle(createPathIn(directory, prefix, suffix));
    }

    /**
     * Creates an owner-only temporary file in the default system temporary directory wrapped in an
     * auto-deleting {@link Handle}.
     *
     * <p>Applies POSIX {@code rw-------} on POSIX file systems and falls back to default platform
     * temporary file permissions when POSIX attributes are unsupported (such as Windows).
     *
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return scoped handle that deletes the file on {@link Handle#close()} unless retained
     * @throws IOException if the temporary file cannot be created
     */
    public static Handle createPrivate(final String prefix, final String suffix) throws IOException {
        return new Handle(createPrivatePath(prefix, suffix));
    }

    /**
     * Creates an owner-only temporary file in {@code directory} wrapped in an auto-deleting
     * {@link Handle}.
     *
     * @param directory parent directory in which to create the temporary file
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return scoped handle that deletes the file on {@link Handle#close()} unless retained
     * @throws IOException if the temporary file cannot be created
     */
    public static Handle createPrivateIn(final Path directory, final String prefix, final String suffix)
            throws IOException {
        return new Handle(createPrivatePathIn(directory, prefix, suffix));
    }

    /**
     * Creates a temporary file in the default system temporary directory and returns its
     * normalized absolute path.
     *
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return normalized absolute path of the created temporary file
     * @throws IOException if the temporary file cannot be created
     */
    public static Path createPath(final String prefix, final String suffix) throws IOException {
        return normalize(Files.createTempFile(prefix, suffix));
    }

    /**
     * Creates a temporary file in {@code directory} and returns its normalized absolute path.
     *
     * @param directory parent directory in which to create the temporary file
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return normalized absolute path of the created temporary file
     * @throws IOException if the temporary file cannot be created
     */
    public static Path createPathIn(final Path directory, final String prefix, final String suffix) throws IOException {
        Objects.requireNonNull(directory, "directory");
        return normalize(Files.createTempFile(directory, prefix, suffix));
    }

    /**
     * Creates an owner-only temporary file in the default system temporary directory and returns
     * its normalized absolute path.
     *
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return normalized absolute path of the created temporary file
     * @throws IOException if the temporary file cannot be created
     */
    public static Path createPrivatePath(final String prefix, final String suffix) throws IOException {
        try {
            return normalize(
                    Files.createTempFile(prefix, suffix, PosixFilePermissions.asFileAttribute(OWNER_ONLY_PERMISSIONS)));
        } catch (UnsupportedOperationException unsupported) {
            return normalize(Files.createTempFile(prefix, suffix));
        }
    }

    /**
     * Creates an owner-only temporary file in {@code directory} and returns its normalized
     * absolute path.
     *
     * @param directory parent directory in which to create the temporary file
     * @param prefix file name prefix, or {@code null}
     * @param suffix file name suffix, or {@code null}
     * @return normalized absolute path of the created temporary file
     * @throws IOException if the temporary file cannot be created
     */
    public static Path createPrivatePathIn(final Path directory, final String prefix, final String suffix)
            throws IOException {
        Objects.requireNonNull(directory, "directory");
        try {
            return normalize(Files.createTempFile(
                    directory, prefix, suffix, PosixFilePermissions.asFileAttribute(OWNER_ONLY_PERMISSIONS)));
        } catch (UnsupportedOperationException unsupported) {
            return normalize(Files.createTempFile(directory, prefix, suffix));
        }
    }

    /**
     * Best-effort deletion of a temporary file path; ignores {@code null} and any {@link IOException}.
     *
     * @param path temporary file path to remove, or {@code null}
     */
    public static void deleteQuietly(final Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort temporary file cleanup.
        }
    }

    private static Path normalize(final Path path) {
        return path.toAbsolutePath().normalize();
    }

    /**
     * Scoped ownership handle for a temporary file. Closing the handle deletes the file unless
     * {@link #retain()} was called to transfer ownership to the caller.
     */
    public static final class Handle implements AutoCloseable {

        private final Path path;
        private boolean retained;

        private Handle(final Path path) {
            this.path = Objects.requireNonNull(path, "path");
        }

        /**
         * Returns the normalized absolute path of the temporary file.
         *
         * @return normalized absolute temporary file path
         */
        public Path path() {
            return path;
        }

        /**
         * Transfers ownership of the temporary file to the caller so {@link #close()} will not
         * delete it.
         *
         * @return normalized absolute temporary file path
         */
        public Path retain() {
            this.retained = true;
            return path;
        }

        @Override
        public void close() {
            if (!retained) {
                deleteQuietly(path);
            }
        }
    }
}
