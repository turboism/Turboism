package dev.turboism.plugin.physicsgifrecorder.encoder;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Shared frame decoding, resampling and background-compositing utilities for on-demand export.
 */
public final class FrameImageProcessor {

    private FrameImageProcessor() {}

    /**
     * Reads and decodes a staged PNG frame from disk.
     *
     * @param path staged PNG file path
     * @return decoded frame image
     * @throws IOException when the file cannot be read or decoded
     */
    public static BufferedImage readPng(final Path path) throws IOException {
        final BufferedImage image = ImageIO.read(path.toFile());
        if (image == null) {
            throw new IOException("Staged PNG frame could not be decoded: " + path.getFileName());
        }
        return image;
    }

    /**
     * Prepares one frame for export at the requested dimensions and background policy.
     *
     * <p>When {@code transparentBackground} is {@code true} and the source already matches
     * {@code targetWidth x targetHeight}, the original {@link BufferedImage} is returned untouched
     * so lossless RGBA pixels are preserved bit-for-bit.</p>
     *
     * @param source decoded source frame, never {@code null}
     * @param targetWidth requested output width in pixels, at least 1
     * @param targetHeight requested output height in pixels, at least 1
     * @param transparentBackground {@code true} to preserve alpha, {@code false} to flatten onto
     *     {@code backgroundColor}
     * @param backgroundColor matte color used when {@code transparentBackground} is {@code false};
     *     defaults to {@link Color#WHITE} when {@code null}
     * @return prepared frame image
     */
    public static BufferedImage prepare(
            final BufferedImage source,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor) {
        Objects.requireNonNull(source, "source");
        if (targetWidth <= 0 || targetHeight <= 0) {
            throw new IllegalArgumentException("target dimensions must be positive");
        }
        final boolean sameSize = source.getWidth() == targetWidth && source.getHeight() == targetHeight;
        if (transparentBackground && sameSize) {
            return source;
        }
        final int imageType = transparentBackground ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        final BufferedImage output = new BufferedImage(targetWidth, targetHeight, imageType);
        final Graphics2D graphics = output.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(
                    RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
            if (transparentBackground) {
                graphics.setComposite(AlphaComposite.Src);
            } else {
                graphics.setComposite(AlphaComposite.SrcOver);
                graphics.setColor(backgroundColor != null ? backgroundColor : Color.WHITE);
                graphics.fillRect(0, 0, targetWidth, targetHeight);
            }
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return output;
    }

    /**
     * Checks whether {@code image} contains at least one pixel with {@code alpha < 255}.
     *
     * <p>Used for non-blocking diagnostics when the operator requested a transparent background but
     * the host framebuffer produced an opaque image.</p>
     *
     * @param image decoded frame, never {@code null}
     * @return {@code true} when any pixel has {@code alpha < 255}
     */
    public static boolean hasTransparentPixels(final BufferedImage image) {
        Objects.requireNonNull(image, "image");
        if (!image.getColorModel().hasAlpha()) {
            return false;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                if ((row[x] >>> 24) < 0xFF) {
                    return true;
                }
            }
        }
        return false;
    }
}
