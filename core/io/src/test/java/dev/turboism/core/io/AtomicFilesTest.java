package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {

    @TempDir
    Path tempDir;

    @Test
    void writeStringAndWriteBytesCreateParentsAndReplaceTarget() throws Exception {
        final Path nested = tempDir.resolve("a/b/config.json");
        AtomicFiles.writeString(nested, "{\"v\":1}");
        assertEquals("{\"v\":1}", Files.readString(nested, StandardCharsets.UTF_8));

        AtomicFiles.writeString(nested, "{\"v\":2}", AtomicFiles.Durability.NONE);
        assertEquals("{\"v\":2}", Files.readString(nested, StandardCharsets.UTF_8));

        AtomicFiles.writeBytes(nested, "raw".getBytes(StandardCharsets.UTF_8));
        assertEquals("raw", Files.readString(nested, StandardCharsets.UTF_8));
    }

    @Test
    void publishInvokesHooksAndCleansUpStagedFileOnAbort() throws Exception {
        final Path target = tempDir.resolve("state.json");
        AtomicFiles.writeString(target, "old");

        final AtomicBoolean beforeRan = new AtomicBoolean(false);
        final AtomicBoolean afterRan = new AtomicBoolean(false);
        final AtomicReference<Path> stagedRef = new AtomicReference<>();

        assertThrows(
                IOException.class,
                () -> AtomicFiles.publish(
                        target,
                        "new".getBytes(StandardCharsets.UTF_8),
                        dir -> {
                            final Path staged = Files.createTempFile(dir, "state-", ".tmp");
                            stagedRef.set(staged);
                            return staged;
                        },
                        new AtomicFiles.PublishHook() {
                            @Override
                            public void beforePublish(final Path staged, final Path dest) throws IOException {
                                beforeRan.set(true);
                                throw new IOException("aborted");
                            }

                            @Override
                            public void afterPublish(final Path dest) {
                                afterRan.set(true);
                            }
                        }));

        assertTrue(beforeRan.get());
        assertFalse(afterRan.get());
        assertFalse(Files.exists(stagedRef.get()));
        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    void withTempFileStagesBytesAndDeletesTempFileOnExit() throws Exception {
        final AtomicReference<Path> seenPath = new AtomicReference<>();
        final String read =
                AtomicFiles.withTempFile("atomic-test-", ".bin", "hello".getBytes(StandardCharsets.UTF_8), path -> {
                    seenPath.set(path);
                    return Files.readString(path, StandardCharsets.UTF_8);
                });
        assertEquals("hello", read);
        assertFalse(Files.exists(seenPath.get()));
    }

    @Test
    void moveReplacingReplacesExistingTarget() throws Exception {
        final Path staged = tempDir.resolve("staged.bin");
        final Path target = tempDir.resolve("target.bin");
        Files.writeString(staged, "fresh", StandardCharsets.UTF_8);
        Files.writeString(target, "stale", StandardCharsets.UTF_8);

        AtomicFiles.moveReplacing(staged, target, AtomicFiles.Durability.NONE);

        assertFalse(Files.exists(staged));
        assertEquals("fresh", Files.readString(target, StandardCharsets.UTF_8));
    }
}
