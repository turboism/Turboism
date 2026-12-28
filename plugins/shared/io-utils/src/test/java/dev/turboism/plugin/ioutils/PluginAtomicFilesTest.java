package dev.turboism.plugin.ioutils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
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
    void writeStringWithoutFsyncCreatesParentsAndReplacesAtomically() throws IOException {
        final Path target = tempDir.resolve("cache/index.json");
        PluginAtomicFiles.writeString(target, "{\"v\":1}", PluginAtomicFiles.Durability.NONE);
        assertEquals("{\"v\":1}", Files.readString(target, StandardCharsets.UTF_8));

        PluginAtomicFiles.writeString(target, "{\"v\":2}", PluginAtomicFiles.Durability.NONE);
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
                PluginAtomicFiles.Durability.FSYNC,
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
    void publishDoesNotFallbackOnFileAlreadyExistsException() throws IOException {
        final Path target = tempDir.resolve("existing.txt");
        Files.writeString(target, "before", StandardCharsets.UTF_8);
        final List<List<StandardCopyOption>> calls = new ArrayList<>();

        assertThrows(
                FileAlreadyExistsException.class,
                () -> PluginAtomicFiles.publishInternal(
                        target,
                        "after".getBytes(StandardCharsets.UTF_8),
                        dir -> Files.createTempFile(dir, "existing-", ".tmp"),
                        PluginAtomicFiles.PublishHook.NOOP,
                        PluginAtomicFiles.Durability.FSYNC,
                        (source, dest, options) -> {
                            calls.add(Arrays.asList(options));
                            throw new FileAlreadyExistsException(dest.toString());
                        }));

        assertEquals(1, calls.size());
        assertEquals("before", Files.readString(target, StandardCharsets.UTF_8));
        assertNoTempFilesRemaining(tempDir, target);
    }

    @Test
    void publishNormalizesTargetPath() throws IOException {
        final Path subDir = Files.createDirectories(tempDir.resolve("nested"));
        final Path unnormalized = subDir.resolve("../normalized.txt");
        final Path expected = tempDir.resolve("normalized.txt").toAbsolutePath().normalize();
        final AtomicReference<Path> seenBefore = new AtomicReference<>();
        final AtomicReference<Path> seenAfter = new AtomicReference<>();

        PluginAtomicFiles.publish(
                unnormalized,
                "clean".getBytes(StandardCharsets.UTF_8),
                dir -> Files.createTempFile(dir, "norm-", ".tmp"),
                new PluginAtomicFiles.PublishHook() {
                    @Override
                    public void beforePublish(final Path staged, final Path dest) {
                        seenBefore.set(dest);
                    }

                    @Override
                    public void afterPublish(final Path dest) {
                        seenAfter.set(dest);
                    }
                },
                PluginAtomicFiles.Durability.NONE);

        assertEquals(expected, seenBefore.get());
        assertEquals(expected, seenAfter.get());
        assertEquals("clean", Files.readString(expected, StandardCharsets.UTF_8));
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

        PluginAtomicFiles.moveReplacingInternal(
                staged, target, PluginAtomicFiles.Durability.NONE, (source, dest, options) -> {
                    if (Arrays.asList(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
                        throw new AtomicMoveNotSupportedException(source.toString(), dest.toString(), "simulated");
                    }
                    Files.move(source, dest, options);
                });

        assertFalse(Files.exists(staged));
        assertEquals("new-gif", Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    void moveReplacingNormalizesPaths() throws IOException {
        final Path subDir = Files.createDirectories(tempDir.resolve("sub"));
        final Path staged = tempDir.resolve("staged-norm.gif");
        final Path expectedTarget =
                tempDir.resolve("target-norm.gif").toAbsolutePath().normalize();
        Files.writeString(staged, "gif-bytes", StandardCharsets.UTF_8);
        final AtomicReference<Path> seenSource = new AtomicReference<>();
        final AtomicReference<Path> seenDest = new AtomicReference<>();

        PluginAtomicFiles.moveReplacingInternal(
                subDir.resolve("../staged-norm.gif"),
                subDir.resolve("../target-norm.gif"),
                PluginAtomicFiles.Durability.FSYNC,
                (source, dest, options) -> {
                    seenSource.set(source);
                    seenDest.set(dest);
                    Files.move(source, dest, options);
                });

        assertEquals(staged.toAbsolutePath().normalize(), seenSource.get());
        assertEquals(expectedTarget, seenDest.get());
        assertEquals("gif-bytes", Files.readString(expectedTarget, StandardCharsets.UTF_8));
    }

    @Test
    void withTempFileWritesContentReturnsResultAndCleansUp() throws IOException {
        final byte[] payload = "staged-audio-bytes".getBytes(StandardCharsets.UTF_8);
        final AtomicReference<Path> stagedRef = new AtomicReference<>();

        final String result = PluginAtomicFiles.withTempFile("turboism-test-", ".wav", payload, staged -> {
            stagedRef.set(staged);
            assertTrue(Files.exists(staged));
            assertTrue(staged.getFileName().toString().startsWith("turboism-test-"));
            assertTrue(staged.getFileName().toString().endsWith(".wav"));
            assertEquals("staged-audio-bytes", Files.readString(staged, StandardCharsets.UTF_8));
            return "ok:" + Files.size(staged);
        });

        assertEquals("ok:" + payload.length, result);
        assertFalse(Files.exists(stagedRef.get()), "Temporary file must be deleted after normal completion");
    }

    @Test
    void withTempFileCleansUpWhenActionThrowsIOException() {
        final AtomicReference<Path> stagedRef = new AtomicReference<>();

        final IOException thrown = assertThrows(
                IOException.class,
                () -> PluginAtomicFiles.withTempFile(
                        "turboism-ioerr-", ".json", "{}".getBytes(StandardCharsets.UTF_8), staged -> {
                            stagedRef.set(staged);
                            assertTrue(Files.exists(staged));
                            throw new IOException("simulated read failure");
                        }));

        assertEquals("simulated read failure", thrown.getMessage());
        assertFalse(Files.exists(stagedRef.get()), "Temporary file must be deleted when action throws IOException");
    }

    @Test
    void withTempFileCleansUpWhenActionThrowsRuntimeException() {
        final AtomicReference<Path> stagedRef = new AtomicReference<>();

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> PluginAtomicFiles.withTempFile(
                        "turboism-rterr-", ".wav", "data".getBytes(StandardCharsets.UTF_8), staged -> {
                            stagedRef.set(staged);
                            assertTrue(Files.exists(staged));
                            throw new IllegalStateException("simulated host failure");
                        }));

        assertEquals("simulated host failure", thrown.getMessage());
        assertFalse(
                Files.exists(stagedRef.get()), "Temporary file must be deleted when action throws RuntimeException");
    }

    private static void assertNoTempFilesRemaining(final Path directory, final Path expectedTarget) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            final List<Path> others =
                    entries.filter(path -> !path.equals(expectedTarget)).toList();
            assertTrue(others.isEmpty(), "Unexpected leftover files: " + others);
        }
    }
}
