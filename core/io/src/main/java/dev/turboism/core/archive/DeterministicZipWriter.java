package dev.turboism.core.archive;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Pure synchronous deterministic UTF-8 ZIP writer.
 *
 * <p>Every entry is written with a zeroed timestamp ({@code 0L}) and UTF-8 entry names so
 * identical inputs in identical order produce byte-for-byte reproducible archives.</p>
 */
public final class DeterministicZipWriter implements AutoCloseable {

    private final ZipOutputStream zip;

    /**
     * Opens a deterministic ZIP writer over {@code output}.
     *
     * @param output downstream stream receiving the ZIP bytes
     */
    public DeterministicZipWriter(final OutputStream output) {
        this.zip = new ZipOutputStream(Objects.requireNonNull(output, "output"), StandardCharsets.UTF_8);
    }

    /**
     * Writes a deflated entry with a zeroed timestamp.
     *
     * @param entryName archive entry path
     * @param content uncompressed entry bytes
     * @throws IOException when writing the entry fails
     */
    public void writeDeflated(final String entryName, final byte[] content) throws IOException {
        Objects.requireNonNull(entryName, "entryName");
        Objects.requireNonNull(content, "content");
        final ZipEntry entry = new ZipEntry(entryName);
        entry.setMethod(ZipEntry.DEFLATED);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(content);
        zip.closeEntry();
    }

    /**
     * Writes an uncompressed ({@code STORED}) entry with a zeroed timestamp and computed CRC-32.
     *
     * @param entryName archive entry path
     * @param content entry bytes to store verbatim
     * @throws IOException when writing the entry fails
     */
    public void writeStored(final String entryName, final byte[] content) throws IOException {
        Objects.requireNonNull(entryName, "entryName");
        Objects.requireNonNull(content, "content");
        final CRC32 crc = new CRC32();
        crc.update(content);
        writeStored(entryName, content.length, crc.getValue(), out -> out.write(content));
    }

    /**
     * Writes an uncompressed ({@code STORED}) entry using caller-supplied size, CRC-32, and
     * streaming payload writer to avoid extra byte-array copies for pre-buffered payloads.
     *
     * @param entryName archive entry path
     * @param size exact byte length written by {@code writer}
     * @param crc32 precomputed CRC-32 checksum of the payload
     * @param writer callback writing exactly {@code size} bytes to the entry stream
     * @throws IOException when writing the entry fails
     */
    public void writeStored(final String entryName, final long size, final long crc32, final PayloadWriter writer)
            throws IOException {
        Objects.requireNonNull(entryName, "entryName");
        Objects.requireNonNull(writer, "writer");
        if (size < 0L) {
            throw new IllegalArgumentException("size must be non-negative: " + size);
        }
        final ZipEntry entry = new ZipEntry(entryName);
        entry.setTime(0L);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(size);
        entry.setCompressedSize(size);
        entry.setCrc(crc32);
        zip.putNextEntry(entry);
        writer.writeTo(zip);
        zip.closeEntry();
    }

    /**
     * Finishes writing the ZIP central directory without closing the underlying stream.
     *
     * @throws IOException when finalizing the archive fails
     */
    public void finish() throws IOException {
        zip.finish();
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }

    /** Streams a pre-sized entry payload into a {@link DeterministicZipWriter}. */
    @FunctionalInterface
    public interface PayloadWriter {

        /**
         * Writes the entry bytes to {@code out}.
         *
         * @param out entry output stream
         * @throws IOException when writing fails
         */
        void writeTo(OutputStream out) throws IOException;
    }
}
