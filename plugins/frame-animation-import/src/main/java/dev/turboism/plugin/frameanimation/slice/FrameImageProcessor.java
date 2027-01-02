package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * Preprocesses frame images to conform to the SDK's image budget and format requirements.
 */
public final class FrameImageProcessor {

    /** Maximum allowed pixel count (width * height) per AuthorizedImageContent decoded RGBA budget. */
    public static final long MAX_PIXEL_COUNT = AuthorizedImageContent.MAX_RGBA_BYTES / 4L; // 1,048,576 pixels

    private FrameImageProcessor() {}

    /**
     * Ensures the image fits within the SDK RGBA budget by downscaling proportionately if necessary.
     *
     * @param source the input image
     * @return the original image if within budget, or a high-quality downscaled copy
     */
    public static BufferedImage fitWithinBudget(final BufferedImage source) {
        Objects.requireNonNull(source, "source");
        final int w = source.getWidth();
        final int h = source.getHeight();
        final long pixels = (long) w * h;

        if (pixels <= MAX_PIXEL_COUNT) {
            // Already within budget, ensure TYPE_INT_ARGB
            if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
                return source;
            }
            final BufferedImage argb = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2 = argb.createGraphics();
            try {
                g2.drawImage(source, 0, 0, null);
            } finally {
                g2.dispose();
            }
            return argb;
        }

        // Needs proportionate downscale
        final double scale = Math.sqrt((double) MAX_PIXEL_COUNT / pixels) * 0.999;
        final int targetW = Math.max(1, (int) Math.floor(w * scale));
        final int targetH = Math.max(1, (int) Math.floor(h * scale));

        final BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = scaled.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.drawImage(source, 0, 0, targetW, targetH, null);
        } finally {
            g2.dispose();
        }

        return scaled;
    }

    /**
     * Encodes a BufferedImage to a lossless PNG byte array via {@link LosslessPngEncoder}.
     *
     * @param image the image
     * @return the png bytes representation
     */
    public static byte[] toPngBytes(final BufferedImage image) {
        Objects.requireNonNull(image, "image");
        final int width = image.getWidth();
        final int height = image.getHeight();
        int[] argb = extractDirectArgb(image, width, height);
        if (argb == null) {
            argb = new int[width * height];
            image.getRGB(0, 0, width, height, argb, 0, width);
        }
        try {
            return LosslessPngEncoder.encodeArgb(argb, width, height);
        } catch (InterruptedIOException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (IOException e) {
            throw new IllegalStateException("failed to encode image to PNG", e);
        }
    }

    private static int[] extractDirectArgb(final BufferedImage image, final int width, final int height) {
        if (image.getType() != BufferedImage.TYPE_INT_ARGB) {
            return null;
        }
        final var raster = image.getRaster();
        if (raster.getMinX() != 0
                || raster.getMinY() != 0
                || raster.getSampleModelTranslateX() != 0
                || raster.getSampleModelTranslateY() != 0) {
            return null;
        }
        if (!(raster.getSampleModel() instanceof SinglePixelPackedSampleModel sampleModel)
                || sampleModel.getScanlineStride() != width) {
            return null;
        }
        final DataBuffer buffer = raster.getDataBuffer();
        if (!(buffer instanceof DataBufferInt intBuffer) || intBuffer.getOffset() != 0) {
            return null;
        }
        final int[] data = intBuffer.getData();
        if ((long) width * height > data.length) {
            return null;
        }
        return data;
    }

    /**
     * Converts a BufferedImage into an {@link AuthorizedImageContent} grant, automatically
     * scaling down if it exceeds the RGBA budget.
     *
     * @param image input image
     * @param description origin description for diagnostics
     * @return an authorized image grant ready to be registered on the model
     */
    public static AuthorizedImageContent toAuthorizedImage(final BufferedImage image, final String description) {
        final BufferedImage fitted = fitWithinBudget(image);
        final byte[] bytes = toPngBytes(fitted);
        return AuthorizedImageContent.ofDimensions(bytes, description, fitted.getWidth(), fitted.getHeight());
    }
}
