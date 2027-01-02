package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RecursiveDeletesTest {

    @Test
    void deletesReadOnlyFilesRecursively(@TempDir final Path tempDir) throws IOException {
        final Path root = Files.createDirectory(tempDir.resolve("staging"));
        final Path nested = Files.createDirectory(root.resolve("sub"));
        final Path readOnly = Files.writeString(nested.resolve("locked.txt"), "immutable");
        assertTrue(readOnly.toFile().setReadOnly());

        RecursiveDeletes.delete(root, RecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(root, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void doesNotTraverseRootOrNestedSymbolicLinks(@TempDir final Path tempDir) throws IOException {
        final Path outside = Files.createDirectory(tempDir.resolve("outside"));
        final Path sentinel = Files.writeString(outside.resolve("keep.txt"), "do-not-delete");

        // 1. Root symlink pointing to outside directory.
        final Path rootLink = tempDir.resolve("root-link");
        Files.createSymbolicLink(rootLink, outside);
        RecursiveDeletes.delete(rootLink, RecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(rootLink, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(sentinel));
        assertEquals("do-not-delete", Files.readString(sentinel));

        // 2. Nested symlink inside a real directory pointing to outside directory.
        final Path tree = Files.createDirectory(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("local.txt"), "bye");
        Files.createSymbolicLink(tree.resolve("escape-link"), outside);

        RecursiveDeletes.delete(tree, RecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(sentinel));
        assertEquals("do-not-delete", Files.readString(sentinel));
    }

    @Test
    void bestEffortAndDeleteQuietlyTolerateMissingNullAndUnremovableEntries(@TempDir final Path tempDir)
            throws IOException {
        assertDoesNotThrow(() -> RecursiveDeletes.deleteQuietly(null));
        assertDoesNotThrow(() -> RecursiveDeletes.deleteQuietly(tempDir.resolve("missing")));
        assertFalse(RecursiveDeletes.deleteEntry(null));
        assertFalse(RecursiveDeletes.deleteEntry(tempDir.resolve("missing")));

        final Path root = Files.createDirectory(tempDir.resolve("best-effort"));
        final Path deletable = Files.writeString(root.resolve("a.txt"), "ok");
        final Path lockedDir = Files.createDirectory(root.resolve("locked-dir"));
        final Path trappedFile = Files.writeString(lockedDir.resolve("trapped.txt"), "stuck");

        final boolean posixSupported = Files.getFileStore(root).supportsFileAttributeView("posix");
        if (posixSupported && !"root".equals(System.getProperty("user.name"))) {
            // Removing all permissions on lockedDir causes walkFileTree to report AccessDeniedException
            // via visitFileFailed without descending into lockedDir.
            Files.setPosixFilePermissions(lockedDir, PosixFilePermissions.fromString("---------"));
            try {
                // BEST_EFFORT must not throw and must still delete sibling entries.
                assertDoesNotThrow(() -> RecursiveDeletes.delete(root, RecursiveDeletes.ErrorPolicy.BEST_EFFORT));
                assertFalse(Files.exists(deletable, LinkOption.NOFOLLOW_LINKS));
                assertTrue(Files.exists(lockedDir, LinkOption.NOFOLLOW_LINKS));

                // FAIL_FAST must propagate the I/O failure on the unreadable directory.
                assertThrows(
                        IOException.class,
                        () -> RecursiveDeletes.delete(lockedDir, RecursiveDeletes.ErrorPolicy.FAIL_FAST));
            } finally {
                if (Files.exists(lockedDir, LinkOption.NOFOLLOW_LINKS)) {
                    Files.setPosixFilePermissions(lockedDir, PosixFilePermissions.fromString("rwxr-xr-x"));
                }
                Files.deleteIfExists(trappedFile);
                Files.deleteIfExists(lockedDir);
                Files.deleteIfExists(root);
            }
        } else {
            RecursiveDeletes.deleteQuietly(root);
            assertFalse(Files.exists(root, LinkOption.NOFOLLOW_LINKS));
        }
    }
}
