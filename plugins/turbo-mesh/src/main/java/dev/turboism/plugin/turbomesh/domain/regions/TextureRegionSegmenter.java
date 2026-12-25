package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Nested texture regions over the alpha silhouette.
 *
 * <p>Stage one runs Felzenszwalb graph segmentation, which groups pixels that a cheap minimum
 * spanning cut keeps together. Stage two merges neighbouring regions by CIELAB mean colour with an
 * increasing threshold, which yields three strictly nested levels: every fine label belongs to
 * exactly one coarser label.</p>
 *
 * <p>Both stages weigh a crease salience field next to the colour difference. Line art of one to
 * three pixels of width therefore survives as a region border, while smooth airbrush shading still
 * merges into one region.</p>
 */
final class TextureRegionSegmenter {

    /** Felzenszwalb observation scale; the reference implementation divides it by the 8-bit range. */
    static final double GRAPH_SCALE = 50.0;

    /** Smoothing width applied before edge weights are taken. */
    static final double SMOOTHING_SIGMA = 0.6;

    /** Kernel truncation width in standard deviations. */
    static final double GAUSSIAN_TRUNCATE = 4.0;

    /** Minimum component size floor of the initial graph cut, in pixels. */
    static final int MIN_COMPONENT_FLOOR = 24;

    /** Minimum component size ceiling of the initial graph cut, in pixels. */
    static final int MIN_COMPONENT_CEILING = 80;

    /** Solid pixel divisor that scales initial component size to the artwork. */
    static final int COMPONENT_AREA_DIVISOR = 500;

    /** Floor of the small-region area threshold, in pixels. */
    static final int MIN_AREA_FLOOR_PIXELS = 24;

    /** Pixel area below which a fragment counts as raster noise and merges aggressively. */
    static final int MIN_NOISE_PIXELS = 24;

    /** Colour-distance multiplier of the finest merge level. */
    static final double FINE_THRESHOLD_SCALE = 0.60;

    /** Colour-distance multiplier of the coarsest merge level. */
    static final double COARSE_THRESHOLD_SCALE = 1.45;

    /** Divisor that makes below-noise fragments merge before their larger neighbours. */
    static final double SMALL_AREA_WEIGHT_DIVISOR = 1000.0;

    /** Gentle weight divisor for regions above noise floor yet below {@code minArea}. */
    static final double SUB_THRESHOLD_WEIGHT_DIVISOR = 4.0;

    /** Highest colour distance an 8-bit sRGB pair can reach after smoothing. */
    static final double COST_SPAN = Math.sqrt(3.0);

    /** Bucket count of the counting sort that orders graph edges by cost. */
    static final int COST_BUCKETS = 1 << 16;

    /** Queue weight drift above which a stale entry is re-queued instead of merged. */
    static final double WEIGHT_DRIFT_EPS = 1.0e-8;

    /** CIELAB gradient magnitude that counts as a fully salient colour edge. */
    static final double GRADIENT_SALIENCE_SCALE = 24.0;

    /** CIELAB crease response that counts as a fully salient line-art stroke. */
    static final double RIDGE_SALIENCE_SCALE = 18.0;

    /** Weight of the crease salience inside the pixel-pair cost of the graph cut. */
    static final double RIDGE_COST_WEIGHT = 0.65;

    /** CIELAB distance that a fully salient border adds to the merge dissimilarity. */
    static final double RIDGE_MERGE_WEIGHT = 16.0;

    /** Weight of direct border pixel colour jump relative to region mean difference. */
    static final double LOCAL_BORDER_COLOUR_WEIGHT = 0.85;

    /** Minimum border discontinuity (CIELAB jump or ridge barrier) for full region-mean separation. */
    static final double SMOOTH_BORDER_GATE = 2.5;

    /** Maximum 4-connected interior depth of a thin transition or outline sliver, in pixels. */
    static final int SLIVER_MAX_DEPTH = 1;

    /** Maximum 4-connected interior depth of a colour-blended transition ribbon, in pixels. */
    static final int TRANSITION_RIBBON_MAX_DEPTH = 2;

    /** Minimum interior depth margin by which a host region must exceed an absorbed sliver. */
    static final int SLIVER_HOST_DEPTH_MARGIN = 2;

    /** Maximum triangle-inequality ratio for a ribbon colour to count as a blend between two hosts. */
    static final double TRANSITION_COLINEARITY = 1.25;

    /** Minimum CIELAB separation between two hosts for an intermediate band to count as a transition. */
    static final double MIN_TRANSITION_SPAN_LAB = 8.0;

    /** CIELAB distance weight per pixel step when splitting a sliver between neighbouring regions. */
    static final double SLIVER_COLOUR_AFFINITY = 0.08;

    /** Maximum peeling passes to collapse stacked multi-strip colour-transition bands. */
    static final int MAX_SLIVER_PASSES = 4;

    /** Divisors of the Scharr kernel, which keeps the gradient on the 8-bit colour scale. */
    private static final double SCHARR_KERNEL_SUM = 32.0;

    /** Scharr weight of the taps next to the centre row or column. */
    private static final double SCHARR_NEAR_WEIGHT = 10.0;

    /** Scharr weight of the corner taps. */
    private static final double SCHARR_FAR_WEIGHT = 3.0;

    /** Stroke half widths of the crease detector; one to three pixels covers line-art strokes. */
    private static final int[] RIDGE_HALF_WIDTHS = {1, 2, 3};

    /** Maximum pixel reach of the crease detector along any axis or diagonal. */
    private static final int RIDGE_MAX_HALF_WIDTH = 3;

    /** Diagonal normal directions of the crease detector that require bilinear interpolation. */
    private static final double[] DIAGONAL_RIDGE_AXES_DEGREES = {45.0, 135.0};

    private static final double DEGREES_TO_RADIANS = Math.PI / 180.0;

    private static final int CHANNELS = 3;

    /** Precomputed bilinear offsets and weights for the 45° and 135° crease detector taps. */
    private static final DiagonalTap[] DIAGONAL_TAPS = buildDiagonalTaps();

    private TextureRegionSegmenter() {}

    /**
     * @param coarse coarsest level, {@code level == 1}
     * @param medium middle level
     * @param fine finest level, {@code level == 3}
     */
    record Levels(int[] coarse, int[] medium, int[] fine) {

        int[] level(final int level) {
            return switch (level) {
                case 1 -> coarse;
                case 2 -> medium;
                case 3 -> fine;
                default -> throw new IllegalArgumentException("level must be within 1..3 but was " + level);
            };
        }
    }

    /**
     * Segments the solid area into nested levels.
     *
     * @param minRegionRatio fraction of the solid area below which a region merges first
     * @param contrast base CIELAB distance of the middle merge level
     */
    static Levels segment(final RegionRaster raster, final double minRegionRatio, final double contrast) {
        final int width = raster.width();
        final int height = raster.height();
        final int solidCount = raster.solidCount();
        final float[] lab = raster.lab();
        final float[] salience = salience(lab, raster.mask(), width, height);
        final int[] fine = absorbThinSlivers(
                segmentFine(raster, lab, salience, solidCount, minRegionRatio, contrast), lab, width, height);
        final int[] medium =
                absorbThinSlivers(merge(fine, lab, salience, width, height, contrast, 0), lab, width, height);
        final int[] coarse = absorbThinSlivers(
                merge(medium, lab, salience, width, height, contrast * COARSE_THRESHOLD_SCALE, 0), lab, width, height);
        return new Levels(coarse, medium, fine);
    }

    /** Segments only up to the requested hierarchy level to avoid redundant coarse merges. */
    static int[] segmentLevel(
            final RegionRaster raster, final double minRegionRatio, final double contrast, final int targetLevel) {
        if (targetLevel < 1 || targetLevel > RegionPlacementParams.LEVEL_COUNT) {
            throw new IllegalArgumentException("level must be within 1..3 but was " + targetLevel);
        }
        final int width = raster.width();
        final int height = raster.height();
        final int solidCount = raster.solidCount();
        final float[] lab = raster.lab();
        final float[] salience = salience(lab, raster.mask(), width, height);
        final int[] fine = absorbThinSlivers(
                segmentFine(raster, lab, salience, solidCount, minRegionRatio, contrast), lab, width, height);
        if (targetLevel == 3) {
            return fine;
        }
        final int[] medium =
                absorbThinSlivers(merge(fine, lab, salience, width, height, contrast, 0), lab, width, height);
        if (targetLevel == 2) {
            return medium;
        }
        return absorbThinSlivers(
                merge(medium, lab, salience, width, height, contrast * COARSE_THRESHOLD_SCALE, 0), lab, width, height);
    }

    private static int[] segmentFine(
            final RegionRaster raster,
            final float[] lab,
            final float[] salience,
            final int solidCount,
            final double minRegionRatio,
            final double contrast) {
        final int width = raster.width();
        final int height = raster.height();
        final int minComponentSize =
                Math.max(MIN_COMPONENT_FLOOR, Math.min(MIN_COMPONENT_CEILING, solidCount / COMPONENT_AREA_DIVISOR));
        final int[] graph = felzenszwalb(raster.rgb(), salience, raster.mask(), width, height, minComponentSize);
        final int[] autonomous = splitDisconnected(graph, width, height);
        final int minArea = Math.max(MIN_AREA_FLOOR_PIXELS, (int) (solidCount * minRegionRatio));
        return merge(autonomous, lab, salience, width, height, contrast * FINE_THRESHOLD_SCALE, minArea);
    }

    /**
     * Per-pixel crease salience in {@code [0, 1]}: the larger of the CIELAB Scharr gradient and the
     * dark or bright ridge response of a one to three pixel stroke.
     *
     * <p>Line art that a plain colour difference already separates gains a second, shape-based
     * barrier. Airbrush shading stays near zero, so its smooth ramp keeps merging.</p>
     */
    static float[] salience(final float[] lab, final int width, final int height) {
        return salience(lab, null, width, height);
    }

    /**
     * Per-pixel crease salience in {@code [0, 1]}, skipping transparent pixels outside {@code mask}.
     *
     * @param lab interleaved CIELAB buffer ({@code 3 * width * height})
     * @param mask solid pixel mask, or {@code null} to evaluate every pixel
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @return per-pixel salience in {@code [0, 1]}, with {@code 0.0f} outside {@code mask}
     */
    static float[] salience(final float[] lab, final boolean[] mask, final int width, final int height) {
        final int pixels = width * height;
        final float[] out = new float[pixels];
        if (pixels == 0) {
            return out;
        }
        final float[] luminance = new float[pixels];
        for (int i = 0; i < pixels; i++) {
            luminance[i] = lab[3 * i];
        }
        final int ridgeMaxX = width - RIDGE_MAX_HALF_WIDTH;
        final int ridgeMaxY = height - RIDGE_MAX_HALF_WIDTH;
        for (int y = 0; y < height; y++) {
            final int rowOffset = y * width;
            final boolean gradInteriorY = y > 0 && y + 1 < height;
            final boolean ridgeInteriorY = y >= RIDGE_MAX_HALF_WIDTH && y < ridgeMaxY;
            for (int x = 0; x < width; x++) {
                final int cell = rowOffset + x;
                if (mask != null && !mask[cell]) {
                    continue;
                }
                final double gradient = (gradInteriorY && x > 0 && x + 1 < width
                                ? gradientMagnitudeInterior(lab, width, cell)
                                : gradientMagnitudeBorder(lab, width, height, x, y))
                        / GRADIENT_SALIENCE_SCALE;
                final double ridge = (ridgeInteriorY && x >= RIDGE_MAX_HALF_WIDTH && x < ridgeMaxX
                                ? ridgeResponseInterior(luminance, width, cell)
                                : ridgeResponseBorder(luminance, width, height, x, y))
                        / RIDGE_SALIENCE_SCALE;
                out[cell] = (float) Math.min(1.0, Math.max(0.0, Math.max(gradient, ridge)));
            }
        }
        return out;
    }

    /** Unrolled Scharr magnitude for an interior pixel ({@code 1 <= x < width - 1, 1 <= y < height - 1}). */
    private static double gradientMagnitudeInterior(final float[] lab, final int width, final int cell) {
        final int stride = 3 * width;
        final int base = 3 * cell;
        final int up = base - stride;
        final int down = base + stride;
        double sum = 0.0;
        for (int channel = 0; channel < CHANNELS; channel++) {
            final double p00 = lab[up - 3 + channel];
            final double p01 = lab[up + channel];
            final double p02 = lab[up + 3 + channel];
            final double p10 = lab[base - 3 + channel];
            final double p12 = lab[base + 3 + channel];
            final double p20 = lab[down - 3 + channel];
            final double p21 = lab[down + channel];
            final double p22 = lab[down + 3 + channel];
            final double alongX = SCHARR_FAR_WEIGHT * ((p02 - p00) + (p22 - p20)) + SCHARR_NEAR_WEIGHT * (p12 - p10);
            final double alongY = SCHARR_FAR_WEIGHT * ((p20 - p00) + (p22 - p02)) + SCHARR_NEAR_WEIGHT * (p21 - p01);
            sum += alongX * alongX + alongY * alongY;
        }
        return Math.sqrt(sum) / SCHARR_KERNEL_SUM;
    }

    /** Clamped Scharr magnitude for a border pixel where at least one neighbour clamps to the edge. */
    private static double gradientMagnitudeBorder(
            final float[] lab, final int width, final int height, final int x, final int y) {
        final int xPrev = Math.max(0, x - 1);
        final int xNext = Math.min(width - 1, x + 1);
        final int yPrev = Math.max(0, y - 1);
        final int yNext = Math.min(height - 1, y + 1);
        final int rowUp = yPrev * width;
        final int rowMid = y * width;
        final int rowDown = yNext * width;
        final int i00 = 3 * (rowUp + xPrev);
        final int i01 = 3 * (rowUp + x);
        final int i02 = 3 * (rowUp + xNext);
        final int i10 = 3 * (rowMid + xPrev);
        final int i12 = 3 * (rowMid + xNext);
        final int i20 = 3 * (rowDown + xPrev);
        final int i21 = 3 * (rowDown + x);
        final int i22 = 3 * (rowDown + xNext);
        double sum = 0.0;
        for (int channel = 0; channel < CHANNELS; channel++) {
            final double p00 = lab[i00 + channel];
            final double p01 = lab[i01 + channel];
            final double p02 = lab[i02 + channel];
            final double p10 = lab[i10 + channel];
            final double p12 = lab[i12 + channel];
            final double p20 = lab[i20 + channel];
            final double p21 = lab[i21 + channel];
            final double p22 = lab[i22 + channel];
            final double alongX = SCHARR_FAR_WEIGHT * ((p02 - p00) + (p22 - p20)) + SCHARR_NEAR_WEIGHT * (p12 - p10);
            final double alongY = SCHARR_FAR_WEIGHT * ((p20 - p00) + (p22 - p02)) + SCHARR_NEAR_WEIGHT * (p21 - p01);
            sum += alongX * alongX + alongY * alongY;
        }
        return Math.sqrt(sum) / SCHARR_KERNEL_SUM;
    }

    /**
     * Interior crease response using direct integer offsets for 0°/90° and precomputed 4-tap
     * bilinear weights for 45°/135° without bounds clamping or {@code Math.floor}.
     */
    private static double ridgeResponseInterior(final float[] luminance, final int width, final int cell) {
        final double centre = luminance[cell];
        double best = 0.0;
        for (final int halfWidth : RIDGE_HALF_WIDTHS) {
            best = updateRidgeBest(best, centre, luminance[cell + halfWidth], luminance[cell - halfWidth]);
            final int vertical = halfWidth * width;
            best = updateRidgeBest(best, centre, luminance[cell + vertical], luminance[cell - vertical]);
        }
        for (final DiagonalTap tap : DIAGONAL_TAPS) {
            final int fBase = cell + tap.fwdDy * width + tap.fwdDx;
            final double forward = luminance[fBase] * tap.fwdW00
                    + luminance[fBase + 1] * tap.fwdW10
                    + luminance[fBase + width] * tap.fwdW01
                    + luminance[fBase + width + 1] * tap.fwdW11;
            final int bBase = cell + tap.bwdDy * width + tap.bwdDx;
            final double backward = luminance[bBase] * tap.bwdW00
                    + luminance[bBase + 1] * tap.bwdW10
                    + luminance[bBase + width] * tap.bwdW01
                    + luminance[bBase + width + 1] * tap.bwdW11;
            best = updateRidgeBest(best, centre, forward, backward);
        }
        return best;
    }

    /** Border crease response with integer clamping for 0°/90° and clamped bilinear sampling for 45°/135°. */
    private static double ridgeResponseBorder(
            final float[] luminance, final int width, final int height, final int x, final int y) {
        final int rowOffset = y * width;
        final double centre = luminance[rowOffset + x];
        double best = 0.0;
        for (final int halfWidth : RIDGE_HALF_WIDTHS) {
            final double right = luminance[rowOffset + Math.min(width - 1, x + halfWidth)];
            final double left = luminance[rowOffset + Math.max(0, x - halfWidth)];
            best = updateRidgeBest(best, centre, right, left);
            final double down = luminance[Math.min(height - 1, y + halfWidth) * width + x];
            final double up = luminance[Math.max(0, y - halfWidth) * width + x];
            best = updateRidgeBest(best, centre, down, up);
        }
        for (final DiagonalTap tap : DIAGONAL_TAPS) {
            final double forward = sampleLuminance(luminance, width, height, x + tap.stepX, y + tap.stepY);
            final double backward = sampleLuminance(luminance, width, height, x - tap.stepX, y - tap.stepY);
            best = updateRidgeBest(best, centre, forward, backward);
        }
        return best;
    }

    private static double updateRidgeBest(
            final double best, final double centre, final double forward, final double backward) {
        final double dark = Math.min(forward - centre, backward - centre);
        final double bright = Math.min(centre - forward, centre - backward);
        return Math.max(best, Math.max(dark, bright));
    }

    /** Bilinear luminance sample at a fractional pixel position; edges clamp to the border pixel. */
    private static double sampleLuminance(
            final float[] luminance, final int width, final int height, final double x, final double y) {
        final double clampedX = Math.max(0.0, Math.min(width - 1.0, x));
        final double clampedY = Math.max(0.0, Math.min(height - 1.0, y));
        final int left = (int) Math.floor(clampedX);
        final int top = (int) Math.floor(clampedY);
        final int right = Math.min(width - 1, left + 1);
        final int bottom = Math.min(height - 1, top + 1);
        final double fractionX = clampedX - left;
        final double fractionY = clampedY - top;
        final int topRow = top * width;
        final int bottomRow = bottom * width;
        final double upper = luminance[topRow + left] * (1.0 - fractionX) + luminance[topRow + right] * fractionX;
        final double lower = luminance[bottomRow + left] * (1.0 - fractionX) + luminance[bottomRow + right] * fractionX;
        return upper * (1.0 - fractionY) + lower * fractionY;
    }

    private static DiagonalTap[] buildDiagonalTaps() {
        final DiagonalTap[] taps = new DiagonalTap[DIAGONAL_RIDGE_AXES_DEGREES.length * RIDGE_HALF_WIDTHS.length];
        int index = 0;
        for (final double degrees : DIAGONAL_RIDGE_AXES_DEGREES) {
            final double cos = Math.cos(degrees * DEGREES_TO_RADIANS);
            final double sin = Math.sin(degrees * DEGREES_TO_RADIANS);
            for (final int halfWidth : RIDGE_HALF_WIDTHS) {
                final double stepX = halfWidth * cos;
                final double stepY = halfWidth * sin;
                final int fwdDx = (int) Math.floor(stepX);
                final int fwdDy = (int) Math.floor(stepY);
                final double ffx = stepX - fwdDx;
                final double ffy = stepY - fwdDy;
                final int bwdDx = (int) Math.floor(-stepX);
                final int bwdDy = (int) Math.floor(-stepY);
                final double bfx = -stepX - bwdDx;
                final double bfy = -stepY - bwdDy;
                taps[index++] = new DiagonalTap(
                        stepX,
                        stepY,
                        fwdDx,
                        fwdDy,
                        (1.0 - ffx) * (1.0 - ffy),
                        ffx * (1.0 - ffy),
                        (1.0 - ffx) * ffy,
                        ffx * ffy,
                        bwdDx,
                        bwdDy,
                        (1.0 - bfx) * (1.0 - bfy),
                        bfx * (1.0 - bfy),
                        (1.0 - bfx) * bfy,
                        bfx * bfy);
            }
        }
        return taps;
    }

    /**
     * Felzenszwalb minimum-spanning-cut segmentation over the 8-connected solid pixel graph.
     *
     * <p>Only edges whose endpoints both belong to {@code mask} are materialized into flat primitive
     * arrays, computing each edge's cost and counting-sort bucket once in a single row-major pass.</p>
     *
     * @return labels {@code 1..k} for solid pixels and {@code 0} outside {@code mask}
     */
    private static int[] felzenszwalb(
            final float[] rgb,
            final float[] salience,
            final boolean[] mask,
            final int width,
            final int height,
            final int minComponentSize) {
        final float[][] planes = smoothedPlanes(rgb, width, height);
        final int pixels = width * height;
        final int edgeCount = countSolidEdges(mask, width, height);
        final int[] edgeSource = new int[edgeCount];
        final int[] edgeTarget = new int[edgeCount];
        final float[] edgeCost = new float[edgeCount];
        final char[] edgeBucket = new char[edgeCount];
        final int[] bucketCounts = new int[COST_BUCKETS];
        populateSolidEdges(
                planes, salience, mask, width, height, edgeSource, edgeTarget, edgeCost, edgeBucket, bucketCounts);
        final int[] order = orderByBucket(edgeBucket, bucketCounts, edgeCount);
        final int[] parent = new int[pixels];
        final int[] size = new int[pixels];
        final double[] innerCost = new double[pixels];
        for (int i = 0; i < pixels; i++) {
            parent[i] = i;
            size[i] = 1;
        }
        final double scale = GRAPH_SCALE / 255.0;
        for (int i = 0; i < edgeCount; i++) {
            final int edge = order[i];
            final int rootA = DisjointSets.find(parent, edgeSource[edge]);
            final int rootB = DisjointSets.find(parent, edgeTarget[edge]);
            if (rootA == rootB) {
                order[i] = -1;
                continue;
            }
            final double cost = edgeCost[edge];
            final double limitA = innerCost[rootA] + scale / size[rootA];
            final double limitB = innerCost[rootB] + scale / size[rootB];
            if (cost < Math.min(limitA, limitB)) {
                final int merged = join(parent, rootA, rootB);
                size[merged] = size[rootA] + size[rootB];
                innerCost[merged] = cost;
                order[i] = -1;
            }
        }
        for (int i = 0; i < edgeCount; i++) {
            final int edge = order[i];
            if (edge < 0) {
                continue;
            }
            final int rootA = DisjointSets.find(parent, edgeSource[edge]);
            final int rootB = DisjointSets.find(parent, edgeTarget[edge]);
            if (rootA == rootB) {
                continue;
            }
            if (size[rootA] < minComponentSize || size[rootB] < minComponentSize) {
                final int merged = join(parent, rootA, rootB);
                size[merged] = size[rootA] + size[rootB];
            }
        }
        return compactMasked(parent, mask, pixels);
    }

    /** Counts 8-connected undirected edges with both endpoints inside {@code mask}. */
    private static int countSolidEdges(final boolean[] mask, final int width, final int height) {
        long count = 0L;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            final boolean hasDown = y + 1 < height;
            final int nextRow = row + width;
            for (int x = 0; x < width; x++) {
                final int cell = row + x;
                if (!mask[cell]) {
                    continue;
                }
                if (x + 1 < width && mask[cell + 1]) {
                    count++;
                }
                if (hasDown) {
                    if (mask[nextRow + x]) {
                        count++;
                    }
                    if (x + 1 < width && mask[nextRow + x + 1]) {
                        count++;
                    }
                    if (x > 0 && mask[nextRow + x - 1]) {
                        count++;
                    }
                }
            }
        }
        if (count > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("solid edge count exceeds int capacity: " + count);
        }
        return (int) count;
    }

    /** Populates flat edge arrays, edge costs, and counting-sort histograms in one row-major pass. */
    private static void populateSolidEdges(
            final float[][] planes,
            final float[] salience,
            final boolean[] mask,
            final int width,
            final int height,
            final int[] edgeSource,
            final int[] edgeTarget,
            final float[] edgeCost,
            final char[] edgeBucket,
            final int[] bucketCounts) {
        final float[] red = planes[0];
        final float[] green = planes[1];
        final float[] blue = planes[2];
        int cursor = 0;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            final boolean hasDown = y + 1 < height;
            final int nextRow = row + width;
            for (int x = 0; x < width; x++) {
                final int cell = row + x;
                if (!mask[cell]) {
                    continue;
                }
                final float rA = red[cell];
                final float gA = green[cell];
                final float bA = blue[cell];
                final float sA = salience[cell];
                if (x + 1 < width && mask[cell + 1]) {
                    cursor = writeEdge(
                            cursor,
                            cell,
                            cell + 1,
                            rA,
                            gA,
                            bA,
                            sA,
                            red,
                            green,
                            blue,
                            salience,
                            edgeSource,
                            edgeTarget,
                            edgeCost,
                            edgeBucket,
                            bucketCounts);
                }
                if (hasDown) {
                    final int down = nextRow + x;
                    if (mask[down]) {
                        cursor = writeEdge(
                                cursor,
                                cell,
                                down,
                                rA,
                                gA,
                                bA,
                                sA,
                                red,
                                green,
                                blue,
                                salience,
                                edgeSource,
                                edgeTarget,
                                edgeCost,
                                edgeBucket,
                                bucketCounts);
                    }
                    if (x + 1 < width && mask[down + 1]) {
                        cursor = writeEdge(
                                cursor,
                                cell,
                                down + 1,
                                rA,
                                gA,
                                bA,
                                sA,
                                red,
                                green,
                                blue,
                                salience,
                                edgeSource,
                                edgeTarget,
                                edgeCost,
                                edgeBucket,
                                bucketCounts);
                    }
                    if (x > 0 && mask[down - 1]) {
                        cursor = writeEdge(
                                cursor,
                                cell,
                                down - 1,
                                rA,
                                gA,
                                bA,
                                sA,
                                red,
                                green,
                                blue,
                                salience,
                                edgeSource,
                                edgeTarget,
                                edgeCost,
                                edgeBucket,
                                bucketCounts);
                    }
                }
            }
        }
    }

    private static int writeEdge(
            final int cursor,
            final int source,
            final int target,
            final float rA,
            final float gA,
            final float bA,
            final float sA,
            final float[] red,
            final float[] green,
            final float[] blue,
            final float[] salience,
            final int[] edgeSource,
            final int[] edgeTarget,
            final float[] edgeCost,
            final char[] edgeBucket,
            final int[] bucketCounts) {
        final double dr = rA - red[target];
        final double dg = gA - green[target];
        final double db = bA - blue[target];
        final double crease = RIDGE_COST_WEIGHT * 0.5 * (sA + salience[target]);
        final double cost = Math.sqrt(dr * dr + dg * dg + db * db + crease * crease);
        final int bucket = bucket(cost);
        edgeSource[cursor] = source;
        edgeTarget[cursor] = target;
        edgeCost[cursor] = (float) cost;
        edgeBucket[cursor] = (char) bucket;
        bucketCounts[bucket]++;
        return cursor + 1;
    }

    /** Splits pixels that share a label but touch only at a corner, keeping regions autonomous. */
    private static int[] splitDisconnected(final int[] labels, final int width, final int height) {
        final int[] out = new int[labels.length];
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        int next = 0;
        for (int start = 0; start < labels.length; start++) {
            if (out[start] != 0 || labels[start] == 0) {
                continue;
            }
            final int label = labels[start];
            next++;
            out[start] = next;
            queue.add(start);
            while (!queue.isEmpty()) {
                final int cell = queue.poll();
                final int x = cell % width;
                final int y = cell / width;
                if (x > 0) {
                    visit(labels, out, queue, cell - 1, label, next);
                }
                if (x + 1 < width) {
                    visit(labels, out, queue, cell + 1, label, next);
                }
                if (y > 0) {
                    visit(labels, out, queue, cell - width, label, next);
                }
                if (y + 1 < height) {
                    visit(labels, out, queue, cell + width, label, next);
                }
            }
        }
        return out;
    }

    private static void visit(
            final int[] labels,
            final int[] out,
            final ArrayDeque<Integer> queue,
            final int cell,
            final int label,
            final int assigned) {
        if (out[cell] == 0 && labels[cell] == label) {
            out[cell] = assigned;
            queue.add(cell);
        }
    }

    /**
     * Agglomerates neighbouring labels whose CIELAB mean distance stays under the threshold.
     *
     * <p>The dissimilarity of two labels adds the mean crease salience of the pixels they share, so
     * a drawn line survives the coarsest level while a smooth shading ramp still merges.</p>
     *
     * @param minArea regions below this pixel count merge first, at a reduced weight
     */
    static int[] merge(
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int width,
            final int height,
            final double threshold,
            final int minArea) {
        final int labelCount = RegionArrays.maxLabel(labels) + 1;
        final long[] counts = new long[labelCount];
        final double[] sumL = new double[labelCount];
        final double[] sumA = new double[labelCount];
        final double[] sumB = new double[labelCount];
        for (int i = 0; i < labels.length; i++) {
            final int label = labels[i];
            counts[label]++;
            sumL[label] += lab[3 * i];
            sumA[label] += lab[3 * i + 1];
            sumB[label] += lab[3 * i + 2];
        }
        final PrimitiveIntSet[] adjacency = new PrimitiveIntSet[labelCount];
        for (int i = 1; i < labelCount; i++) {
            adjacency[i] = new PrimitiveIntSet();
        }
        final PrimitiveBorderTable borders = new PrimitiveBorderTable(Math.max(16, labelCount * 3));
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            final boolean hasDown = y + 1 < height;
            for (int x = 0; x < width; x++) {
                final int cell = row + x;
                if (x + 1 < width) {
                    collect(adjacency, borders, labels, lab, salience, cell, cell + 1);
                }
                if (hasDown) {
                    collect(adjacency, borders, labels, lab, salience, cell, cell + width);
                }
            }
        }
        final int[] parent = new int[labelCount];
        for (int i = 0; i < labelCount; i++) {
            parent[i] = i;
        }
        final PrimitiveMergeHeap heap = new PrimitiveMergeHeap(Math.max(16, borders.size() * 2));
        for (int a = 1; a < labelCount; a++) {
            final PrimitiveIntSet neighbours = adjacency[a];
            final int cap = neighbours.capacity();
            for (int slot = 0; slot < cap; slot++) {
                final int b = neighbours.entryAt(slot);
                if (b > a) {
                    heap.push(weight(a, b, counts, sumL, sumA, sumB, borders, minArea), a, b);
                }
            }
        }
        while (!heap.isEmpty()) {
            final double candidateWeight = heap.peekWeight();
            final int a = heap.peekA();
            final int b = heap.peekB();
            heap.pop();
            if (parent[a] != a || parent[b] != b || !adjacency[a].contains(b)) {
                continue;
            }
            final double current = weight(a, b, counts, sumL, sumA, sumB, borders, minArea);
            if (Math.abs(candidateWeight - current) > WEIGHT_DRIFT_EPS) {
                heap.push(current, a, b);
                continue;
            }
            if (current > threshold) {
                heap.clear();
                break;
            }
            parent[b] = a;
            counts[a] += counts[b];
            sumL[a] += sumL[b];
            sumA[a] += sumA[b];
            sumB[a] += sumB[b];
            final PrimitiveIntSet adjA = adjacency[a];
            final PrimitiveIntSet adjB = adjacency[b];
            adjA.remove(b);
            borders.remove(pairKey(a, b));
            final int bCap = adjB.capacity();
            for (int slot = 0; slot < bCap; slot++) {
                final int neighbour = adjB.entryAt(slot);
                if (neighbour == 0 || neighbour == a || neighbour == b) {
                    continue;
                }
                final PrimitiveIntSet adjNeighbour = adjacency[neighbour];
                adjNeighbour.remove(b);
                adjNeighbour.add(a);
                adjA.add(neighbour);
                borders.mergeFromAndRemove(pairKey(b, neighbour), pairKey(a, neighbour));
            }
            adjB.clear();
            final int aCap = adjA.capacity();
            for (int slot = 0; slot < aCap; slot++) {
                final int neighbour = adjA.entryAt(slot);
                if (neighbour == 0) {
                    continue;
                }
                heap.push(
                        weight(a, neighbour, counts, sumL, sumA, sumB, borders, minArea),
                        Math.min(a, neighbour),
                        Math.max(a, neighbour));
            }
        }
        return relabel(labels, parent);
    }

    /**
     * Records one adjacent pixel pair for the merge graph.
     *
     * <p>The pair contributes peak crease salience and direct CIELAB jump so drawn lines and sharp
     * local boundaries stay visible even across shaded regions.</p>
     */
    private static void collect(
            final PrimitiveIntSet[] adjacency,
            final PrimitiveBorderTable borders,
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int first,
            final int second) {
        final int labelA = labels[first];
        final int labelB = labels[second];
        if (labelA == labelB) {
            return;
        }
        final int low = Math.min(labelA, labelB);
        if (low == 0) {
            return;
        }
        final int high = Math.max(labelA, labelB);
        adjacency[low].add(high);
        adjacency[high].add(low);
        final double pairSalience = Math.max(salience[first], salience[second]);
        final double pairColour = labDistance(lab, first, second);
        borders.add(pairKey(low, high), pairSalience, pairColour, 1L);
    }

    private static double labDistance(final float[] lab, final int first, final int second) {
        final double dl = lab[3 * first] - lab[3 * second];
        final double da = lab[3 * first + 1] - lab[3 * second + 1];
        final double db = lab[3 * first + 2] - lab[3 * second + 2];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static long pairKey(final int a, final int b) {
        final int low = Math.min(a, b);
        final int high = Math.max(a, b);
        return ((long) low << 32) | (high & 0xFFFF_FFFFL);
    }

    private static double weight(
            final int a,
            final int b,
            final long[] counts,
            final double[] sumL,
            final double[] sumA,
            final double[] sumB,
            final PrimitiveBorderTable borders,
            final int minArea) {
        final double dl = sumL[a] / counts[a] - sumL[b] / counts[b];
        final double da = sumA[a] / counts[a] - sumA[b] / counts[b];
        final double db = sumB[a] / counts[a] - sumB[b] / counts[b];
        final double meanColour = Math.sqrt(dl * dl + da * da + db * db);
        final int borderSlot = borders.findSlot(pairKey(a, b));
        final double borderColour = borderSlot < 0 ? 0.0 : borders.meanColourJumpAt(borderSlot);
        final double ridgeBarrier = RIDGE_MERGE_WEIGHT * (borderSlot < 0 ? 0.0 : borders.meanSalienceAt(borderSlot));
        final double borderSignal = Math.max(borderColour, ridgeBarrier);
        final double smoothGate = Math.min(1.0, borderSignal / SMOOTH_BORDER_GATE);
        final double effectiveColour = Math.max(meanColour * smoothGate, LOCAL_BORDER_COLOUR_WEIGHT * borderColour);
        final double distance = effectiveColour + ridgeBarrier;
        final long smaller = Math.min(counts[a], counts[b]);
        if (smaller < MIN_NOISE_PIXELS) {
            return distance / SMALL_AREA_WEIGHT_DIVISOR;
        }
        return smaller < minArea ? distance / SUB_THRESHOLD_WEIGHT_DIVISOR : distance;
    }

    /**
     * Absorbs thin transition ribbons and outline slivers into neighbouring thicker regions along
     * the colour-weighted midline so each colour transition or stroke emits one clean seam.
     */
    private static int[] absorbThinSlivers(final int[] labels, final float[] lab, final int width, final int height) {
        int[] current = labels;
        for (int pass = 0; pass < MAX_SLIVER_PASSES; pass++) {
            final int[] next = absorbThinSliversOnce(current, lab, width, height);
            if (next == current) {
                break;
            }
            current = next;
        }
        return current;
    }

    private static int[] absorbThinSliversOnce(
            final int[] labels, final float[] lab, final int width, final int height) {
        final int maxLabel = RegionArrays.maxLabel(labels);
        if (maxLabel <= 1) {
            return labels;
        }
        final int cells = labels.length;
        final int[] depth = new int[cells];
        final ArrayDeque<Integer> bfs = new ArrayDeque<>();
        final long[] area = new long[maxLabel + 1];
        final double[] meanL = new double[maxLabel + 1];
        final double[] meanA = new double[maxLabel + 1];
        final double[] meanB = new double[maxLabel + 1];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int label = labels[cell];
                if (label == 0) {
                    continue;
                }
                area[label]++;
                meanL[label] += lab[3 * cell];
                meanA[label] += lab[3 * cell + 1];
                meanB[label] += lab[3 * cell + 2];
                if (isRegionBorder(labels, width, height, x, y, label)) {
                    depth[cell] = 1;
                    bfs.add(cell);
                }
            }
        }
        final int[] maxDepth = new int[maxLabel + 1];
        while (!bfs.isEmpty()) {
            final int cell = bfs.poll();
            final int label = labels[cell];
            final int d = depth[cell];
            if (d > maxDepth[label]) {
                maxDepth[label] = d;
            }
            final int x = cell % width;
            final int y = cell / width;
            if (x > 0) relaxDepth(labels, depth, bfs, cell - 1, label, d + 1);
            if (x + 1 < width) relaxDepth(labels, depth, bfs, cell + 1, label, d + 1);
            if (y > 0) relaxDepth(labels, depth, bfs, cell - width, label, d + 1);
            if (y + 1 < height) relaxDepth(labels, depth, bfs, cell + width, label, d + 1);
        }
        for (int label = 1; label <= maxLabel; label++) {
            if (area[label] > 0) {
                meanL[label] /= area[label];
                meanA[label] /= area[label];
                meanB[label] /= area[label];
            }
        }
        final List<Set<Integer>> thickerHosts = new ArrayList<>(maxLabel + 1);
        for (int i = 0; i <= maxLabel; i++) {
            thickerHosts.add(new HashSet<>());
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int a = labels[cell];
                if (a == 0) {
                    continue;
                }
                if (x + 1 < width) {
                    recordThickerHost(a, labels[cell + 1], maxDepth, area, thickerHosts);
                }
                if (y + 1 < height) {
                    recordThickerHost(a, labels[cell + width], maxDepth, area, thickerHosts);
                }
            }
        }
        final boolean[] sliver = new boolean[maxLabel + 1];
        boolean anySliver = false;
        for (int label = 1; label <= maxLabel; label++) {
            if (area[label] == 0 || thickerHosts.get(label).isEmpty()) {
                continue;
            }
            // 1-based depth: depth <= SLIVER_MAX_DEPTH + 1 means at most 2 * (SLIVER_MAX_DEPTH + 1) px thick.
            final boolean ultraThin = maxDepth[label] <= SLIVER_MAX_DEPTH + 1;
            final boolean transitionRibbon = maxDepth[label] <= TRANSITION_RIBBON_MAX_DEPTH + 1
                    && isColourTransitionRibbon(label, thickerHosts.get(label), meanL, meanA, meanB);
            if (ultraThin || transitionRibbon) {
                sliver[label] = true;
                anySliver = true;
            }
        }
        if (!anySliver) {
            return labels;
        }
        final int[] out = labels.clone();
        final double[] bestCost = new double[cells];
        final PriorityQueue<SliverStep> queue = new PriorityQueue<>();
        for (int i = 0; i < cells; i++) {
            if (sliver[labels[i]]) {
                out[i] = 0;
                bestCost[i] = Double.POSITIVE_INFINITY;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int host = labels[cell];
                if (host == 0 || sliver[host]) {
                    continue;
                }
                if (x > 0)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - 1, host);
                if (x + 1 < width)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + 1, host);
                if (y > 0)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - width, host);
                if (y + 1 < height)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + width, host);
            }
        }
        while (!queue.isEmpty()) {
            final SliverStep step = queue.poll();
            final int cell = step.cell();
            if (step.cost() > bestCost[cell] + WEIGHT_DRIFT_EPS) {
                continue;
            }
            final int host = step.label();
            out[cell] = host;
            final int x = cell % width;
            final int y = cell / width;
            if (x > 0)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - 1, host, step.cost());
            if (x + 1 < width)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + 1, host, step.cost());
            if (y > 0)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - width, host, step.cost());
            if (y + 1 < height)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + width, host, step.cost());
        }
        for (int i = 0; i < cells; i++) {
            if (sliver[labels[i]] && out[i] == 0) {
                out[i] = labels[i];
            }
        }
        return compactPositiveLabels(out, maxLabel);
    }

    private static boolean isRegionBorder(
            final int[] labels, final int width, final int height, final int x, final int y, final int label) {
        if (x == 0 || y == 0 || x + 1 == width || y + 1 == height) {
            return true;
        }
        final int cell = y * width + x;
        return labels[cell - 1] != label
                || labels[cell + 1] != label
                || labels[cell - width] != label
                || labels[cell + width] != label;
    }

    private static void relaxDepth(
            final int[] labels,
            final int[] depth,
            final ArrayDeque<Integer> bfs,
            final int neighbour,
            final int label,
            final int nextDepth) {
        if (labels[neighbour] == label && depth[neighbour] == 0) {
            depth[neighbour] = nextDepth;
            bfs.add(neighbour);
        }
    }

    private static void recordThickerHost(
            final int a, final int b, final int[] maxDepth, final long[] area, final List<Set<Integer>> thickerHosts) {
        if (a == b || b == 0) {
            return;
        }
        if (maxDepth[b] >= maxDepth[a] + SLIVER_HOST_DEPTH_MARGIN && area[b] > area[a]) {
            thickerHosts.get(a).add(b);
        }
        if (maxDepth[a] >= maxDepth[b] + SLIVER_HOST_DEPTH_MARGIN && area[a] > area[b]) {
            thickerHosts.get(b).add(a);
        }
    }

    /**
     * Checks whether a thin region's mean CIELAB colour lies between two thicker neighbouring
     * regions, identifying it as a soft colour-transition band rather than a distinct trim stripe.
     */
    private static boolean isColourTransitionRibbon(
            final int label,
            final Set<Integer> hosts,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB) {
        if (hosts.size() < 2) {
            return false;
        }
        final int[] hostList = new int[hosts.size()];
        int count = 0;
        for (final int host : hosts) {
            hostList[count++] = host;
        }
        for (int i = 0; i < count; i++) {
            final int first = hostList[i];
            for (int j = i + 1; j < count; j++) {
                final int second = hostList[j];
                final double hostSpan = meanDistance(first, second, meanL, meanA, meanB);
                if (hostSpan < MIN_TRANSITION_SPAN_LAB) {
                    continue;
                }
                final double distFirst = meanDistance(label, first, meanL, meanA, meanB);
                final double distSecond = meanDistance(label, second, meanL, meanA, meanB);
                if (distFirst + distSecond <= TRANSITION_COLINEARITY * hostSpan) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double meanDistance(
            final int first, final int second, final double[] meanL, final double[] meanA, final double[] meanB) {
        final double dl = meanL[first] - meanL[second];
        final double da = meanA[first] - meanA[second];
        final double db = meanB[first] - meanB[second];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static void seedSliverNeighbour(
            final int[] labels,
            final boolean[] sliver,
            final double[] bestCost,
            final PriorityQueue<SliverStep> queue,
            final float[] lab,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB,
            final int neighbour,
            final int host) {
        if (!sliver[labels[neighbour]]) {
            return;
        }
        final double cost =
                1.0 + SLIVER_COLOUR_AFFINITY * labToMean(lab, neighbour, meanL[host], meanA[host], meanB[host]);
        if (cost < bestCost[neighbour]) {
            bestCost[neighbour] = cost;
            queue.add(new SliverStep(cost, neighbour, host));
        }
    }

    private static void relaxSliver(
            final int[] labels,
            final boolean[] sliver,
            final double[] bestCost,
            final PriorityQueue<SliverStep> queue,
            final float[] lab,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB,
            final int neighbour,
            final int host,
            final double baseCost) {
        if (!sliver[labels[neighbour]]) {
            return;
        }
        final double cost = baseCost
                + 1.0
                + SLIVER_COLOUR_AFFINITY * labToMean(lab, neighbour, meanL[host], meanA[host], meanB[host]);
        if (cost < bestCost[neighbour]) {
            bestCost[neighbour] = cost;
            queue.add(new SliverStep(cost, neighbour, host));
        }
    }

    private static double labToMean(final float[] lab, final int cell, final double l, final double a, final double b) {
        final double dl = lab[3 * cell] - l;
        final double da = lab[3 * cell + 1] - a;
        final double db = lab[3 * cell + 2] - b;
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static int[] compactPositiveLabels(final int[] labels, final int maxLabel) {
        final int[] rank = new int[maxLabel + 1];
        int next = 1;
        for (final int label : labels) {
            if (label > 0 && rank[label] == 0) {
                rank[label] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[labels[i]];
        }
        return out;
    }

    private record SliverStep(double cost, int cell, int label) implements Comparable<SliverStep> {

        @Override
        public int compareTo(final SliverStep other) {
            final int byCost = Double.compare(cost, other.cost);
            if (byCost != 0) {
                return byCost;
            }
            final int byCell = Integer.compare(cell, other.cell);
            return byCell != 0 ? byCell : Integer.compare(label, other.label);
        }
    }

    private static int[] relabel(final int[] labels, final int[] parent) {
        final boolean[] present = new boolean[parent.length];
        final int[] resolved = new int[labels.length];
        // Zero must stay the outside marker even when the crop holds no empty pixel.
        present[DisjointSets.find(parent, 0)] = true;
        for (int i = 0; i < labels.length; i++) {
            resolved[i] = DisjointSets.find(parent, labels[i]);
            present[resolved[i]] = true;
        }
        final int[] rank = new int[parent.length];
        int next = 0;
        for (int root = 0; root < parent.length; root++) {
            if (present[root]) {
                rank[root] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[resolved[i]];
        }
        return out;
    }

    private static int[] compactMasked(final int[] parent, final boolean[] mask, final int pixels) {
        final int[] root = new int[pixels];
        final boolean[] present = new boolean[pixels];
        for (int i = 0; i < pixels; i++) {
            if (!mask[i]) {
                continue;
            }
            root[i] = DisjointSets.find(parent, i);
            present[root[i]] = true;
        }
        final int[] rank = new int[pixels];
        // Region labels start at one so zero keeps one meaning: outside the silhouette.
        int next = 1;
        for (int i = 0; i < pixels; i++) {
            if (present[i]) {
                rank[i] = next++;
            }
        }
        final int[] out = new int[pixels];
        for (int i = 0; i < pixels; i++) {
            if (mask[i]) {
                out[i] = rank[root[i]];
            }
        }
        return out;
    }

    private static int join(final int[] parent, final int a, final int b) {
        if (a < b) {
            parent[b] = a;
            return a;
        }
        parent[a] = b;
        return b;
    }

    private static float[][] smoothedPlanes(final float[] rgb, final int width, final int height) {
        final int radius = (int) (GAUSSIAN_TRUNCATE * SMOOTHING_SIGMA + 0.5);
        final double[] kernel = new double[2 * radius + 1];
        double total = 0.0;
        for (int i = -radius; i <= radius; i++) {
            final double value = Math.exp(-(i * i) / (2.0 * SMOOTHING_SIGMA * SMOOTHING_SIGMA));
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

    /** Half-sample symmetric index mirroring, which keeps the silhouette edge unbiased. */
    private static int mirror(final int index, final int size) {
        if (index < 0) {
            return -index - 1;
        }
        if (index >= size) {
            return 2 * size - index - 1;
        }
        return index;
    }

    private static int[] orderByBucket(final char[] edgeBucket, final int[] bucketCounts, final int edgeCount) {
        final int[] offsets = new int[COST_BUCKETS];
        int running = 0;
        for (int i = 0; i < COST_BUCKETS; i++) {
            offsets[i] = running;
            running += bucketCounts[i];
        }
        final int[] order = new int[edgeCount];
        for (int edge = 0; edge < edgeCount; edge++) {
            order[offsets[edgeBucket[edge]]++] = edge;
        }
        return order;
    }

    private static int bucket(final double cost) {
        final int index = (int) (cost / COST_SPAN * COST_BUCKETS);
        return Math.max(0, Math.min(COST_BUCKETS - 1, index));
    }

    /** Precomputed integer displacement and 4-tap bilinear weights for one diagonal ridge tap pair. */
    private static final class DiagonalTap {

        final double stepX;
        final double stepY;
        final int fwdDx;
        final int fwdDy;
        final double fwdW00;
        final double fwdW10;
        final double fwdW01;
        final double fwdW11;
        final int bwdDx;
        final int bwdDy;
        final double bwdW00;
        final double bwdW10;
        final double bwdW01;
        final double bwdW11;

        DiagonalTap(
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
