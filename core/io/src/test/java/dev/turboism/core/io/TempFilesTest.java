package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class TempFilesTest {

    @Test
    void handleDeletesOnCloseUnlessRetained(@TempDir final Path tempDir) throws IOException {
        final Path autoDeleted;
        try (TempFiles.Handle handle = TempFiles.createIn(tempDir, "stage-", ".tmp")) {
            autoDeleted = handle.path();
            assertTrue(autoDeleted.isAbsolute());
            assertEquals(autoDeleted.normalize(), autoDeleted);
            assertEquals(tempDir.toAbsolutePath().normalize(), autoDeleted.getParent());
            assertTrue(Files.exists(autoDeleted));
        }
        assertFalse(Files.exists(autoDeleted));

        final Path retained;
        try (TempFiles.Handle handle = TempFiles.createIn(tempDir, "keep-", ".tmp")) {
            Files.writeString(handle.path(), "payload");
            retained = handle.retain();
        }
        assertTrue(Files.exists(retained));
        assertEquals("payload", Files.readString(retained));
        TempFiles.deleteQuietly(retained);
        assertFalse(Files.exists(retained));
    }

    @Test
    void privateTempFileUsesOwnerOnlyPermissionsOnPosix(@TempDir final Path tempDir) throws IOException {
        try (TempFiles.Handle handle = TempFiles.createPrivateIn(tempDir, "secret-", ".zip")) {
            final Path path = handle.path();
            assertTrue(Files.exists(path));
            if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
                final Set<PosixFilePermission> perms = Files.getPosixFilePermissions(path);
                assertEquals(PosixFilePermissions.fromString("rw-------"), perms);
            }
        }
    }

    @Test
    void systemTempFileAndDeleteQuietlyAreNormalizedAndSafe() throws IOException {
        final Path created = TempFiles.createPath("turboism-test-", ".tmp");
        try {
            assertTrue(created.isAbsolute());
            assertEquals(created.normalize(), created);
            assertTrue(Files.exists(created));
        } finally {
            TempFiles.deleteQuietly(created);
        }
        assertFalse(Files.exists(created));
        assertDoesNotThrow(() -> TempFiles.deleteQuietly(null));
        assertDoesNotThrow(() -> TempFiles.deleteQuietly(created));
    }
}
