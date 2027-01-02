package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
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

    @Test
    void privateStagedFileAppliesPosixPermissionsAndCleansUpFileThenDirectory(@TempDir final Path tempDir)
            throws IOException {
        final Path stagedFile;
        final Path stagedDir;
        try (TempFiles.StagedHandle handle =
                TempFiles.createPrivateStagedFileIn(tempDir, "turboism-stage-", "character_v2.psd")) {
            stagedDir = handle.directory();
            stagedFile = handle.path();
            assertEquals(tempDir.toAbsolutePath().normalize(), stagedDir.getParent());
            assertTrue(stagedDir.getFileName().toString().startsWith("turboism-stage-"));
            assertEquals(stagedDir, stagedFile.getParent());
            assertEquals("character_v2.psd", stagedFile.getFileName().toString());
            assertTrue(Files.isDirectory(stagedDir));
            assertTrue(Files.isRegularFile(stagedFile));
            if (Files.getFileStore(stagedFile).supportsFileAttributeView("posix")) {
                assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(stagedDir));
                assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(stagedFile));
            }
        }
        assertFalse(Files.exists(stagedFile), "staged file must be deleted on close");
        assertFalse(Files.exists(stagedDir), "private staging directory must be deleted on close");

        final Path retainedFile;
        final Path retainedDir;
        try (TempFiles.StagedHandle handle =
                TempFiles.createPrivateStagedFileIn(tempDir, "turboism-retain-", "keep.psd")) {
            retainedDir = handle.directory();
            Files.writeString(handle.path(), "retained-payload");
            retainedFile = handle.retain();
        }
        assertTrue(Files.exists(retainedFile));
        assertTrue(Files.exists(retainedDir));
        TempFiles.deleteQuietly(retainedFile);
        TempFiles.deleteQuietly(retainedDir);
    }

    @Test
    void privateStagedFileRejectsTraversalNamesWithoutLeakingDirectory(@TempDir final Path tempDir) throws IOException {
        for (final String unsafe :
                new String[] {null, "", " ", ".", "..", "../escape.psd", "sub/file.psd", "a\\b.psd"}) {
            assertThrows(IOException.class, () -> TempFiles.createPrivateStagedFileIn(tempDir, "stage-", unsafe));
        }
        try (var entries = Files.list(tempDir)) {
            assertEquals(0, entries.count(), "rejected staged file names must not leak private directories");
        }
    }

    @Test
    void syncLastModifiedTimeQuietlyUpdatesMtimeAndIgnoresNullOrMissing(@TempDir final Path tempDir)
            throws IOException {
        final Path file = Files.writeString(tempDir.resolve("sample.psd"), "data");
        final FileTime target = FileTime.from(Instant.ofEpochMilli(1_700_000_555_000L));
        TempFiles.syncLastModifiedTimeQuietly(file, target);
        assertEquals(target.toMillis(), file.toFile().lastModified());
        assertDoesNotThrow(() -> TempFiles.syncLastModifiedTimeQuietly(null, target));
        assertDoesNotThrow(() -> TempFiles.syncLastModifiedTimeQuietly(file, null));
        assertDoesNotThrow(() -> TempFiles.syncLastModifiedTimeQuietly(tempDir.resolve("missing.psd"), target));
    }
}
