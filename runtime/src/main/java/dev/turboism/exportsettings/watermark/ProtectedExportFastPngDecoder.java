package dev.turboism.exportsettings.watermark;

import java.awt.image.BufferedImage;
import java.util.Objects;

/**
 * Injectable fast PNG byte-array decoder hook for the headless {@code watermark} layer.
 *
 * <p>Keeps {@code dev.turboism.exportsettings.watermark} decoupled from
 * {@code dev.turboism.adapter.cubism.optimization.modelopen.FastPngDecoder} while allowing the
 * composition root (and tests) to inject the zero-copy fast PNG path with automatic fallback to
 * {@link javax.imageio.ImageIO} when absent or returning {@code null}.</p>
 */
public final class ProtectedExportFastPngDecoder {

    /** Functional contract matching fast PNG decoding into a {@code TYPE_INT_ARGB} image. */
    @FunctionalInterface
    public interface Decoder {
        /**
         * Attempts to decode {@code pngBytes} into a {@code TYPE_INT_ARGB} {@link BufferedImage}.
         *
         * @param pngBytes raw PNG bytes
         * @return decoded image backed by {@link java.awt.image.DataBufferInt}, or {@code null} to
         *     fall back to {@link javax.imageio.ImageIO}
         */
        BufferedImage tryDecodeToIntArgb(byte[] pngBytes);
    }

    private static final Decoder NO_OP = bytes -> null;
    private static volatile Decoder activeDecoder = NO_OP;

    private ProtectedExportFastPngDecoder() {}

    /**
     * Installs the process-wide fast PNG decoder callback used by texture pages and watermark
     * extraction when no explicit decoder is passed.
     *
     * @param decoder fast decoder callback, or {@code null} to reset to ImageIO fallback
     */
    public static void install(final Decoder decoder) {
        activeDecoder = decoder == null ? NO_OP : decoder;
    }

    /**
     * Returns the currently installed fast PNG decoder callback.
     *
     * @return non-null decoder callback
     */
    public static Decoder current() {
        return activeDecoder;
    }

    /**
     * Attempts to decode {@code rawBytes} using the currently installed fast PNG decoder.
     *
     * @param rawBytes raw PNG bytes
     * @return decoded {@code TYPE_INT_ARGB} image, or {@code null} if unsupported or uninstalled
     */
    public static BufferedImage tryDecodeToIntArgb(final byte[] rawBytes) {
        Objects.requireNonNull(rawBytes, "rawBytes");
        return activeDecoder.tryDecodeToIntArgb(rawBytes);
    }
}
