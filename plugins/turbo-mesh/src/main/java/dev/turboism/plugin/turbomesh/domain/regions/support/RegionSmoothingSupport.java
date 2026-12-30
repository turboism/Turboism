package dev.turboism.plugin.turbomesh.domain.regions.support;

/**
 * Gaussian plane smoothing, counting-sort bucketing, and diagonal ridge tap helpers
 * for texture region segmentation.
 */
public final class RegionSmoothingSupport {

    private static final int CHANNELS = 3;

    private RegionSmoothingSupport() {}

    /**
     * Separably smooths interleaved 3-channel RGB data with a truncated Gaussian kernel.
     *
     * @param rgb interleaved RGB buffer
     * @param width image width
     * @param height image height
     * @param sigma Gaussian standard deviation
     * @param truncate truncation width in standard deviations
     * @return three smoothed channel planes
     */
    public static float[][] smoothedPlanes(
            final float[] rgb, final int width, final int height, final double sigma, final double truncate) {
        final int radius = (int) (truncate * sigma + 0.5);
        final double[] kernel = new double[2 * radius + 1];
        double total = 0.0;
        for (int i = -radius; i <= radius; i++) {
            final double value = Math.exp(-(i * i) / (2.0 * sigma * sigma));
            kernel[i + radius] = value;
            total += value;
        }
        for (int i = 0; i < kernel.length; i++) {
            kernel[i] /= total;
        }
        final float[][] planes = new float[CHANNELS][width * height];
        final float[] line = new float[Math.max(width, height)];
        for (int channel = 0; channel < CHANNELS; channel++) {
            final float[] source = new float[width * height];
            for (int i = 0; i < source.length; i++) {
                source[i] = rgb[3 * i + channel];
            }
            final float[] horizontal = new float[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    double sum = 0.0;
                    for (int k = -radius; k <= radius; k++) {
                        sum += kernel[k + radius] * source[y * width + mirror(x + k, width)];
                    }
                    horizontal[y * width + x] = (float) sum;
                }
            }
            final float[] target = planes[channel];
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    line[y] = horizontal[y * width + x];
                }
                for (int y = 0; y < height; y++) {
                    double sum = 0.0;
                    for (int k = -radius; k <= radius; k++) {
                        sum += kernel[k + radius] * line[mirror(y + k, height)];
                    }
                    target[y * width + x] = (float) sum;
                }
            }
        }
        return planes;
    }

    /**
     * Half-sample symmetric index mirroring, which keeps the silhouette edge unbiased.
     *
     * @param index raw sample index
     * @param size dimension length
     * @return mirrored index within {@code [0, size - 1]}
     */
    public static int mirror(final int index, final int size) {
        if (index < 0) {
            return -index - 1;
        }
        if (index >= size) {
            return 2 * size - index - 1;
        }
        return index;
    }

    /**
     * Counting-sort edge indices by precomputed bucket index.
     *
     * @param edgeBucket bucket index per edge
     * @param bucketCounts number of edges in each bucket
     * @param edgeCount total number of edges
     * @param costBuckets total number of cost buckets
     * @return edge indices ordered by bucket
     */
    public static int[] orderByBucket(
            final char[] edgeBucket, final int[] bucketCounts, final int edgeCount, final int costBuckets) {
        final int[] offsets = new int[costBuckets];
        int running = 0;
        for (int i = 0; i < costBuckets; i++) {
            offsets[i] = running;
            running += bucketCounts[i];
        }
        final int[] order = new int[edgeCount];
        for (int edge = 0; edge < edgeCount; edge++) {
            order[offsets[edgeBucket[edge]]++] = edge;
        }
        return order;
    }

    /**
     * Maps a non-negative edge cost into a bounded bucket index.
     *
     * @param cost non-negative edge cost
     * @param costSpan total cost range
     * @param costBuckets number of buckets
     * @return bucket index within {@code [0, costBuckets - 1]}
     */
    public static int bucket(final double cost, final double costSpan, final int costBuckets) {
        final int index = (int) (cost / costSpan * costBuckets);
        return Math.max(0, Math.min(costBuckets - 1, index));
    }

    /** Precomputed integer displacement and 4-tap bilinear weights for one diagonal ridge tap pair. */
    public static final class DiagonalTap {

        /** X component of the tap direction step. */
        public final double stepX;
        /** Y component of the tap direction step. */
        public final double stepY;
        /** Forward tap integer X offset. */
        public final int fwdDx;
        /** Forward tap integer Y offset. */
        public final int fwdDy;
        /** Forward tap bilinear weight for (0, 0). */
        public final double fwdW00;
        /** Forward tap bilinear weight for (1, 0). */
        public final double fwdW10;
        /** Forward tap bilinear weight for (0, 1). */
        public final double fwdW01;
        /** Forward tap bilinear weight for (1, 1). */
        public final double fwdW11;
        /** Backward tap integer X offset. */
        public final int bwdDx;
        /** Backward tap integer Y offset. */
        public final int bwdDy;
        /** Backward tap bilinear weight for (0, 0). */
        public final double bwdW00;
        /** Backward tap bilinear weight for (1, 0). */
        public final double bwdW10;
        /** Backward tap bilinear weight for (0, 1). */
        public final double bwdW01;
        /** Backward tap bilinear weight for (1, 1). */
        public final double bwdW11;

        /**
         * Creates a precomputed diagonal tap pair.
         *
         * @param stepX X component of the tap direction step
         * @param stepY Y component of the tap direction step
         * @param fwdDx forward tap integer X offset
         * @param fwdDy forward tap integer Y offset
         * @param fwdW00 forward tap bilinear weight for (0, 0)
         * @param fwdW10 forward tap bilinear weight for (1, 0)
         * @param fwdW01 forward tap bilinear weight for (0, 1)
         * @param fwdW11 forward tap bilinear weight for (1, 1)
         * @param bwdDx backward tap integer X offset
         * @param bwdDy backward tap integer Y offset
         * @param bwdW00 backward tap bilinear weight for (0, 0)
         * @param bwdW10 backward tap bilinear weight for (1, 0)
         * @param bwdW01 backward tap bilinear weight for (0, 1)
         * @param bwdW11 backward tap bilinear weight for (1, 1)
         */
        public DiagonalTap(
                final double stepX,
                final double stepY,
                final int fwdDx,
                final int fwdDy,
                final double fwdW00,
                final double fwdW10,
                final double fwdW01,
                final double fwdW11,
                final int bwdDx,
                final int bwdDy,
                final double bwdW00,
                final double bwdW10,
                final double bwdW01,
                final double bwdW11) {
            this.stepX = stepX;
            this.stepY = stepY;
            this.fwdDx = fwdDx;
            this.fwdDy = fwdDy;
            this.fwdW00 = fwdW00;
            this.fwdW10 = fwdW10;
            this.fwdW01 = fwdW01;
            this.fwdW11 = fwdW11;
            this.bwdDx = bwdDx;
            this.bwdDy = bwdDy;
            this.bwdW00 = bwdW00;
            this.bwdW10 = bwdW10;
            this.bwdW01 = bwdW01;
            this.bwdW11 = bwdW11;
        }
    }
}
