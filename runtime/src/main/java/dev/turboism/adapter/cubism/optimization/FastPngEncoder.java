package dev.turboism.adapter.cubism.optimization;

import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.SoftReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.zip.Adler32;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Direct lossless 8-bit RGBA PNG encoder for packed {@code TYPE_INT_ARGB} pixel buffers.
 *
 * <p>Uses {@code SUB} scanline filtering and thread-local zlib compression buffers to bypass
 * {@code ImageIO} overhead while keeping decoded ARGB pixel output bit-identical.</p>
 */
public final class FastPngEncoder {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] IHDR_TYPE = {'I', 'H', 'D', 'R'};
    private static final byte[] IDAT_TYPE = {'I', 'D', 'A', 'T'};
    private static final byte[] IEND_CHUNK = {
        0x00, 0x00, 0x00, 0x00, 'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };
    private static final int INTEGER_BYTES = Integer.BYTES;
    private static final int IHDR_DATA_LENGTH = 13;
    private static final int IHDR_TYPE_AND_DATA_LENGTH = INTEGER_BYTES + IHDR_DATA_LENGTH;
    private static final int IHDR_CHUNK_BYTES = INTEGER_BYTES + IHDR_TYPE_AND_DATA_LENGTH + INTEGER_BYTES;
    private static final int IDAT_CHUNK_OVERHEAD_BYTES = INTEGER_BYTES * 3;
    private static final int PNG_STATIC_BYTES = PNG_SIGNATURE.length + IHDR_CHUNK_BYTES + IEND_CHUNK.length;
    private static final int IHDR_WIDTH_OFFSET = INTEGER_BYTES;
    private static final int IHDR_HEIGHT_OFFSET = IHDR_WIDTH_OFFSET + INTEGER_BYTES;
    private static final int IHDR_BIT_DEPTH_OFFSET = IHDR_HEIGHT_OFFSET + INTEGER_BYTES;
    private static final int IHDR_COLOR_TYPE_OFFSET = IHDR_BIT_DEPTH_OFFSET + Byte.BYTES;
    private static final int IHDR_COMPRESSION_OFFSET = IHDR_COLOR_TYPE_OFFSET + Byte.BYTES;
    private static final int IHDR_FILTER_OFFSET = IHDR_COMPRESSION_OFFSET + Byte.BYTES;
    private static final int IHDR_INTERLACE_OFFSET = IHDR_FILTER_OFFSET + Byte.BYTES;
    private static final byte PNG_BIT_DEPTH = 8;
    private static final byte PNG_COLOR_TYPE_RGB = 2;
    private static final byte PNG_COLOR_TYPE_RGBA = 6;
    private static final byte PNG_COMPRESSION_DEFLATE = 0;
    private static final byte PNG_FILTER_ADAPTIVE = 0;
    private static final byte PNG_INTERLACE_NONE = 0;
    private static final byte SCANLINE_FILTER_SUB = 1;
    private static final int RGB_BYTES_PER_PIXEL = 3;
    private static final int BYTES_PER_PIXEL = 4;
    private static final int RGB_RED_MASK = 0x00FF0000;
    private static final int RGB_GREEN_MASK = 0x0000FF00;
    private static final int RGB_BLUE_MASK = 0x000000FF;
    private static final int ARGB_ALPHA_MASK = 0xFF000000;
    private static final int DEFLATE_LEVEL = Deflater.BEST_SPEED;
    private static final boolean DEFLATE_RAW = true;
    private static final int SCRATCH_BUFFER_BYTES = 64 * 1024;
    static final int INITIAL_IDAT_BYTES = 256 * 1024;
    static final int MAX_RETAINED_IDAT_BYTES = 1024 * 1024;
    static final int MAX_RETAINED_ROW_BUFFER_BYTES = SCRATCH_BUFFER_BYTES;
    private static final int IDAT_OVERFLOW_CHUNK_BYTES = INITIAL_IDAT_BYTES;
    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final int INITIAL_STRIP_BYTES = 64 * 1024;
    private static final int STRIP_OVERFLOW_CHUNK_BYTES = INITIAL_STRIP_BYTES;
    private static final long PARALLEL_ENCODE_PIXEL_THRESHOLD = 1_048_576L;
    private static final int MAX_STRIP_WORKERS = 8;

    // Strips outnumber lane workers, so a slow strip cannot idle a worker.
    // The layout depends only on image height, so every host writes the same bytes.
    private static final int STRIPS_PER_WORKER = 4;
    private static final int TARGET_STRIP_COUNT = STRIPS_PER_WORKER * MAX_STRIP_WORKERS;
    private static final int MIN_STRIP_ROWS = 32;
    private static final int MIN_PARALLEL_STRIPS = 2;
    private static final int MIN_STRIP_WORKERS = 1;
    private static final int STRIP_QUEUE_CAPACITY = 1024;
    private static final Duration STRIP_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final int INTERRUPT_CHECK_ROW_MASK = 63;
    private static final int INTERRUPTED_IDAT_LENGTH = -1;
    private static final String STRIP_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-png-strip";
    private static final byte ZLIB_HEADER_CMF = 0x78;
    private static final byte ZLIB_HEADER_FLG = 0x01;
    private static final byte[] ZLIB_HEADER = {ZLIB_HEADER_CMF, ZLIB_HEADER_FLG};
    private static final int ZLIB_HEADER_LENGTH = 2;
    private static final int ADLER32_LENGTH = 4;
    private static final long ADLER_BASE = 65_521L;
    private static final long ADLER_INITIAL = 1L;
    private static final long ADLER_LOW_MASK = 0xFFFFL;
    private static final int ADLER_HIGH_SHIFT = 16;
    private static final int GF2_DIM = Integer.SIZE;
    private static final long CRC32_POLYNOMIAL = 0xEDB88320L;
    private static final int CRC32_SCAFFOLD_BITS = 2;
    private static final long[] CRC32_FOUR_ZERO_BITS = squarings(createOneZeroBitOperator(), CRC32_SCAFFOLD_BITS);
    private static final ThreadLocal<Crc32CombineScratch> CRC32_COMBINE_SCRATCH =
            ThreadLocal.withInitial(Crc32CombineScratch::new);
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;

    /**
     * CRC-32 of the chunk type that opens every IDAT payload. A chunk checksum therefore continues
     * from the type, and never re-scans compressed bytes that this encoder already streamed.
     */
    private static final long IDAT_TYPE_CRC32 = crc32Of(IDAT_TYPE);

    /** CRC-32 of the IDAT type and the zlib header that precede every stripped payload. */
    private static final long IDAT_ZLIB_PREFIX_CRC32 = crc32Of(IDAT_TYPE, ZLIB_HEADER);

    static final int DEFLATER_POOL_CAPACITY = stripWorkerCount();
    private static final ArrayBlockingQueue<Deflater> ZLIB_DEFLATER_POOL =
            new ArrayBlockingQueue<>(DEFLATER_POOL_CAPACITY);
    private static final ArrayBlockingQueue<Deflater> RAW_DEFLATER_POOL =
            new ArrayBlockingQueue<>(DEFLATER_POOL_CAPACITY);
    private static final ThreadLocal<SoftReference<EncoderScratch>> SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<SoftReference<RawDeflaterScratch>> RAW_SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> ON_STRIP_WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadPoolExecutor STRIP_LANE = createStripLane();

    private FastPngEncoder() {}

    /**
     * Attempts to encode {@code image} directly into {@code output} as lossless RGBA PNG.
     *
     * @param image source image candidate
     * @param output target stream receiving encoded PNG bytes
     * @return {@code true} if direct encoding succeeded, {@code false} if fallback is needed
     * @throws IOException if writing to {@code output} fails
     */
    public static boolean writeIfSupported(final BufferedImage image, final OutputStream output) throws IOException {
        if (output == null) {
            return false;
        }
        final int[] pixels = extractIntArgbData(image);
        if (pixels == null) {
            return false;
        }
        encodeArgbToStream(pixels, image.getWidth(), image.getHeight(), output);
        return true;
    }

    /**
     * Returns whether {@link #writeLosslessIfSupported(BufferedImage, OutputStream)} supports {@code image}.
     *
     * @param image candidate image, nullable
     * @return {@code true} when direct lossless encoding is supported
     */
    public static boolean isLosslessSupported(final BufferedImage image) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return false;
        }
        return switch (image.getType()) {
            case BufferedImage.TYPE_INT_ARGB -> extractIntArgbData(image) != null;
            case BufferedImage.TYPE_INT_RGB -> extractIntRgbData(image) != null;
            case BufferedImage.TYPE_4BYTE_ABGR -> extractByteAbgrData(image) != null;
            case BufferedImage.TYPE_3BYTE_BGR -> extractByteBgrData(image) != null;
            default -> false;
        };
    }

    /**
     * Attempts lossless direct PNG encoding for packed ARGB, ABGR, RGB, and BGR images.
     *
     * @param image source image candidate
     * @param output target stream receiving encoded PNG bytes
     * @return {@code true} when encoded directly, {@code false} if fallback is needed
     * @throws IOException if writing to {@code output} fails
     */
    public static boolean writeLosslessIfSupported(final BufferedImage image, final OutputStream output)
            throws IOException {
        if (image == null || output == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return false;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        switch (image.getType()) {
            case BufferedImage.TYPE_INT_ARGB -> {
                final int[] pixels = extractIntArgbData(image);
                if (pixels == null) {
                    return false;
                }
                encodeArgbToStream(pixels, width, height, output);
                return true;
            }
            case BufferedImage.TYPE_4BYTE_ABGR -> {
                final byte[] pixels = extractByteAbgrData(image);
                if (pixels == null) {
                    return false;
                }
                writePngChunks(
                        width,
                        height,
                        PNG_COLOR_TYPE_RGBA,
                        BYTES_PER_PIXEL,
                        (y, row) -> fillAbgrSubFilteredRow(pixels, y * width * BYTES_PER_PIXEL, width, row),
                        output);
                return true;
            }
            case BufferedImage.TYPE_INT_RGB -> {
                final int[] pixels = extractIntRgbData(image);
                if (pixels == null) {
                    return false;
                }
                writePngChunks(
                        width,
                        height,
                        PNG_COLOR_TYPE_RGB,
                        RGB_BYTES_PER_PIXEL,
                        (y, row) -> fillIntRgbSubFilteredRow(pixels, y * width, width, row),
                        output);
                return true;
            }
            case BufferedImage.TYPE_3BYTE_BGR -> {
                final byte[] pixels = extractByteBgrData(image);
                if (pixels == null) {
                    return false;
                }
                writePngChunks(
                        width,
                        height,
                        PNG_COLOR_TYPE_RGB,
                        RGB_BYTES_PER_PIXEL,
                        (y, row) -> fillByteBgrSubFilteredRow(pixels, y * width * RGB_BYTES_PER_PIXEL, width, row),
                        output);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Encodes {@code image} directly into a PNG byte array if lossless pixel layout is supported.
     *
     * <p>Assembles the payload once into an array of its exact final size, with no intermediate
     * growable buffer.</p>
     *
     * @param image source image candidate
     * @return complete PNG byte array, or {@code null} when fallback encoding is required
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeLosslessIfSupported(final BufferedImage image) throws IOException {
        return encodeLosslessIfSupported(image, true, false);
    }

    /**
     * Encodes {@code image} directly into a PNG byte array, delegating eligible large images to
     * {@link #STRIP_LANE} for parallel strip compression while aborting early and cancelling
     * pending strip tasks if the current thread is interrupted.
     *
     * <p>Intended for single-slot large-atlas pre-encoding that wants multi-core strip parallelism
     * without blocking save cancellation.</p>
     *
     * @param image source image candidate
     * @return complete PNG byte array, or {@code null} when unsupported or interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeLosslessInterruptibleIfSupported(final BufferedImage image) throws IOException {
        return encodeLosslessIfSupported(image, true, true);
    }

    /**
     * Encodes {@code image} directly into a PNG byte array on the caller thread without submitting
     * strip tasks to {@link #STRIP_LANE}, aborting early and returning {@code null} if the current
     * thread is interrupted.
     *
     * <p>Intended for multi-image concurrent callers (such as project-save pre-encoding) that
     * already parallelize across images and must avoid two-level thread-pool fan-out.</p>
     *
     * @param image source image candidate
     * @return complete PNG byte array, or {@code null} when unsupported or interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeLosslessSequentialIfSupported(final BufferedImage image) throws IOException {
        return encodeLosslessIfSupported(image, false, true);
    }

    private static byte[] encodeLosslessIfSupported(
            final BufferedImage image, final boolean allowParallelStrips, final boolean checkInterrupt)
            throws IOException {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return null;
        }
        return switch (image.getType()) {
            case BufferedImage.TYPE_INT_ARGB -> encodeArgbImage(image, allowParallelStrips, checkInterrupt);
            case BufferedImage.TYPE_4BYTE_ABGR -> encodeAbgrImage(image, allowParallelStrips, checkInterrupt);
            case BufferedImage.TYPE_INT_RGB -> encodeIntRgbImage(image, allowParallelStrips, checkInterrupt);
            case BufferedImage.TYPE_3BYTE_BGR -> encodeByteBgrImage(image, allowParallelStrips, checkInterrupt);
            default -> null;
        };
    }

    private static byte[] encodeArgbImage(
            final BufferedImage image, final boolean allowParallelStrips, final boolean checkInterrupt)
            throws IOException {
        final int[] pixels = extractIntArgbData(image);
        if (pixels == null) {
            return null;
        }
        final int width = image.getWidth();
        return encodePngBytes(
                width,
                image.getHeight(),
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, y * width, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    private static byte[] encodeAbgrImage(
            final BufferedImage image, final boolean allowParallelStrips, final boolean checkInterrupt)
            throws IOException {
        final byte[] pixels = extractByteAbgrData(image);
        if (pixels == null) {
            return null;
        }
        final int width = image.getWidth();
        return encodePngBytes(
                width,
                image.getHeight(),
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillAbgrSubFilteredRow(pixels, y * width * BYTES_PER_PIXEL, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    private static byte[] encodeIntRgbImage(
            final BufferedImage image, final boolean allowParallelStrips, final boolean checkInterrupt)
            throws IOException {
        final int[] pixels = extractIntRgbData(image);
        if (pixels == null) {
            return null;
        }
        final int width = image.getWidth();
        return encodePngBytes(
                width,
                image.getHeight(),
                PNG_COLOR_TYPE_RGB,
                RGB_BYTES_PER_PIXEL,
                (y, row) -> fillIntRgbSubFilteredRow(pixels, y * width, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    private static byte[] encodeByteBgrImage(
            final BufferedImage image, final boolean allowParallelStrips, final boolean checkInterrupt)
            throws IOException {
        final byte[] pixels = extractByteBgrData(image);
        if (pixels == null) {
            return null;
        }
        final int width = image.getWidth();
        return encodePngBytes(
                width,
                image.getHeight(),
                PNG_COLOR_TYPE_RGB,
                RGB_BYTES_PER_PIXEL,
                (y, row) -> fillByteBgrSubFilteredRow(pixels, y * width * RGB_BYTES_PER_PIXEL, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    /**
     * Encodes packed {@code 0xAARRGGBB} pixels directly into a standalone PNG byte array.
     *
     * <p>Assembles the payload once into an array of its exact final size, with no intermediate
     * growable buffer.</p>
     *
     * @param pixels packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @return complete encoded PNG byte payload
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeArgbToBytes(final int[] pixels, final int width, final int height) throws IOException {
        return encodeArgbToBytes(pixels, width, height, true, false);
    }

    /**
     * Encodes packed {@code 0xAARRGGBB} pixels directly into a standalone PNG byte array with
     * explicit strip-parallelism and cooperative interruption controls.
     *
     * <p>When {@code allowParallelStrips} is {@code false}, encoding runs sequentially on the
     * caller thread without submitting strip tasks to {@link #STRIP_LANE}. When
     * {@code checkInterrupt} is {@code true} and the calling thread is interrupted, encoding aborts
     * early and returns {@code null} while preserving the thread's interrupt status.</p>
     *
     * @param pixels packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
     * @param checkInterrupt {@code true} to abort cooperatively when the current thread is interrupted
     * @return complete encoded PNG byte payload, or {@code null} when interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeArgbToBytes(
            final int[] pixels,
            final int width,
            final int height,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        return encodePngBytes(
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, y * width, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    /**
     * Encodes RGBA scanlines produced by a strip-scoped {@link StripRowEncoderFactory} directly
     * into a standalone PNG byte array.
     *
     * <p>Sequential encoding invokes {@code stripRowEncoderFactory.create(0, height)} once on the
     * caller thread. Parallel strip encoding invokes {@code stripRowEncoderFactory.create(yStart, yEnd)}
     * independently per strip on {@link #STRIP_LANE} workers so callers can keep band scratch
     * buffers strictly strip-local with zero cross-thread sharing.</p>
     *
     * @param width image width in pixels
     * @param height image height in pixels
     * @param stripRowEncoderFactory factory creating a row encoder scoped to {@code [yStart, yEnd)}
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
     * @param checkInterrupt {@code true} to abort cooperatively when the current thread is interrupted
     * @return complete encoded PNG byte payload, or {@code null} when interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeRgbaToBytes(
            final int width,
            final int height,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        return encodeRgbaToBytes(width, height, stripRowEncoderFactory, null, allowParallelStrips, checkInterrupt);
    }

    /**
     * Encodes RGBA scanlines produced by a strip-scoped {@link StripRowEncoderFactory} directly
     * into a standalone PNG byte array, optionally using caller-aligned parallel strip boundaries.
     *
     * @param width image width in pixels
     * @param height image height in pixels
     * @param stripRowEncoderFactory factory creating a row encoder scoped to {@code [yStart, yEnd)}
     * @param parallelStripBounds optional ascending row boundaries {@code [0, y1, ..., height]} for
     *     parallel strip splitting, or {@code null} to use {@link #defaultStripRows(int)}
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
     * @param checkInterrupt {@code true} to abort cooperatively when the current thread is interrupted
     * @return complete encoded PNG byte payload, or {@code null} when interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeRgbaToBytes(
            final int width,
            final int height,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final int[] parallelStripBounds,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        return encodePngBytes(
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                stripRowEncoderFactory,
                parallelStripBounds,
                allowParallelStrips,
                checkInterrupt);
    }

    /**
     * Returns the target parallel strip count used to partition large images across {@link #STRIP_LANE}.
     *
     * @return target number of parallel encoding strips
     */
    public static int targetStripCount() {
        return TARGET_STRIP_COUNT;
    }

    /**
     * Encodes one packed {@code 0xAARRGGBB} scanline into a PNG {@code SUB}-filtered RGBA row buffer.
     *
     * @param pixels packed ARGB pixels containing the scanline
     * @param rowOffset starting element index of the scanline in {@code pixels}
     * @param width scanline width in pixels
     * @param row destination PNG scanline buffer of length at least {@code 1 + width * 4}
     */
    public static void encodeArgbSubFilteredRow(
            final int[] pixels, final int rowOffset, final int width, final byte[] row) {
        fillSubFilteredRow(pixels, rowOffset, width, row);
    }

    /**
     * Encodes packed {@code 0xAARRGGBB} pixels into {@code output} as a valid RGBA PNG.
     *
     * @param pixels packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param output target stream receiving PNG bytes
     * @throws IOException if writing to {@code output} fails
     */
    public static void encodeArgbToStream(
            final int[] pixels, final int width, final int height, final OutputStream output) throws IOException {
        writePngChunks(
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, y * width, width, row),
                output);
    }

    /**
     * Encodes packed {@code 0xAARRGGBB} pixels sequentially into {@code output} without submitting
     * strip tasks or materializing a full PNG byte array, aborting before writing if interrupted.
     *
     * @param pixels packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param output target stream receiving PNG bytes
     * @param checkInterrupt {@code true} to abort cooperatively when the current thread is interrupted
     * @return {@code true} when PNG bytes were written, or {@code false} when interrupted
     * @throws IOException if writing to {@code output} fails
     */
    public static boolean encodeArgbToStreamSequential(
            final int[] pixels,
            final int width,
            final int height,
            final OutputStream output,
            final boolean checkInterrupt)
            throws IOException {
        return writeSequentialPng(
                output,
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, y * width, width, row),
                checkInterrupt);
    }

    /**
     * Assembles a PNG byte array for compressed IDAT strips, keeping the parallel entry point
     * reachable for parity tests.
     *
     * @param pixels packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param stripRows scanline count per independently compressed strip
     * @return complete encoded PNG byte payload
     * @throws IOException if stream serialization fails
     */
    static byte[] encodeArgbParallelWithStripRows(
            final int[] pixels, final int width, final int height, final int stripRows) throws IOException {
        return encodeArgbParallelWithStripRows(pixels, width, height, stripRows, false);
    }

    static byte[] encodeArgbParallelWithStripRows(
            final int[] pixels, final int width, final int height, final int stripRows, final boolean checkInterrupt)
            throws IOException {
        return encodeParallelPngBytes(
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, y * width, width, row),
                stripRows,
                checkInterrupt);
    }

    static byte[] encodeParallelForTest(
            final int width,
            final int height,
            final RowEncoder rowEncoder,
            final int stripRows,
            final boolean checkInterrupt)
            throws IOException {
        return encodeParallelPngBytes(
                width, height, PNG_COLOR_TYPE_RGBA, BYTES_PER_PIXEL, rowEncoder, stripRows, checkInterrupt);
    }

    /**
     * Combines two adjacent Adler-32 checksums using RFC 1950 modular arithmetic.
     */
    static long adler32Combine(final long adler1, final long adler2, final long len2) {
        final long rem = len2 % ADLER_BASE;
        long sum1 = adler1 & ADLER_LOW_MASK;
        long sum2 = (rem * sum1) % ADLER_BASE;
        sum1 += (adler2 & ADLER_LOW_MASK) + ADLER_BASE - ADLER_INITIAL;
        sum2 += ((adler1 >>> ADLER_HIGH_SHIFT) & ADLER_LOW_MASK)
                + ((adler2 >>> ADLER_HIGH_SHIFT) & ADLER_LOW_MASK)
                + ADLER_BASE
                - rem;
        if (sum1 >= ADLER_BASE) {
            sum1 -= ADLER_BASE;
        }
        if (sum1 >= ADLER_BASE) {
            sum1 -= ADLER_BASE;
        }
        if (sum2 >= (ADLER_BASE << 1)) {
            sum2 -= (ADLER_BASE << 1);
        }
        if (sum2 >= ADLER_BASE) {
            sum2 -= ADLER_BASE;
        }
        return sum1 | (sum2 << ADLER_HIGH_SHIFT);
    }

    /**
     * Extends a running CRC-32 with {@code len2} bytes whose standalone CRC-32 is {@code crc2}.
     *
     * <p>Implements the reflected GF(2) operator walk that zlib's {@code crc32_combine} documents,
     * so parallel strip checksums concatenate into the checksum of the concatenated bytes. Both
     * inputs and the result use the finalized (post-inversion) CRC-32 form that
     * {@link CRC32#getValue()} reports.</p>
     *
     * @param crc1 finalized CRC-32 of the prefix
     * @param crc2 finalized CRC-32 of the appended bytes
     * @param len2 appended byte count; zero returns {@code crc1} unchanged
     * @return finalized CRC-32 of prefix and appended bytes
     */
    static long crc32Combine(final long crc1, final long crc2, final long len2) {
        if (len2 <= 0L) {
            return crc1;
        }
        final Crc32CombineScratch scratch = CRC32_COMBINE_SCRATCH.get();
        final long[] odd = scratch.odd;
        final long[] even = scratch.even;
        System.arraycopy(CRC32_FOUR_ZERO_BITS, 0, odd, 0, GF2_DIM);

        long crc = crc1;
        long remaining = len2;
        do {
            gf2MatrixSquare(even, odd);
            if ((remaining & 1L) != 0L) {
                crc = gf2MatrixTimes(even, crc);
            }
            remaining >>>= 1;
            if (remaining == 0L) {
                break;
            }
            gf2MatrixSquare(odd, even);
            if ((remaining & 1L) != 0L) {
                crc = gf2MatrixTimes(odd, crc);
            }
            remaining >>>= 1;
        } while (remaining != 0L);
        return crc ^ crc2;
    }

    static void writePngChunksParallel(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final OutputStream output,
            final int stripRows)
            throws IOException {
        final CompressedStrip[] strips =
                compressStrips(width, height, bytesPerPixel, (yStart, yEnd) -> rowEncoder, stripRows, null, false);
        final StripChecksums checksums = combineStrips(strips);
        writeParallelPng(new StreamSink(output), width, height, colorType, strips, checksums);
    }

    private static void writePngChunks(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final OutputStream output)
            throws IOException {
        if (shouldEncodeParallel(width, height)) {
            writePngChunksParallel(
                    width, height, colorType, bytesPerPixel, rowEncoder, output, defaultStripRows(height));
            return;
        }
        writeSequentialPng(output, width, height, colorType, bytesPerPixel, rowEncoder);
    }

    private static byte[] encodePngBytes(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        return encodePngBytes(
                width,
                height,
                colorType,
                bytesPerPixel,
                (yStart, yEnd) -> rowEncoder,
                null,
                allowParallelStrips,
                checkInterrupt);
    }

    private static byte[] encodePngBytes(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final int[] parallelStripBounds,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        if (allowParallelStrips && shouldEncodeParallel(width, height)) {
            return encodeParallelPngBytes(
                    width,
                    height,
                    colorType,
                    bytesPerPixel,
                    stripRowEncoderFactory,
                    defaultStripRows(height),
                    parallelStripBounds,
                    checkInterrupt);
        }
        return encodeSequentialPngBytes(
                width, height, colorType, bytesPerPixel, stripRowEncoderFactory, checkInterrupt);
    }

    private static byte[] encodeParallelPngBytes(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final int stripRows,
            final boolean checkInterrupt)
            throws IOException {
        return encodeParallelPngBytes(
                width, height, colorType, bytesPerPixel, (yStart, yEnd) -> rowEncoder, stripRows, null, checkInterrupt);
    }

    private static byte[] encodeParallelPngBytes(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final int stripRows,
            final int[] parallelStripBounds,
            final boolean checkInterrupt)
            throws IOException {
        final CompressedStrip[] strips = compressStrips(
                width, height, bytesPerPixel, stripRowEncoderFactory, stripRows, parallelStripBounds, checkInterrupt);
        if (strips == null) {
            return null;
        }
        final StripChecksums checksums = combineStrips(strips);
        final byte[] png = new byte[pngTotalLength(checksums.idatLength())];
        writeParallelPng(new ArraySink(png), width, height, colorType, strips, checksums);
        return png;
    }

    private static byte[] encodeSequentialPngBytes(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final boolean checkInterrupt)
            throws IOException {
        final EncoderScratch scratch = acquireEncoderScratch();
        try {
            final int idatLength =
                    deflateRowsIntoIdat(scratch, width, height, bytesPerPixel, stripRowEncoderFactory, checkInterrupt);
            if (idatLength < 0) {
                return null;
            }
            final long idatCrc = crc32Combine(IDAT_TYPE_CRC32, scratch.crc.getValue(), idatLength);
            final byte[] png = new byte[pngTotalLength(idatLength)];
            emitSequentialChunks(new ArraySink(png), scratch, width, height, colorType, idatLength, idatCrc);
            return png;
        } finally {
            scratch.trimAfterEncode();
        }
    }

    private static void writeSequentialPng(
            final OutputStream output,
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder)
            throws IOException {
        writeSequentialPng(output, width, height, colorType, bytesPerPixel, rowEncoder, false);
    }

    private static boolean writeSequentialPng(
            final OutputStream output,
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final boolean checkInterrupt)
            throws IOException {
        final EncoderScratch scratch = acquireEncoderScratch();
        try {
            final int idatLength = deflateRowsIntoIdat(
                    scratch, width, height, bytesPerPixel, (yStart, yEnd) -> rowEncoder, checkInterrupt);
            if (idatLength < 0) {
                return false;
            }
            final long idatCrc = crc32Combine(IDAT_TYPE_CRC32, scratch.crc.getValue(), idatLength);
            emitSequentialChunks(new StreamSink(output), scratch, width, height, colorType, idatLength, idatCrc);
            return true;
        } finally {
            scratch.trimAfterEncode();
        }
    }

    private static void emitSequentialChunks(
            final PngByteSink sink,
            final EncoderScratch scratch,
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

    private static void writeParallelPng(
            final PngByteSink sink,
            final int width,
            final int height,
            final byte colorType,
            final CompressedStrip[] strips,
            final StripChecksums checksums)
            throws IOException {
        writeSignature(sink);
        writeIhdr(sink, width, height, colorType);
        writeStrippedIdatChunk(sink, strips, checksums);
        sink.write(IEND_CHUNK, 0, IEND_CHUNK.length);
    }

    private static int pngTotalLength(final int idatLength) {
        return PNG_STATIC_BYTES + IDAT_CHUNK_OVERHEAD_BYTES + idatLength;
    }

    private static boolean shouldEncodeParallel(final int width, final int height) {
        return (long) width * height >= PARALLEL_ENCODE_PIXEL_THRESHOLD
                && height >= MIN_STRIP_ROWS * MIN_PARALLEL_STRIPS
                && Runtime.getRuntime().availableProcessors() > 1;
    }

    /**
     * Returns the scanline count per strip for the given image height.
     *
     * <p>Targets {@link #TARGET_STRIP_COUNT} strips, so the lane keeps every worker busy. Never
     * shrinks a strip below {@link #MIN_STRIP_ROWS}, where flush overhead would outweigh the win.</p>
     */
    private static int defaultStripRows(final int height) {
        return Math.max(MIN_STRIP_ROWS, (height + TARGET_STRIP_COUNT - 1) / TARGET_STRIP_COUNT);
    }

    /**
     * Compresses every scanline into the caller-owned IDAT buffer and returns the payload length.
     *
     * <p>Leaves {@code scratch.crc} holding the CRC-32 of the written payload bytes.</p>
     */
    private static int deflateRowsIntoIdat(
            final EncoderScratch scratch,
            final int width,
            final int height,
            final int bytesPerPixel,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final boolean checkInterrupt) {
        final int rowBytes = scanlineBytes(width, bytesPerPixel);
        final byte[] row = scratch.ensureRowBuffer(rowBytes);
        final CRC32 crc = scratch.crc;
        final byte[] ioBuf = scratch.deflateOut;
        final ChunkedByteBuffer idatBuffer = scratch.idatBuffer;

        idatBuffer.reset();
        crc.reset();

        final Deflater deflater = acquireZlibDeflater();
        try {
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                return INTERRUPTED_IDAT_LENGTH;
            }
            final RowEncoder rowEncoder = stripRowEncoderFactory.create(0, height);
            for (int y = 0; y < height; y++) {
                if (checkInterrupt
                        && (y & INTERRUPT_CHECK_ROW_MASK) == 0
                        && Thread.currentThread().isInterrupted()) {
                    return INTERRUPTED_IDAT_LENGTH;
                }
                rowEncoder.encodeRow(y, row);
                deflater.setInput(row, 0, rowBytes);
                drainDeflater(deflater, ioBuf, idatBuffer, crc, false);
            }
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                return INTERRUPTED_IDAT_LENGTH;
            }
            deflater.finish();
            while (!deflater.finished()) {
                drainDeflater(deflater, ioBuf, idatBuffer, crc, true);
            }
            return idatBuffer.size();
        } finally {
            releaseZlibDeflater(deflater);
        }
    }

    /**
     * Compresses each strip on the shared strip lane and returns the strips in scanline order.
     *
     * <p>Falls back to inline compression for a single strip and for callers already on the strip
     * lane. A nested request must never wait on the lane it occupies.</p>
     */
    private static CompressedStrip[] compressStrips(
            final int width,
            final int height,
            final int bytesPerPixel,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final int stripRows,
            final int[] parallelStripBounds,
            final boolean checkInterrupt) {
        final int rowBytes = scanlineBytes(width, bytesPerPixel);
        final int stripCount =
                parallelStripBounds != null ? parallelStripBounds.length - 1 : (height + stripRows - 1) / stripRows;
        final CompressedStrip[] strips = new CompressedStrip[stripCount];
        if (stripCount == 1 || Boolean.TRUE.equals(ON_STRIP_WORKER.get())) {
            for (int stripIndex = 0; stripIndex < stripCount; stripIndex++) {
                if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                    return null;
                }
                final CompressedStrip strip = compressStripAt(
                        stripIndex,
                        stripCount,
                        height,
                        rowBytes,
                        stripRowEncoderFactory,
                        stripRows,
                        parallelStripBounds);
                if (strip == null) {
                    if (checkInterrupt) {
                        return null;
                    }
                    throw new IllegalStateException("Interrupted while compressing PNG strip");
                }
                strips[stripIndex] = strip;
            }
            return strips;
        }

        if (checkInterrupt && Thread.currentThread().isInterrupted()) {
            return null;
        }
        final Future<?>[] futures = new Future<?>[stripCount];
        for (int index = 0; index < stripCount; index++) {
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                cancelStrips(futures);
                return null;
            }
            final int stripIndex = index;
            try {
                futures[index] = STRIP_LANE.submit(() -> {
                    try {
                        strips[stripIndex] = compressStripAt(
                                stripIndex,
                                stripCount,
                                height,
                                rowBytes,
                                stripRowEncoderFactory,
                                stripRows,
                                parallelStripBounds);
                    } finally {
                        // Clears any cancellation interrupt flag before returning this pooled worker to STRIP_LANE.
                        Thread.interrupted();
                    }
                });
            } catch (RejectedExecutionException saturated) {
                final CompressedStrip strip = compressStripAt(
                        stripIndex,
                        stripCount,
                        height,
                        rowBytes,
                        stripRowEncoderFactory,
                        stripRows,
                        parallelStripBounds);
                if (strip == null) {
                    cancelStrips(futures);
                    if (checkInterrupt) {
                        return null;
                    }
                    throw new IllegalStateException("Interrupted while compressing PNG strip");
                }
                strips[stripIndex] = strip;
            }
        }
        if (!awaitStrips(futures, checkInterrupt)) {
            return null;
        }
        for (final CompressedStrip strip : strips) {
            if (strip == null) {
                if (checkInterrupt) {
                    return null;
                }
                throw new IllegalStateException("PNG strip compression interrupted");
            }
        }
        return strips;
    }

    private static CompressedStrip compressStripAt(
            final int stripIndex,
            final int stripCount,
            final int height,
            final int rowBytes,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final int stripRows,
            final int[] parallelStripBounds) {
        final int yStart = parallelStripBounds != null ? parallelStripBounds[stripIndex] : stripIndex * stripRows;
        final int yEnd = parallelStripBounds != null
                ? parallelStripBounds[stripIndex + 1]
                : Math.min(height, yStart + stripRows);
        return compressStrip(yStart, yEnd, rowBytes, stripRowEncoderFactory, stripIndex == stripCount - 1);
    }

    /**
     * Compresses one scanline strip into a raw deflate segment with its own Adler-32 and CRC-32.
     */
    private static CompressedStrip compressStrip(
            final int yStart,
            final int yEnd,
            final int rowBytes,
            final StripRowEncoderFactory stripRowEncoderFactory,
            final boolean isLastStrip) {
        if (Thread.currentThread().isInterrupted()) {
            return null;
        }
        final RawDeflaterScratch scratch = acquireRawDeflaterScratch();
        try {
            final Adler32 adler = scratch.adler;
            final CRC32 crc = scratch.crc;
            final byte[] row = scratch.ensureRowBuffer(rowBytes);
            final byte[] ioBuf = scratch.deflateOut;
            final ChunkedByteBuffer stripOut = new ChunkedByteBuffer(INITIAL_STRIP_BYTES, STRIP_OVERFLOW_CHUNK_BYTES);

            adler.reset();
            crc.reset();

            final RowEncoder rowEncoder = stripRowEncoderFactory.create(yStart, yEnd);
            final Deflater deflater = acquireRawDeflater();
            try {
                for (int y = yStart; y < yEnd; y++) {
                    if (((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                            && Thread.currentThread().isInterrupted()) {
                        return null;
                    }
                    rowEncoder.encodeRow(y, row);
                    adler.update(row, 0, rowBytes);
                    deflater.setInput(row, 0, rowBytes);
                    drainDeflater(deflater, ioBuf, stripOut, crc, false);
                }
                if (Thread.currentThread().isInterrupted()) {
                    return null;
                }

                if (isLastStrip) {
                    deflater.finish();
                    while (!deflater.finished()) {
                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }
                        drainDeflater(deflater, ioBuf, stripOut, crc, true);
                    }
                } else {
                    int written;
                    do {
                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }
                        written = deflater.deflate(ioBuf, 0, ioBuf.length, Deflater.SYNC_FLUSH);
                        if (written > 0) {
                            stripOut.write(ioBuf, 0, written);
                            crc.update(ioBuf, 0, written);
                        }
                    } while (written == ioBuf.length);
                }
            } finally {
                releaseRawDeflater(deflater);
            }

            final long uncompressedLength = (long) (yEnd - yStart) * rowBytes;
            return new CompressedStrip(stripOut, stripOut.size(), adler.getValue(), crc.getValue(), uncompressedLength);
        } finally {
            scratch.trimRowBuffer();
        }
    }

    private static boolean awaitStrips(final Future<?>[] futures, final boolean checkInterrupt) {
        try {
            for (final Future<?> future : futures) {
                if (future != null) {
                    future.get();
                }
            }
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            cancelStrips(futures);
            if (checkInterrupt) {
                return false;
            }
            throw new IllegalStateException("Interrupted while compressing PNG strips", interrupted);
        } catch (ExecutionException failure) {
            cancelStrips(futures);
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("PNG strip compression failed", cause);
        }
    }

    private static void cancelStrips(final Future<?>[] futures) {
        for (final Future<?> future : futures) {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        }
    }

    /**
     * Rolls the per-strip checksums into the checksums of the concatenated IDAT payload.
     */
    private static StripChecksums combineStrips(final CompressedStrip[] strips) {
        int idatLength = ZLIB_HEADER_LENGTH + ADLER32_LENGTH;
        long adler = ADLER_INITIAL;
        long crc = IDAT_ZLIB_PREFIX_CRC32;
        for (final CompressedStrip strip : strips) {
            idatLength += strip.length;
            adler = adler32Combine(adler, strip.adler32, strip.uncompressedLength);
            crc = crc32Combine(crc, strip.crc32, strip.length);
        }
        return new StripChecksums(idatLength, adler, crc);
    }

    private static void writeSignature(final PngByteSink sink) throws IOException {
        sink.write(PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
    }

    private static void writeIhdr(final PngByteSink sink, final int width, final int height, final byte colorType)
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

    private static void writeIdatChunk(
            final PngByteSink sink, final int idatLength, final ChunkedByteBuffer payload, final long idatCrc)
            throws IOException {
        sink.writeIntBe(idatLength);
        sink.write(IDAT_TYPE, 0, IDAT_TYPE.length);
        payload.writeToAndRelease(sink);
        sink.writeIntBe((int) idatCrc);
    }

    private static void writeStrippedIdatChunk(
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

    private static void drainDeflater(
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

    private static long crc32Of(final byte[]... parts) {
        final CRC32 crc = new CRC32();
        for (final byte[] part : parts) {
            crc.update(part);
        }
        return crc.getValue();
    }

    private static EncoderScratch acquireEncoderScratch() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        EncoderScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new EncoderScratch();
            SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    private static RawDeflaterScratch acquireRawDeflaterScratch() {
        final SoftReference<RawDeflaterScratch> ref = RAW_SCRATCH.get();
        RawDeflaterScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new RawDeflaterScratch();
            RAW_SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    static Deflater acquireZlibDeflater() {
        final Deflater pooled = ZLIB_DEFLATER_POOL.poll();
        return pooled != null ? pooled : new Deflater(DEFLATE_LEVEL);
    }

    static void releaseZlibDeflater(final Deflater deflater) {
        releaseDeflater(deflater, ZLIB_DEFLATER_POOL);
    }

    static Deflater acquireRawDeflater() {
        final Deflater pooled = RAW_DEFLATER_POOL.poll();
        return pooled != null ? pooled : new Deflater(DEFLATE_LEVEL, DEFLATE_RAW);
    }

    static void releaseRawDeflater(final Deflater deflater) {
        releaseDeflater(deflater, RAW_DEFLATER_POOL);
    }

    private static void releaseDeflater(final Deflater deflater, final ArrayBlockingQueue<Deflater> pool) {
        boolean returned = false;
        try {
            deflater.reset();
            returned = pool.offer(deflater);
        } finally {
            if (!returned) {
                deflater.end();
            }
        }
    }

    /** Returns the number of pooled zlib-wrapped deflaters currently available for reuse. */
    static int pooledZlibDeflaterCount() {
        return ZLIB_DEFLATER_POOL.size();
    }

    /** Returns the number of pooled raw deflaters currently available for reuse. */
    static int pooledRawDeflaterCount() {
        return RAW_DEFLATER_POOL.size();
    }

    /** Returns whether the current thread has initialized sequential encoder scratch state. */
    static boolean hasEncoderScratchOnCurrentThread() {
        return SCRATCH.get() != null;
    }

    /** Returns the retained IDAT backing buffer capacity on the current thread, or {@code -1} if absent. */
    static int retainedIdatCapacityOnCurrentThread() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        final EncoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.idatBuffer.retainedCapacity() : -1;
    }

    /** Returns the retained sequential row buffer length on the current thread, or {@code -1} if absent. */
    static int retainedEncoderRowBufferLengthOnCurrentThread() {
        final SoftReference<EncoderScratch> ref = SCRATCH.get();
        final EncoderScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.rowBuffer.length : -1;
    }

    /** Returns the cumulative number of strip tasks submitted to {@link #STRIP_LANE}. */
    static long stripLaneTaskCount() {
        return STRIP_LANE.getTaskCount();
    }

    /** Returns the retained raw-strip row buffer length on the current thread, or {@code -1} if absent. */
    static int retainedRawRowBufferLengthOnCurrentThread() {
        final SoftReference<RawDeflaterScratch> ref = RAW_SCRATCH.get();
        final RawDeflaterScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.rowBuffer.length : -1;
    }

    private static long[] createOneZeroBitOperator() {
        final long[] operator = new long[GF2_DIM];
        operator[0] = CRC32_POLYNOMIAL;
        long row = 1L;
        for (int index = 1; index < GF2_DIM; index++) {
            operator[index] = row;
            row <<= 1;
        }
        return operator;
    }

    private static long gf2MatrixTimes(final long[] matrix, long vector) {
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

    private static void gf2MatrixSquare(final long[] square, final long[] matrix) {
        for (int row = 0; row < GF2_DIM; row++) {
            square[row] = gf2MatrixTimes(matrix, matrix[row]);
        }
    }

    private static long[] squarings(final long[] operator, final int count) {
        final long[] result = new long[GF2_DIM];
        final long[] next = new long[GF2_DIM];
        System.arraycopy(operator, 0, result, 0, GF2_DIM);
        for (int step = 0; step < count; step++) {
            gf2MatrixSquare(next, result);
            System.arraycopy(next, 0, result, 0, GF2_DIM);
        }
        return result;
    }

    private static int stripWorkerCount() {
        return Math.max(
                MIN_STRIP_WORKERS,
                Math.min(MAX_STRIP_WORKERS, Runtime.getRuntime().availableProcessors()));
    }

    private static ThreadPoolExecutor createStripLane() {
        return RuntimeThreads.boundedElasticLane(
                DEFLATER_POOL_CAPACITY,
                STRIP_QUEUE_CAPACITY,
                STRIP_IDLE_KEEP_ALIVE,
                RuntimeThreads.daemonThreads(STRIP_WORKER_PREFIX, () -> ON_STRIP_WORKER.set(Boolean.TRUE)));
    }

    private static int scanlineBytes(final int width, final int bytesPerPixel) {
        return 1 + width * bytesPerPixel;
    }

    /**
     * Extracts the backing pixel array of a standard zero-origin, untranslated, tightly packed
     * {@code TYPE_INT_ARGB} image.
     *
     * @param image candidate image, nullable
     * @return backing {@code 0xAARRGGBB} pixel array, or {@code null} when fallback is required
     */
    public static int[] extractIntArgbData(final BufferedImage image) {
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

    private static boolean hasZeroOriginUntranslatedRaster(final Raster raster, final int width, final int height) {
        return raster != null
                && raster.getMinX() == 0
                && raster.getMinY() == 0
                && raster.getSampleModelTranslateX() == 0
                && raster.getSampleModelTranslateY() == 0
                && raster.getWidth() == width
                && raster.getHeight() == height;
    }

    private static int[] extractPackedIntData(final BufferedImage image) {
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

    private static int[] extractIntRgbData(final BufferedImage image) {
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

    private static byte[] extractByteAbgrData(final BufferedImage image) {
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

    private static byte[] extractByteBgrData(final BufferedImage image) {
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

    private static void fillAbgrSubFilteredRow(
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

    private static void fillIntRgbSubFilteredRow(
            final int[] pixels, final int rowOffset, final int width, final byte[] row) {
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

    private static void fillByteBgrSubFilteredRow(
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

    private static void fillSubFilteredRow(final int[] pixels, final int rowOffset, final int width, final byte[] row) {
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

    private static void putIntBe(final byte[] buf, final int offset, final int value) {
        buf[offset] = (byte) (value >>> SHIFT_ALPHA);
        buf[offset + 1] = (byte) (value >>> SHIFT_RED);
        buf[offset + 2] = (byte) (value >>> SHIFT_GREEN);
        buf[offset + 3] = (byte) value;
    }

    /** Byte destination that lets one assembly path target a stream or an exact-sized array. */
    private interface PngByteSink {
        void write(byte[] source, int offset, int length) throws IOException;

        void writeIntBe(int value) throws IOException;
    }

    private static final class StreamSink implements PngByteSink {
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

    private static final class ArraySink implements PngByteSink {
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

    private static final class EncoderScratch {
        private final CRC32 crc = new CRC32();
        private final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        private final ChunkedByteBuffer idatBuffer =
                new ChunkedByteBuffer(INITIAL_IDAT_BYTES, IDAT_OVERFLOW_CHUNK_BYTES);
        private byte[] rowBuffer = EMPTY_BYTES;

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

    private static final class RawDeflaterScratch {
        private final Adler32 adler = new Adler32();
        private final CRC32 crc = new CRC32();
        private final byte[] deflateOut = new byte[SCRATCH_BUFFER_BYTES];
        private byte[] rowBuffer = EMPTY_BYTES;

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

    private static final class Crc32CombineScratch {
        private final long[] odd = new long[GF2_DIM];
        private final long[] even = new long[GF2_DIM];
    }

    private record StripChecksums(int idatLength, long adler32, long crc32) {}

    private static final class CompressedStrip {
        private final ChunkedByteBuffer payload;
        private final int length;
        private final long adler32;
        private final long crc32;
        private final long uncompressedLength;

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

    /**
     * Fixed-chunk byte accumulator that avoids {@code ByteArrayOutputStream} doubling allocations
     * and releases overflow chunks incrementally while copying to the output sink.
     */
    private static final class ChunkedByteBuffer {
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

    /** Encodes a single PNG scanline into the provided filtered row buffer. */
    @FunctionalInterface
    public interface RowEncoder {
        /**
         * Encodes image row {@code y} into the PNG filtered scanline buffer {@code row}.
         *
         * @param y zero-based image row index
         * @param row destination PNG scanline buffer (filter byte followed by pixel bytes)
         */
        void encodeRow(int y, byte[] row);
    }

    /** Creates a stateful {@link RowEncoder} scoped to one scanline strip {@code [yStart, yEnd)}. */
    @FunctionalInterface
    public interface StripRowEncoderFactory {
        /**
         * Creates a strip-local {@link RowEncoder} for the contiguous row range {@code [yStart, yEnd)}.
         *
         * @param yStart inclusive start row of the strip
         * @param yEnd exclusive end row of the strip
         * @return stateful {@link RowEncoder} for {@code [yStart, yEnd)}
         */
        RowEncoder create(int yStart, int yEnd);
    }
}
