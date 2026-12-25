package dev.turboism.adapter.cubism.optimization.save;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.PreparedPngExportHook;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Provides lossless PNG encoding fast paths for {@code UtImage.saveImage_exe} and dirty
 * {@code CImageResource} save pre-encoding.
 */
public final class ImageSaveFastPngSupport {

    /** Fast path declined before touching the destination; caller may fall back to ImageIO. */
    public static final int RESULT_FALLBACK = 0;

    /** Fast path encoded and flushed the PNG payload directly to the destination. */
    public static final int RESULT_WRITTEN = 1;

    /** Fast path encountered an I/O error while writing; caller must not fall back to ImageIO. */
    public static final int RESULT_IO_FAILURE = -1;

    private static final String PNG_FORMAT = "png";
    private static final int FILE_BUFFER_BYTES = 64 * 1024;

    /** Consumes an already encoded PNG payload prepared by the export pipeline. */
    @FunctionalInterface
    public interface PreparedPngConsumer extends PreparedPngExportHook.PreparedPngConsumer {
        /**
         * Writes a prepared PNG payload to {@code output} if one is available.
         *
         * @param output destination stream receiving encoded PNG bytes
         * @return {@code true} if a prepared PNG payload was written
         * @throws IOException if writing to {@code output} fails
         */
        @Override
        boolean tryConsume(OutputStream output) throws IOException;
    }

    private ImageSaveFastPngSupport() {}

    /**
     * Registers the consumer that drains prepared PNG payloads before fallback encoding.
     *
     * @param consumer consumer callback, or {@code null} to clear registration
     */
    public static void registerPreparedPngConsumer(final PreparedPngConsumer consumer) {
        PreparedPngExportHook.registerPreparedPngConsumer(consumer);
    }

    /**
     * Attempts fast lossless PNG writing for {@code UtImage.saveImage_exe} and returns a tri-state
     * status distinguishing completion, safe ImageIO fallback, and mid-write I/O failure.
     *
     * @param image source image
     * @param output target {@link OutputStream} or {@link File}
     * @param format image format name
     * @return {@link #RESULT_WRITTEN}, {@link #RESULT_FALLBACK}, or {@link #RESULT_IO_FAILURE}
     */
    public static int trySavePngStatus(final BufferedImage image, final Object output, final String format) {
        if (image == null || output == null || format == null || !PNG_FORMAT.equalsIgnoreCase(format)) {
            return RESULT_FALLBACK;
        }
        try {
            if (output instanceof OutputStream out) {
                if (PreparedPngExportHook.tryConsume(out)) {
                    out.flush();
                    return RESULT_WRITTEN;
                }
                if (FastPngEncoder.writeLosslessIfSupported(image, out)) {
                    out.flush();
                    return RESULT_WRITTEN;
                }
                return RESULT_FALLBACK;
            }
            if (output instanceof File file && FastPngEncoder.isLosslessSupported(image)) {
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file), FILE_BUFFER_BYTES)) {
                    if (FastPngEncoder.writeLosslessIfSupported(image, out)) {
                        out.flush();
                        return RESULT_WRITTEN;
                    }
                }
            }
        } catch (final IOException ignored) {
            return RESULT_IO_FAILURE;
        }
        return RESULT_FALLBACK;
    }

    /**
     * Attempts fast lossless PNG writing for {@code UtImage.saveImage_exe}.
     *
     * @param image source image
     * @param output target {@link OutputStream} or {@link File}
     * @param format image format name
     * @return {@code true} if written directly, {@code false} otherwise
     */
    public static boolean trySavePng(final BufferedImage image, final Object output, final String format) {
        return trySavePngStatus(image, output, format) == RESULT_WRITTEN;
    }

    /**
     * Encodes {@code image} directly into PNG bytes when its pixel layout is supported.
     *
     * @param image source image
     * @return encoded PNG bytes, or {@code null} when fallback encoding is required
     * @throws IOException if byte serialization fails
     */
    public static byte[] encodePngIfSupported(final BufferedImage image) throws IOException {
        return FastPngEncoder.encodeLosslessIfSupported(image);
    }

    /**
     * Encodes {@code image} directly into PNG bytes using parallel strip compression when
     * eligible, returning {@code null} when unsupported or interrupted.
     *
     * @param image source image
     * @return encoded PNG bytes, or {@code null} when fallback encoding is required or interrupted
     * @throws IOException if byte serialization fails
     */
    public static byte[] encodePngInterruptibleIfSupported(final BufferedImage image) throws IOException {
        return FastPngEncoder.encodeLosslessInterruptibleIfSupported(image);
    }

    /**
     * Encodes {@code image} directly into PNG bytes on the caller thread without parallel strip
     * fan-out, returning {@code null} when unsupported or interrupted.
     *
     * @param image source image
     * @return encoded PNG bytes, or {@code null} when fallback encoding is required or interrupted
     * @throws IOException if byte serialization fails
     */
    public static byte[] encodePngSequentialIfSupported(final BufferedImage image) throws IOException {
        return FastPngEncoder.encodeLosslessSequentialIfSupported(image);
    }
}
