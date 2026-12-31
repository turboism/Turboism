package dev.turboism.core.io.png;

import static dev.turboism.core.io.png.PngChunkWriter.IDAT_TYPE_CRC32;
import static dev.turboism.core.io.png.PngChunkWriter.PNG_COLOR_TYPE_RGB;
import static dev.turboism.core.io.png.PngChunkWriter.PNG_COLOR_TYPE_RGBA;
import static dev.turboism.core.io.png.PngChunkWriter.emitSequentialChunks;
import static dev.turboism.core.io.png.PngChunkWriter.pngTotalLength;
import static dev.turboism.core.io.png.PngChunkWriter.writeParallelPng;
import static dev.turboism.core.io.png.PngPixelSources.BYTES_PER_PIXEL;
import static dev.turboism.core.io.png.PngPixelSources.RGB_BYTES_PER_PIXEL;
import static dev.turboism.core.io.png.PngPixelSources.extractByteAbgrData;
import static dev.turboism.core.io.png.PngPixelSources.extractByteBgrData;
import static dev.turboism.core.io.png.PngPixelSources.extractIntRgbData;
import static dev.turboism.core.io.png.PngPixelSources.fillAbgrSubFilteredRow;
import static dev.turboism.core.io.png.PngPixelSources.fillByteBgrSubFilteredRow;
import static dev.turboism.core.io.png.PngPixelSources.fillIntRgbSubFilteredRow;
import static dev.turboism.core.io.png.PngPixelSources.fillSubFilteredRow;
import static dev.turboism.core.io.png.PngPixelSources.validateArgbRegion;

import dev.turboism.core.io.png.PngChecksumCombiner.StripChecksums;
import dev.turboism.core.io.png.PngChunkWriter.ArraySink;
import dev.turboism.core.io.png.PngChunkWriter.StreamSink;
import dev.turboism.core.io.png.PngStripCompressor.CompressedStrip;
import dev.turboism.core.io.png.PngStripCompressor.EncoderScratch;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.zip.Deflater;

/**
 * Direct lossless 8-bit RGBA/RGB PNG encoder for packed pixel buffers and supported
 * {@link BufferedImage} layouts.
 *
 * <p>Uses {@code SUB} scanline filtering, pooled zlib deflaters, and parallel strip compression
 * to bypass {@code ImageIO} overhead while keeping decoded ARGB/RGB pixel output bit-identical.</p>
 */
public final class FastPngEncoder {

    static final int INITIAL_IDAT_BYTES = PngStripCompressor.INITIAL_IDAT_BYTES;
    static final int MAX_RETAINED_IDAT_BYTES = PngStripCompressor.MAX_RETAINED_IDAT_BYTES;
    static final int MAX_RETAINED_ROW_BUFFER_BYTES = PngStripCompressor.MAX_RETAINED_ROW_BUFFER_BYTES;
    static final int DEFLATER_POOL_CAPACITY = PngStripCompressor.DEFLATER_POOL_CAPACITY;
    private static final ThreadPoolExecutor STRIP_LANE = PngStripCompressor.STRIP_LANE;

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
     * parallel strip compression while aborting early and cancelling pending strip tasks if the
     * current thread is interrupted.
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
     * parallel strip tasks, aborting early and returning {@code null} if the current thread is
     * interrupted.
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
     * caller thread without submitting parallel strip tasks. When {@code checkInterrupt} is
     * {@code true} and the calling thread is interrupted, encoding aborts early and returns
     * {@code null} while preserving the thread's interrupt status.</p>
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
     * Encodes a rectangular region of packed {@code 0xAARRGGBB} pixels directly into a standalone
     * PNG byte array without copying the cropped scanlines first.
     *
     * @param pixels packed ARGB pixel buffer containing the source region
     * @param offset index of the top-left pixel of the region in {@code pixels}
     * @param scanlineStride number of {@code int} elements between consecutive source rows
     * @param width region width in pixels
     * @param height region height in pixels
     * @return complete encoded PNG byte payload
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeArgbToBytes(
            final int[] pixels, final int offset, final int scanlineStride, final int width, final int height)
            throws IOException {
        return encodeArgbToBytes(pixels, offset, scanlineStride, width, height, true, false);
    }

    /**
     * Encodes a rectangular region of packed {@code 0xAARRGGBB} pixels directly into a standalone
     * PNG byte array with explicit strip-parallelism and cooperative interruption controls.
     *
     * @param pixels packed ARGB pixel buffer containing the source region
     * @param offset index of the top-left pixel of the region in {@code pixels}
     * @param scanlineStride number of {@code int} elements between consecutive source rows
     * @param width region width in pixels
     * @param height region height in pixels
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
     * @param checkInterrupt {@code true} to abort cooperatively when the current thread is interrupted
     * @return complete encoded PNG byte payload, or {@code null} when interrupted
     * @throws IOException if stream serialization fails
     */
    public static byte[] encodeArgbToBytes(
            final int[] pixels,
            final int offset,
            final int scanlineStride,
            final int width,
            final int height,
            final boolean allowParallelStrips,
            final boolean checkInterrupt)
            throws IOException {
        validateArgbRegion(pixels, offset, scanlineStride, width, height);
        return encodePngBytes(
                width,
                height,
                PNG_COLOR_TYPE_RGBA,
                BYTES_PER_PIXEL,
                (y, row) -> fillSubFilteredRow(pixels, offset + y * scanlineStride, width, row),
                allowParallelStrips,
                checkInterrupt);
    }

    /**
     * Encodes RGBA scanlines produced by a strip-scoped {@link StripRowEncoderFactory} directly
     * into a standalone PNG byte array.
     *
     * <p>Sequential encoding invokes {@code stripRowEncoderFactory.create(0, height)} once on the
     * caller thread. Parallel strip encoding invokes {@code stripRowEncoderFactory.create(yStart, yEnd)}
     * independently per strip on worker threads so callers can keep band scratch buffers strictly
     * strip-local with zero cross-thread sharing.</p>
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
     *     parallel strip splitting, or {@code null} to use the default strip row count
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
     * Returns the target parallel strip count used to partition large images across strip workers.
     *
     * @return target number of parallel encoding strips
     */
    public static int targetStripCount() {
        return PngStripCompressor.TARGET_STRIP_COUNT;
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
     * Encodes packed {@code 0x00RRGGBB} pixels directly into a PNG stream (color type 2, RGB).
     *
     * @param pixels packed RGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param output target stream receiving PNG bytes
     * @throws IOException if writing to {@code output} fails
     */
    public static void encodeIntRgbToStream(
            final int[] pixels, final int width, final int height, final OutputStream output) throws IOException {
        writePngChunks(
                width,
                height,
                PNG_COLOR_TYPE_RGB,
                RGB_BYTES_PER_PIXEL,
                (y, row) -> fillIntRgbSubFilteredRow(pixels, y * width, width, row),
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
     * Extracts the backing pixel array of a standard zero-origin, untranslated, tightly packed
     * {@code TYPE_INT_ARGB} image.
     *
     * @param image candidate image, nullable
     * @return backing {@code 0xAARRGGBB} pixel array, or {@code null} when fallback is required
     */
    public static int[] extractIntArgbData(final BufferedImage image) {
        return PngPixelSources.extractIntArgbData(image);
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

    private static void writePngChunks(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final OutputStream output)
            throws IOException {
        if (PngStripCompressor.shouldEncodeParallel(width, height)) {
            writePngChunksParallel(
                    width,
                    height,
                    colorType,
                    bytesPerPixel,
                    rowEncoder,
                    output,
                    PngStripCompressor.defaultStripRows(height));
            return;
        }
        writeSequentialPng(output, width, height, colorType, bytesPerPixel, rowEncoder, false);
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
        if (allowParallelStrips && PngStripCompressor.shouldEncodeParallel(width, height)) {
            return encodeParallelPngBytes(
                    width,
                    height,
                    colorType,
                    bytesPerPixel,
                    stripRowEncoderFactory,
                    PngStripCompressor.defaultStripRows(height),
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
        final CompressedStrip[] strips = PngStripCompressor.compressStrips(
                width, height, bytesPerPixel, stripRowEncoderFactory, stripRows, parallelStripBounds, checkInterrupt);
        if (strips == null) {
            return null;
        }
        final StripChecksums checksums = PngChecksumCombiner.combineStrips(strips);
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
        final EncoderScratch scratch = PngStripCompressor.acquireEncoderScratch();
        try {
            final int idatLength = PngStripCompressor.deflateRowsIntoIdat(
                    scratch, width, height, bytesPerPixel, stripRowEncoderFactory, checkInterrupt);
            if (idatLength < 0) {
                return null;
            }
            final long idatCrc = PngChecksumCombiner.crc32Combine(IDAT_TYPE_CRC32, scratch.crc.getValue(), idatLength);
            final byte[] png = new byte[pngTotalLength(idatLength)];
            emitSequentialChunks(new ArraySink(png), scratch, width, height, colorType, idatLength, idatCrc);
            return png;
        } finally {
            scratch.trimAfterEncode();
        }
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
        final EncoderScratch scratch = PngStripCompressor.acquireEncoderScratch();
        try {
            final int idatLength = PngStripCompressor.deflateRowsIntoIdat(
                    scratch, width, height, bytesPerPixel, (yStart, yEnd) -> rowEncoder, checkInterrupt);
            if (idatLength < 0) {
                return false;
            }
            final long idatCrc = PngChecksumCombiner.crc32Combine(IDAT_TYPE_CRC32, scratch.crc.getValue(), idatLength);
            emitSequentialChunks(new StreamSink(output), scratch, width, height, colorType, idatLength, idatCrc);
            return true;
        } finally {
            scratch.trimAfterEncode();
        }
    }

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

    static void writePngChunksParallel(
            final int width,
            final int height,
            final byte colorType,
            final int bytesPerPixel,
            final RowEncoder rowEncoder,
            final OutputStream output,
            final int stripRows)
            throws IOException {
        final CompressedStrip[] strips = PngStripCompressor.compressStrips(
                width, height, bytesPerPixel, (yStart, yEnd) -> rowEncoder, stripRows, null, false);
        final StripChecksums checksums = PngChecksumCombiner.combineStrips(strips);
        writeParallelPng(new StreamSink(output), width, height, colorType, strips, checksums);
    }

    static long adler32Combine(final long adler1, final long adler2, final long len2) {
        return PngChecksumCombiner.adler32Combine(adler1, adler2, len2);
    }

    static long crc32Combine(final long crc1, final long crc2, final long len2) {
        return PngChecksumCombiner.crc32Combine(crc1, crc2, len2);
    }

    static Deflater acquireZlibDeflater() {
        return PngStripCompressor.acquireZlibDeflater();
    }

    static void releaseZlibDeflater(final Deflater deflater) {
        PngStripCompressor.releaseZlibDeflater(deflater);
    }

    static Deflater acquireRawDeflater() {
        return PngStripCompressor.acquireRawDeflater();
    }

    static void releaseRawDeflater(final Deflater deflater) {
        PngStripCompressor.releaseRawDeflater(deflater);
    }

    static int pooledZlibDeflaterCount() {
        return PngStripCompressor.pooledZlibDeflaterCount();
    }

    static int pooledRawDeflaterCount() {
        return PngStripCompressor.pooledRawDeflaterCount();
    }

    static boolean hasEncoderScratchOnCurrentThread() {
        return PngStripCompressor.hasEncoderScratchOnCurrentThread();
    }

    static int retainedIdatCapacityOnCurrentThread() {
        return PngStripCompressor.retainedIdatCapacityOnCurrentThread();
    }

    static int retainedEncoderRowBufferLengthOnCurrentThread() {
        return PngStripCompressor.retainedEncoderRowBufferLengthOnCurrentThread();
    }

    static long stripLaneTaskCount() {
        return PngStripCompressor.stripLaneTaskCount();
    }

    static int retainedRawRowBufferLengthOnCurrentThread() {
        return PngStripCompressor.retainedRawRowBufferLengthOnCurrentThread();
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
