package dev.turboism.core.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

class DeterministicZipWriterTest {

    private static final ArchivePathPolicy STRICT_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String path = directory ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(path)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_INVALID", name, "Invalid archive path: " + name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", collision, "Duplicate archive path: " + collision);
            }
        }
    };

    @Test
    void writesReproducibleDeflatedAndStoredEntriesReadableByStrictZipArchive() throws Exception {
        final byte[] first = buildSampleArchive();
        final byte[] second = buildSampleArchive();
        assertArrayEquals(first, second);

        try (StrictZipArchive archive =
                StrictZipArchive.open(first, new StrictZipArchive.Limits(4096, 1024, 2048, 10, 100.0), STRICT_POLICY)) {
            assertEquals(3, archive.entries().size());
            assertEquals("hello", new String(archive.readBytes(archive.entries().get(0)), StandardCharsets.UTF_8));
            assertEquals(
                    "stored", new String(archive.readBytes(archive.entries().get(1)), StandardCharsets.UTF_8));
            assertEquals(
                    "streamed", new String(archive.readBytes(archive.entries().get(2)), StandardCharsets.UTF_8));
        }
    }

    private static byte[] buildSampleArchive() throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeterministicZipWriter writer = new DeterministicZipWriter(out)) {
            writer.writeDeflated("a/hello.txt", "hello".getBytes(StandardCharsets.UTF_8));
            writer.writeStored("b/stored.bin", "stored".getBytes(StandardCharsets.UTF_8));
            final byte[] streamed = "streamed".getBytes(StandardCharsets.UTF_8);
            final CRC32 crc = new CRC32();
            crc.update(streamed);
            writer.writeStored("c/streamed.bin", streamed.length, crc.getValue(), target -> target.write(streamed));
            writer.finish();
        }
        return out.toByteArray();
    }
}
