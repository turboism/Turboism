package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.WritableRaster;
import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Decodes standard 8-bit non-interlaced PNG payloads directly into {@code TYPE_INT_ARGB}.
 *
 * <p>Eliminates {@code ImageIO}'s intermediate {@code TYPE_4BYTE_ABGR} raster and second-pass
 * pixel conversion copy, cutting texture decode heap traffic by over 50% while staying bit-identical
 * to {@code ImageIO.read} + {@code TYPE_INT_ARGB} conversion.</p>
 */
public final class FastPngDecoder {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final int CHUNK_IHDR = 0x49484452;
    private static final int CHUNK_IDAT = 0x49444154;
    private static final int CHUNK_IEND = 0x49454E44;
    private static final int CHUNK_ICCP = 0x69434350;
    private static final int CHUNK_TRNS = 0x74524E53;
    private static final int CHUNK_HEADER_BYTES = 8;
    private static final int CHUNK_OVERHEAD_BYTES = 12;
    private static final int IHDR_LENGTH = 13;
    private static final int BIT_DEPTH_8 = 8;
    private static final int COLOR_RGB = 2;
    private static final int COLOR_RGBA = 6;
    private static final int FILTER_NONE = 0;
    private static final int FILTER_SUB = 1;
    private static final int FILTER_UP = 2;
    private static final int FILTER_AVERAGE = 3;
    private static final int FILTER_PAETH = 4;
    private static final long MAX_DECODE_PIXELS = 67_108_864L;
    private static final int BYTE_MASK = 0xFF;
    private static final int OPAQUE_ALPHA = 0xFF00_0000;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;
    private static final int ABGR_PIXEL_STRIDE = 4;
    private static final int BGR_PIXEL_STRIDE = 3;
    private static final int[] EXPECTED_ABGR_BANDS = {3, 2, 1, 0};
    private static final int[] EXPECTED_BGR_BANDS = {2, 1, 0};

    private static final int MIN_INFLATER_POOL_CAPACITY = 1;
    private static final int MAX_INFLATER_POOL_CAPACITY = 8;
    static final int INFLATE_CHUNK_BYTES = 128 * 1024;
    static final int MAX_RETAINED_ROW_BUFFER_BYTES = 64 * 1024;
    private static final byte[] EMPTY_BYTES = new byte[0];

    static final int INFLATER_POOL_CAPACITY = Math.max(
            MIN_INFLATER_POOL_CAPACITY,
            Math.min(MAX_INFLATER_POOL_CAPACITY, Runtime.getRuntime().availableProcessors()));
    private static final ArrayBlockingQueue<Inflater> INFLATER_POOL = new ArrayBlockingQueue<>(INFLATER_POOL_CAPACITY);
    private static final ThreadLocal<SoftReference<DecoderScratch>> SCRATCH = new ThreadLocal<>();

    private FastPngDecoder() {}

    /**
     * Attempts to decode {@code pngBytes} directly into a {@link BufferedImage#TYPE_INT_ARGB} image.
     *
     * @param pngBytes complete raw PNG payload
     * @return decoded {@code TYPE_INT_ARGB} image, or {@code null} when fallback to ImageIO is needed
     */
    public static BufferedImage tryDecodeToIntArgb(final byte[] pngBytes) {
        if (pngBytes == null || pngBytes.length < PNG_SIGNATURE.length + CHUNK_OVERHEAD_BYTES + IHDR_LENGTH) {
            return null;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (pngBytes[i] != PNG_SIGNATURE[i]) {
                return null;
            }
        }
        try {
            return decodeValidatedPng(pngBytes);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static BufferedImage decodeValidatedPng(final byte[] data) throws DataFormatException {
        final int len = data.length;
        int pos = PNG_SIGNATURE.length;
        if (pos + CHUNK_HEADER_BYTES > len) {
            return null;
        }
        final int ihdrLen = readIntBe(data, pos);
        final int ihdrType = readIntBe(data, pos + 4);
        if (ihdrLen != IHDR_LENGTH || ihdrType != CHUNK_IHDR || pos + CHUNK_OVERHEAD_BYTES + ihdrLen > len) {
            return null;
        }
        final int ihdrStart = pos + CHUNK_HEADER_BYTES;
        final int width = readIntBe(data, ihdrStart);
        final int height = readIntBe(data, ihdrStart + 4);
        final int bitDepth = data[ihdrStart + 8] & BYTE_MASK;
        final int colorType = data[ihdrStart + 9] & BYTE_MASK;
        final int compression = data[ihdrStart + 10] & BYTE_MASK;
        final int filterMethod = data[ihdrStart + 11] & BYTE_MASK;
        final int interlace = data[ihdrStart + 12] & BYTE_MASK;

        if (width <= 0
                || height <= 0
                || (long) width * height > MAX_DECODE_PIXELS
                || bitDepth != BIT_DEPTH_8
                || compression != 0
                || filterMethod != 0
                || interlace != 0) {
            return null;
        }
        final int bpp = bytesPerPixel(colorType);
        if (bpp == 0) {
            return null;
        }

        // Scan chunk directory before allocating target image so unsupported iCCP/tRNS bail out zero-cost.
        pos += CHUNK_OVERHEAD_BYTES + ihdrLen;
        int idatCount = 0;
        int firstIdatPos = -1;
        while (pos + CHUNK_OVERHEAD_BYTES <= len) {
            final int chunkLen = readIntBe(data, pos);
            final int chunkType = readIntBe(data, pos + 4);
            if (chunkLen < 0 || pos + (long) CHUNK_OVERHEAD_BYTES + chunkLen > len) {
                return null;
            }
            if (chunkType == CHUNK_ICCP || chunkType == CHUNK_TRNS) {
                return null;
            }
            if (chunkType == CHUNK_IDAT) {
                if (firstIdatPos < 0) {
                    firstIdatPos = pos;
                }
                idatCount++;
            } else if (chunkType == CHUNK_IEND) {
                break;
            }
            pos += CHUNK_OVERHEAD_BYTES + chunkLen;
        }
        if (idatCount == 0) {
            return null;
        }

        final int rowBytes = width * bpp;
        final int rawRowLen = 1 + rowBytes;
        final DecoderScratch scratch = acquireScratch();
        final byte[] chunk = scratch.inflateChunk;
        final boolean useChunkBatch = rawRowLen <= chunk.length;
        if (useChunkBatch) {
            scratch.ensurePrevRowCapacity(rawRowLen);
        } else {
            scratch.ensureRowBuffersCapacity(rawRowLen);
        }
        final byte[] prev = scratch.prevRow;
        Arrays.fill(prev, 0, rawRowLen, (byte) 0);

        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] dst = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();

        final Inflater inflater = acquireInflater();
        try {
            final boolean decoded = useChunkBatch
                    ? decodeChunkBatchedRows(
                            data,
                            len,
                            firstIdatPos,
                            inflater,
                            chunk,
                            prev,
                            width,
                            height,
                            colorType,
                            rowBytes,
                            rawRowLen,
                            bpp,
                            dst)
                    : decodeWideRows(
                            data,
                            len,
                            firstIdatPos,
                            inflater,
                            scratch.curRow,
                            prev,
                            width,
                            height,
                            colorType,
                            rowBytes,
                            rawRowLen,
                            bpp,
                            dst);
            return decoded ? image : null;
        } finally {
            scratch.trimAfterDecode();
            releaseInflater(inflater);
        }
    }

    private static boolean decodeChunkBatchedRows(
            final byte[] data,
            final int len,
            int chunkPos,
            final Inflater inflater,
            final byte[] chunk,
            final byte[] prev,
            final int width,
            final int height,
            final int colorType,
            final int rowBytes,
            final int rawRowLen,
            final int bpp,
            final int[] dst)
            throws DataFormatException {
        int y = 0;
        int bufPos = 0;
        int bufLimit = 0;
        byte[] prevBuf = prev;
        int prevOff = 0;

        while (y < height) {
            while (bufLimit - bufPos < rawRowLen) {
                if (prevBuf == chunk) {
                    System.arraycopy(chunk, prevOff, prev, 0, rawRowLen);
                    prevBuf = prev;
                    prevOff = 0;
                }
                final int remaining = bufLimit - bufPos;
                if (remaining > 0 && bufPos > 0) {
                    System.arraycopy(chunk, bufPos, chunk, 0, remaining);
                }
                bufPos = 0;
                bufLimit = remaining;

                while (bufLimit < chunk.length && !inflater.finished()) {
                    if (inflater.needsInput()) {
                        chunkPos = feedNextIdatChunk(data, len, chunkPos, inflater);
                        if (chunkPos < 0) {
                            if (bufLimit >= rawRowLen) {
                                break;
                            }
                            return false;
                        }
                    }
                    final int n = inflater.inflate(chunk, bufLimit, chunk.length - bufLimit);
                    if (n > 0) {
                        bufLimit += n;
                    } else if (inflater.finished()) {
                        break;
                    } else if (inflater.needsDictionary() || !inflater.needsInput()) {
                        return false;
                    }
                }
                if (bufLimit < rawRowLen) {
                    return false;
                }
            }

            while (y < height && bufLimit - bufPos >= rawRowLen) {
                final int filterType = chunk[bufPos] & BYTE_MASK;
                if (!unfilterScanline(filterType, chunk, bufPos, prevBuf, prevOff, rowBytes, bpp)) {
                    return false;
                }
                packScanlineToArgb(colorType, chunk, bufPos, dst, y * width, width);
                prevBuf = chunk;
                prevOff = bufPos;
                bufPos += rawRowLen;
                y++;
            }
        }
        return true;
    }

    private static boolean decodeWideRows(
            final byte[] data,
            final int len,
            int chunkPos,
            final Inflater inflater,
            final byte[] curRow,
            final byte[] prevRow,
            final int width,
            final int height,
            final int colorType,
            final int rowBytes,
            final int rawRowLen,
            final int bpp,
            final int[] dst)
            throws DataFormatException {
        byte[] cur = curRow;
        byte[] prev = prevRow;
        for (int y = 0; y < height; y++) {
            int filled = 0;
            while (filled < rawRowLen) {
                if (inflater.needsInput()) {
                    chunkPos = feedNextIdatChunk(data, len, chunkPos, inflater);
                    if (chunkPos < 0) {
                        return false;
                    }
                }
                final int n = inflater.inflate(cur, filled, rawRowLen - filled);
                if (n > 0) {
                    filled += n;
                } else if (inflater.finished() || inflater.needsDictionary() || !inflater.needsInput()) {
                    return false;
                }
            }
            final int filterType = cur[0] & BYTE_MASK;
            if (!unfilterScanline(filterType, cur, 0, prev, 0, rowBytes, bpp)) {
                return false;
            }
            packScanlineToArgb(colorType, cur, 0, dst, y * width, width);

            final byte[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return true;
    }

    private static int feedNextIdatChunk(final byte[] data, final int len, int chunkPos, final Inflater inflater) {
        if (chunkPos < 0) {
            return -1;
        }
        while (chunkPos + CHUNK_OVERHEAD_BYTES <= len) {
            final int cLen = readIntBe(data, chunkPos);
            final int cType = readIntBe(data, chunkPos + 4);
            final int nextPos = chunkPos + CHUNK_OVERHEAD_BYTES + cLen;
            if (cType == CHUNK_IDAT) {
                if (cLen > 0) {
                    inflater.setInput(data, chunkPos + CHUNK_HEADER_BYTES, cLen);
                    return nextPos;
                }
                chunkPos = nextPos;
                continue;
            }
            if (cType == CHUNK_IEND) {
                return -1;
            }
            chunkPos = nextPos;
        }
        return -1;
    }

    private static DecoderScratch acquireScratch() {
        final SoftReference<DecoderScratch> ref = SCRATCH.get();
        DecoderScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new DecoderScratch();
            SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    static Inflater acquireInflater() {
        final Inflater pooled = INFLATER_POOL.poll();
        return pooled != null ? pooled : new Inflater();
    }

    static void releaseInflater(final Inflater inflater) {
        boolean returned = false;
        try {
            inflater.reset();
            returned = INFLATER_POOL.offer(inflater);
        } finally {
            if (!returned) {
                inflater.end();
            }
        }
    }

    /** Returns the number of pooled zlib inflaters currently available for reuse. */
    static int pooledInflaterCount() {
        return INFLATER_POOL.size();
    }

    /** Returns the retained {@code curRow} buffer length on the current thread, or {@code -1} if absent. */
    static int retainedCurRowBufferLengthOnCurrentThread() {
        final SoftReference<DecoderScratch> ref = SCRATCH.get();
        final DecoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.curRow.length : -1;
    }

    /** Returns the retained {@code prevRow} buffer length on the current thread, or {@code -1} if absent. */
    static int retainedPrevRowBufferLengthOnCurrentThread() {
        final SoftReference<DecoderScratch> ref = SCRATCH.get();
        final DecoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.prevRow.length : -1;
    }

    private static int bytesPerPixel(final int colorType) {
        return switch (colorType) {
            case COLOR_RGB -> 3;
            case COLOR_RGBA -> 4;
            default -> 0;
        };
    }

    private static boolean unfilterScanline(
            final int filterType,
            final byte[] cur,
            final int curOff,
            final byte[] prev,
            final int prevOff,
            final int rowBytes,
            final int bpp) {
        final int curStart = curOff + 1;
        final int curEnd = curStart + rowBytes;
        final int prevStart = prevOff + 1;
        switch (filterType) {
            case FILTER_NONE -> {
                return true;
            }
            case FILTER_SUB -> {
                for (int i = curStart + bpp; i < curEnd; i++) {
                    cur[i] = (byte) ((cur[i] & BYTE_MASK) + (cur[i - bpp] & BYTE_MASK));
                }
                return true;
            }
            case FILTER_UP -> {
                for (int i = 0; i < rowBytes; i++) {
                    cur[curStart + i] = (byte) ((cur[curStart + i] & BYTE_MASK) + (prev[prevStart + i] & BYTE_MASK));
                }
                return true;
            }
            case FILTER_AVERAGE -> {
                for (int i = 0; i < bpp; i++) {
                    cur[curStart + i] =
                            (byte) ((cur[curStart + i] & BYTE_MASK) + ((prev[prevStart + i] & BYTE_MASK) >>> 1));
                }
                for (int i = bpp; i < rowBytes; i++) {
                    final int left = cur[curStart + i - bpp] & BYTE_MASK;
                    final int up = prev[prevStart + i] & BYTE_MASK;
                    cur[curStart + i] = (byte) ((cur[curStart + i] & BYTE_MASK) + ((left + up) >>> 1));
                }
                return true;
            }
            case FILTER_PAETH -> {
                for (int i = 0; i < bpp; i++) {
                    cur[curStart + i] = (byte) ((cur[curStart + i] & BYTE_MASK) + (prev[prevStart + i] & BYTE_MASK));
                }
                for (int i = bpp; i < rowBytes; i++) {
                    final int a = cur[curStart + i - bpp] & BYTE_MASK;
                    final int b = prev[prevStart + i] & BYTE_MASK;
                    final int c = prev[prevStart + i - bpp] & BYTE_MASK;
                    final int p = a + b - c;
                    final int pa = Math.abs(p - a);
                    final int pb = Math.abs(p - b);
                    final int pc = Math.abs(p - c);
                    final int pred = (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
                    cur[curStart + i] = (byte) ((cur[curStart + i] & BYTE_MASK) + pred);
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static void packScanlineToArgb(
            final int colorType,
            final byte[] cur,
            final int curOff,
            final int[] dst,
            final int dstOffset,
            final int width) {
        int srcPos = curOff + 1;
        switch (colorType) {
            case COLOR_RGBA -> {
                for (int x = 0; x < width; x++) {
                    final int r = cur[srcPos++] & BYTE_MASK;
                    final int g = cur[srcPos++] & BYTE_MASK;
                    final int b = cur[srcPos++] & BYTE_MASK;
                    final int a = cur[srcPos++] & BYTE_MASK;
                    dst[dstOffset + x] = (a << SHIFT_ALPHA) | (r << SHIFT_RED) | (g << SHIFT_GREEN) | b;
                }
            }
            case COLOR_RGB -> {
                for (int x = 0; x < width; x++) {
                    final int r = cur[srcPos++] & BYTE_MASK;
                    final int g = cur[srcPos++] & BYTE_MASK;
                    final int b = cur[srcPos++] & BYTE_MASK;
                    dst[dstOffset + x] = OPAQUE_ALPHA | (r << SHIFT_RED) | (g << SHIFT_GREEN) | b;
                }
            }
            default -> throw new IllegalStateException("Unsupported colorType: " + colorType);
        }
    }

    private static int readIntBe(final byte[] buf, final int offset) {
        return ((buf[offset] & BYTE_MASK) << SHIFT_ALPHA)
                | ((buf[offset + 1] & BYTE_MASK) << SHIFT_RED)
                | ((buf[offset + 2] & BYTE_MASK) << SHIFT_GREEN)
                | (buf[offset + 3] & BYTE_MASK);
    }

    static BufferedImage tryConvertToIntArgb(final BufferedImage src, final int targetType) {
        if (src == null) {
            return null;
        }
        final int srcType = src.getType();
        if (targetType == -1 || srcType == targetType) {
            return src;
        }
        if (targetType != BufferedImage.TYPE_INT_ARGB) {
            return null;
        }
        if (srcType != BufferedImage.TYPE_4BYTE_ABGR && srcType != BufferedImage.TYPE_3BYTE_BGR) {
            return null;
        }
        final int width = src.getWidth();
        final int height = src.getHeight();
        if (width <= 0 || height <= 0 || src.isAlphaPremultiplied()) {
            return null;
        }
        if (src.getColorModel() == null || !src.getColorModel().getColorSpace().isCS_sRGB()) {
            return null;
        }
        final WritableRaster raster = src.getRaster();
        if (raster == null
                || !(raster.getSampleModel() instanceof ComponentSampleModel sm)
                || !(raster.getDataBuffer() instanceof DataBufferByte db)
                || db.getNumBanks() != 1) {
            return null;
        }
        final int expectedStride = srcType == BufferedImage.TYPE_4BYTE_ABGR ? ABGR_PIXEL_STRIDE : BGR_PIXEL_STRIDE;
        final int[] expectedBands = srcType == BufferedImage.TYPE_4BYTE_ABGR ? EXPECTED_ABGR_BANDS : EXPECTED_BGR_BANDS;
        if (sm.getPixelStride() != expectedStride || !Arrays.equals(sm.getBandOffsets(), expectedBands)) {
            return null;
        }

        final BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] dstInts = ((DataBufferInt) dst.getRaster().getDataBuffer()).getData();
        final byte[] srcBytes = db.getData();
        final int scanStride = sm.getScanlineStride();
        final int baseOffset = db.getOffset()
                - raster.getSampleModelTranslateY() * scanStride
                - raster.getSampleModelTranslateX() * expectedStride;
        if (baseOffset < 0) {
            return null;
        }

        if (srcType == BufferedImage.TYPE_4BYTE_ABGR) {
            convertAbgrToArgb(srcBytes, dstInts, baseOffset, scanStride, width, height);
        } else {
            convertBgrToArgb(srcBytes, dstInts, baseOffset, scanStride, width, height);
        }
        src.flush();
        return dst;
    }

    private static void convertAbgrToArgb(
            final byte[] src,
            final int[] dst,
            final int baseOffset,
            final int scanStride,
            final int width,
            final int height) {
        if (baseOffset == 0 && scanStride == width * ABGR_PIXEL_STRIDE) {
            final int total = width * height;
            int s = 0;
            for (int i = 0; i < total; i++, s += ABGR_PIXEL_STRIDE) {
                dst[i] = ((src[s] & BYTE_MASK) << SHIFT_ALPHA)
                        | ((src[s + 3] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s + 1] & BYTE_MASK);
            }
            return;
        }
        int dstIdx = 0;
        for (int y = 0; y < height; y++) {
            int s = baseOffset + y * scanStride;
            for (int x = 0; x < width; x++, s += ABGR_PIXEL_STRIDE) {
                dst[dstIdx++] = ((src[s] & BYTE_MASK) << SHIFT_ALPHA)
                        | ((src[s + 3] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s + 1] & BYTE_MASK);
            }
        }
    }

    private static void convertBgrToArgb(
            final byte[] src,
            final int[] dst,
            final int baseOffset,
            final int scanStride,
            final int width,
            final int height) {
        if (baseOffset == 0 && scanStride == width * BGR_PIXEL_STRIDE) {
            final int total = width * height;
            int s = 0;
            for (int i = 0; i < total; i++, s += BGR_PIXEL_STRIDE) {
                dst[i] = OPAQUE_ALPHA
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 1] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s] & BYTE_MASK);
            }
            return;
        }
        int dstIdx = 0;
        for (int y = 0; y < height; y++) {
            int s = baseOffset + y * scanStride;
            for (int x = 0; x < width; x++, s += BGR_PIXEL_STRIDE) {
                dst[dstIdx++] = OPAQUE_ALPHA
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 1] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s] & BYTE_MASK);
            }
        }
    }

    private static final class DecoderScratch {
        private final byte[] inflateChunk = new byte[INFLATE_CHUNK_BYTES];
        private byte[] curRow = EMPTY_BYTES;
        private byte[] prevRow = EMPTY_BYTES;

        void ensurePrevRowCapacity(final int needed) {
            if (prevRow.length < needed) {
                prevRow = new byte[needed];
            }
        }

        void ensureRowBuffersCapacity(final int needed) {
            if (curRow.length < needed) {
                curRow = new byte[needed];
            }
            if (prevRow.length < needed) {
                prevRow = new byte[needed];
            }
        }

        void trimAfterDecode() {
            if (curRow.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                curRow = EMPTY_BYTES;
            }
            if (prevRow.length > MAX_RETAINED_ROW_BUFFER_BYTES) {
                prevRow = EMPTY_BYTES;
            }
        }
    }
}
