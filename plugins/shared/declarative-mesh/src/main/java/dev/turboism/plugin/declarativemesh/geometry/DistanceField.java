package dev.turboism.plugin.declarativemesh.geometry;

import java.util.Objects;

/**
 * Computes exact 2D Euclidean distance fields via Felzenszwalb-Huttenlocher parabola envelopes.
 *
 * <p>Provides linear-time signed distances for anti-clipping margin expansion, interior inset rings,
 * and medial-axis extraction.
 */
public final class DistanceField {

    private static final double INFINITY_PADDING = 1.0;
    private static final double PARABOLA_DENOMINATOR_SCALE = 2.0;
    private static final double SENTINEL_MULTIPLIER = 4.0;
    private static final double HALF = 0.5;

    private DistanceField() {}

    /**
     * Computes exact Euclidean distance in pixels from every cell to the nearest {@code true} cell.
     *
     * @param mask row-major occupancy mask
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @return distances in pixels; {@code 0.0} on {@code true} cells
     */
    public static double[] distanceToTrue(final boolean[] mask, final int width, final int height) {
        Objects.requireNonNull(mask, "mask");
        if (width < 1 || height < 1 || mask.length < width * height) {
            throw new IllegalArgumentException("Mask dimensions do not match array length");
        }
        final int cells = width * height;
        final double unset =
                SENTINEL_MULTIPLIER * ((double) width * width + (double) height * height + INFINITY_PADDING);
        final double[] squared = new double[cells];
        boolean anyTrue = false;
        for (int i = 0; i < cells; i++) {
            if (mask[i]) {
                squared[i] = 0.0;
                anyTrue = true;
            } else {
                squared[i] = unset;
            }
        }
        if (!anyTrue) {
            final double fallback = Math.hypot(width, height);
            for (int i = 0; i < cells; i++) {
                squared[i] = fallback;
            }
            return squared;
        }
        final int longest = Math.max(width, height);
        final double[] line = new double[longest];
        final double[] transformed = new double[longest];
        final int[] envelopeIndex = new int[longest + 1];
        final double[] envelopeLimit = new double[longest + 2];

        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                line[y] = squared[y * width + x];
            }
            transform1D(line, height, transformed, envelopeIndex, envelopeLimit);
            for (int y = 0; y < height; y++) {
                squared[y * width + x] = transformed[y];
            }
        }
        for (int y = 0; y < height; y++) {
            final int rowStart = y * width;
            System.arraycopy(squared, rowStart, line, 0, width);
            transform1D(line, width, transformed, envelopeIndex, envelopeLimit);
            for (int x = 0; x < width; x++) {
                squared[rowStart + x] = Math.sqrt(Math.max(0.0, transformed[x]));
            }
        }
        return squared;
    }

    /**
     * Computes exact Euclidean distance in pixels from every cell to the nearest {@code false} cell.
     *
     * <p>Treats cells outside the raster border as {@code false} so masks touching an image edge
     * still measure finite interior depth.
     *
     * @param mask row-major occupancy mask
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @return interior distances in pixels; {@code 0.0} on {@code false} cells
     */
    public static double[] distanceToFalse(final boolean[] mask, final int width, final int height) {
        Objects.requireNonNull(mask, "mask");
        if (width < 1 || height < 1 || mask.length < width * height) {
            throw new IllegalArgumentException("Mask dimensions do not match array length");
        }
        final int paddedW = width + 2;
        final int paddedH = height + 2;
        final boolean[] inverted = new boolean[paddedW * paddedH];
        for (int y = 0; y < paddedH; y++) {
            for (int x = 0; x < paddedW; x++) {
                if (x == 0 || y == 0 || x == paddedW - 1 || y == paddedH - 1) {
                    inverted[y * paddedW + x] = true;
                } else {
                    inverted[y * paddedW + x] = !mask[(y - 1) * width + (x - 1)];
                }
            }
        }
        final double[] paddedDist = distanceToTrue(inverted, paddedW, paddedH);
        final double[] out = new double[width * height];
        for (int y = 0; y < height; y++) {
            System.arraycopy(paddedDist, (y + 1) * paddedW + 1, out, y * width, width);
        }
        return out;
    }

    /**
     * Computes the signed distance field where interior cells are negative and exterior cells are
     * positive.
     *
     * @param mask row-major occupancy mask
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @return signed distance in pixels ({@code <= 0} inside mask, {@code > 0} outside mask)
     */
    public static double[] signedDistance(final boolean[] mask, final int width, final int height) {
        final double[] outside = distanceToTrue(mask, width, height);
        final double[] inside = distanceToFalse(mask, width, height);
        final double[] sdf = new double[width * height];
        for (int i = 0; i < sdf.length; i++) {
            sdf[i] = mask[i] ? -(inside[i] - HALF) : (outside[i] - HALF);
        }
        return sdf;
    }

    /**
     * Dilates {@code mask} outward by {@code radiusPx} using exact Euclidean distance.
     *
     * @param mask row-major occupancy mask
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @param radiusPx non-negative dilation radius in pixels
     * @return dilated occupancy mask
     */
    public static boolean[] dilate(final boolean[] mask, final int width, final int height, final double radiusPx) {
        if (radiusPx <= 0.0) {
            return mask.clone();
        }
        final double[] dist = distanceToTrue(mask, width, height);
        final boolean[] dilated = new boolean[width * height];
        for (int i = 0; i < dilated.length; i++) {
            dilated[i] = dist[i] <= radiusPx;
        }
        return dilated;
    }

    /**
     * Samples a scalar raster field bilinearly at continuous pixel-corner coordinates {@code (x, y)}.
     *
     * <p>Pixel {@code (ix, iy)} has its center at {@code (ix + 0.5, iy + 0.5)}. Coordinates outside
     * the raster clamp to the border value plus exterior Euclidean offset.
     *
     * @param field row-major scalar raster
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @param x continuous horizontal pixel coordinate
     * @param y continuous vertical pixel coordinate
     * @return bilinearly interpolated value
     */
    public static double sampleBilinear(
            final double[] field, final int width, final int height, final double x, final double y) {
        final double cx = x - HALF;
        final double cy = y - HALF;
        final double clampedX = Math.max(0.0, Math.min(width - 1.0, cx));
        final double clampedY = Math.max(0.0, Math.min(height - 1.0, cy));
        final int x0 = (int) Math.floor(clampedX);
        final int y0 = (int) Math.floor(clampedY);
        final int x1 = Math.min(width - 1, x0 + 1);
        final int y1 = Math.min(height - 1, y0 + 1);
        final double fx = clampedX - x0;
        final double fy = clampedY - y0;
        final double v00 = field[y0 * width + x0];
        final double v10 = field[y0 * width + x1];
        final double v01 = field[y1 * width + x0];
        final double v11 = field[y1 * width + x1];
        final double top = v00 + (v10 - v00) * fx;
        final double bottom = v01 + (v11 - v01) * fx;
        final double sampled = top + (bottom - top) * fy;
        final double dx = cx - clampedX;
        final double dy = cy - clampedY;
        if (dx == 0.0 && dy == 0.0) {
            return sampled;
        }
        return sampled + Math.hypot(dx, dy);
    }

    private static void transform1D(
            final double[] values,
            final int count,
            final double[] out,
            final int[] envelopeIndex,
            final double[] envelopeLimit) {
        int top = 0;
        envelopeIndex[0] = 0;
        envelopeLimit[0] = Double.NEGATIVE_INFINITY;
        envelopeLimit[1] = Double.POSITIVE_INFINITY;
        for (int q = 1; q < count; q++) {
            double crossing = intersection(values, q, envelopeIndex[top]);
            while (crossing <= envelopeLimit[top]) {
                top--;
                crossing = intersection(values, q, envelopeIndex[top]);
            }
            top++;
            envelopeIndex[top] = q;
            envelopeLimit[top] = crossing;
            envelopeLimit[top + 1] = Double.POSITIVE_INFINITY;
        }
        int cursor = 0;
        for (int q = 0; q < count; q++) {
            while (envelopeLimit[cursor + 1] < q) {
                cursor++;
            }
            final int source = envelopeIndex[cursor];
            final double offset = q - source;
            out[q] = offset * offset + values[source];
        }
    }

    private static double intersection(final double[] values, final int q, final int source) {
        final double numerator = (values[q] + (double) q * q) - (values[source] + (double) source * source);
        final double denominator = PARABOLA_DENOMINATOR_SCALE * (q - source);
        return numerator / denominator;
    }
}
