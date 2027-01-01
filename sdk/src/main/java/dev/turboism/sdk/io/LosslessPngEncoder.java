package dev.turboism.sdk.io;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import javax.imageio.ImageIO;

/**
 * Lossless PNG encoding facade for plugins and runtime callers.
 *
 * <p>Delegates to the runtime's fast lossless PNG encoder provider (discovered via
 * {@link ServiceLoader}) when present, falling back transparently to JDK {@link ImageIO#write}
 * while preserving bit-identical decoded ARGB/RGB pixels.</p>
 */
public final class LosslessPngEncoder {

    private LosslessPngEncoder() {}

    /**
     * Service-provider interface implemented by the Turboism runtime to supply fast lossless PNG
     * encoding to SDK callers without exposing implementation-internal classes.
     */
    public interface Provider {

        /**
         * Encodes a rectangular region of packed {@code 0xAARRGGBB} pixels directly into a PNG
         * byte array.
         *
         * @param argb packed ARGB pixel buffer (must not be mutated)
         * @param offset index of the top-left pixel in {@code argb}
         * @param scanlineStride number of {@code int} elements between consecutive source rows
         * @param width region width in pixels
         * @param height region height in pixels
         * @return complete PNG byte payload, or {@code null} to request JDK fallback
         * @throws IOException if encoding fails or is interrupted
         */
        byte[] encodeArgb(int[] argb, int offset, int scanlineStride, int width, int height) throws IOException;

        /**
         * Writes packed {@code 0xAARRGGBB} pixels as lossless RGBA PNG bytes into {@code output},
         * without closing {@code output}.
         *
         * @param argb packed ARGB pixels in row-major order (must not be mutated)
         * @param width image width in pixels
         * @param height image height in pixels
         * @param output destination stream receiving PNG bytes
         * @return {@code true} if encoded directly, {@code false} if nothing was written and JDK
         *     fallback should be used
         * @throws IOException if encoding or writing fails or is interrupted
         */
        boolean writeArgb(int[] argb, int width, int height, OutputStream output) throws IOException;

        /**
         * Writes packed {@code 0x00RRGGBB} pixels as lossless RGB PNG bytes into {@code output},
         * without closing {@code output}.
         *
         * @param rgb packed RGB pixels in row-major order (must not be mutated)
         * @param width image width in pixels
         * @param height image height in pixels
         * @param output destination stream receiving PNG bytes
         * @return {@code true} if encoded directly, {@code false} if nothing was written and JDK
         *     fallback should be used
         * @throws IOException if encoding or writing fails or is interrupted
         */
        boolean writeRgb(int[] rgb, int width, int height, OutputStream output) throws IOException;
    }

    private static final class ProviderHolder {
        static final Provider PROVIDER = loadProvider();

        private static Provider loadProvider() {
            final ServiceLoader<Provider> loader =
                    ServiceLoader.load(Provider.class, LosslessPngEncoder.class.getClassLoader());
            final Iterator<Provider> iterator = loader.iterator();
            while (iterator.hasNext()) {
                try {
                    final Provider candidate = iterator.next();
                    if (candidate != null) {
                        return candidate;
                    }
                } catch (ServiceConfigurationError ignored) {
                    // Ignore broken optional providers and try the next one or fall back safely.
                }
            }
            return null;
        }
    }

    /**
     * Encodes packed {@code 0xAARRGGBB} pixels directly into a lossless PNG byte array.
     *
     * @param argb packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @return complete PNG byte payload
     * @throws IOException if PNG encoding fails or is interrupted
     */
    public static byte[] encodeArgb(final int[] argb, final int width, final int height) throws IOException {
        return encodeArgb(argb, 0, width, width, height);
    }

    /**
     * Encodes a rectangular region of packed {@code 0xAARRGGBB} pixels directly into a lossless
     * PNG byte array without requiring callers to allocate an intermediate image buffer.
     *
     * @param argb packed ARGB pixel buffer containing the source region
     * @param offset index of the top-left pixel of the region in {@code argb}
     * @param scanlineStride number of {@code int} elements between consecutive source rows
     * @param width region width in pixels
     * @param height region height in pixels
     * @return complete PNG byte payload
     * @throws IOException if PNG encoding fails or is interrupted
     */
    public static byte[] encodeArgb(
            final int[] argb, final int offset, final int scanlineStride, final int width, final int height)
            throws IOException {
        return encodeArgb(argb, offset, scanlineStride, width, height, ProviderHolder.PROVIDER);
    }

    /**
     * Writes packed {@code 0xAARRGGBB} pixels as lossless RGBA PNG bytes into {@code output}.
     * Does not close {@code output}.
     *
     * @param argb packed ARGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param output destination stream receiving PNG bytes
     * @throws IOException if PNG encoding or writing fails or is interrupted
     */
    public static void writeArgb(final int[] argb, final int width, final int height, final OutputStream output)
            throws IOException {
        writeArgb(argb, width, height, output, ProviderHolder.PROVIDER);
    }

    /**
     * Writes packed {@code 0x00RRGGBB} pixels as lossless RGB PNG bytes into {@code output}.
     * Does not close {@code output}.
     *
     * @param rgb packed RGB pixels in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param output destination stream receiving PNG bytes
     * @throws IOException if PNG encoding or writing fails or is interrupted
     */
    public static void writeRgb(final int[] rgb, final int width, final int height, final OutputStream output)
            throws IOException {
        writeRgb(rgb, width, height, output, ProviderHolder.PROVIDER);
    }

    static byte[] encodeArgb(
            final int[] argb,
            final int offset,
            final int scanlineStride,
            final int width,
            final int height,
            final Provider provider)
            throws IOException {
        validateRegion(argb, offset, scanlineStride, width, height);
        if (provider != null) {
            try {
                final byte[] encoded = provider.encodeArgb(argb, offset, scanlineStride, width, height);
                if (encoded != null) {
                    return encoded;
                }
            } catch (Error fatal) {
                throw fatal;
            } catch (InterruptedIOException interrupted) {
                throw interrupted;
            } catch (Exception nonFatal) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("PNG encoding interrupted");
                }
                // Fall back to JDK ImageIO on non-fatal provider failures.
            }
        }
        final BufferedImage raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try {
            raster.setRGB(0, 0, width, height, argb, offset, scanlineStride);
            return writeImageIoToBytes(raster);
        } finally {
            raster.flush();
        }
    }

    static void writeArgb(
            final int[] argb, final int width, final int height, final OutputStream output, final Provider provider)
            throws IOException {
        validateRegion(argb, 0, width, width, height);
        Objects.requireNonNull(output, "output");
        if (tryWriteWithProvider(output, provider, tracked -> provider.writeArgb(argb, width, height, tracked))) {
            return;
        }
        final BufferedImage raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try {
            raster.setRGB(0, 0, width, height, argb, 0, width);
            writeImageIoToStream(raster, output);
        } finally {
            raster.flush();
        }
    }

    static void writeRgb(
            final int[] rgb, final int width, final int height, final OutputStream output, final Provider provider)
            throws IOException {
        validateRegion(rgb, 0, width, width, height);
        Objects.requireNonNull(output, "output");
        if (tryWriteWithProvider(output, provider, tracked -> provider.writeRgb(rgb, width, height, tracked))) {
            return;
        }
        final BufferedImage raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        try {
            raster.setRGB(0, 0, width, height, rgb, 0, width);
            writeImageIoToStream(raster, output);
        } finally {
            raster.flush();
        }
    }

    @FunctionalInterface
    private interface ProviderWriteAction {
        boolean write(OutputStream tracked) throws IOException;
    }

    private static boolean tryWriteWithProvider(
            final OutputStream output, final Provider provider, final ProviderWriteAction action) throws IOException {
        if (provider == null) {
            return false;
        }
        final TrackingOutputStream tracked = new TrackingOutputStream(output);
        try {
            if (action.write(tracked)) {
                return true;
            }
            if (tracked.bytesWritten() > 0L) {
                throw new IOException("PNG encoder provider returned false after partial write");
            }
            return false;
        } catch (Error fatal) {
            throw fatal;
        } catch (InterruptedIOException interrupted) {
            throw interrupted;
        } catch (Exception nonFatal) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("PNG encoding interrupted");
            }
            if (tracked.bytesWritten() > 0L) {
                if (nonFatal instanceof IOException io) {
                    throw io;
                }
                throw new IOException("PNG encoder provider failed after partial write", nonFatal);
            }
            return false;
        }
    }

    private static void validateRegion(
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

    private static byte[] writeImageIoToBytes(final BufferedImage image) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeImageIoToStream(image, out);
        return out.toByteArray();
    }

    private static void writeImageIoToStream(final BufferedImage image, final OutputStream output) throws IOException {
        if (!ImageIO.write(image, "png", output)) {
            throw new IOException("PNG writer is unavailable");
        }
    }

    private static final class TrackingOutputStream extends FilterOutputStream {
        private long written;

        private TrackingOutputStream(final OutputStream delegate) {
            super(delegate);
        }

        private long bytesWritten() {
            return written;
        }

        @Override
        public void write(final int b) throws IOException {
            out.write(b);
            written++;
        }

        @Override
        public void write(final byte[] b, final int off, final int len) throws IOException {
            out.write(b, off, len);
            if (len > 0) {
                written += len;
            }
        }

        @Override
        public void close() {
            // Do not close caller-owned OutputStream.
        }
    }
}
