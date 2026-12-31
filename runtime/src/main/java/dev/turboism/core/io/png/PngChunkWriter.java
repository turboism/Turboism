package dev.turboism.core.io.png;

import static dev.turboism.core.io.png.PngPixelSources.SHIFT_ALPHA;
import static dev.turboism.core.io.png.PngPixelSources.SHIFT_GREEN;
import static dev.turboism.core.io.png.PngPixelSources.SHIFT_RED;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * PNG chunk framing, fixed-chunk byte accumulator, and sink writers for {@link FastPngEncoder}.
 */
final class PngChunkWriter {

    static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    static final byte[] IHDR_TYPE = {'I', 'H', 'D', 'R'};
    static final byte[] IDAT_TYPE = {'I', 'D', 'A', 'T'};
    static final byte[] IEND_CHUNK = {0x00, 0x00, 0x00, 0x00, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82};
    static final int INTEGER_BYTES = Integer.BYTES;
    static final int IHDR_DATA_LENGTH = 13;
    static final int IHDR_TYPE_AND_DATA_LENGTH = INTEGER_BYTES + IHDR_DATA_LENGTH;
    static final int IHDR_CHUNK_BYTES = INTEGER_BYTES + IHDR_TYPE_AND_DATA_LENGTH + INTEGER_BYTES;
    static final int IDAT_CHUNK_OVERHEAD_BYTES = INTEGER_BYTES * 3;
    static final int PNG_STATIC_BYTES = PNG_SIGNATURE.length + IHDR_CHUNK_BYTES + IEND_CHUNK.length;
    static final int IHDR_WIDTH_OFFSET = INTEGER_BYTES;
    static final int IHDR_HEIGHT_OFFSET = IHDR_WIDTH_OFFSET + INTEGER_BYTES;
    static final int IHDR_BIT_DEPTH_OFFSET = IHDR_HEIGHT_OFFSET + INTEGER_BYTES;
    static final int IHDR_COLOR_TYPE_OFFSET = IHDR_BIT_DEPTH_OFFSET + Byte.BYTES;
    static final int IHDR_COMPRESSION_OFFSET = IHDR_COLOR_TYPE_OFFSET + Byte.BYTES;
    static final int IHDR_FILTER_OFFSET = IHDR_COMPRESSION_OFFSET + Byte.BYTES;
    static final int IHDR_INTERLACE_OFFSET = IHDR_FILTER_OFFSET + Byte.BYTES;
    static final byte PNG_BIT_DEPTH = 8;
    static final byte PNG_COLOR_TYPE_RGB = 2;
    static final byte PNG_COLOR_TYPE_RGBA = 6;
    static final byte PNG_COMPRESSION_DEFLATE = 0;
    static final byte PNG_FILTER_ADAPTIVE = 0;
    static final byte PNG_INTERLACE_NONE = 0;
    static final byte[] EMPTY_BYTES = new byte[0];

    private static final byte ZLIB_HEADER_CMF = 0x78;
    private static final byte ZLIB_HEADER_FLG = 0x01;
    static final byte[] ZLIB_HEADER = {ZLIB_HEADER_CMF, ZLIB_HEADER_FLG};
    static final int ZLIB_HEADER_LENGTH = 2;
    static final int ADLER32_LENGTH = 4;

    /**
     * CRC-32 of the chunk type that opens every IDAT payload. A chunk checksum therefore continues
     * from the type, and never re-scans compressed bytes that this encoder already streamed.
     */
    static final long IDAT_TYPE_CRC32 = PngChecksumCombiner.crc32Of(IDAT_TYPE);

    /** CRC-32 of the IDAT type and the zlib header that precede every stripped payload. */
    static final long IDAT_ZLIB_PREFIX_CRC32 = PngChecksumCombiner.crc32Of(IDAT_TYPE, ZLIB_HEADER);

    private PngChunkWriter() {}

    static int pngTotalLength(final int idatLength) {
        return PNG_STATIC_BYTES + IDAT_CHUNK_OVERHEAD_BYTES + idatLength;
    }

    static void putIntBe(final byte[] buf, final int offset, final int value) {
        buf[offset] = (byte) (value >>> SHIFT_ALPHA);
        buf[offset + 1] = (byte) (value >>> SHIFT_RED);
        buf[offset + 2] = (byte) (value >>> SHIFT_GREEN);
        buf[offset + 3] = (byte) value;
    }

    static void emitSequentialChunks(
            final PngByteSink sink,
            final PngStripCompressor.EncoderScratch scratch,
            final int width,
            final int height,
            final byte colorType,
            final int idatLength,
            final long idatCrc)
            throws IOException {
        writeSignature(sink);
        writeIhdr(sink, width, height, colorType);
        writeIdatChunk(sink, idatLength, scratch.idatBuffer, idatCrc);
        sink.write(IEND_CHUNK, 0, IEND_CHUNK.length);
    }

    static void writeParallelPng(
            final PngByteSink sink,
            final int width,
            final int height,
            final byte colorType,
            final PngStripCompressor.CompressedStrip[] strips,
            final PngChecksumCombiner.StripChecksums checksums)
            throws IOException {
        writeSignature(sink);
        writeIhdr(sink, width, height, colorType);
        writeStrippedIdatChunk(sink, strips, checksums);
        sink.write(IEND_CHUNK, 0, IEND_CHUNK.length);
    }

    static void writeSignature(final PngByteSink sink) throws IOException {
        sink.write(PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
    }

    static void writeIhdr(final PngByteSink sink, final int width, final int height, final byte colorType)
            throws IOException {
        final CRC32 crc = new CRC32();
        final byte[] chunk = new byte[IHDR_TYPE_AND_DATA_LENGTH];
        System.arraycopy(IHDR_TYPE, 0, chunk, 0, IHDR_TYPE.length);
        putIntBe(chunk, IHDR_WIDTH_OFFSET, width);
        putIntBe(chunk, IHDR_HEIGHT_OFFSET, height);
        chunk[IHDR_BIT_DEPTH_OFFSET] = PNG_BIT_DEPTH;
        chunk[IHDR_COLOR_TYPE_OFFSET] = colorType;
        chunk[IHDR_COMPRESSION_OFFSET] = PNG_COMPRESSION_DEFLATE;
        chunk[IHDR_FILTER_OFFSET] = PNG_FILTER_ADAPTIVE;
        chunk[IHDR_INTERLACE_OFFSET] = PNG_INTERLACE_NONE;

        sink.writeIntBe(IHDR_DATA_LENGTH);
        sink.write(chunk, 0, IHDR_TYPE_AND_DATA_LENGTH);
        crc.update(chunk, 0, IHDR_TYPE_AND_DATA_LENGTH);
        sink.writeIntBe((int) crc.getValue());
    }

    static void writeIdatChunk(
            final PngByteSink sink, final int idatLength, final ChunkedByteBuffer payload, final long idatCrc)
            throws IOException {
        sink.writeIntBe(idatLength);
        sink.write(IDAT_TYPE, 0, IDAT_TYPE.length);
        payload.writeToAndRelease(sink);
        sink.writeIntBe((int) idatCrc);
    }

    static void writeStrippedIdatChunk(
            final PngByteSink sink,
            final PngStripCompressor.CompressedStrip[] strips,
            final PngChecksumCombiner.StripChecksums checksums)
            throws IOException {
        sink.writeIntBe(checksums.idatLength());
        sink.write(IDAT_TYPE, 0, IDAT_TYPE.length);
        sink.write(ZLIB_HEADER, 0, ZLIB_HEADER_LENGTH);
        // Release each strip slot immediately after copying so GC can reclaim chunks before encode finishes.
        for (int i = 0; i < strips.length; i++) {
            final PngStripCompressor.CompressedStrip strip = strips[i];
            strips[i] = null;
            strip.writeToAndRelease(sink);
        }

        final byte[] adlerBytes = new byte[ADLER32_LENGTH];
        putIntBe(adlerBytes, 0, (int) checksums.adler32());
        sink.write(adlerBytes, 0, ADLER32_LENGTH);
        final CRC32 crc = new CRC32();
        crc.update(adlerBytes, 0, ADLER32_LENGTH);
        sink.writeIntBe((int) PngChecksumCombiner.crc32Combine(checksums.crc32(), crc.getValue(), ADLER32_LENGTH));
    }

    static void drainDeflater(
            final Deflater deflater,
            final byte[] ioBuf,
            final ChunkedByteBuffer out,
            final CRC32 crc,
            final boolean finish) {
        while (true) {
            final int written = finish
                    ? deflater.deflate(ioBuf, 0, ioBuf.length)
                    : (deflater.needsInput() ? 0 : deflater.deflate(ioBuf, 0, ioBuf.length));
            if (written <= 0) {
                if (!finish || deflater.finished()) {
                    break;
                }
            } else {
                out.write(ioBuf, 0, written);
                crc.update(ioBuf, 0, written);
            }
        }
    }

    /** Byte destination that lets one assembly path target a stream or an exact-sized array. */
    interface PngByteSink {
        void write(byte[] source, int offset, int length) throws IOException;

        void writeIntBe(int value) throws IOException;
    }

    static final class StreamSink implements PngByteSink {
        private final OutputStream output;
        private final byte[] intBuf = new byte[INTEGER_BYTES];

        StreamSink(final OutputStream output) {
            this.output = output;
        }

        @Override
        public void write(final byte[] source, final int offset, final int length) throws IOException {
            output.write(source, offset, length);
        }

        @Override
        public void writeIntBe(final int value) throws IOException {
            putIntBe(intBuf, 0, value);
            output.write(intBuf, 0, INTEGER_BYTES);
        }
    }

    static final class ArraySink implements PngByteSink {
        private final byte[] target;
        private int position;

        ArraySink(final byte[] target) {
            this.target = target;
        }

        @Override
        public void write(final byte[] source, final int offset, final int length) {
            System.arraycopy(source, offset, target, position, length);
            position += length;
        }

        @Override
        public void writeIntBe(final int value) {
            putIntBe(target, position, value);
            position += INTEGER_BYTES;
        }
    }

    /**
     * Fixed-chunk byte accumulator that avoids {@code ByteArrayOutputStream} doubling allocations
     * and releases overflow chunks incrementally while copying to the output sink.
     */
    static final class ChunkedByteBuffer {
        private final int overflowChunkBytes;
        private final ArrayList<byte[]> overflowChunks = new ArrayList<>();
        private byte[] firstChunk;
        private byte[] currentChunk;
        private int currentPos;
        private int totalBytes;

        ChunkedByteBuffer(final int initialChunkBytes, final int overflowChunkBytes) {
            this.firstChunk = new byte[initialChunkBytes];
            this.overflowChunkBytes = overflowChunkBytes;
            this.currentChunk = this.firstChunk;
        }

        void write(final byte[] source, final int offset, final int length) {
            int srcOffset = offset;
            int remaining = length;
            while (remaining > 0) {
                if (currentPos == currentChunk.length) {
                    final byte[] next = new byte[overflowChunkBytes];
                    overflowChunks.add(next);
                    currentChunk = next;
                    currentPos = 0;
                }
                final int copy = Math.min(remaining, currentChunk.length - currentPos);
                System.arraycopy(source, srcOffset, currentChunk, currentPos, copy);
                srcOffset += copy;
                currentPos += copy;
                totalBytes += copy;
                remaining -= copy;
            }
        }

        int size() {
            return totalBytes;
        }

        void reset() {
            overflowChunks.clear();
            currentChunk = firstChunk;
            currentPos = 0;
            totalBytes = 0;
        }

        void resetAndTrim() {
            reset();
        }

        void writeToAndRelease(final PngByteSink sink) throws IOException {
            int remaining = totalBytes;
            if (remaining <= 0) {
                return;
            }
            final int firstLen = Math.min(remaining, firstChunk.length);
            sink.write(firstChunk, 0, firstLen);
            remaining -= firstLen;
            for (int i = 0; i < overflowChunks.size() && remaining > 0; i++) {
                final byte[] chunk = overflowChunks.set(i, null);
                if (chunk != null) {
                    final int chunkLen = Math.min(remaining, chunk.length);
                    sink.write(chunk, 0, chunkLen);
                    remaining -= chunkLen;
                }
            }
        }

        void releaseAll() {
            overflowChunks.clear();
            firstChunk = EMPTY_BYTES;
            currentChunk = EMPTY_BYTES;
            currentPos = 0;
            totalBytes = 0;
        }

        int retainedCapacity() {
            return firstChunk.length + overflowChunks.size() * overflowChunkBytes;
        }
    }
}
