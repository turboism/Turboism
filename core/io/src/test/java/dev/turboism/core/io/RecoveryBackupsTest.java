package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecoveryBackupsTest {

    @TempDir
    Path tempDir;

    @Test
    void preservesSingleImageCorruptBackupAndReplacesPreviousImage() throws Exception {
        final Path state = tempDir.resolve("state.json");
        final Path backup = RecoveryBackups.siblingOf(state);
        assertEquals(tempDir.resolve("state.json.corrupt.bak"), backup);

        Files.writeString(state, "{corrupt-1");
        assertTrue(RecoveryBackups.preserveUnreadable(tempDir, state, 1024L, WriteOptions.DEFAULT));
        assertEquals("{corrupt-1", Files.readString(backup));

        Files.writeString(state, "{corrupt-2");
        assertTrue(RecoveryBackups.preserveUnreadable(tempDir, state, 1024L, WriteOptions.DEFAULT));
        assertEquals("{corrupt-2", Files.readString(backup));
    }

    @Test
    void skipsValidDocumentAndOversizedDocument() throws Exception {
        final Path state = tempDir.resolve("state.json");
        final Path backup = RecoveryBackups.siblingOf(state);

        Files.writeString(state, "{\"valid\":true}");
        assertFalse(RecoveryBackups.preserveIfUnreadable(tempDir, state, 1024L, WriteOptions.DEFAULT, bytes -> true));
        assertFalse(Files.exists(backup));

        Files.write(state, new byte[2048]);
        assertFalse(RecoveryBackups.preserveUnreadable(tempDir, state, 1024L, WriteOptions.DEFAULT));
        assertFalse(Files.exists(backup));
    }

    @Test
    void rejectsSymlinkAndReportsBestEffortFailureWithoutThrowing() throws Exception {
        final Path external = tempDir.resolve("external.json");
        Files.writeString(external, "{corrupt");
        final Path home = Files.createDirectory(tempDir.resolve("home"));
        final Path link = Files.createSymbolicLink(home.resolve("state.json"), external);
        final AtomicInteger failures = new AtomicInteger();

        assertFalse(RecoveryBackups.preserveIfUnreadable(
                home, link, 1024L, WriteOptions.DEFAULT, bytes -> false, err -> failures.incrementAndGet()));
        assertEquals(1, failures.get());
        assertFalse(Files.exists(RecoveryBackups.siblingOf(link)));
    }

    @Test
    void preservesWhenValidatorThrowsException() throws Exception {
        final Path state = tempDir.resolve("catalog-state.json");
        Files.write(state, "{bad".getBytes(StandardCharsets.UTF_8));

        assertTrue(RecoveryBackups.preserveIfUnreadable(tempDir, state, 1024L, WriteOptions.DEFAULT, bytes -> {
            throw new IllegalArgumentException("unparseable");
        }));
        assertEquals("{bad", Files.readString(RecoveryBackups.siblingOf(state)));
    }
}
