package dev.turboism.sdk.cubism.preview;

import dev.turboism.sdk.CubismEditor;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * One raw uncompressed preview frame: pixel dimensions, channel layout, and compact row-major
 * top-to-bottom pixel bytes.
 *
 * <p>Unlike {@link PreviewFrame}, this record avoids per-frame PNG compression and decompression on
 * high-frequency capture paths (such as 15–30 FPS preview recording) while still copying bytes on
 * construction and access so plugins never retain a live host OpenGL buffer.</p>
 *
 * @param width the frame width in pixels, at least 1
 * @param height the frame height in pixels, at least 1
 * @param format the pixel channel layout, never {@code null}
 * @param pixels the compact row-major pixel bytes ({@code width * height * format.bytesPerPixel()})
 */
@CubismEditor
public record PreviewRawFrame(int width, int height, PixelFormat format, byte[] pixels) {

    /**
     * Upper bound on one uncompressed raw frame (64 MiB, sufficient for 4096×4096 RGBA). Prevents
     * malformed dimensions from triggering unbounded heap allocations.
     */
    public static final int MAX_PIXEL_BYTES = 64 * 1024 * 1024;

    /**
     * Channel layout of the compact pixel bytes in a {@link PreviewRawFrame}.
     */
    @CubismEditor
    public enum PixelFormat {
        /** Three 8-bit channels per pixel in red, green, blue order. */
        RGB(3),
        /** Four 8-bit channels per pixel in red, green, blue, alpha order. */
        RGBA(4);

        private final int bytesPerPixel;

        PixelFormat(final int bytesPerPixel) {
            this.bytesPerPixel = bytesPerPixel;
        }

        /**
         * Returns the number of bytes occupied by one pixel in this format.
         *
         * @return the byte count per pixel (3 for {@link #RGB}, 4 for {@link #RGBA})
         */
        public int bytesPerPixel() {
            return bytesPerPixel;
        }
    }

    /**
     * Creates a new {@code PreviewRawFrame} instance.
     *
     * @param width the frame width in pixels, at least 1
     * @param height the frame height in pixels, at least 1
     * @param format the pixel channel layout, never {@code null}
     * @param pixels the compact row-major pixel bytes, never {@code null}
     */
    public PreviewRawFrame {
        format = Objects.requireNonNull(format, "format");
        pixels = Objects.requireNonNull(pixels, "pixels").clone();
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("width and height must be positive");
        }
        final long expectedBytes = (long) width * (long) height * format.bytesPerPixel();
        if (expectedBytes > MAX_PIXEL_BYTES) {
            throw new IllegalArgumentException(
                    "raw frame size " + expectedBytes + " exceeds maximum " + MAX_PIXEL_BYTES + " bytes");
        }
        if (pixels.length != expectedBytes) {
            throw new IllegalArgumentException(
                    "pixels length " + pixels.length + " does not match expected " + expectedBytes + " bytes");
        }
    }

    /**
     * Returns a defensive copy of the compact row-major pixel bytes.
     *
     * @return the pixel byte array
     */
    @Override
    public byte[] pixels() {
        return pixels.clone();
    }

    /**
     * Decodes a PNG {@link PreviewFrame} into a {@link PreviewRawFrame} for fallback
     * implementations of {@link PreviewFrameSource#captureRaw()}.
     *
     * @param frame the encoded PNG frame, never {@code null}
     * @return the decoded raw frame
     */
    static PreviewRawFrame fromPng(final PreviewFrame frame) {
        Objects.requireNonNull(frame, "frame");
        final BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(frame.png()));
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to decode preview PNG frame", failure);
        }
        if (image == null) {
            throw new IllegalStateException("preview frame is not a readable PNG");
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        final boolean hasAlpha = image.getColorModel().hasAlpha();
        final PixelFormat format = hasAlpha ? PixelFormat.RGBA : PixelFormat.RGB;
        final long expectedBytes = (long) width * (long) height * format.bytesPerPixel();
        if (expectedBytes > MAX_PIXEL_BYTES) {
            throw new IllegalArgumentException(
                    "raw frame size " + expectedBytes + " exceeds maximum " + MAX_PIXEL_BYTES + " bytes");
        }
        final byte[] out = new byte[(int) expectedBytes];
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (image.getType() == BufferedImage.TYPE_3BYTE_BGR && buffer instanceof DataBufferByte byteBuf) {
            final byte[] src = byteBuf.getData();
            for (int i = 0; i < out.length; i += 3) {
                out[i] = src[i + 2];
                out[i + 1] = src[i + 1];
                out[i + 2] = src[i];
            }
        } else if (image.getType() == BufferedImage.TYPE_4BYTE_ABGR && buffer instanceof DataBufferByte byteBuf) {
            final byte[] src = byteBuf.getData();
            for (int i = 0; i < out.length; i += 4) {
                out[i] = src[i + 3];
                out[i + 1] = src[i + 2];
                out[i + 2] = src[i + 1];
                out[i + 3] = src[i];
            }
        } else if (image.getType() == BufferedImage.TYPE_INT_RGB && buffer instanceof DataBufferInt intBuf) {
            final int[] src = intBuf.getData();
            int dst = 0;
            for (int argb : src) {
                out[dst++] = (byte) ((argb >>> 16) & 0xFF);
                out[dst++] = (byte) ((argb >>> 8) & 0xFF);
                out[dst++] = (byte) (argb & 0xFF);
            }
        } else if (image.getType() == BufferedImage.TYPE_INT_ARGB && buffer instanceof DataBufferInt intBuf) {
            final int[] src = intBuf.getData();
            int dst = 0;
            for (int argb : src) {
                out[dst++] = (byte) ((argb >>> 16) & 0xFF);
                out[dst++] = (byte) ((argb >>> 8) & 0xFF);
                out[dst++] = (byte) (argb & 0xFF);
                out[dst++] = (byte) ((argb >>> 24) & 0xFF);
            }
        } else {
            final int[] argb = image.getRGB(0, 0, width, height, null, 0, width);
            int dst = 0;
            if (hasAlpha) {
                for (int pixel : argb) {
                    out[dst++] = (byte) ((pixel >>> 16) & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 8) & 0xFF);
                    out[dst++] = (byte) (pixel & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 24) & 0xFF);
                }
            } else {
                for (int pixel : argb) {
                    out[dst++] = (byte) ((pixel >>> 16) & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 8) & 0xFF);
                    out[dst++] = (byte) (pixel & 0xFF);
                }
            }
        }
        return new PreviewRawFrame(width, height, format, out);
    }
}
