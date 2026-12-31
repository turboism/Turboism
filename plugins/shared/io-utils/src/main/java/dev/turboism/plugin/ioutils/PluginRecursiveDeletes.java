package dev.turboism.plugin.ioutils;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.EnumSet;
import java.util.Objects;

/**
 * Policy-driven recursive deletion primitive shared by first-party Turboism plugins.
 *
 * <p>Mirrors {@code dev.turboism.core.io.RecursiveDeletes} for plugin modules that cannot depend on
 * {@code :runtime}: never follows symbolic links and tolerates read-only entries on Windows and
 * POSIX file systems.</p>
 */
public final class PluginRecursiveDeletes {

    /** Error-handling policy when deleting entries in a directory tree. */
    public enum ErrorPolicy {
        /** Propagate the first {@link IOException} encountered during traversal or deletion. */
        FAIL_FAST,
        /** Swallow {@link IOException} per entry and continue deleting remaining entries. */
        BEST_EFFORT
    }

    private PluginRecursiveDeletes() {}

    /**
     * Deletes {@code root} and, if it is a real directory, all of its descendants without following
     * symbolic links.
     *
     * <p>If {@code root} is {@code null} or does not exist (checked with
     * {@link LinkOption#NOFOLLOW_LINKS}), this method is a no-op. If {@code root} is itself a
     * symbolic link, only the link is removed and its target is never visited.</p>
     *
     * @param root path to delete, or {@code null}
     * @param errorPolicy whether to fail on the first I/O error or continue best-effort
     * @throws IOException when {@code errorPolicy} is {@link ErrorPolicy#FAIL_FAST} and an I/O
     *     error occurs
     */
    public static void delete(final Path root, final ErrorPolicy errorPolicy) throws IOException {
        Objects.requireNonNull(errorPolicy, "errorPolicy");
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(root)) {
            deleteSingle(root, true, errorPolicy);
            return;
        }
        try {
            Files.walkFileTree(
                    root, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs)
                                throws IOException {
                            deleteSingle(file, attrs.isSymbolicLink(), errorPolicy);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(final Path file, final IOException exc)
                                throws IOException {
                            if (errorPolicy == ErrorPolicy.FAIL_FAST) {
                                throw exc;
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(final Path dir, final IOException exc)
                                throws IOException {
                            if (exc != null && errorPolicy == ErrorPolicy.FAIL_FAST) {
                                throw exc;
                            }
                            deleteSingle(dir, false, errorPolicy);
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException failure) {
            if (errorPolicy == ErrorPolicy.FAIL_FAST) {
                throw failure;
            }
        }
    }

    /**
     * Best-effort recursive deletion that never throws {@link IOException}.
     *
     * @param root path to delete, or {@code null}
     */
    public static void deleteQuietly(final Path root) {
        try {
            delete(root, ErrorPolicy.BEST_EFFORT);
        } catch (IOException ignored) {
            // BEST_EFFORT never propagates IOException; guard defensively.
        }
    }

    /**
     * Deletes a single entry if it exists (checked with {@link LinkOption#NOFOLLOW_LINKS}),
     * clearing the read-only attribute on non-symlink entries when needed and retrying once on
     * {@link AccessDeniedException}.
     *
     * @param path entry to delete, or {@code null}
     * @return {@code true} if an entry was deleted, {@code false} if {@code path} was {@code null}
     *     or did not exist
     * @throws IOException if deletion fails
     */
    public static boolean deleteEntry(final Path path) throws IOException {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        return deleteEntryInternal(path, Files.isSymbolicLink(path));
    }

    private static void deleteSingle(final Path path, final boolean isSymbolicLink, final ErrorPolicy errorPolicy)
            throws IOException {
        try {
            deleteEntryInternal(path, isSymbolicLink);
        } catch (IOException failure) {
            if (errorPolicy == ErrorPolicy.FAIL_FAST) {
                throw failure;
            }
        }
    }

    private static boolean deleteEntryInternal(final Path path, final boolean isSymbolicLink) throws IOException {
        if (isSymbolicLink) {
            return Files.deleteIfExists(path);
        }
        if (!Files.isWritable(path)) {
            clearReadOnly(path);
        }
        try {
            return Files.deleteIfExists(path);
        } catch (AccessDeniedException denied) {
            if (!clearReadOnly(path)) {
                throw denied;
            }
            return Files.deleteIfExists(path);
        }
    }

    private static boolean clearReadOnly(final Path path) {
        boolean cleared = false;
        try {
            final DosFileAttributeView dos =
                    Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (dos != null) {
                dos.setReadOnly(false);
                cleared = true;
            }
        } catch (IOException | UnsupportedOperationException ignored) {
            // Fall through to File#setWritable for POSIX or non-DOS file systems.
        }
        if (path.toFile().setWritable(true)) {
            cleared = true;
        }
        return cleared;
    }
}
