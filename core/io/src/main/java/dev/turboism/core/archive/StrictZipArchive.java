package dev.turboism.core.archive;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Strict, random-access ZIP structural validation followed by bounded streaming reads.
 *
 * <p>{@link StrictZipParser} proves the archive's structure against its central
 * directory (EOCD closure, CEN↔LOC consistency, unique normalized paths, declared
 * size/ratio bounds); {@link #consume} then re-verifies every extracted byte — counted
 * against the caller's per-entry bound and CRC-checked against the central record, so
 * neither a forged size nor corrupt payload survives. The central-directory view matches
 * what {@link ZipFile}/{@link java.net.URLClassLoader} see when the same bytes are
 * opened for loading.</p>
 *
 * <p>Two input shapes share the same parse and consume core: a {@code Path} (parsed over
 * a read-only channel, decompressed through {@link ZipFile} purely as a random-access
 * source) and an in-memory {@code byte[]} (parsed over a {@link ByteArrayChannel},
 * decompressed through a bounded data-window {@link InflaterInputStream} that can never
 * read outside the entry's declared compressed region).</p>
 */
public final class StrictZipArchive implements AutoCloseable {
    private static final int STREAM_BUFFER_BYTES = 64 * 1024;

    private final Source source;
    private final List<Entry> entries;
    private final Map<String, Entry> byName;
    private final Limits limits;

    /**
     * Strictly parses and opens a file-backed archive.
     *
     * @param path the path
     * @param limits the limits
     * @param policy the policy
     * @return the open
     * @throws java.lang.Exception if an error occurs
     */
    public static StrictZipArchive open(final Path path, final Limits limits, final ArchivePathPolicy policy)
            throws Exception {
        return ZipFileSource.openArchive(path, limits, policy);
    }

    /**
     * Strictly parses an in-memory archive image. The bytes are treated as the complete
     * archive: trailing data, a missing EOCD, or a central/local disagreement all reject
     * exactly as they do for the file backend.
     *
     * @param bytes the bytes
     * @param limits the limits
     * @param policy the policy
     * @return the open
     * @throws java.lang.Exception if an error occurs
     */
    public static StrictZipArchive open(final byte[] bytes, final Limits limits, final ArchivePathPolicy policy)
            throws Exception {
        final List<Entry> parsed = StrictZipParser.parse(new ByteArrayChannel(bytes), "archive", limits, policy);
        return new StrictZipArchive(new ByteArraySource(bytes), parsed, limits);
    }

    private StrictZipArchive(final Source source, final List<Entry> parsed, final Limits limits) throws Exception {
        this.limits = limits;
        try {
            source.open();
            this.source = source;
            entries = List.copyOf(parsed);
            final Map<String, Entry> index = new HashMap<>();
            for (final Entry entry : entries) {
                index.put(entry.name(), entry);
            }
            byName = Map.copyOf(index);
        } catch (final Exception failure) {
            try {
                source.close();
            } catch (final IOException suppressed) {
                failure.addSuppressed(suppressed);
            }
            throw failure;
        }
    }

    /** @return every central-directory entry in archive order */
    public List<Entry> entries() {
        return entries;
    }

    /**
     * @return the entry recorded under {@code name} in the central directory
     *
     * @param name the name
     */
    public Entry entry(final String name) {
        return byName.get(name);
    }

    /**
     * Opens a raw decompression stream over the entry's data window. The stream itself
     * does not enforce bounds — integrity and limits are only proved by
     * {@link #consume}, which is the supported extraction path.
     *
     * @param entry the entry
     * @return the stream
     * @throws java.io.IOException if an error occurs
     */
    public InputStream stream(final Entry entry) throws IOException {
        return source.stream(entry);
    }

    /**
     * Streams the entry through {@code target} while counting expanded bytes and
     * recomputing the CRC; the read aborts at the per-entry bound and the entry is only
     * accepted when the counted size and CRC match the central record exactly.
     *
     * @param entry the entry
     * @param target the target
     * @return the consume
     * @throws java.lang.Exception if an error occurs
     */
    public Observation consume(final Entry entry, final OutputStream target) throws Exception {
        return consume(entry, target, null);
    }

    /**
     * Streams the entry through {@code target} while invoking {@code onChunk} before
     * opening and after each non-empty chunk read (for example to check caller
     * cancellation), counting expanded bytes and verifying the CRC against the central
     * record.
     *
     * @param entry the validated archive entry to stream
     * @param target the optional destination stream for expanded bytes, or {@code null} to discard
     * @param onChunk optional callback invoked before opening and after each non-empty chunk read
     * @return the observed expanded byte count and CRC-32 checksum
     * @throws Exception if the entry fails structural verification or writing fails
     */
    public Observation consume(final Entry entry, final OutputStream target, final Runnable onChunk) throws Exception {
        return consume(entry, target, limits.entryMax(), onChunk);
    }

    /**
     * Reads the full entry into a byte array with the archive's per-entry limit and full
     * CRC/size verification.
     *
     * @param entry the validated archive entry to read
     * @return the verified expanded entry bytes
     * @throws Exception if the entry exceeds the per-entry limit or fails structural verification
     */
    public byte[] readBytes(final Entry entry) throws Exception {
        final long maxBytes = Math.min(limits.entryMax(), Integer.MAX_VALUE);
        if (entry.expanded() > maxBytes) {
            StrictZipSupport.invalid("ARCHIVE_ENTRY_TOO_LARGE", entry.name());
        }
        final ByteArrayOutputStream output = new ByteArrayOutputStream((int) entry.expanded());
        consume(entry, output, maxBytes, null);
        return output.toByteArray();
    }

    /**
     * Reads the full entry into a byte array, rejecting entries larger than {@code maxBytes}
     * (or the archive's per-entry limit, whichever is smaller) with full CRC/size
     * verification.
     *
     * @param entry the validated archive entry to read
     * @param maxBytes the maximum number of expanded bytes permitted for this read
     * @return the verified expanded entry bytes
     * @throws Exception if the entry exceeds the limit or fails structural verification
     */
    public byte[] readBytes(final Entry entry, final int maxBytes) throws Exception {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must be non-negative");
        }
        final long effectiveMax = Math.min(limits.entryMax(), maxBytes);
        if (entry.expanded() > effectiveMax) {
            StrictZipSupport.invalid("ARCHIVE_ENTRY_TOO_LARGE", entry.name());
        }
        final ByteArrayOutputStream output = new ByteArrayOutputStream((int) entry.expanded());
        consume(entry, output, effectiveMax, null);
        return output.toByteArray();
    }

    private Observation consume(
            final Entry entry, final OutputStream target, final long entryMax, final Runnable onChunk)
            throws Exception {
        final CRC32 crc = new CRC32();
        final long size = stream(entry, target, crc, entryMax, onChunk);
        if (size != entry.expanded() || crc.getValue() != entry.crc()) {
            StrictZipSupport.invalid("ARCHIVE_CRC_SIZE_MISMATCH", entry.name());
        }
        return new Observation(size, crc.getValue());
    }

    private long stream(
            final Entry entry, final OutputStream target, final CRC32 crc, final long entryMax, final Runnable onChunk)
            throws Exception {
        if (onChunk != null) {
            onChunk.run();
        }
        long size = 0;
        final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
        try (InputStream input = stream(entry)) {
            for (int read; (read = input.read(buffer)) >= 0; ) {
                if (read == 0) continue;
                if (onChunk != null) {
                    onChunk.run();
                }
                if (size > entry.expanded() - read) {
                    // The entry over-delivers beyond its central record — the same
                    // CRC/size verdict the post-read check would reach, earlier.
                    StrictZipSupport.invalid("ARCHIVE_CRC_SIZE_MISMATCH", entry.name());
                }
                if (size > entryMax - read) {
                    StrictZipSupport.invalid("ARCHIVE_ENTRY_TOO_LARGE", entry.name());
                }
                size += read;
                crc.update(buffer, 0, read);
                if (target != null) target.write(buffer, 0, read);
            }
        } catch (final ArchiveStructureException exception) {
            throw exception;
        } catch (final IOException exception) {
            StrictZipSupport.invalid("ARCHIVE_STREAM_INVALID", entry.name());
        }
        return size;
    }

    @Override
    public void close() throws IOException {
        source.close();
    }

    /**
     * One central-directory record, already cross-checked against its local header.
     * {@code dataOffset} is where the entry's compressed data begins.
     *
     * @param name the name
     * @param directory whether directory is enabled
     * @param flags the flags
     * @param method the method
     * @param crc the crc
     * @param compressed the compressed
     * @param expanded the expanded
     * @param localOffset the local offset
     * @param dataOffset the data offset
     */
    public record Entry(
            String name,
            boolean directory,
            int flags,
            int method,
            long crc,
            long compressed,
            long expanded,
            long localOffset,
            long dataOffset) {}

    /**
     * The measured result of {@link #consume}: actual expanded bytes and CRC-32.
     *
     * @param size the size
     * @param crc the crc
     */
    public record Observation(long size, long crc) {}

    /**
     * Per-archive bound set enforced during parse and consume: {@code rawMax} caps the
     * archive's raw bytes, {@code entryMax} each entry's expanded bytes,
     * {@code totalMax} the aggregate expanded bytes, {@code countMax} the entry count,
     * and {@code ratioMax} the expanded-to-compressed ratio.
     *
     * @param rawMax the raw max
     * @param entryMax the entry max
     * @param totalMax the total max
     * @param countMax the count max
     * @param ratioMax the ratio max
     */
    public record Limits(long rawMax, long entryMax, long totalMax, int countMax, double ratioMax) {}

    /** Decompression backend: opens raw streams over a parsed entry's data region. */
    private interface Source extends AutoCloseable {
        void open() throws IOException;

        InputStream stream(Entry entry) throws IOException;

        @Override
        void close() throws IOException;
    }

    /**
     * File-backed source: {@link ZipFile} is used only as a random-access decompression
     * window. It verifies nothing — structure came from the parser, integrity comes
     * from {@link #consume}'s own counting and CRC.
     */
    private static final class ZipFileSource implements Source {
        private final Path path;
        private ZipFile zip;

        ZipFileSource(final Path path) {
            this.path = path;
        }

        static StrictZipArchive openArchive(final Path path, final Limits limits, final ArchivePathPolicy policy)
                throws Exception {
            try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
                final List<Entry> parsed = StrictZipParser.parse(channel, path.toString(), limits, policy);
                return new StrictZipArchive(new ZipFileSource(path), parsed, limits);
            }
        }

        @Override
        public void open() throws IOException {
            zip = new ZipFile(path.toFile(), StandardCharsets.UTF_8);
        }

        @Override
        public InputStream stream(final Entry entry) throws IOException {
            final ZipEntry actual = zip.getEntry(entry.name());
            if (actual == null) throw new IOException("ZIP entry disappeared");
            return zip.getInputStream(actual);
        }

        @Override
        public void close() throws IOException {
            if (zip != null) zip.close();
        }
    }

    /**
     * In-memory source: each entry is decompressed through a bounded window that can
     * only see the entry's declared compressed region of the container bytes.
     */
    private static final class ByteArraySource implements Source {
        private final byte[] bytes;

        ByteArraySource(final byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public void open() {}

        @Override
        public InputStream stream(final Entry entry) throws IOException {
            final ByteArrayInputStream window = new ByteArrayInputStream(
                    bytes, Math.toIntExact(entry.dataOffset()), Math.toIntExact(entry.compressed()));
            if (entry.method() == 0) {
                return window;
            }
            return new BoundedInflaterStream(window);
        }

        @Override
        public void close() {}
    }

    /** {@link InflaterInputStream} that also releases its inflater on close. */
    private static final class BoundedInflaterStream extends InflaterInputStream {
        private BoundedInflaterStream(final InputStream window) {
            super(window, new Inflater(true));
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                inf.end();
            }
        }
    }
}
