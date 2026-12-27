package dev.turboism.plugin.ioutils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PluginAtomicFilesTest {

    @TempDir
    Path tempDir;

    @Test
    void writeStringCreatesParentsAndReplacesAtomically() throws IOException {
        final Path target = tempDir.resolve("nested/state.json");
        PluginAtomicFiles.writeString(target, "{\"v\":1}");
        assertEquals("{\"v\":1}", Files.readString(target, StandardCharsets.UTF_8));

        PluginAtomicFiles.writeString(target, "{\"v\":2}");
        assertEquals("{\"v\":2}", Files.readString(target, StandardCharsets.UTF_8));
        assertNoTempFilesRemaining(target.getParent(), target);
    }

    @Test
    void publishFallsBackWhenAtomicMoveIsUnsupported() throws IOException {
        final Path target = tempDir.resolve("fallback.txt");
        Files.writeString(target, "before", StandardCharsets.UTF_8);
        final List<List<StandardCopyOption>> calls = new ArrayList<>();

        PluginAtomicFiles.publishInternal(
                target,
                "after".getBytes(StandardCharsets.UTF_8),
                dir -> Files.createTempFile(dir, "fallback-", ".tmp"),
                PluginAtomicFiles.PublishHook.NOOP,
                (source, dest, options) -> {
                    calls.add(Arrays.asList(options));
                    if (Arrays.asList(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
                        throw new AtomicMoveNotSupportedException(source.toString(), dest.toString(), "simulated");
                    }
                    Files.move(source, dest, options);
                });

        assertEquals(2, calls.size());
        assertTrue(calls.get(0).contains(StandardCopyOption.ATOMIC_MOVE));
        assertFalse(calls.get(1).contains(StandardCopyOption.ATOMIC_MOVE));
        assertTrue(calls.get(1).contains(StandardCopyOption.REPLACE_EXISTING));
        assertEquals("after", Files.readString(target, StandardCharsets.UTF_8));
        assertNoTempFilesRemaining(tempDir, target);
    }

    @Test
    void publishCleansUpTempFileWhenBeforeHookFails() throws IOException {
        final Path target = tempDir.resolve("guarded.txt");
        Files.writeString(target, "original", StandardCharsets.UTF_8);
        final AtomicReference<Path> stagedRef = new AtomicReference<>();

        assertThrows(
                IOException.class,
                () -> PluginAtomicFiles.publish(
                        target,
                        "replacement".getBytes(StandardCharsets.UTF_8),
                        dir -> {
                            final Path staged = Files.createTempFile(dir, "guarded-", ".tmp");
                            stagedRef.set(staged);
                            return staged;
                        },
                        new PluginAtomicFiles.PublishHook() {
                            @Override
                            public void beforePublish(final Path staged, final Path dest) throws IOException {
                                throw new IOException("rejected by guard");
                            }
                        }));

        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(Files.exists(stagedRef.get()));
        assertNoTempFilesRemaining(tempDir, target);
    }

    @Test
    void publishInvokesBeforeAndAfterHooksInOrder() throws IOException {
        final Path target = tempDir.resolve("hooked.txt");
        final List<String> events = new ArrayList<>();

        PluginAtomicFiles.publish(
                target,
                "payload".getBytes(StandardCharsets.UTF_8),
                dir -> Files.createTempFile(dir, "hooked-", ".tmp"),
                new PluginAtomicFiles.PublishHook() {
                    @Override
                    public void beforePublish(final Path staged, final Path dest) throws IOException {
                        assertTrue(Files.exists(staged));
                        assertFalse(Files.exists(dest));
                        events.add("before");
                    }

                    @Override
                    public void afterPublish(final Path dest) throws IOException {
                        assertEquals("payload", Files.readString(dest, StandardCharsets.UTF_8));
                        events.add("after");
                    }
                });

        assertEquals(List.of("before", "after"), events);
        assertNoTempFilesRemaining(tempDir, target);
    }

    @Test
    void moveReplacingReplacesTargetAndHandlesAtomicFallback() throws IOException {
        final Path staged = tempDir.resolve("staged.gif");
        final Path target = tempDir.resolve("output.gif");
        Files.writeString(staged, "new-gif", StandardCharsets.UTF_8);
        Files.writeString(target, "old-gif", StandardCharsets.UTF_8);

        PluginAtomicFiles.moveReplacingInternal(staged, target, (source, dest, options) -> {
            if (Arrays.asList(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
                throw new AtomicMoveNotSupportedException(source.toString(), dest.toString(), "simulated");
            }
            Files.move(source, dest, options);
        });

        assertFalse(Files.exists(staged));
        assertEquals("new-gif", Files.readString(target, StandardCharsets.UTF_8));
    }

    private static void assertNoTempFilesRemaining(final Path directory, final Path expectedTarget) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            final List<Path> others =
                    entries.filter(path -> !path.equals(expectedTarget)).toList();
            assertTrue(others.isEmpty(), "Unexpected leftover files: " + others);
        }
    }
}
