package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Owned, unscaled official export texture. Pixels are ARGB with a top-left origin.
 *
 * @param width the width
 * @param height the height
 * @param argb the argb
 */
@CubismEditor
public record CubismExportTexture(int width, int height, int[] argb) {
    /** Constant for max dimension. */
    public static final int MAX_DIMENSION = 8192;
    /** Constant for max pixels. */
    public static final int MAX_PIXELS = 16_777_216;

    /**
     * Service-provider interface for read-only PNG encoding of export textures without cloning or
     * exposing the backing pixel array to callers.
     */
    public interface PngEncoder {
        /**
         * Encodes packed {@code 0xAARRGGBB} pixels directly into a PNG byte array.
         *
         * @param argb packed ARGB pixels in row-major order (must not be mutated)
         * @param width image width in pixels
         * @param height image height in pixels
         * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
         * @return complete PNG byte payload
         * @throws IOException if encoding fails or is interrupted
         */
        byte[] encodeArgbToBytes(int[] argb, int width, int height, boolean allowParallelStrips) throws IOException;

        /**
         * Encodes packed {@code 0xAARRGGBB} pixels directly as PNG bytes into {@code output}.
         *
         * @param argb packed ARGB pixels in row-major order (must not be mutated)
         * @param width image width in pixels
         * @param height image height in pixels
         * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible
         * @param output destination stream receiving PNG bytes
         * @throws IOException if encoding or writing fails or is interrupted
         */
        void encodeArgbToStream(int[] argb, int width, int height, boolean allowParallelStrips, OutputStream output)
                throws IOException;
    }

    private static final class PngEncoderHolder {
        static final PngEncoder PROVIDER = loadProvider();

        private static PngEncoder loadProvider() {
            final ServiceLoader<PngEncoder> loader =
                    ServiceLoader.load(PngEncoder.class, CubismExportTexture.class.getClassLoader());
            final Iterator<PngEncoder> iterator = loader.iterator();
            while (iterator.hasNext()) {
                try {
                    final PngEncoder candidate = iterator.next();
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
     * Creates a new {@code CubismExportTexture} instance.
     *
     * @param width the width
     * @param height the height
     * @param argb the argb
     */
    public CubismExportTexture {
        if (width < 1
                || height < 1
                || width > MAX_DIMENSION
                || height > MAX_DIMENSION
                || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("Export texture dimensions exceed the pixel budget.");
        }
        Objects.requireNonNull(argb, "argb");
        if (argb.length != width * height) {
            throw new IllegalArgumentException("Export pixel count differs from its dimensions.");
        }
        argb = argb.clone();
    }

    /**
     * Returns a defensive copy of the ARGB pixel array.
     *
     * @return the ARGB pixel array
     */
    @Override
    public int[] argb() {
        return argb.clone();
    }

    /**
     * Encodes this texture's ARGB pixels directly as a PNG byte array without exposing or cloning
     * the backing pixel array.
     *
     * @return complete PNG byte payload
     * @throws IOException if PNG encoding fails or is interrupted
     */
    public byte[] encodePng() throws IOException {
        return encodePng(true);
    }

    /**
     * Encodes this texture's ARGB pixels directly as a PNG byte array without exposing or cloning
     * the backing pixel array.
     *
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible,
     *     {@code false} when the caller already parallelizes across multiple texture pages
     * @return complete PNG byte payload
     * @throws IOException if PNG encoding fails or is interrupted
     */
    public byte[] encodePng(final boolean allowParallelStrips) throws IOException {
        return encodePng(allowParallelStrips, PngEncoderHolder.PROVIDER);
    }

    /**
     * Encodes this texture's ARGB pixels directly as PNG bytes to {@code output} without exposing
     * or cloning the backing pixel array. Does not close {@code output}.
     *
     * @param output destination stream receiving PNG bytes
     * @throws IOException if PNG encoding or writing fails or is interrupted
     */
    public void writePng(final OutputStream output) throws IOException {
        writePng(output, true);
    }

    /**
     * Encodes this texture's ARGB pixels directly as PNG bytes to {@code output} without exposing
     * or cloning the backing pixel array. Does not close {@code output}.
     *
     * @param output destination stream receiving PNG bytes
     * @param allowParallelStrips {@code true} to allow parallel strip compression when eligible,
     *     {@code false} when the caller already parallelizes across multiple texture pages
     * @throws IOException if PNG encoding or writing fails or is interrupted
     */
    public void writePng(final OutputStream output, final boolean allowParallelStrips) throws IOException {
        writePng(output, allowParallelStrips, PngEncoderHolder.PROVIDER);
    }

    byte[] encodePng(final boolean allowParallelStrips, final PngEncoder provider) throws IOException {
        if (provider != null) {
            try {
                final byte[] encoded = provider.encodeArgbToBytes(argb, width, height, allowParallelStrips);
                if (encoded != null) {
                    return encoded;
                }
            } catch (Error fatal) {
                throw fatal;
            } catch (InterruptedIOException interrupted) {
                throw interrupted;
            } catch (Exception nonFatal) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("PNG texture encoding interrupted");
                }
                // Fall back to the built-in JDK PNG encoder on non-fatal provider failures.
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeJdkFallbackPng(out);
        return out.toByteArray();
    }

    void writePng(final OutputStream output, final boolean allowParallelStrips, final PngEncoder provider)
            throws IOException {
        Objects.requireNonNull(output, "output");
        if (provider != null) {
            final TrackingOutputStream tracked = new TrackingOutputStream(output);
            try {
                provider.encodeArgbToStream(argb, width, height, allowParallelStrips, tracked);
                return;
            } catch (Error fatal) {
                throw fatal;
            } catch (InterruptedIOException interrupted) {
                throw interrupted;
            } catch (IOException io) {
                if (tracked.failed() || tracked.bytesWritten() > 0L) {
                    throw io;
                }
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("PNG texture encoding interrupted");
                }
                // Fall back to the built-in JDK PNG encoder when nothing was written to output.
            } catch (Exception nonFatal) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("PNG texture encoding interrupted");
                }
                if (tracked.bytesWritten() > 0L) {
                    throw new IOException("PNG texture encoding failed after partial write", nonFatal);
                }
                // Fall back to the built-in JDK PNG encoder on non-fatal provider failures.
            }
        }
        writeJdkFallbackPng(output);
    }

    private void writeJdkFallbackPng(final OutputStream output) throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (buffer instanceof DataBufferInt dataBuffer
                && dataBuffer.getNumBanks() == 1
                && dataBuffer.getOffset() == 0
                && dataBuffer.getData().length >= argb.length) {
            System.arraycopy(argb, 0, dataBuffer.getData(), 0, argb.length);
        } else {
            image.setRGB(0, 0, width, height, argb, 0, width);
        }
        final Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("png");
        if (!writers.hasNext()) {
            image.flush();
            throw new IOException("PNG encoder unavailable");
        }
        final ImageWriter writer = writers.next();
        final TrackingOutputStream tracked = new TrackingOutputStream(output);
        try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(tracked)) {
            writer.setOutput(stream);
            writer.write(image);
            stream.flush();
        } catch (IOException io) {
            if (tracked.failure() != null) {
                throw tracked.failure();
            }
            throw io;
        } finally {
            writer.dispose();
            image.flush();
        }
    }

    private static final class TrackingOutputStream extends FilterOutputStream {
        private long bytesWritten;
        private IOException failure;

        TrackingOutputStream(final OutputStream out) {
            super(out);
        }

        long bytesWritten() {
            return bytesWritten;
        }

        boolean failed() {
            return failure != null;
        }

        IOException failure() {
            return failure;
        }

        @Override
        public void write(final int b) throws IOException {
            try {
                out.write(b);
                bytesWritten++;
            } catch (IOException io) {
                if (failure == null) {
                    failure = io;
                }
                throw io;
            }
        }

        @Override
        public void write(final byte[] b, final int off, final int len) throws IOException {
            try {
                out.write(b, off, len);
                bytesWritten += len;
            } catch (IOException io) {
                if (failure == null) {
                    failure = io;
                }
                throw io;
            }
        }

        @Override
        public void flush() throws IOException {
            try {
                out.flush();
            } catch (IOException io) {
                if (failure == null) {
                    failure = io;
                }
                throw io;
            }
        }

        @Override
        public void close() throws IOException {
            // Never close the caller-owned destination stream.
            flush();
        }
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof CubismExportTexture texture
                && width == texture.width
                && height == texture.height
                && Arrays.equals(argb, texture.argb);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * width + height) + Arrays.hashCode(argb);
    }

    @Override
    public String toString() {
        return "CubismExportTexture[" + width + "x" + height + "]";
    }
}
