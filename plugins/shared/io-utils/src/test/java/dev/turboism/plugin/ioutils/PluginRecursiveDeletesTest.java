package dev.turboism.plugin.ioutils;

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

final class PluginRecursiveDeletesTest {

    @Test
    void deletesReadOnlyFilesRecursively(@TempDir final Path tempDir) throws IOException {
        final Path root = Files.createDirectory(tempDir.resolve("staging"));
        final Path nested = Files.createDirectory(root.resolve("sub"));
        final Path readOnly = Files.writeString(nested.resolve("locked.txt"), "immutable");
        assertTrue(readOnly.toFile().setReadOnly());

        PluginRecursiveDeletes.delete(root, PluginRecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(root, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    void doesNotTraverseRootOrNestedSymbolicLinks(@TempDir final Path tempDir) throws IOException {
        final Path outside = Files.createDirectory(tempDir.resolve("outside"));
        final Path sentinel = Files.writeString(outside.resolve("keep.txt"), "do-not-delete");

        final Path rootLink = tempDir.resolve("root-link");
        Files.createSymbolicLink(rootLink, outside);
        PluginRecursiveDeletes.delete(rootLink, PluginRecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(rootLink, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(sentinel));
        assertEquals("do-not-delete", Files.readString(sentinel));

        final Path tree = Files.createDirectory(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("local.txt"), "bye");
        Files.createSymbolicLink(tree.resolve("escape-link"), outside);

        PluginRecursiveDeletes.delete(tree, PluginRecursiveDeletes.ErrorPolicy.FAIL_FAST);

        assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(sentinel));
        assertEquals("do-not-delete", Files.readString(sentinel));
    }

    @Test
    void bestEffortAndDeleteQuietlyTolerateMissingNullAndUnremovableEntries(@TempDir final Path tempDir)
            throws IOException {
        assertDoesNotThrow(() -> PluginRecursiveDeletes.deleteQuietly(null));
        assertDoesNotThrow(() -> PluginRecursiveDeletes.deleteQuietly(tempDir.resolve("missing")));
        assertFalse(PluginRecursiveDeletes.deleteEntry(null));
        assertFalse(PluginRecursiveDeletes.deleteEntry(tempDir.resolve("missing")));

        final Path root = Files.createDirectory(tempDir.resolve("best-effort"));
        final Path deletable = Files.writeString(root.resolve("a.txt"), "ok");
        final Path lockedDir = Files.createDirectory(root.resolve("locked-dir"));
        final Path trappedFile = Files.writeString(lockedDir.resolve("trapped.txt"), "stuck");

        final boolean posixSupported = Files.getFileStore(root).supportsFileAttributeView("posix");
        if (posixSupported && !"root".equals(System.getProperty("user.name"))) {
            Files.setPosixFilePermissions(lockedDir, PosixFilePermissions.fromString("---------"));
            try {
                assertDoesNotThrow(
                        () -> PluginRecursiveDeletes.delete(root, PluginRecursiveDeletes.ErrorPolicy.BEST_EFFORT));
                assertFalse(Files.exists(deletable, LinkOption.NOFOLLOW_LINKS));
                assertTrue(Files.exists(lockedDir, LinkOption.NOFOLLOW_LINKS));

                assertThrows(
                        IOException.class,
                        () -> PluginRecursiveDeletes.delete(lockedDir, PluginRecursiveDeletes.ErrorPolicy.FAIL_FAST));
            } finally {
                if (Files.exists(lockedDir, LinkOption.NOFOLLOW_LINKS)) {
                    Files.setPosixFilePermissions(lockedDir, PosixFilePermissions.fromString("rwxr-xr-x"));
                }
                Files.deleteIfExists(trappedFile);
                Files.deleteIfExists(lockedDir);
                Files.deleteIfExists(root);
            }
        } else {
            PluginRecursiveDeletes.deleteQuietly(root);
            assertFalse(Files.exists(root, LinkOption.NOFOLLOW_LINKS));
        }
    }
}
