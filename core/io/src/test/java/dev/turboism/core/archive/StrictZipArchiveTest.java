package dev.turboism.core.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class StrictZipArchiveTest {

    private static final StrictZipArchive.Limits LIMITS =
            new StrictZipArchive.Limits(1024 * 1024, 256 * 1024, 512 * 1024, 64, 200.0);

    private static final ArchivePathPolicy POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(value)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe path", name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException("ARCHIVE_PATH_COLLISION", "Collision", collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };

    @TempDir
    Path tempDir;

    @Test
    void readBytesReturnsVerifiedEntryContentAndEnforcesCustomLimit() throws Exception {
        final byte[] payload = "hello strict zip".getBytes(StandardCharsets.UTF_8);
        final Path zipPath = writeZip(tempDir.resolve("sample.zip"), "dir/hello.txt", payload);

        try (StrictZipArchive archive = StrictZipArchive.open(zipPath, LIMITS, POLICY)) {
            final StrictZipArchive.Entry entry = archive.entry("dir/hello.txt");
            assertArrayEquals(payload, archive.readBytes(entry));
            assertArrayEquals(payload, archive.readBytes(entry, payload.length));

            final ArchiveStructureException tooLarge =
                    assertThrows(ArchiveStructureException.class, () -> archive.readBytes(entry, payload.length - 1));
            assertEquals("ARCHIVE_ENTRY_TOO_LARGE", tooLarge.code());
            assertEquals("dir/hello.txt", tooLarge.problemPath());
        }
    }

    @Test
    void consumeWithChunkHookInvokesCallbackAndPropagatesCancellation() throws Exception {
        final byte[] payload = new byte[128 * 1024];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 31 + 7);
        }
        final Path zipPath = writeZip(tempDir.resolve("chunked.zip"), "data.bin", payload);

        try (StrictZipArchive archive = StrictZipArchive.open(zipPath, LIMITS, POLICY)) {
            final StrictZipArchive.Entry entry = archive.entry("data.bin");
            final AtomicInteger calls = new AtomicInteger();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final StrictZipArchive.Observation observation = archive.consume(entry, out, calls::incrementAndGet);
            assertEquals(payload.length, observation.size());
            assertArrayEquals(payload, out.toByteArray());
            assertTrue(calls.get() >= 2, "Expected chunk hook to run before and during reads");

            final AtomicInteger abortAfter = new AtomicInteger();
            final IllegalStateException cancelled = assertThrows(IllegalStateException.class, () -> {
                archive.consume(entry, new ByteArrayOutputStream(), () -> {
                    if (abortAfter.incrementAndGet() >= 2) {
                        throw new IllegalStateException("cancelled");
                    }
                });
            });
            assertEquals("cancelled", cancelled.getMessage());
        }
    }

    private static Path writeZip(final Path path, final String entryName, final byte[] content) throws Exception {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path), StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content);
            zos.closeEntry();
        }
        return path;
    }
}
