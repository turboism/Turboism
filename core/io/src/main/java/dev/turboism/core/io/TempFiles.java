package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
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
    private static final Set<PosixFilePermission> OWNER_ONLY_DIRECTORY_PERMISSIONS =
            PosixFilePermissions.fromString("rwx------");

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
     * Creates an owner-only temporary directory in the default system temporary directory and
     * returns its normalized absolute path.
     *
     * <p>Applies POSIX {@code rwx------} on POSIX file systems and falls back to default platform
     * temporary directory permissions when POSIX attributes are unsupported (such as Windows).
     *
     * @param prefix directory name prefix, or {@code null}
     * @return normalized absolute path of the created temporary directory
     * @throws IOException if the temporary directory cannot be created
     */
    public static Path createPrivateDirectory(final String prefix) throws IOException {
        try {
            return normalize(Files.createTempDirectory(
                    prefix, PosixFilePermissions.asFileAttribute(OWNER_ONLY_DIRECTORY_PERMISSIONS)));
        } catch (UnsupportedOperationException unsupported) {
            return normalize(Files.createTempDirectory(prefix));
        }
    }

    /**
     * Creates an owner-only temporary directory in {@code directory} and returns its normalized
     * absolute path.
     *
     * <p>Applies POSIX {@code rwx------} on POSIX file systems and falls back to default platform
     * temporary directory permissions when POSIX attributes are unsupported (such as Windows).
     *
     * @param directory parent directory in which to create the temporary directory
     * @param prefix directory name prefix, or {@code null}
     * @return normalized absolute path of the created temporary directory
     * @throws IOException if the temporary directory cannot be created
     */
    public static Path createPrivateDirectoryIn(final Path directory, final String prefix) throws IOException {
        Objects.requireNonNull(directory, "directory");
        try {
            return normalize(Files.createTempDirectory(
                    directory, prefix, PosixFilePermissions.asFileAttribute(OWNER_ONLY_DIRECTORY_PERMISSIONS)));
        } catch (UnsupportedOperationException unsupported) {
            return normalize(Files.createTempDirectory(directory, prefix));
        }
    }

    /**
     * Creates an owner-only file with the exact single-segment {@code fileName} strictly inside
     * {@code directory}.
     *
     * <p>Applies POSIX {@code rw-------} on POSIX file systems and falls back to default platform
     * file permissions when POSIX attributes are unsupported (such as Windows). Rejects any
     * {@code fileName} containing path separators, control characters, or traversal segments.
     *
     * @param directory parent directory in which to create the file
     * @param fileName single-segment file name strictly confined to {@code directory}
     * @return normalized absolute path of the created file
     * @throws IOException if {@code fileName} is unsafe or the file cannot be created
     */
    public static Path createPrivateFileIn(final Path directory, final String fileName) throws IOException {
        Objects.requireNonNull(directory, "directory");
        final Path target = resolveChildStrictly(directory, fileName);
        try {
            return normalize(Files.createFile(target, PosixFilePermissions.asFileAttribute(OWNER_ONLY_PERMISSIONS)));
        } catch (UnsupportedOperationException unsupported) {
            return normalize(Files.createFile(target));
        }
    }

    /**
     * Creates an owner-only temporary directory in the default system temporary directory and an
     * owner-only file with {@code fileName} inside it, wrapped in an auto-deleting
     * {@link StagedHandle}.
     *
     * @param directoryPrefix prefix for the private temporary directory, or {@code null}
     * @param fileName single-segment file name strictly confined to the private directory
     * @return scoped handle that deletes the staged file and then its private directory on close
     * @throws IOException if the directory or staged file cannot be created
     */
    public static StagedHandle createPrivateStagedFile(final String directoryPrefix, final String fileName)
            throws IOException {
        final Path directory = createPrivateDirectory(directoryPrefix);
        return createStagedFileInCreatedDirectory(directory, fileName);
    }

    /**
     * Creates an owner-only temporary directory in {@code parentDirectory} and an owner-only file
     * with {@code fileName} inside it, wrapped in an auto-deleting {@link StagedHandle}.
     *
     * @param parentDirectory parent directory in which to create the private temporary directory
     * @param directoryPrefix prefix for the private temporary directory, or {@code null}
     * @param fileName single-segment file name strictly confined to the private directory
     * @return scoped handle that deletes the staged file and then its private directory on close
     * @throws IOException if the directory or staged file cannot be created
     */
    public static StagedHandle createPrivateStagedFileIn(
            final Path parentDirectory, final String directoryPrefix, final String fileName) throws IOException {
        final Path directory = createPrivateDirectoryIn(parentDirectory, directoryPrefix);
        return createStagedFileInCreatedDirectory(directory, fileName);
    }

    /**
     * Best-effort synchronization of {@code target}'s last-modified timestamp to
     * {@code lastModifiedTime}.
     *
     * <p>Filesystems may truncate sub-millisecond precision or restrict timestamp updates; any
     * {@link IOException} or {@link UnsupportedOperationException} is ignored so staging does not
     * fail solely due to timestamp restrictions.
     *
     * @param target path whose last-modified timestamp should be updated, or {@code null}
     * @param lastModifiedTime desired last-modified timestamp, or {@code null}
     */
    public static void syncLastModifiedTimeQuietly(final Path target, final FileTime lastModifiedTime) {
        if (target == null || lastModifiedTime == null) {
            return;
        }
        try {
            Files.setLastModifiedTime(target, lastModifiedTime);
        } catch (IOException | UnsupportedOperationException ignored) {
            // Best-effort timestamp synchronization; do not abort staging on filesystem restrictions.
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

    private static StagedHandle createStagedFileInCreatedDirectory(final Path directory, final String fileName)
            throws IOException {
        try {
            final Path file = createPrivateFileIn(directory, fileName);
            return new StagedHandle(directory, file);
        } catch (IOException | RuntimeException failure) {
            deleteQuietly(directory);
            throw failure;
        }
    }

    private static Path resolveChildStrictly(final Path directory, final String fileName) throws IOException {
        if (fileName == null
                || fileName.isBlank()
                || fileName.equals(".")
                || fileName.equals("..")
                || fileName.codePoints().anyMatch(c -> c < 32 || c == 127 || c == '/' || c == '\\')) {
            throw new IOException("Invalid staged file name");
        }
        final Path normalizedDirectory = normalize(directory);
        final Path resolved = normalizedDirectory.resolve(fileName).normalize();
        final Path resolvedName = resolved.getFileName();
        if (!normalizedDirectory.equals(resolved.getParent())
                || normalizedDirectory.equals(resolved)
                || resolvedName == null
                || !fileName.equals(resolvedName.toString())) {
            throw new IOException("Staged file name escapes private temporary directory");
        }
        return resolved;
    }

    private static Path normalize(final Path path) {
        return path.toAbsolutePath().normalize();
    }

    /**
     * Scoped ownership handle for a staged file inside a dedicated private temporary directory.
     * Closing the handle deletes the staged file first and then its private directory unless
     * {@link #retain()} was called to transfer ownership to the caller.
     */
    public static final class StagedHandle implements AutoCloseable {

        private final Path directory;
        private final Path file;
        private boolean retained;

        private StagedHandle(final Path directory, final Path file) {
            this.directory = Objects.requireNonNull(directory, "directory");
            this.file = Objects.requireNonNull(file, "file");
        }

        /**
         * Returns the normalized absolute path of the private temporary directory.
         *
         * @return normalized absolute private directory path
         */
        public Path directory() {
            return directory;
        }

        /**
         * Returns the normalized absolute path of the staged file inside {@link #directory()}.
         *
         * @return normalized absolute staged file path
         */
        public Path path() {
            return file;
        }

        /**
         * Transfers ownership of the staged file and its private directory to the caller so
         * {@link #close()} will not delete them.
         *
         * @return normalized absolute staged file path
         */
        public Path retain() {
            this.retained = true;
            return file;
        }

        @Override
        public void close() {
            if (!retained) {
                deleteQuietly(file);
                deleteQuietly(directory);
            }
        }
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
