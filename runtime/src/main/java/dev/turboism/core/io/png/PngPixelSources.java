package dev.turboism.core.io.png;

import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.util.Objects;

/**
 * Packed raster inspection and PNG {@code SUB}-filter scanline encoders for {@link FastPngEncoder}.
 */
final class PngPixelSources {

    static final byte SCANLINE_FILTER_SUB = 1;
    static final int RGB_BYTES_PER_PIXEL = 3;
    static final int BYTES_PER_PIXEL = 4;
    static final int RGB_RED_MASK = 0x00FF0000;
    static final int RGB_GREEN_MASK = 0x0000FF00;
    static final int RGB_BLUE_MASK = 0x000000FF;
    static final int ARGB_ALPHA_MASK = 0xFF000000;
    static final int BYTE_MASK = 0xFF;
    static final int SHIFT_ALPHA = 24;
    static final int SHIFT_RED = 16;
    static final int SHIFT_GREEN = 8;

    private PngPixelSources() {}

    static int scanlineBytes(final int width, final int bytesPerPixel) {
        return 1 + width * bytesPerPixel;
    }

    static void validateArgbRegion(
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

    static int[] extractIntArgbData(final BufferedImage image) {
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

    static boolean hasZeroOriginUntranslatedRaster(final Raster raster, final int width, final int height) {
        return raster != null
                && raster.getMinX() == 0
                && raster.getMinY() == 0
                && raster.getSampleModelTranslateX() == 0
                && raster.getSampleModelTranslateY() == 0
                && raster.getWidth() == width
                && raster.getHeight() == height;
    }

    static int[] extractPackedIntData(final BufferedImage image) {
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

    static int[] extractIntRgbData(final BufferedImage image) {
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

    static byte[] extractByteAbgrData(final BufferedImage image) {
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

    static byte[] extractByteBgrData(final BufferedImage image) {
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

    static void fillSubFilteredRow(final int[] pixels, final int rowOffset, final int width, final byte[] row) {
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

    static void fillAbgrSubFilteredRow(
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

    static void fillIntRgbSubFilteredRow(final int[] pixels, final int rowOffset, final int width, final byte[] row) {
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

    static void fillByteBgrSubFilteredRow(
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
}
