package dev.turboism.adapter.cubism.optimization;

import static dev.turboism.adapter.cubism.optimization.FastPngEncoder.*;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Objects;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Runtime {@link CubismExportTexture.PngEncoder} and {@link LosslessPngEncoder.Provider} SPI
 * implementation backed by {@link FastPngEncoder}.
 *
 * <p>Registered via {@code META-INF/services} on the runtime classpath so both runtime command
 * exports and plugins (such as MCP) running inside the Turboism host automatically encode
 * lossless PNGs without copying or exposing implementation-internal classes.</p>
 */
public final class FastExportTexturePngEncoder implements CubismExportTexture.PngEncoder, LosslessPngEncoder.Provider {

    /** Public no-arg constructor required by {@link java.util.ServiceLoader}. */
    public FastExportTexturePngEncoder() {}

    @Override
    public byte[] encodeArgb(
            final int[] argb, final int offset, final int scanlineStride, final int width, final int height)
            throws IOException {
        return FastPngEncoder.encodeArgbToBytes(argb, offset, scanlineStride, width, height);
    }

    @Override
    public boolean writeArgb(final int[] argb, final int width, final int height, final OutputStream output)
            throws IOException {
        FastPngEncoder.encodeArgbToStream(argb, width, height, output);
        return true;
    }

    @Override
    public boolean writeRgb(final int[] rgb, final int width, final int height, final OutputStream output)
            throws IOException {
        FastPngEncoder.encodeIntRgbToStream(rgb, width, height, output);
        return true;
    }

    @Override
    public byte[] encodeArgbToBytes(
            final int[] argb, final int width, final int height, final boolean allowParallelStrips) throws IOException {
        Objects.requireNonNull(argb, "argb");
        final boolean checkInterrupt = !allowParallelStrips;
        final byte[] encoded =
                FastPngEncoder.encodeArgbToBytes(argb, width, height, allowParallelStrips, checkInterrupt);
        if (encoded == null) {
            throw new InterruptedIOException("PNG texture encoding interrupted");
        }
        return encoded;
    }

    @Override
    public void encodeArgbToStream(
            final int[] argb,
            final int width,
            final int height,
            final boolean allowParallelStrips,
            final OutputStream output)
            throws IOException {
        Objects.requireNonNull(argb, "argb");
        Objects.requireNonNull(output, "output");
        if (allowParallelStrips) {
            FastPngEncoder.encodeArgbToStream(argb, width, height, output);
            return;
        }
        final byte[] encoded = FastPngEncoder.encodeArgbToBytes(argb, width, height, false, true);
        if (encoded == null) {
            throw new InterruptedIOException("PNG texture encoding interrupted");
        }
        output.write(encoded);
    }

    static int[] extractIntArgbDataImpl(final BufferedImage image) {
        if (image == null || image.getType() != BufferedImage.TYPE_INT_ARGB) {
            return null;
        }
        final int[] pixels = extractPackedIntData(image);
        if (pixels == null || !(image.getRaster().getSampleModel() instanceof SinglePixelPackedSampleModel spModel)) {
            return null;
        }
        final int[] masks = spModel.getBitMasks();
        if (masks.length != BYTES_PER_PIXEL
                || masks[0] != RGB_RED_MASK
                || masks[1] != RGB_GREEN_MASK
                || masks[2] != RGB_BLUE_MASK
                || masks[3] != ARGB_ALPHA_MASK) {
            return null;
        }
        return pixels;
    }

    static boolean hasZeroOriginUntranslatedRaster(final Raster raster, final int width, final int height) {
        return raster != null
                && raster.getMinX() == 0
                && raster.getMinY() == 0
                && raster.getSampleModelTranslateX() == 0
                && raster.getSampleModelTranslateY() == 0
                && raster.getWidth() == width
                && raster.getHeight() == height;
    }

    static int[] extractPackedIntData(final BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Raster raster = image.getRaster();
        if (!hasZeroOriginUntranslatedRaster(raster, width, height)) {
            return null;
        }
        final DataBuffer buffer = raster.getDataBuffer();
        if (!(buffer instanceof DataBufferInt dataBuffer)
                || dataBuffer.getNumBanks() != 1
                || dataBuffer.getOffset() != 0) {
            return null;
        }
        final int[] pixels = dataBuffer.getData();
        if ((long) width * height > pixels.length) {
            return null;
        }
        final SampleModel model = raster.getSampleModel();
        if (!(model instanceof SinglePixelPackedSampleModel spModel) || spModel.getScanlineStride() != width) {
            return null;
        }
        return pixels;
    }

    static int[] extractIntRgbData(final BufferedImage image) {
        final int[] pixels = extractPackedIntData(image);
        if (pixels == null || !(image.getRaster().getSampleModel() instanceof SinglePixelPackedSampleModel spModel)) {
            return null;
        }
        final int[] masks = spModel.getBitMasks();
        if (masks.length < 3 || masks[0] != RGB_RED_MASK || masks[1] != RGB_GREEN_MASK || masks[2] != RGB_BLUE_MASK) {
            return null;
        }
        return pixels;
    }

    static byte[] extractByteAbgrData(final BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Raster raster = image.getRaster();
        if (!hasZeroOriginUntranslatedRaster(raster, width, height)) {
            return null;
        }
        final DataBuffer buffer = raster.getDataBuffer();
        if (!(buffer instanceof DataBufferByte dataBuffer)
                || dataBuffer.getNumBanks() != 1
                || dataBuffer.getOffset() != 0) {
            return null;
        }
        final byte[] pixels = dataBuffer.getData();
        if ((long) width * height * BYTES_PER_PIXEL > pixels.length) {
            return null;
        }
        final SampleModel model = raster.getSampleModel();
        if (!(model instanceof ComponentSampleModel csm)
                || csm.getPixelStride() != BYTES_PER_PIXEL
                || csm.getScanlineStride() != width * BYTES_PER_PIXEL) {
            return null;
        }
        final int[] bands = csm.getBandOffsets();
        if (bands.length != BYTES_PER_PIXEL || bands[0] != 3 || bands[1] != 2 || bands[2] != 1 || bands[3] != 0) {
            return null;
        }
        return pixels;
    }

    static byte[] extractByteBgrData(final BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Raster raster = image.getRaster();
        if (!hasZeroOriginUntranslatedRaster(raster, width, height)) {
            return null;
        }
        final DataBuffer buffer = raster.getDataBuffer();
        if (!(buffer instanceof DataBufferByte dataBuffer)
                || dataBuffer.getNumBanks() != 1
                || dataBuffer.getOffset() != 0) {
            return null;
        }
        final byte[] pixels = dataBuffer.getData();
        if ((long) width * height * RGB_BYTES_PER_PIXEL > pixels.length) {
            return null;
        }
        final SampleModel model = raster.getSampleModel();
        if (!(model instanceof ComponentSampleModel csm)
                || csm.getPixelStride() != RGB_BYTES_PER_PIXEL
                || csm.getScanlineStride() != width * RGB_BYTES_PER_PIXEL) {
            return null;
        }
        final int[] bands = csm.getBandOffsets();
        if (bands.length != RGB_BYTES_PER_PIXEL || bands[0] != 2 || bands[1] != 1 || bands[2] != 0) {
            return null;
        }
        return pixels;
    }

    static void fillAbgrSubFilteredRow(
            final byte[] pixels, final int rowByteOffset, final int width, final byte[] row) {
        row[0] = SCANLINE_FILTER_SUB;
        int prevR = 0;
        int prevG = 0;
        int prevB = 0;
        int prevA = 0;
        int inPos = rowByteOffset;
        int outPos = 1;
        for (int x = 0; x < width; x++) {
            final int a = pixels[inPos++] & BYTE_MASK;
            final int b = pixels[inPos++] & BYTE_MASK;
            final int g = pixels[inPos++] & BYTE_MASK;
            final int r = pixels[inPos++] & BYTE_MASK;
            row[outPos++] = (byte) (r - prevR);
            row[outPos++] = (byte) (g - prevG);
            row[outPos++] = (byte) (b - prevB);
            row[outPos++] = (byte) (a - prevA);
            prevR = r;
            prevG = g;
            prevB = b;
            prevA = a;
        }
    }

    static void fillIntRgbSubFilteredRow(final int[] pixels, final int rowOffset, final int width, final byte[] row) {
        row[0] = SCANLINE_FILTER_SUB;
        int prevR = 0;
        int prevG = 0;
        int prevB = 0;
        int outPos = 1;
        for (int x = 0; x < width; x++) {
            final int rgb = pixels[rowOffset + x];
            final int r = (rgb >>> SHIFT_RED) & BYTE_MASK;
            final int g = (rgb >>> SHIFT_GREEN) & BYTE_MASK;
            final int b = rgb & BYTE_MASK;
            row[outPos++] = (byte) (r - prevR);
            row[outPos++] = (byte) (g - prevG);
            row[outPos++] = (byte) (b - prevB);
            prevR = r;
            prevG = g;
            prevB = b;
        }
    }

    static void fillByteBgrSubFilteredRow(
            final byte[] pixels, final int rowByteOffset, final int width, final byte[] row) {
        row[0] = SCANLINE_FILTER_SUB;
        int prevR = 0;
        int prevG = 0;
        int prevB = 0;
        int inPos = rowByteOffset;
        int outPos = 1;
        for (int x = 0; x < width; x++) {
            final int b = pixels[inPos++] & BYTE_MASK;
            final int g = pixels[inPos++] & BYTE_MASK;
            final int r = pixels[inPos++] & BYTE_MASK;
            row[outPos++] = (byte) (r - prevR);
            row[outPos++] = (byte) (g - prevG);
            row[outPos++] = (byte) (b - prevB);
            prevR = r;
            prevG = g;
            prevB = b;
        }
    }

    static void fillSubFilteredRow(final int[] pixels, final int rowOffset, final int width, final byte[] row) {
        row[0] = SCANLINE_FILTER_SUB;
        int prevR = 0;
        int prevG = 0;
        int prevB = 0;
        int prevA = 0;
        int outPos = 1;
        for (int x = 0; x < width; x++) {
            final int argb = pixels[rowOffset + x];
            final int r = (argb >>> SHIFT_RED) & BYTE_MASK;
            final int g = (argb >>> SHIFT_GREEN) & BYTE_MASK;
            final int b = argb & BYTE_MASK;
            final int a = (argb >>> SHIFT_ALPHA) & BYTE_MASK;
            row[outPos++] = (byte) (r - prevR);
            row[outPos++] = (byte) (g - prevG);
            row[outPos++] = (byte) (b - prevB);
            row[outPos++] = (byte) (a - prevA);
            prevR = r;
            prevG = g;
            prevB = b;
            prevA = a;
        }
    }

    static void putIntBe(final byte[] buf, final int offset, final int value) {
        buf[offset] = (byte) (value >>> SHIFT_ALPHA);
        buf[offset + 1] = (byte) (value >>> SHIFT_RED);
        buf[offset + 2] = (byte) (value >>> SHIFT_GREEN);
        buf[offset + 3] = (byte) value;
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
            final PngByteSink sink, final CompressedStrip[] strips, final StripChecksums checksums) throws IOException {
        sink.writeIntBe(checksums.idatLength());
        sink.write(IDAT_TYPE, 0, IDAT_TYPE.length);
        sink.write(ZLIB_HEADER, 0, ZLIB_HEADER_LENGTH);
        // Release each strip slot immediately after copying so GC can reclaim chunks before encode finishes.
        for (int i = 0; i < strips.length; i++) {
            final CompressedStrip strip = strips[i];
            strips[i] = null;
            strip.writeToAndRelease(sink);
        }

        final byte[] adlerBytes = new byte[ADLER32_LENGTH];
        putIntBe(adlerBytes, 0, (int) checksums.adler32());
        sink.write(adlerBytes, 0, ADLER32_LENGTH);
        final CRC32 crc = new CRC32();
        crc.update(adlerBytes, 0, ADLER32_LENGTH);
        sink.writeIntBe((int) crc32Combine(checksums.crc32(), crc.getValue(), ADLER32_LENGTH));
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

    static long crc32Of(final byte[]... parts) {
        final CRC32 crc = new CRC32();
        for (final byte[] part : parts) {
            crc.update(part);
        }
        return crc.getValue();
    }

    static long[] createOneZeroBitOperator() {
        final long[] operator = new long[GF2_DIM];
        operator[0] = CRC32_POLYNOMIAL;
        long row = 1L;
        for (int index = 1; index < GF2_DIM; index++) {
            operator[index] = row;
            row <<= 1;
        }
        return operator;
    }

    static long gf2MatrixTimes(final long[] matrix, long vector) {
        long sum = 0L;
        int row = 0;
        while (vector != 0L) {
            if ((vector & 1L) != 0L) {
                sum ^= matrix[row];
            }
            vector >>>= 1;
            row++;
        }
        return sum;
    }

    static void gf2MatrixSquare(final long[] square, final long[] matrix) {
        for (int row = 0; row < GF2_DIM; row++) {
            square[row] = gf2MatrixTimes(matrix, matrix[row]);
        }
    }

    static long[] squarings(final long[] operator, final int count) {
        final long[] result = new long[GF2_DIM];
        final long[] next = new long[GF2_DIM];
        System.arraycopy(operator, 0, result, 0, GF2_DIM);
        for (int step = 0; step < count; step++) {
            gf2MatrixSquare(next, result);
            System.arraycopy(next, 0, result, 0, GF2_DIM);
        }
        return result;
    }

    static int stripWorkerCount() {
        return Math.max(
                MIN_STRIP_WORKERS,
                Math.min(MAX_STRIP_WORKERS, Runtime.getRuntime().availableProcessors()));
    }

    static int scanlineBytes(final int width, final int bytesPerPixel) {
        return 1 + width * bytesPerPixel;
    }

    static void validateArgbRegion(
            final int[] pixels, final int offset, final int scanlineStride, final int width, final int height) {
        Objects.requireNonNull(pixels, "pixels");
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("width and height must be positive: " + width + "x" + height);
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative: " + offset);
        }
        if (scanlineStride < width) {
            throw new IllegalArgumentException(
                    "scanlineStride (" + scanlineStride + ") must be >= width (" + width + ")");
        }
        final long requiredLength = (long) offset + (long) (height - 1) * scanlineStride + width;
        if (requiredLength > pixels.length) {
            throw new IllegalArgumentException(
                    "pixel buffer too small: length=" + pixels.length + ", required=" + requiredLength);
        }
    }

    static final class EncoderScratch {
        final CRC32 crc = new CRC32();
        final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        final ChunkedByteBuffer idatBuffer = new ChunkedByteBuffer(INITIAL_IDAT_BYTES, IDAT_OVERFLOW_CHUNK_BYTES);
        byte[] rowBuffer = EMPTY_BYTES;

        byte[] ensureRowBuffer(final int size) {
            if (rowBuffer.length < size) {
                rowBuffer = new byte[size];
            }
            return rowBuffer;
        }

        void trimAfterEncode() {
            idatBuffer.resetAndTrim();
            if (rowBuffer.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                rowBuffer = EMPTY_BYTES;
            }
        }
    }

    static final class RawDeflaterScratch {
        final Adler32 adler = new Adler32();
        final CRC32 crc = new CRC32();
        final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        byte[] rowBuffer = EMPTY_BYTES;

        byte[] ensureRowBuffer(final int size) {
            if (rowBuffer.length < size) {
                rowBuffer = new byte[size];
            }
            return rowBuffer;
        }

        void trimRowBuffer() {
            if (rowBuffer.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                rowBuffer = EMPTY_BYTES;
            }
        }
    }

    static final class Crc32CombineScratch {
        final long[] odd = new long[GF2_DIM];
        final long[] even = new long[GF2_DIM];
    }

    record StripChecksums(int idatLength, long adler32, long crc32) {}

    static final class CompressedStrip {
        final ChunkedByteBuffer payload;
        final int length;
        final long adler32;
        final long crc32;
        final long uncompressedLength;

        CompressedStrip(
                final ChunkedByteBuffer payload,
                final int length,
                final long adler32,
                final long crc32,
                final long uncompressedLength) {
            this.payload = payload;
            this.length = length;
            this.adler32 = adler32;
            this.crc32 = crc32;
            this.uncompressedLength = uncompressedLength;
        }

        void writeToAndRelease(final PngByteSink sink) throws IOException {
            payload.writeToAndRelease(sink);
            payload.releaseAll();
        }
    }
}
