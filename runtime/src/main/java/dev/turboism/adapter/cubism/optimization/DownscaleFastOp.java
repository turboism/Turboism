package dev.turboism.adapter.cubism.optimization;

import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.ALPHA_MASK_CHUNK_DIVISOR;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.GREY_RAMP_COL_STRIP_WIDTH;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.GREY_RAMP_THRESHOLD;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.INTERRUPT_CHECK_PIXEL_MASK;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.INTERRUPT_CHECK_ROW_MASK;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.LOW_ALPHA_PRUNE_THRESHOLD;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.MASK_ROW_CHUNK;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.NEIGHBORHOOD_CONTENT;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.NEIGHBORHOOD_EMPTY;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.NEIGHBOR_MAX_ALPHA_THRESHOLD;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.PARALLEL_FANOUT_COUNT;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.PARALLEL_PIXEL_THRESHOLD;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.PARALLEL_ROW_CHUNK;
import static dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp.RGB_MASK;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

/**
 * Provides bit-identical parallel premultiplied box downscaling matching {@code createReduced}.
 *
 * <p>Replaces the host's sequential double-nested box filter in {@code com.live2d.util.*.g}
 * while preserving exact integer truncation order and edge padding layout.</p>
 */
public final class DownscaleFastOp {

    private static final int PARALLEL_PIXEL_THRESHOLD = 262_144;
    private static final int ROW_STRIPE_SIZE = 64;
    private static final int INTERRUPT_CHECK_ROW_MASK = 63;
    private static final int ALPHA_MAX = 255;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;

    private static final AtomicLong PARALLEL_FANOUT_COUNT = new AtomicLong();

    private DownscaleFastOp() {}

    /**
     * Downscales packed {@code TYPE_INT_ARGB} pixels into {@code dst} with optional border padding.
     *
     * @param scale integer downscale factor per axis
     * @param src source ARGB pixel buffer
     * @param srcWidth source image width
     * @param srcHeight source image height
     * @param dst destination ARGB pixel buffer
     * @param dstWidth unpadded destination width
     * @param dstHeight unpadded destination height
     * @param padding border padding in destination pixels
     */
    public static void downscaleBox(
            final int scale,
            final int[] src,
            final int srcWidth,
            final int srcHeight,
            final int[] dst,
            final int dstWidth,
            final int dstHeight,
            final int padding) {
        downscaleBox(scale, src, srcWidth, srcHeight, dst, dstWidth, dstHeight, padding, true, false);
    }

    /**
     * Downscales packed {@code TYPE_INT_ARGB} pixels into {@code dst} with explicit control over
     * inner parallel fan-out.
     *
     * @param scale integer downscale factor per axis
     * @param src source ARGB pixel buffer
     * @param srcWidth source image width
     * @param srcHeight source image height
     * @param dst destination ARGB pixel buffer
     * @param dstWidth unpadded destination width
     * @param dstHeight unpadded destination height
     * @param padding border padding in destination pixels
     * @param allowInnerParallel {@code true} to allow inner parallel stream fan-out, {@code false} to run serially
     */
    public static void downscaleBox(
            final int scale,
            final int[] src,
            final int srcWidth,
            final int srcHeight,
            final int[] dst,
            final int dstWidth,
            final int dstHeight,
            final int padding,
            final boolean allowInnerParallel) {
        downscaleBox(scale, src, srcWidth, srcHeight, dst, dstWidth, dstHeight, padding, allowInnerParallel, false);
    }

    /**
     * Downscales packed {@code TYPE_INT_ARGB} pixels into {@code dst} with explicit inner-parallelism
     * and cooperative interruption controls.
     *
     * @param scale integer downscale factor per axis
     * @param src source ARGB pixel buffer
     * @param srcWidth source image width
     * @param srcHeight source image height
     * @param dst destination ARGB pixel buffer
     * @param dstWidth unpadded destination width
     * @param dstHeight unpadded destination height
     * @param padding border padding in destination pixels
     * @param allowInnerParallel {@code true} to allow inner parallel stream fan-out, {@code false} to run serially
     * @param checkInterrupt {@code true} to exit early when the calling thread is interrupted
     */
    public static void downscaleBox(
            final int scale,
            final int[] src,
            final int srcWidth,
            final int srcHeight,
            final int[] dst,
            final int dstWidth,
            final int dstHeight,
            final int padding,
            final boolean allowInnerParallel,
            final boolean checkInterrupt) {
        final Thread interruptTarget = checkInterrupt ? Thread.currentThread() : null;
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        Arrays.fill(dst, 0);
        if (dstWidth <= 0 || dstHeight <= 0 || scale <= 0) {
            return;
        }
        final int stride = dstWidth + padding * 2;
        final int kernelArea = scale * scale;
        if (!allowInnerParallel
                || (long) srcWidth * srcHeight < PARALLEL_PIXEL_THRESHOLD
                || dstHeight < ROW_STRIPE_SIZE) {
            processBand(
                    0,
                    dstHeight,
                    scale,
                    kernelArea,
                    src,
                    srcWidth,
                    srcHeight,
                    dst,
                    dstWidth,
                    stride,
                    padding,
                    interruptTarget);
            return;
        }
        final int bandCount = (dstHeight + ROW_STRIPE_SIZE - 1) / ROW_STRIPE_SIZE;
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int yStart = band * ROW_STRIPE_SIZE;
            final int yEnd = Math.min(dstHeight, yStart + ROW_STRIPE_SIZE);
            processBand(
                    yStart,
                    yEnd,
                    scale,
                    kernelArea,
                    src,
                    srcWidth,
                    srcHeight,
                    dst,
                    dstWidth,
                    stride,
                    padding,
                    interruptTarget);
        });
    }

    static long parallelFanoutCountForTest() {
        return PARALLEL_FANOUT_COUNT.get();
    }

    private static void processBand(
            final int yStart,
            final int yEnd,
            final int scale,
            final int kernelArea,
            final int[] src,
            final int srcWidth,
            final int srcHeight,
            final int[] dst,
            final int dstWidth,
            final int stride,
            final int padding,
            final Thread interruptTarget) {
        final int maxSrcX = srcWidth - 1;
        final int maxSrcY = srcHeight - 1;
        for (int dy = yStart; dy < yEnd; dy++) {
            if (interruptTarget != null
                    && ((dy - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int dstRowBase = (dy + padding) * stride + padding;
            final int sy0 = dy * scale;
            final int sy1 = Math.min(sy0 + scale - 1, maxSrcY);
            for (int dx = 0; dx < dstWidth; dx++) {
                final int sx0 = dx * scale;
                final int sx1 = Math.min(sx0 + scale - 1, maxSrcX);
                int sumA = 0;
                int sumR = 0;
                int sumG = 0;
                int sumB = 0;
                int sampleCount = 0;
                int weightSum = 0;
                for (int sy = sy0; sy <= sy1; sy++) {
                    final int srcRowBase = sy * srcWidth;
                    for (int sx = sx0; sx <= sx1; sx++) {
                        final int px = src[srcRowBase + sx];
                        final int a = (px >>> SHIFT_ALPHA) & BYTE_MASK;
                        final int r = (px >>> SHIFT_RED) & BYTE_MASK;
                        final int g = (px >>> SHIFT_GREEN) & BYTE_MASK;
                        final int b = px & BYTE_MASK;
                        sumA += a;
                        sumR += (r * a) / ALPHA_MAX;
                        sumG += (g * a) / ALPHA_MAX;
                        sumB += (b * a) / ALPHA_MAX;
                        sampleCount++;
                        weightSum += a;
                    }
                }
                final int outPixel;
                if (weightSum != 0 && sampleCount != 0) {
                    final int outA = sumA / kernelArea;
                    final int outR = (sumR * ALPHA_MAX) / weightSum;
                    final int outG = (sumG * ALPHA_MAX) / weightSum;
                    final int outB = (sumB * ALPHA_MAX) / weightSum;
                    outPixel = (outA << SHIFT_ALPHA) | (outR << SHIFT_RED) | (outG << SHIFT_GREEN) | outB;
                } else {
                    outPixel = 0;
                }
                dst[dstRowBase + dx] = outPixel;
            }
        }
    }

    static void applyGreyRamp(
            final int[] pixels,
            final int width,
            final int height,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        final boolean canParallel = allowInnerParallel && (long) width * height >= PARALLEL_PIXEL_THRESHOLD;
        final int rowChunks = (height + PARALLEL_ROW_CHUNK - 1) / PARALLEL_ROW_CHUNK;
        if (canParallel && rowChunks > 1) {
            PARALLEL_FANOUT_COUNT.incrementAndGet();
            IntStream.range(0, rowChunks).parallel().forEach(chunk -> {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                final int y0 = chunk * PARALLEL_ROW_CHUNK;
                final int y1 = Math.min(height, y0 + PARALLEL_ROW_CHUNK);
                applyGreyRampHorizontalRange(pixels, width, y0, y1, interruptTarget);
            });
        } else {
            applyGreyRampHorizontalRange(pixels, width, 0, height, interruptTarget);
        }
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }

        final int colStrips = (width + GREY_RAMP_COL_STRIP_WIDTH - 1) / GREY_RAMP_COL_STRIP_WIDTH;
        if (canParallel && colStrips > 1) {
            PARALLEL_FANOUT_COUNT.incrementAndGet();
            IntStream.range(0, colStrips).parallel().forEach(strip -> {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                final int x0 = strip * GREY_RAMP_COL_STRIP_WIDTH;
                final int x1 = Math.min(width, x0 + GREY_RAMP_COL_STRIP_WIDTH);
                applyGreyRampVerticalStrip(pixels, width, height, x0, x1, interruptTarget);
            });
        } else {
            for (int strip = 0; strip < colStrips; strip++) {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                final int x0 = strip * GREY_RAMP_COL_STRIP_WIDTH;
                final int x1 = Math.min(width, x0 + GREY_RAMP_COL_STRIP_WIDTH);
                applyGreyRampVerticalStrip(pixels, width, height, x0, x1, interruptTarget);
            }
        }
    }

    static void applyGreyRampHorizontalRange(
            final int[] pixels, final int width, final int yStart, final int yEnd, final Thread interruptTarget) {
        for (int y = yStart; y < yEnd; y++) {
            if (interruptTarget != null
                    && ((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int rowBase = y * width;
            int val = 0;
            for (int x = 0; x < width; x++) {
                val = stepGreyRampAt(pixels, rowBase + x, val);
            }
            val = 0;
            for (int x = width - 1; x >= 0; x--) {
                val = stepGreyRampAt(pixels, rowBase + x, val);
            }
        }
    }

    static void applyGreyRampVerticalStrip(
            final int[] pixels,
            final int width,
            final int height,
            final int xStart,
            final int xEnd,
            final Thread interruptTarget) {
        final int stripWidth = xEnd - xStart;
        if (stripWidth <= 0) {
            return;
        }
        final int[] colVal = new int[stripWidth];
        // Sweep rows sequentially inside each column strip to avoid power-of-2 L1 cache-set thrashing.
        for (int y = 0; y < height; y++) {
            if (interruptTarget != null && (y & INTERRUPT_CHECK_ROW_MASK) == 0 && interruptTarget.isInterrupted()) {
                return;
            }
            final int rowBase = y * width + xStart;
            for (int i = 0; i < stripWidth; i++) {
                colVal[i] = stepGreyRampAt(pixels, rowBase + i, colVal[i]);
            }
        }
        Arrays.fill(colVal, 0);
        for (int y = height - 1; y >= 0; y--) {
            if (interruptTarget != null && (y & INTERRUPT_CHECK_ROW_MASK) == 0 && interruptTarget.isInterrupted()) {
                return;
            }
            final int rowBase = y * width + xStart;
            for (int i = 0; i < stripWidth; i++) {
                colVal[i] = stepGreyRampAt(pixels, rowBase + i, colVal[i]);
            }
        }
    }

    static int stepGreyRampAt(final int[] pixels, final int idx, int val) {
        final int cur = pixels[idx];
        final int curA = (cur >>> SHIFT_ALPHA) & BYTE_MASK;
        val--;
        if (curA < GREY_RAMP_THRESHOLD) {
            if (curA < val) {
                final int nextA = Math.max(1, val);
                pixels[idx] = (nextA << SHIFT_ALPHA) | (cur & RGB_MASK);
            } else if (curA == 0) {
                pixels[idx] = (1 << SHIFT_ALPHA) | (cur & RGB_MASK);
            }
        }
        if (val < curA) {
            val = curA;
        }
        if (val > GREY_RAMP_THRESHOLD) {
            val = GREY_RAMP_THRESHOLD;
        }
        return val;
    }

    static int[] buildInwardSpiralOffsets(final int radius) {
        final int[] offsets = new int[(radius * 2 + 3) * (radius * 2 + 3) * 2];
        int pos = 0;
        int xMin = -radius;
        int xMax = radius;
        int yMin = -radius;
        int yMax = radius;
        int x = xMin;
        int y = yMin;
        yMin++;
        while (true) {
            for (; x <= xMax; x++) {
                offsets[pos++] = x;
                offsets[pos++] = y;
            }
            if (yMin == yMax && xMin == xMax) {
                break;
            }
            xMax--;
            for (; y <= yMax; y++) {
                offsets[pos++] = x;
                offsets[pos++] = y;
            }
            if (yMin == yMax && xMin == xMax) {
                break;
            }
            yMax--;
            for (; x >= xMin; x--) {
                offsets[pos++] = x;
                offsets[pos++] = y;
            }
            if (yMin == yMax && xMin == xMax) {
                break;
            }
            xMin++;
            for (; y >= yMin; y--) {
                offsets[pos++] = x;
                offsets[pos++] = y;
            }
            if (yMin == yMax && xMin == xMax) {
                break;
            }
            yMin++;
        }
        return Arrays.copyOf(offsets, pos);
    }

    /**
     * Precomputes the flat index delta of every spiral layer so interior pixels sample {@code src}
     * without coordinate arithmetic or bounds checks.
     *
     * @param offsets interleaved {@code dx, dy} pairs of the host spiral order
     * @param layerCount number of spiral layers
     * @param width source width in pixels
     * @return per-layer delta that maps {@code src[center - delta]} to the layer sample
     */
    static int[] buildLayerIndexDeltas(final int[] offsets, final int layerCount, final int width) {
        final int[] deltas = new int[layerCount];
        for (int layer = 0; layer < layerCount; layer++) {
            deltas[layer] = (offsets[(layer << 1) + 1] * width) + offsets[layer << 1];
        }
        return deltas;
    }

    /**
     * Resolves the largest Chebyshev reach of the host spiral so the skip mask covers every sample.
     */
    static int resolveSpiralExtent(final int[] offsets, final int layerCount) {
        int extent = 0;
        for (int layer = 0; layer < layerCount; layer++) {
            final int reach = Math.max(Math.abs(offsets[layer << 1]), Math.abs(offsets[(layer << 1) + 1]));
            if (reach > extent) {
                extent = reach;
            }
        }
        return extent;
    }

    /**
     * Marks every pixel whose clipped square source window of half-width {@code extent} holds no
     * non-zero alpha sample.
     *
     * <p>Such a pixel cannot observe any spiral sample, so dilation leaves it at the fill color with
     * no semi-transparent layer, and the stock alpha mask leaves the fill color untouched. Callers
     * therefore reuse this mask to skip per-pixel work with identical output.</p>
     *
     * @param extent Chebyshev reach in pixels of the sampling window
     * @return mask holding {@link #NEIGHBORHOOD_EMPTY} or {@link #NEIGHBORHOOD_CONTENT} per pixel
     */
    static byte[] buildNeighborhoodMask(
            final int[] src,
            final int width,
            final int height,
            final int extent,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        final int pixelCount = width * height;
        final byte[] mask = new byte[pixelCount];
        final int ringRows = (extent << 1) + 1;
        if (!allowInnerParallel || (long) pixelCount < PARALLEL_PIXEL_THRESHOLD || height < MASK_ROW_CHUNK) {
            final byte[] ring = new byte[ringRows * width];
            final int[] columnCounts = new int[width];
            buildBandMask(src, mask, ring, columnCounts, width, height, extent, 0, height, 0, interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return null;
            }
            return mask;
        }
        final int bandCount = (height + MASK_ROW_CHUNK - 1) / MASK_ROW_CHUNK;
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int y0 = band * MASK_ROW_CHUNK;
            final int y1 = Math.min(height, y0 + MASK_ROW_CHUNK);
            final byte[] ring = new byte[ringRows * width];
            final int[] columnCounts = new int[width];
            buildBandMask(src, mask, ring, columnCounts, width, height, extent, y0, y1, 0, interruptTarget);
        });
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return null;
        }
        return mask;
    }

    /**
     * Computes horizontal and vertical alpha-presence dilation for rows {@code [yStart, yEnd)}
     * using a sliding ring buffer of {@code 2 * extent + 1} rows, writing into {@code dstMask}
     * offset by {@code maskRowOrigin}.
     */
    static void buildBandMask(
            final int[] src,
            final byte[] dstMask,
            final byte[] ring,
            final int[] columnCounts,
            final int width,
            final int height,
            final int extent,
            final int yStart,
            final int yEnd,
            final int maskRowOrigin,
            final Thread interruptTarget) {
        final int ringRows = (extent << 1) + 1;
        Arrays.fill(columnCounts, 0);
        final int firstRow = Math.max(0, yStart - extent);
        final int lastInitRow = Math.min(height - 1, yStart + extent);
        for (int r = firstRow; r <= lastInitRow; r++) {
            final int slotBase = (r % ringRows) * width;
            computeHorizontalPresenceRow(src, ring, slotBase, width, extent, r);
            for (int x = 0; x < width; x++) {
                columnCounts[x] += ring[slotBase + x];
            }
        }
        for (int y = yStart; y < yEnd; y++) {
            if (interruptTarget != null
                    && ((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int dstBase = (y - maskRowOrigin) * width;
            for (int x = 0; x < width; x++) {
                dstMask[dstBase + x] = columnCounts[x] > 0 ? NEIGHBORHOOD_CONTENT : NEIGHBORHOOD_EMPTY;
            }
            // Subtract leavingRow before writing enteringRow because (y + extent + 1) - (y - extent) == ringRows.
            final int leavingRow = y - extent;
            if (leavingRow >= 0) {
                final int leavingBase = (leavingRow % ringRows) * width;
                for (int x = 0; x < width; x++) {
                    columnCounts[x] -= ring[leavingBase + x];
                }
            }
            final int enteringRow = y + extent + 1;
            if (enteringRow < height) {
                final int enteringBase = (enteringRow % ringRows) * width;
                computeHorizontalPresenceRow(src, ring, enteringBase, width, extent, enteringRow);
                for (int x = 0; x < width; x++) {
                    columnCounts[x] += ring[enteringBase + x];
                }
            }
        }
    }

    static void computeHorizontalPresenceRow(
            final int[] src, final byte[] ring, final int dstBase, final int width, final int extent, final int y) {
        final int headEnd = Math.min(extent, width - 1);
        final int rowBase = y * width;
        int contentCount = 0;
        for (int x = 0; x <= headEnd; x++) {
            if ((src[rowBase + x] >>> SHIFT_ALPHA) != 0) {
                contentCount++;
            }
        }
        for (int x = 0; x < width; x++) {
            ring[dstBase + x] = contentCount > 0 ? NEIGHBORHOOD_CONTENT : NEIGHBORHOOD_EMPTY;
            final int entering = x + extent + 1;
            if (entering < width && (src[rowBase + entering] >>> SHIFT_ALPHA) != 0) {
                contentCount++;
            }
            final int leaving = x - extent;
            if (leaving >= 0 && (src[rowBase + leaving] >>> SHIFT_ALPHA) != 0) {
                contentCount--;
            }
        }
    }

    /**
     * Immutable sampling plan for the host spiral dilation order.
     */
    static final class SpiralPlan {
        final int[] indexDeltas;
        final int[] offsets;
        final int layerCount;
        final int extent;

        private SpiralPlan(final int[] indexDeltas, final int[] offsets, final int layerCount, final int extent) {
            this.indexDeltas = indexDeltas;
            this.offsets = offsets;
            this.layerCount = layerCount;
            this.extent = extent;
        }

        static SpiralPlan create(final int radius, final int width) {
            final int[] offsets = buildInwardSpiralOffsets(radius);
            final int layerCount = offsets.length / 2;
            return new SpiralPlan(
                    buildLayerIndexDeltas(offsets, layerCount, width),
                    offsets,
                    layerCount,
                    resolveSpiralExtent(offsets, layerCount));
        }
    }

    static void applyStockAlphaMask(
            final int[] src,
            final int[] tmp,
            final int width,
            final int height,
            final byte[] neighborhoodMask,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        final int pixelCount = width * height;
        if (!allowInnerParallel || (long) pixelCount < PARALLEL_PIXEL_THRESHOLD) {
            applyStockAlphaMaskRange(src, tmp, width, height, neighborhoodMask, 0, 0, pixelCount, interruptTarget);
            return;
        }
        final int chunkPixels =
                Math.max(PARALLEL_PIXEL_THRESHOLD / ALPHA_MASK_CHUNK_DIVISOR, width * PARALLEL_ROW_CHUNK);
        final int chunkCount = (pixelCount + chunkPixels - 1) / chunkPixels;
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, chunkCount).parallel().forEach(chunk -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int start = chunk * chunkPixels;
            final int end = Math.min(pixelCount, start + chunkPixels);
            applyStockAlphaMaskRange(src, tmp, width, height, neighborhoodMask, 0, start, end, interruptTarget);
        });
    }

    static void applyStockAlphaMaskRange(
            final int[] src,
            final int[] tmp,
            final int width,
            final int height,
            final byte[] neighborhoodMask,
            final int tmpBaseOffset,
            final int start,
            final int end,
            final Thread interruptTarget) {
        for (int i = start; i < end; i++) {
            if (interruptTarget != null
                    && ((i - start) & INTERRUPT_CHECK_PIXEL_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int localIdx = i - tmpBaseOffset;
            if (neighborhoodMask[localIdx] == NEIGHBORHOOD_EMPTY) {
                // An empty window already holds the fill color with zero alpha, so the mask is a no-op.
                continue;
            }
            final int spx = src[i];
            final int a = (spx >>> SHIFT_ALPHA) & BYTE_MASK;
            if (a == 0) {
                tmp[localIdx] &= RGB_MASK;
            } else if (a < LOW_ALPHA_PRUNE_THRESHOLD
                    && maxEightNeighborAlpha(src, i % width, i / height, width, height)
                            > NEIGHBOR_MAX_ALPHA_THRESHOLD) {
                tmp[localIdx] &= RGB_MASK;
            } else {
                tmp[localIdx] = spx;
            }
        }
    }

    static int maxEightNeighborAlpha(final int[] src, final int cx, final int cy, final int width, final int height) {
        int maxAlpha = 0;
        for (int y = cy - 1; y <= cy + 1; y++) {
            if (y < 0 || y >= height) {
                continue;
            }
            final int rowBase = y * width;
            for (int x = cx - 1; x <= cx + 1; x++) {
                if (x < 0 || x >= width) {
                    continue;
                }
                if (x == cx && y == cy) {
                    continue;
                }
                final int neighborAlpha = (src[rowBase + x] >>> SHIFT_ALPHA) & BYTE_MASK;
                if (neighborAlpha > maxAlpha) {
                    maxAlpha = neighborAlpha;
                }
            }
        }
        return maxAlpha;
    }
}
