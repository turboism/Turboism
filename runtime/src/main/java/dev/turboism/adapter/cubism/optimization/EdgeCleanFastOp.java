package dev.turboism.adapter.cubism.optimization;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

/**
 * Provides thread-safe, bit-identical fast edge cleaning for {@code jp.noids.graphics.h.a}.
 *
 * <p>Replaces 49 full-frame {@code Graphics2D.drawImage} passes and shared static median buffers
 * with direct packed-int operations, falling back to native Java2D only on a compact strip of
 * non-occluded semi-transparent pixels to guarantee exact rounding parity.</p>
 *
 * <p>A separable presence mask marks pixels whose sampling window holds no non-zero alpha sample.
 * Those pixels provably resolve to the fill color, so the spiral, mask, and median passes skip them
 * without changing a single output bit.</p>
 */
public final class EdgeCleanFastOp {

    private static final int FILL_GREY = 0x00808080;
    private static final int FILL_WHITE = 0x00FFFFFF;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int BYTE_MASK = 0xFF;
    private static final int ALPHA_OPAQUE = 255;
    private static final int LOW_ALPHA_PRUNE_THRESHOLD = 5;
    private static final int NEIGHBOR_MAX_ALPHA_THRESHOLD = 50;
    private static final int UNBLEND_ALPHA_CUTOFF = 64;
    private static final float HALF_ROUND = 0.5f;
    private static final int MEDIAN_WINDOW_LEN = 9;
    private static final int MEDIAN_FILLED_SAMPLES = 6;
    private static final int MEDIAN_MID_INDEX = 4;
    private static final int COMPACT_STRIP_WIDTH = 128;
    private static final int MIN_CACHED_STRIP_HEIGHT = 16;
    private static final int MAX_CACHED_STRIP_HEIGHT = 256;
    private static final int COMPOSITE_CHUNK_PIXELS = 65_536;
    private static final int GREY_RAMP_THRESHOLD = 10;
    private static final int GREY_RAMP_COL_STRIP_WIDTH = 512;
    private static final int PARALLEL_PIXEL_THRESHOLD = 65_536;
    private static final int PARALLEL_ROW_CHUNK = 64;
    private static final int INTERRUPT_CHECK_ROW_MASK = 63;
    private static final int INTERRUPT_CHECK_PIXEL_MASK = 4095;
    private static final int INITIAL_SEMI_BUFFER_CAPACITY = 256;
    private static final int GROWTH_SHIFT = 1;
    private static final int MIN_MEDIAN_DIMENSION = 2;
    private static final int ALPHA_MASK_CHUNK_DIVISOR = 4;
    private static final int MEDIAN_MARGIN_PIXELS = 1;
    private static final int MASK_ROW_CHUNK = 256;
    private static final byte NEIGHBORHOOD_EMPTY = 0;
    private static final byte NEIGHBORHOOD_CONTENT = 1;
    private static final float ONE_FLOAT = 1.0f;
    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;

    private static final ThreadLocal<MedianScratch> MEDIAN_SCRATCH = ThreadLocal.withInitial(MedianScratch::new);
    private static final ThreadLocal<SoftReference<SemiCompositeScratch>> SEMI_COMPOSITE_SCRATCH = new ThreadLocal<>();
    private static final AtomicLong PARALLEL_FANOUT_COUNT = new AtomicLong();
    private static final AtomicLong WHITE_BAND_SCRATCH_ALLOCATION_COUNT = new AtomicLong();

    private EdgeCleanFastOp() {}

    /**
     * Cleans matte fringes on {@code source} using spiral dilation, median smoothing, and unblend.
     *
     * @param source input {@code BufferedImage}
     * @param radius spiral dilation radius in pixels
     * @param greyFill {@code true} to initialize transparent background grey, {@code false} white
     * @return cleaned {@code TYPE_INT_ARGB} image, or {@code null} when fallback to host is needed
     */
    public static BufferedImage fastCleanEdges(final BufferedImage source, final int radius, final boolean greyFill) {
        return fastCleanEdges(source, radius, greyFill, true);
    }

    /**
     * Cleans matte fringes on {@code source} with explicit control over inner parallel fan-out.
     *
     * <p>Callers already parallelizing across independent layers (such as PSD import workers) pass
     * {@code allowInnerParallel = false} to execute every stage sequentially on the calling thread
     * without submitting tasks to {@code ForkJoinPool.commonPool()}.</p>
     *
     * @param source input {@code BufferedImage}
     * @param radius spiral dilation radius in pixels
     * @param greyFill {@code true} to initialize transparent background grey, {@code false} white
     * @param allowInnerParallel {@code true} to allow inner parallel stream fan-out, {@code false} to run serially
     * @return cleaned {@code TYPE_INT_ARGB} image, or {@code null} when fallback to host is needed
     */
    public static BufferedImage fastCleanEdges(
            final BufferedImage source, final int radius, final boolean greyFill, final boolean allowInnerParallel) {
        if (radius <= 0) {
            return null;
        }
        final int[] src = FastPngEncoder.extractIntArgbData(source);
        if (src == null) {
            return null;
        }
        final int width = source.getWidth();
        final int height = source.getHeight();
        final BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] out = ((DataBufferInt) result.getRaster().getDataBuffer()).getData();
        cleanPixels(src, width, height, radius, greyFill, out, allowInnerParallel);
        return result;
    }

    /**
     * Executes bit-identical edge cleaning on raw packed {@code 0xAARRGGBB} pixel arrays.
     *
     * <p>Atlas pages allocate one presence mask byte and one working pixel buffer per call, so the
     * caller keeps the source buffer read-only and the output buffer caller-owned.</p>
     *
     * @param src input packed ARGB pixels
     * @param width image width in pixels
     * @param height image height in pixels
     * @param radius spiral dilation radius
     * @param greyFill background RGB mode matching host boolean flag
     * @param out preallocated output buffer of at least {@code width * height} ints
     */
    public static void cleanPixels(
            final int[] src,
            final int width,
            final int height,
            final int radius,
            final boolean greyFill,
            final int[] out) {
        cleanPixels(src, width, height, radius, greyFill, out, true, false);
    }

    /**
     * Executes bit-identical edge cleaning on raw packed {@code 0xAARRGGBB} pixel arrays with
     * explicit control over inner parallel fan-out.
     *
     * @param src input packed ARGB pixels
     * @param width image width in pixels
     * @param height image height in pixels
     * @param radius spiral dilation radius
     * @param greyFill background RGB mode matching host boolean flag
     * @param out preallocated output buffer of at least {@code width * height} ints
     * @param allowInnerParallel {@code true} to allow inner parallel stream fan-out, {@code false} to run serially
     */
    public static void cleanPixels(
            final int[] src,
            final int width,
            final int height,
            final int radius,
            final boolean greyFill,
            final int[] out,
            final boolean allowInnerParallel) {
        cleanPixels(src, width, height, radius, greyFill, out, allowInnerParallel, false);
    }

    /**
     * Executes bit-identical edge cleaning on raw packed {@code 0xAARRGGBB} pixel arrays with
     * explicit inner-parallelism and cooperative interruption controls.
     *
     * @param src input packed ARGB pixels
     * @param width image width in pixels
     * @param height image height in pixels
     * @param radius spiral dilation radius
     * @param greyFill background RGB mode matching host boolean flag
     * @param out preallocated output buffer of at least {@code width * height} ints
     * @param allowInnerParallel {@code true} to allow inner parallel stream fan-out, {@code false} to run serially
     * @param checkInterrupt {@code true} to exit early when the calling thread is interrupted
     */
    public static void cleanPixels(
            final int[] src,
            final int width,
            final int height,
            final int radius,
            final boolean greyFill,
            final int[] out,
            final boolean allowInnerParallel,
            final boolean checkInterrupt) {
        final Thread interruptTarget = checkInterrupt ? Thread.currentThread() : null;
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        final SpiralPlan plan = SpiralPlan.create(radius, width);
        final int fillColor = greyFill ? FILL_GREY : FILL_WHITE;
        // The white mode skips the median pass on empty pixels, so its mask must also cover the 3x3
        // median window. The grey ramp rewrites every empty pixel, so the grey mode needs no margin.
        final int maskExtent = greyFill ? plan.extent : plan.extent + MEDIAN_MARGIN_PIXELS;
        if (!greyFill) {
            cleanWhitePixelsBanded(src, width, height, plan, maskExtent, out, allowInnerParallel, interruptTarget);
            return;
        }
        final int pixelCount = width * height;
        final byte[] neighborhoodMask =
                buildNeighborhoodMask(src, width, height, maskExtent, allowInnerParallel, interruptTarget);
        if (neighborhoodMask == null || (interruptTarget != null && interruptTarget.isInterrupted())) {
            return;
        }
        final int[] tmp = new int[pixelCount];

        dilateSpiral(src, width, height, plan, fillColor, neighborhoodMask, tmp, allowInnerParallel, interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        applyStockAlphaMask(src, tmp, width, height, neighborhoodMask, allowInnerParallel, interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        applyGreyRamp(tmp, width, height, allowInnerParallel, interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        applyMedianAndUnblend(tmp, width, height, null, fillColor, out, allowInnerParallel, interruptTarget);
    }

    /**
     * Default interior row count processed per horizontal white-background edge-clean band.
     */
    public static final int WHITE_BAND_ROWS = PARALLEL_ROW_CHUNK;

    /**
     * Prepares an immutable plan for streaming white-background edge cleaning over arbitrary
     * contiguous row bands {@code [bandStart, bandEnd)} without allocating a full-frame output
     * buffer.
     *
     * @param src read-only packed {@code 0xAARRGGBB} source pixels
     * @param width image width in pixels
     * @param height image height in pixels
     * @param radius spiral dilation radius in pixels
     * @return reusable white-background band plan
     */
    public static WhiteBandPlan prepareWhiteBandPlan(
            final int[] src, final int width, final int height, final int radius) {
        final SpiralPlan plan = SpiralPlan.create(radius, width);
        final int maskExtent = plan.extent + MEDIAN_MARGIN_PIXELS;
        return new WhiteBandPlan(src, width, height, plan, maskExtent);
    }

    /**
     * Streams the default white-background edge clean in horizontal bands aligned to
     * {@link #PARALLEL_ROW_CHUNK} so full-frame {@code rowPresence}, {@code neighborhoodMask},
     * and {@code tmp} arrays are never allocated.
     */
    private static void cleanWhitePixelsBanded(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int maskExtent,
            final int[] out,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        if (height <= MIN_MEDIAN_DIMENSION || width <= MIN_MEDIAN_DIMENSION) {
            cleanWhiteDegenerateBanded(src, width, height, plan, maskExtent, out, interruptTarget);
            return;
        }
        final int rowCount = height - MIN_MEDIAN_DIMENSION;
        final int bandCount = (rowCount + PARALLEL_ROW_CHUNK - 1) / PARALLEL_ROW_CHUNK;
        final int maxTmpRows = Math.min(height, PARALLEL_ROW_CHUNK + MIN_MEDIAN_DIMENSION);
        final boolean bandedReset = (long) width * height >= PARALLEL_PIXEL_THRESHOLD && height >= PARALLEL_ROW_CHUNK;
        if (allowInnerParallel && bandedReset) {
            PARALLEL_FANOUT_COUNT.incrementAndGet();
            final ForkJoinPool currentPool = ForkJoinTask.getPool();
            final int poolParallelism =
                    currentPool != null ? currentPool.getParallelism() : ForkJoinPool.getCommonPoolParallelism();
            // Bound scratch allocations to active pool parallelism instead of total band count.
            final int workerCount = Math.min(bandCount, Math.max(1, poolParallelism + 1));
            final AtomicInteger nextBand = new AtomicInteger(0);
            IntStream.range(0, workerCount).parallel().forEach(worker -> {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                int band = nextBand.getAndIncrement();
                if (band >= bandCount) {
                    return;
                }
                final WhiteBandScratch bandScratch = new WhiteBandScratch(width, maxTmpRows, maskExtent);
                while (band < bandCount) {
                    if (interruptTarget != null && interruptTarget.isInterrupted()) {
                        return;
                    }
                    final int y0 = 1 + band * PARALLEL_ROW_CHUNK;
                    final int y1 = Math.min(height - 1, y0 + PARALLEL_ROW_CHUNK);
                    processWhiteBand(
                            src, width, height, plan, maskExtent, y0, y1, out, true, bandScratch, interruptTarget);
                    band = nextBand.getAndIncrement();
                }
            });
            return;
        }
        final WhiteBandScratch bandScratch = new WhiteBandScratch(width, maxTmpRows, maskExtent);
        for (int band = 0; band < bandCount; band++) {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int y0 = 1 + band * PARALLEL_ROW_CHUNK;
            final int y1 = Math.min(height - 1, y0 + PARALLEL_ROW_CHUNK);
            processWhiteBand(
                    src, width, height, plan, maskExtent, y0, y1, out, bandedReset, bandScratch, interruptTarget);
        }
    }

    private static void cleanWhiteDegenerateBanded(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int maskExtent,
            final int[] out,
            final Thread interruptTarget) {
        final int maxBandRows = Math.min(height, PARALLEL_ROW_CHUNK);
        final WhiteBandScratch scratch = new WhiteBandScratch(width, maxBandRows, maskExtent);
        for (int y0 = 0; y0 < height; y0 += PARALLEL_ROW_CHUNK) {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int y1 = Math.min(height, y0 + PARALLEL_ROW_CHUNK);
            final int tmpBaseOffset = y0 * width;
            buildBandMask(
                    src,
                    scratch.bandMask,
                    scratch.ring,
                    scratch.columnCounts,
                    width,
                    height,
                    maskExtent,
                    y0,
                    y1,
                    y0,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            scratch.semi.reset();
            dilateSpiralBand(
                    src,
                    width,
                    height,
                    plan,
                    FILL_WHITE,
                    scratch.bandMask,
                    scratch.bandTmp,
                    y0,
                    y1,
                    y0,
                    scratch.semi,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            if (scratch.semi.size > 0) {
                compositeSemiTransparentViaJava2d(
                        src,
                        width,
                        height,
                        plan,
                        scratch.bandTmp,
                        tmpBaseOffset,
                        scratch.semi.indices,
                        scratch.semi.startLayers,
                        scratch.semi.size,
                        false,
                        interruptTarget);
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
            }
            applyStockAlphaMaskRange(
                    src,
                    scratch.bandTmp,
                    width,
                    height,
                    scratch.bandMask,
                    tmpBaseOffset,
                    tmpBaseOffset,
                    y1 * width,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            System.arraycopy(scratch.bandTmp, 0, out, tmpBaseOffset, (y1 - y0) * width);
        }
    }

    private static void processWhiteBand(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int maskExtent,
            final int y0,
            final int y1,
            final int[] out,
            final boolean resetTailScratch,
            final WhiteBandScratch scratch,
            final Thread interruptTarget) {
        final int tmpStart = y0 - 1;
        final int tmpEnd = y1 + 1;
        final int tmpBaseOffset = tmpStart * width;

        buildBandMask(
                src,
                scratch.bandMask,
                scratch.ring,
                scratch.columnCounts,
                width,
                height,
                maskExtent,
                tmpStart,
                tmpEnd,
                tmpStart,
                interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        scratch.semi.reset();
        dilateSpiralBand(
                src,
                width,
                height,
                plan,
                FILL_WHITE,
                scratch.bandMask,
                scratch.bandTmp,
                tmpStart,
                tmpEnd,
                tmpStart,
                scratch.semi,
                interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        if (scratch.semi.size > 0) {
            compositeSemiTransparentViaJava2d(
                    src,
                    width,
                    height,
                    plan,
                    scratch.bandTmp,
                    tmpBaseOffset,
                    scratch.semi.indices,
                    scratch.semi.startLayers,
                    scratch.semi.size,
                    false,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
        }
        applyStockAlphaMaskRange(
                src,
                scratch.bandTmp,
                width,
                height,
                scratch.bandMask,
                tmpBaseOffset,
                tmpBaseOffset,
                tmpEnd * width,
                interruptTarget);
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }
        if (y0 == 1) {
            System.arraycopy(scratch.bandTmp, 0, out, 0, width);
        }
        if (y1 == height - 1) {
            System.arraycopy(scratch.bandTmp, (height - 1 - tmpStart) * width, out, (height - 1) * width, width);
        }
        applyMedianAndUnblendRows(
                y0,
                y1,
                scratch.bandTmp,
                tmpStart,
                width,
                scratch.bandMask,
                FILL_WHITE & RGB_MASK,
                out,
                0,
                resetTailScratch,
                interruptTarget);
    }

    static long parallelFanoutCountForTest() {
        return PARALLEL_FANOUT_COUNT.get();
    }

    static long whiteBandScratchAllocationCountForTest() {
        return WHITE_BAND_SCRATCH_ALLOCATION_COUNT.get();
    }

    static int cachedSemiStripHeightForTest() {
        final SoftReference<SemiCompositeScratch> ref = SEMI_COMPOSITE_SCRATCH.get();
        final SemiCompositeScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.stripHeight : 0;
    }

    static int cachedSemiStripAllocationsForTest() {
        final SoftReference<SemiCompositeScratch> ref = SEMI_COMPOSITE_SCRATCH.get();
        final SemiCompositeScratch scratch = ref != null ? ref.get() : null;
        return scratch != null ? scratch.allocationCount : 0;
    }

    static void clearSemiCompositeScratchForTest() {
        final SoftReference<SemiCompositeScratch> ref = SEMI_COMPOSITE_SCRATCH.get();
        final SemiCompositeScratch scratch = ref != null ? ref.get() : null;
        if (scratch != null) {
            scratch.release();
        }
        SEMI_COMPOSITE_SCRATCH.remove();
    }

    private static SemiCompositeScratch acquireSemiCompositeScratch() {
        final SoftReference<SemiCompositeScratch> ref = SEMI_COMPOSITE_SCRATCH.get();
        SemiCompositeScratch scratch = ref != null ? ref.get() : null;
        if (scratch == null) {
            scratch = new SemiCompositeScratch();
            SEMI_COMPOSITE_SCRATCH.set(new SoftReference<>(scratch));
        }
        return scratch;
    }

    private static void applyGreyRamp(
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

    private static void applyGreyRampHorizontalRange(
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

    private static void applyGreyRampVerticalStrip(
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

    private static int stepGreyRampAt(final int[] pixels, final int idx, int val) {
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

    private static int[] buildInwardSpiralOffsets(final int radius) {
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
    private static int[] buildLayerIndexDeltas(final int[] offsets, final int layerCount, final int width) {
        final int[] deltas = new int[layerCount];
        for (int layer = 0; layer < layerCount; layer++) {
            deltas[layer] = (offsets[(layer << 1) + 1] * width) + offsets[layer << 1];
        }
        return deltas;
    }

    /**
     * Resolves the largest Chebyshev reach of the host spiral so the skip mask covers every sample.
     */
    private static int resolveSpiralExtent(final int[] offsets, final int layerCount) {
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
    private static byte[] buildNeighborhoodMask(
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
    private static void buildBandMask(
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

    private static void computeHorizontalPresenceRow(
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
    private static final class SpiralPlan {
        private final int[] indexDeltas;
        private final int[] offsets;
        private final int layerCount;
        private final int extent;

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

    private static void dilateSpiral(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int fillColor,
            final byte[] neighborhoodMask,
            final int[] tmp,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        if (!allowInnerParallel || (long) width * height < PARALLEL_PIXEL_THRESHOLD || height < PARALLEL_ROW_CHUNK) {
            final SemiPixelBuffer semi = dilateSpiralRows(
                    src, width, height, plan, fillColor, neighborhoodMask, tmp, 0, height, interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            if (semi.size > 0) {
                compositeSemiTransparentViaJava2d(
                        src,
                        width,
                        height,
                        plan,
                        tmp,
                        0,
                        semi.indices,
                        semi.startLayers,
                        semi.size,
                        allowInnerParallel,
                        interruptTarget);
            }
            return;
        }

        final int bandCount = (height + PARALLEL_ROW_CHUNK - 1) / PARALLEL_ROW_CHUNK;
        final SemiPixelBuffer[] bandBuffers = new SemiPixelBuffer[bandCount];
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int y0 = band * PARALLEL_ROW_CHUNK;
            final int y1 = Math.min(height, y0 + PARALLEL_ROW_CHUNK);
            bandBuffers[band] = dilateSpiralRows(
                    src, width, height, plan, fillColor, neighborhoodMask, tmp, y0, y1, interruptTarget);
        });
        if (interruptTarget != null && interruptTarget.isInterrupted()) {
            return;
        }

        int totalSemi = 0;
        int nonEmptyBands = 0;
        SemiPixelBuffer singleBand = null;
        for (final SemiPixelBuffer band : bandBuffers) {
            if (band != null && band.size > 0) {
                totalSemi += band.size;
                nonEmptyBands++;
                singleBand = band;
            }
        }
        if (totalSemi == 0) {
            return;
        }
        if (nonEmptyBands == 1) {
            compositeSemiTransparentViaJava2d(
                    src,
                    width,
                    height,
                    plan,
                    tmp,
                    0,
                    singleBand.indices,
                    singleBand.startLayers,
                    singleBand.size,
                    allowInnerParallel,
                    interruptTarget);
            return;
        }

        // Merge per-band buffers in row-major order to keep Java2D compositing deterministic.
        final int[] semiIndices = new int[totalSemi];
        final int[] semiStartLayer = new int[totalSemi];
        int cursor = 0;
        for (final SemiPixelBuffer band : bandBuffers) {
            if (band != null && band.size > 0) {
                System.arraycopy(band.indices, 0, semiIndices, cursor, band.size);
                System.arraycopy(band.startLayers, 0, semiStartLayer, cursor, band.size);
                cursor += band.size;
            }
        }
        compositeSemiTransparentViaJava2d(
                src,
                width,
                height,
                plan,
                tmp,
                0,
                semiIndices,
                semiStartLayer,
                totalSemi,
                allowInnerParallel,
                interruptTarget);
    }

    private static SemiPixelBuffer dilateSpiralRows(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int fillColor,
            final byte[] neighborhoodMask,
            final int[] tmp,
            final int yStart,
            final int yEnd,
            final Thread interruptTarget) {
        final SemiPixelBuffer semi = new SemiPixelBuffer((yEnd - yStart) * width);
        dilateSpiralBand(
                src, width, height, plan, fillColor, neighborhoodMask, tmp, yStart, yEnd, 0, semi, interruptTarget);
        return semi;
    }

    private static void dilateSpiralBand(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int fillColor,
            final byte[] bandMask,
            final int[] bandTmp,
            final int yStart,
            final int yEnd,
            final int rowOrigin,
            final SemiPixelBuffer semi,
            final Thread interruptTarget) {
        final int layerCount = plan.layerCount;
        final int[] indexDeltas = plan.indexDeltas;
        final int[] offsets = plan.offsets;
        final int extent = plan.extent;
        final int lastInteriorX = width - 1 - extent;
        for (int y = yStart; y < yEnd; y++) {
            if (interruptTarget != null
                    && ((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int srcRowBase = y * width;
            final int localRowBase = (y - rowOrigin) * width;
            Arrays.fill(bandTmp, localRowBase, localRowBase + width, fillColor);
            final boolean interiorRow = y >= extent && y <= height - 1 - extent;
            for (int x = 0; x < width; x++) {
                final int localIdx = localRowBase + x;
                if (bandMask[localIdx] == NEIGHBORHOOD_EMPTY) {
                    continue;
                }
                final int srcIdx = srcRowBase + x;
                int basePixel = fillColor;
                int firstSemiLayer = -1;
                int prevLayerIdx = -1;
                if (interiorRow && x >= extent && x <= lastInteriorX) {
                    for (int layer = layerCount - 1; layer >= 0; layer--) {
                        final int spx = src[srcIdx - indexDeltas[layer]];
                        final int sa = spx >>> SHIFT_ALPHA;
                        if (sa == 0) {
                            continue;
                        }
                        if (sa == ALPHA_OPAQUE) {
                            basePixel = spx;
                            if (prevLayerIdx >= 0) {
                                firstSemiLayer = prevLayerIdx;
                            }
                            break;
                        }
                        prevLayerIdx = layer;
                        firstSemiLayer = layer;
                    }
                } else {
                    for (int layer = layerCount - 1; layer >= 0; layer--) {
                        final int sx = x - offsets[layer * 2];
                        final int sy = y - offsets[layer * 2 + 1];
                        if (sx < 0 || sx >= width || sy < 0 || sy >= height) {
                            continue;
                        }
                        final int spx = src[sy * width + sx];
                        final int sa = (spx >>> SHIFT_ALPHA) & BYTE_MASK;
                        if (sa == 0) {
                            continue;
                        }
                        if (sa == ALPHA_OPAQUE) {
                            basePixel = spx;
                            if (prevLayerIdx >= 0) {
                                firstSemiLayer = prevLayerIdx;
                            }
                            break;
                        }
                        prevLayerIdx = layer;
                        firstSemiLayer = layer;
                    }
                }
                bandTmp[localIdx] = basePixel;
                if (firstSemiLayer >= 0) {
                    semi.add(srcIdx, firstSemiLayer);
                }
            }
        }
    }

    /**
     * Composites the recorded semi-transparent pixels through Java2D so SRC_OVER rounding stays
     * identical to the host.
     *
     * <p>Each layer draws only the pixels that carry a non-zero sample, so the number of blended
     * pixels tracks the real fringe size instead of the layer count times the fringe size. Drawing
     * a transparent sample leaves the destination unchanged, thus dropping it keeps every bit.</p>
     */
    private static void compositeSemiTransparentViaJava2d(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int[] tmp,
            final int tmpBaseOffset,
            final int[] semiIndices,
            final int[] semiStartLayer,
            final int semiCount,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        if (!allowInnerParallel) {
            for (int from = 0; from < semiCount; from += COMPOSITE_CHUNK_PIXELS) {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                final int to = Math.min(semiCount, from + COMPOSITE_CHUNK_PIXELS);
                compositeSemiRange(
                        src,
                        width,
                        height,
                        plan,
                        tmp,
                        tmpBaseOffset,
                        semiIndices,
                        semiStartLayer,
                        from,
                        to,
                        interruptTarget);
            }
            return;
        }
        if (semiCount < COMPOSITE_CHUNK_PIXELS) {
            compositeSemiRange(
                    src,
                    width,
                    height,
                    plan,
                    tmp,
                    tmpBaseOffset,
                    semiIndices,
                    semiStartLayer,
                    0,
                    semiCount,
                    interruptTarget);
            return;
        }
        final int chunkCount = (semiCount + COMPOSITE_CHUNK_PIXELS - 1) / COMPOSITE_CHUNK_PIXELS;
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, chunkCount).parallel().forEach(chunk -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int from = chunk * COMPOSITE_CHUNK_PIXELS;
            final int to = Math.min(semiCount, from + COMPOSITE_CHUNK_PIXELS);
            compositeSemiRange(
                    src,
                    width,
                    height,
                    plan,
                    tmp,
                    tmpBaseOffset,
                    semiIndices,
                    semiStartLayer,
                    from,
                    to,
                    interruptTarget);
        });
    }

    private static void compositeSemiRange(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int[] tmp,
            final int tmpBaseOffset,
            final int[] semiIndices,
            final int[] semiStartLayer,
            final int from,
            final int to,
            final Thread interruptTarget) {
        final int rangeCount = to - from;
        final int stripHeight = Math.max(1, (rangeCount + COMPACT_STRIP_WIDTH - 1) / COMPACT_STRIP_WIDTH);
        if (stripHeight <= MAX_CACHED_STRIP_HEIGHT) {
            final SemiCompositeScratch scratch = acquireSemiCompositeScratch();
            scratch.ensureCapacity(stripHeight);
            // Dispose Graphics2D on every call so idle common-pool threads never retain native surfaces.
            final Graphics2D g = scratch.blendImg.createGraphics();
            try {
                compositeSemiRangeWithBuffers(
                        src,
                        width,
                        height,
                        plan,
                        tmp,
                        tmpBaseOffset,
                        semiIndices,
                        semiStartLayer,
                        from,
                        to,
                        scratch.blendBuf,
                        scratch.layerImg,
                        scratch.layerBuf,
                        g,
                        scratch.slotPixel,
                        scratch.slotX,
                        scratch.slotY,
                        scratch.slotState,
                        scratch.compactSlot,
                        interruptTarget);
            } finally {
                g.dispose();
            }
            return;
        }
        // Oversized strip: allocate transient Java2D resources and release immediately to prevent memory retention.
        final BufferedImage blendImg = new BufferedImage(COMPACT_STRIP_WIDTH, stripHeight, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage layerImg = new BufferedImage(COMPACT_STRIP_WIDTH, stripHeight, BufferedImage.TYPE_INT_ARGB);
        final int[] blendBuf = ((DataBufferInt) blendImg.getRaster().getDataBuffer()).getData();
        final int[] layerBuf = ((DataBufferInt) layerImg.getRaster().getDataBuffer()).getData();
        final Graphics2D g = blendImg.createGraphics();
        try {
            compositeSemiRangeWithBuffers(
                    src,
                    width,
                    height,
                    plan,
                    tmp,
                    tmpBaseOffset,
                    semiIndices,
                    semiStartLayer,
                    from,
                    to,
                    blendBuf,
                    layerImg,
                    layerBuf,
                    g,
                    new int[rangeCount],
                    new int[rangeCount],
                    new int[rangeCount],
                    new int[rangeCount],
                    new int[rangeCount],
                    interruptTarget);
        } finally {
            g.dispose();
            layerImg.flush();
            blendImg.flush();
        }
    }

    private static void compositeSemiRangeWithBuffers(
            final int[] src,
            final int width,
            final int height,
            final SpiralPlan plan,
            final int[] tmp,
            final int tmpBaseOffset,
            final int[] semiIndices,
            final int[] semiStartLayer,
            final int from,
            final int to,
            final int[] blendBuf,
            final BufferedImage layerImg,
            final int[] layerBuf,
            final Graphics2D g,
            final int[] slotPixel,
            final int[] slotX,
            final int[] slotY,
            final int[] slotState,
            final int[] compactSlot,
            final Thread interruptTarget) {
        final int[] offsets = plan.offsets;
        final int[] indexDeltas = plan.indexDeltas;
        final int layerCount = plan.layerCount;
        final int rangeCount = to - from;

        // Group pixels by first contributing layer so each layer visits only its own candidates.
        final int[] prefixEnd = new int[layerCount + 1];
        for (int i = from; i < to; i++) {
            prefixEnd[semiStartLayer[i] + 1]++;
        }
        for (int layer = 1; layer <= layerCount; layer++) {
            prefixEnd[layer] += prefixEnd[layer - 1];
        }
        final int[] cursor = Arrays.copyOf(prefixEnd, layerCount);
        for (int i = from; i < to; i++) {
            final int pixelIndex = semiIndices[i];
            final int slot = cursor[semiStartLayer[i]]++;
            slotPixel[slot] = pixelIndex;
            slotX[slot] = pixelIndex % width;
            slotY[slot] = pixelIndex / width;
            slotState[slot] = tmp[pixelIndex - tmpBaseOffset];
        }

        for (int layer = 0; layer < layerCount; layer++) {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int candidateCount = prefixEnd[layer + 1];
            if (candidateCount == 0) {
                continue;
            }
            final int dx = offsets[layer << 1];
            final int dy = offsets[(layer << 1) + 1];
            final int delta = indexDeltas[layer];
            int blendCount = 0;
            for (int slot = 0; slot < candidateCount; slot++) {
                final int sx = slotX[slot] - dx;
                final int sy = slotY[slot] - dy;
                if (sx < 0 || sx >= width || sy < 0 || sy >= height) {
                    continue;
                }
                final int px = src[slotPixel[slot] - delta];
                if ((px >>> SHIFT_ALPHA) == 0) {
                    continue;
                }
                layerBuf[blendCount] = px;
                blendBuf[blendCount] = slotState[slot];
                compactSlot[blendCount] = slot;
                blendCount++;
            }
            if (blendCount == 0) {
                continue;
            }
            final int rows = (blendCount + COMPACT_STRIP_WIDTH - 1) / COMPACT_STRIP_WIDTH;
            // Trail pixels of the final row must stay transparent so they cannot alter blend state.
            Arrays.fill(layerBuf, blendCount, rows * COMPACT_STRIP_WIDTH, 0);
            g.drawImage(layerImg.getSubimage(0, 0, COMPACT_STRIP_WIDTH, rows), 0, 0, null);
            for (int k = 0; k < blendCount; k++) {
                slotState[compactSlot[k]] = blendBuf[k];
            }
        }

        for (int slot = 0; slot < rangeCount; slot++) {
            tmp[slotPixel[slot] - tmpBaseOffset] = slotState[slot];
        }
    }

    /**
     * Preserves the host's exact coordinate mapping ({@code i % width}, {@code i / height}) in
     * {@code jp.noids.graphics.h.a(int[], int[], int, int)} for non-rectangular dimensions.
     */
    private static void applyStockAlphaMask(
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

    private static void applyStockAlphaMaskRange(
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

    private static int maxEightNeighborAlpha(
            final int[] src, final int cx, final int cy, final int width, final int height) {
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

    /**
     * Runs the stock median smoothing and unblend pass with the host's rolling median buffers.
     *
     * <p>A skipped pixel holds an all-empty window, so its median equals the cleared fill color and
     * its buffer update is idempotent. Skipping such a pixel therefore keeps every bit, including the
     * bits of all later pixels that read the same buffers.</p>
     */
    private static void applyMedianAndUnblend(
            final int[] tmp,
            final int width,
            final int height,
            final byte[] neighborhoodMask,
            final int fillColor,
            final int[] out,
            final boolean allowInnerParallel,
            final Thread interruptTarget) {
        if (height <= MIN_MEDIAN_DIMENSION || width <= MIN_MEDIAN_DIMENSION) {
            System.arraycopy(tmp, 0, out, 0, width * height);
            return;
        }
        final int clearedFill = fillColor & RGB_MASK;
        // Border rows keep tmp values unchanged because median smoothing only applies to interior pixels.
        System.arraycopy(tmp, 0, out, 0, width);
        final int lastRowBase = (height - 1) * width;
        System.arraycopy(tmp, lastRowBase, out, lastRowBase, width);

        if ((long) width * height < PARALLEL_PIXEL_THRESHOLD || height < PARALLEL_ROW_CHUNK) {
            applyMedianAndUnblendRows(
                    1, height - 1, tmp, 0, width, neighborhoodMask, clearedFill, out, 0, false, interruptTarget);
            return;
        }
        final int rowCount = height - MIN_MEDIAN_DIMENSION;
        final int bandCount = (rowCount + PARALLEL_ROW_CHUNK - 1) / PARALLEL_ROW_CHUNK;
        if (!allowInnerParallel) {
            // Preserve the exact per-band median tail reset so serial and parallel outputs stay bit-identical.
            for (int band = 0; band < bandCount; band++) {
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                final int y0 = 1 + band * PARALLEL_ROW_CHUNK;
                final int y1 = Math.min(height - 1, y0 + PARALLEL_ROW_CHUNK);
                applyMedianAndUnblendRows(
                        y0, y1, tmp, 0, width, neighborhoodMask, clearedFill, out, 0, true, interruptTarget);
            }
            return;
        }
        PARALLEL_FANOUT_COUNT.incrementAndGet();
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            final int y0 = 1 + band * PARALLEL_ROW_CHUNK;
            final int y1 = Math.min(height - 1, y0 + PARALLEL_ROW_CHUNK);
            applyMedianAndUnblendRows(
                    y0, y1, tmp, 0, width, neighborhoodMask, clearedFill, out, 0, true, interruptTarget);
        });
    }

    private static void applyMedianAndUnblendRows(
            final int yStart,
            final int yEnd,
            final int[] tmp,
            final int tmpRowOrigin,
            final int width,
            final byte[] neighborhoodMask,
            final int clearedFill,
            final int[] out,
            final int outRowOrigin,
            final boolean resetTailScratch,
            final Thread interruptTarget) {
        final MedianScratch scratch = MEDIAN_SCRATCH.get();
        final int[] chA = scratch.a;
        final int[] chR = scratch.r;
        final int[] chG = scratch.g;
        final int[] chB = scratch.b;
        if (resetTailScratch) {
            Arrays.fill(chA, MEDIAN_FILLED_SAMPLES, MEDIAN_WINDOW_LEN, 0);
            Arrays.fill(chR, MEDIAN_FILLED_SAMPLES, MEDIAN_WINDOW_LEN, 0);
            Arrays.fill(chG, MEDIAN_FILLED_SAMPLES, MEDIAN_WINDOW_LEN, 0);
            Arrays.fill(chB, MEDIAN_FILLED_SAMPLES, MEDIAN_WINDOW_LEN, 0);
        }
        final float cutoffF = UNBLEND_ALPHA_CUTOFF;
        for (int y = yStart; y < yEnd; y++) {
            if (interruptTarget != null
                    && ((y - yStart) & INTERRUPT_CHECK_ROW_MASK) == 0
                    && interruptTarget.isInterrupted()) {
                return;
            }
            final int outRowBase = (y - outRowOrigin) * width;
            final int localY = y - tmpRowOrigin;
            final int localRowBase = localY * width;
            out[outRowBase] = tmp[localRowBase];
            out[outRowBase + width - 1] = tmp[localRowBase + width - 1];
            if (neighborhoodMask == null) {
                for (int x = 1; x < width - 1; x++) {
                    final int localIdx = localRowBase + x;
                    out[outRowBase + x] =
                            medianThenUnblend(tmp, x, localY, width, localIdx, chA, chR, chG, chB, cutoffF);
                }
                continue;
            }
            for (int x = 1; x < width - 1; x++) {
                final int localIdx = localRowBase + x;
                if (neighborhoodMask[localIdx] == NEIGHBORHOOD_EMPTY) {
                    out[outRowBase + x] = clearedFill;
                    continue;
                }
                out[outRowBase + x] = medianThenUnblend(tmp, x, localY, width, localIdx, chA, chR, chG, chB, cutoffF);
            }
        }
    }

    private static int medianThenUnblend(
            final int[] tmp,
            final int cx,
            final int cy,
            final int width,
            final int centerIdx,
            final int[] chA,
            final int[] chR,
            final int[] chG,
            final int[] chB,
            final float cutoffF) {
        final int median = computeMedianIfMixed(tmp, cx, cy, width, chA, chR, chG, chB);
        return unblendPixel(tmp[centerIdx], median, cutoffF);
    }

    private static int unblendPixel(final int center, final int median, final float cutoffF) {
        final int centerA = (center >>> SHIFT_ALPHA) & BYTE_MASK;
        if (centerA == 0) {
            return median & RGB_MASK;
        }
        if (centerA >= UNBLEND_ALPHA_CUTOFF) {
            return center;
        }
        final float t = centerA / cutoffF;
        final float invT = ONE_FLOAT - t;
        final int sr = (center >>> SHIFT_RED) & BYTE_MASK;
        final int sg = (center >>> SHIFT_GREEN) & BYTE_MASK;
        final int sb = center & BYTE_MASK;
        final int dr = (median >>> SHIFT_RED) & BYTE_MASK;
        final int dg = (median >>> SHIFT_GREEN) & BYTE_MASK;
        final int db = median & BYTE_MASK;
        final int r = ((int) (t * sr + invT * dr + HALF_ROUND)) & BYTE_MASK;
        final int g = ((int) (t * sg + invT * dg + HALF_ROUND)) & BYTE_MASK;
        final int b = ((int) (t * sb + invT * db + HALF_ROUND)) & BYTE_MASK;
        return (centerA << SHIFT_ALPHA) | (r << SHIFT_RED) | (g << SHIFT_GREEN) | b;
    }

    private static int computeMedianIfMixed(
            final int[] tmp,
            final int cx,
            final int cy,
            final int width,
            final int[] chA,
            final int[] chR,
            final int[] chG,
            final int[] chB) {
        int maxA = 0;
        int minA = ALPHA_OPAQUE;
        int k = 0;
        for (int ny = cy - 1; ny <= cy + 1; ny++) {
            final int nRow = ny * width;
            for (int nx = cx - 1; nx < cx + 1; nx++) {
                final int p = tmp[nRow + nx];
                final int a = (p >>> SHIFT_ALPHA) & BYTE_MASK;
                if (a < minA) {
                    minA = a;
                }
                if (a > maxA) {
                    maxA = a;
                }
                chA[k] = a;
                chR[k] = (p >>> SHIFT_RED) & BYTE_MASK;
                chG[k] = (p >>> SHIFT_GREEN) & BYTE_MASK;
                chB[k] = p & BYTE_MASK;
                k++;
            }
        }
        if (maxA == 0 || minA == ALPHA_OPAQUE) {
            return tmp[cy * width + cx];
        }
        Arrays.sort(chA);
        Arrays.sort(chR);
        Arrays.sort(chG);
        Arrays.sort(chB);
        return (chA[MEDIAN_MID_INDEX] << SHIFT_ALPHA)
                | (chR[MEDIAN_MID_INDEX] << SHIFT_RED)
                | (chG[MEDIAN_MID_INDEX] << SHIFT_GREEN)
                | chB[MEDIAN_MID_INDEX];
    }

    private static final class MedianScratch {
        private final int[] a = new int[MEDIAN_WINDOW_LEN];
        private final int[] r = new int[MEDIAN_WINDOW_LEN];
        private final int[] g = new int[MEDIAN_WINDOW_LEN];
        private final int[] b = new int[MEDIAN_WINDOW_LEN];
    }

    /**
     * Bounded soft-referenced thread-local Java2D strip scratch reused across {@link #compositeSemiRange} calls.
     */
    private static final class SemiCompositeScratch {
        private BufferedImage blendImg;
        private BufferedImage layerImg;
        private int[] blendBuf;
        private int[] layerBuf;
        private int[] slotPixel;
        private int[] slotX;
        private int[] slotY;
        private int[] slotState;
        private int[] compactSlot;
        private int stripHeight;
        private int allocationCount;

        void ensureCapacity(final int requiredStripHeight) {
            if (stripHeight >= requiredStripHeight) {
                return;
            }
            final int clampedMin = Math.max(MIN_CACHED_STRIP_HEIGHT, requiredStripHeight);
            final int targetHeight = Math.min(MAX_CACHED_STRIP_HEIGHT, nextPowerOfTwo(clampedMin));
            release();
            final int capacity = targetHeight * COMPACT_STRIP_WIDTH;
            final BufferedImage nextBlend =
                    new BufferedImage(COMPACT_STRIP_WIDTH, targetHeight, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage nextLayer =
                    new BufferedImage(COMPACT_STRIP_WIDTH, targetHeight, BufferedImage.TYPE_INT_ARGB);
            this.blendImg = nextBlend;
            this.layerImg = nextLayer;
            this.blendBuf = ((DataBufferInt) nextBlend.getRaster().getDataBuffer()).getData();
            this.layerBuf = ((DataBufferInt) nextLayer.getRaster().getDataBuffer()).getData();
            this.slotPixel = new int[capacity];
            this.slotX = new int[capacity];
            this.slotY = new int[capacity];
            this.slotState = new int[capacity];
            this.compactSlot = new int[capacity];
            this.stripHeight = targetHeight;
            this.allocationCount++;
        }

        void release() {
            if (layerImg != null) {
                layerImg.flush();
                layerImg = null;
            }
            if (blendImg != null) {
                blendImg.flush();
                blendImg = null;
            }
            blendBuf = null;
            layerBuf = null;
            slotPixel = null;
            slotX = null;
            slotY = null;
            slotState = null;
            compactSlot = null;
            stripHeight = 0;
        }

        private static int nextPowerOfTwo(final int value) {
            final int highest = Integer.highestOneBit(value - 1);
            return highest == 0 ? 1 : highest << 1;
        }
    }

    /**
     * Immutable per-image plan for streaming white-background edge cleaning over arbitrary
     * contiguous row ranges {@code [bandStart, bandEnd)} into caller-owned band buffers.
     */
    public static final class WhiteBandPlan {
        private final int[] src;
        private final int width;
        private final int height;
        private final SpiralPlan plan;
        private final int maskExtent;
        private final boolean degenerate;
        private final boolean bandedReset;

        private WhiteBandPlan(
                final int[] src, final int width, final int height, final SpiralPlan plan, final int maskExtent) {
            this.src = src;
            this.width = width;
            this.height = height;
            this.plan = plan;
            this.maskExtent = maskExtent;
            this.degenerate = height <= MIN_MEDIAN_DIMENSION || width <= MIN_MEDIAN_DIMENSION;
            this.bandedReset =
                    !degenerate && (long) width * height >= PARALLEL_PIXEL_THRESHOLD && height >= PARALLEL_ROW_CHUNK;
        }

        /**
         * Returns whether full-frame banded edge cleaning resets the rolling median tail scratch
         * at each {@link #WHITE_BAND_ROWS} interior band boundary for this image size.
         *
         * @return {@code true} when full-frame banded cleaning resets the rolling median tail
         *     scratch at each interior band boundary
         */
        public boolean usesBandedMedianReset() {
            return bandedReset;
        }

        /**
         * Allocates reusable per-band working buffers sized for bands of up to {@code maxBandRows}
         * output rows (including the 3x3 median halo rows when non-degenerate).
         *
         * @param maxBandRows maximum number of output rows per band
         * @return reusable per-band scratch buffers sized for {@code maxBandRows}
         */
        public WhiteBandScratch createScratch(final int maxBandRows) {
            final int clampedBandRows = Math.min(height, Math.max(1, maxBandRows));
            final int maxTmpRows = degenerate ? clampedBandRows : Math.min(height, clampedBandRows + 2);
            return new WhiteBandScratch(width, maxTmpRows, maskExtent);
        }

        /**
         * Returns the next band end row inside {@code [bandStart, stripEnd)} aligned to the
         * canonical {@link #WHITE_BAND_ROWS} interior band boundaries so median tail resets stay
         * bit-identical to {@link #cleanPixels}.
         *
         * @param bandStart inclusive start row of the current band
         * @param stripEnd exclusive end row of the enclosing strip
         * @return exclusive end row for the next band within {@code (bandStart, stripEnd]}
         */
        public int nextBandEnd(final int bandStart, final int stripEnd) {
            if (degenerate) {
                return Math.min(stripEnd, bandStart + PARALLEL_ROW_CHUNK);
            }
            final int interiorStart = bandStart == 0 ? 1 : bandStart;
            final int interiorEnd = Math.min(height - 1, interiorStart + PARALLEL_ROW_CHUNK);
            final int alignedEnd = interiorEnd == height - 1 ? height : interiorEnd;
            return Math.min(stripEnd, Math.max(bandStart + 1, alignedEnd));
        }

        /**
         * Returns the maximum number of output rows produced by any single band within
         * {@code [yStart, yEnd)} when stepping via {@link #nextBandEnd(int, int)}.
         *
         * @param yStart inclusive start row of the range
         * @param yEnd exclusive end row of the range
         * @return maximum number of rows in any band within {@code [yStart, yEnd)}
         */
        public int maxBandRowsInRange(final int yStart, final int yEnd) {
            int maxRows = 0;
            int y = yStart;
            while (y < yEnd) {
                final int next = nextBandEnd(y, yEnd);
                final int rows = next - y;
                if (rows > maxRows) {
                    maxRows = rows;
                }
                y = next;
            }
            return Math.max(1, maxRows);
        }

        /**
         * Computes strip boundary row indices {@code [0, y1, ..., height]} aligned to canonical
         * {@link #WHITE_BAND_ROWS} interior band boundaries for parallel strip PNG encoding, or
         * {@code null} when the image has fewer than two bands.
         *
         * @param targetStripCount desired number of parallel strips
         * @return monotonic strip boundary row indices from {@code 0} to {@code height}, or
         *     {@code null} when fewer than two bands exist
         */
        public int[] computeAlignedStripBounds(final int targetStripCount) {
            if (degenerate || targetStripCount <= 1) {
                return null;
            }
            final int rowCount = height - MIN_MEDIAN_DIMENSION;
            final int bandCount = (rowCount + PARALLEL_ROW_CHUNK - 1) / PARALLEL_ROW_CHUNK;
            if (bandCount <= 1) {
                return null;
            }
            final int bandsPerStrip = Math.max(1, (bandCount + targetStripCount - 1) / targetStripCount);
            final int stripCount = (bandCount + bandsPerStrip - 1) / bandsPerStrip;
            if (stripCount <= 1) {
                return null;
            }
            final int[] bounds = new int[stripCount + 1];
            bounds[0] = 0;
            for (int strip = 1; strip < stripCount; strip++) {
                bounds[strip] = 1 + strip * bandsPerStrip * PARALLEL_ROW_CHUNK;
            }
            bounds[stripCount] = height;
            return bounds;
        }

        /**
         * Cleans the contiguous row band {@code [bandStart, bandEnd)} into {@code bandOut} where
         * image row {@code y} is written at offset {@code (y - bandStart) * width}.
         *
         * @param bandStart inclusive start row of the band
         * @param bandEnd exclusive end row of the band
         * @param bandOut destination ARGB buffer sized for at least {@code (bandEnd - bandStart) * width} pixels
         * @param scratch reusable per-band working buffers created by {@link #createScratch(int)}
         * @param resetTailScratch whether to zero the rolling median tail scratch before processing
         * @param interruptTarget optional thread checked for cooperative interruption, or {@code null}
         */
        public void cleanBand(
                final int bandStart,
                final int bandEnd,
                final int[] bandOut,
                final WhiteBandScratch scratch,
                final boolean resetTailScratch,
                final Thread interruptTarget) {
            if (bandStart < 0 || bandEnd <= bandStart || bandEnd > height) {
                throw new IllegalArgumentException(
                        "Invalid band range [" + bandStart + ", " + bandEnd + ") for height " + height);
            }
            final int bandRows = bandEnd - bandStart;
            if (bandOut.length < bandRows * width) {
                throw new IllegalArgumentException(
                        "bandOut length " + bandOut.length + " < required " + (bandRows * width));
            }
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            if (degenerate) {
                final int tmpBaseOffset = bandStart * width;
                buildBandMask(
                        src,
                        scratch.bandMask,
                        scratch.ring,
                        scratch.columnCounts,
                        width,
                        height,
                        maskExtent,
                        bandStart,
                        bandEnd,
                        bandStart,
                        interruptTarget);
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                scratch.semi.reset();
                dilateSpiralBand(
                        src,
                        width,
                        height,
                        plan,
                        FILL_WHITE,
                        scratch.bandMask,
                        scratch.bandTmp,
                        bandStart,
                        bandEnd,
                        bandStart,
                        scratch.semi,
                        interruptTarget);
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                if (scratch.semi.size > 0) {
                    compositeSemiTransparentViaJava2d(
                            src,
                            width,
                            height,
                            plan,
                            scratch.bandTmp,
                            tmpBaseOffset,
                            scratch.semi.indices,
                            scratch.semi.startLayers,
                            scratch.semi.size,
                            false,
                            interruptTarget);
                    if (interruptTarget != null && interruptTarget.isInterrupted()) {
                        return;
                    }
                }
                applyStockAlphaMaskRange(
                        src,
                        scratch.bandTmp,
                        width,
                        height,
                        scratch.bandMask,
                        tmpBaseOffset,
                        tmpBaseOffset,
                        bandEnd * width,
                        interruptTarget);
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
                System.arraycopy(scratch.bandTmp, 0, bandOut, 0, bandRows * width);
                return;
            }

            final int medStart = Math.max(1, bandStart);
            final int medEnd = Math.min(height - 1, bandEnd);
            final boolean hasMedian = medStart < medEnd;
            final int tmpStart = hasMedian ? Math.max(0, medStart - 1) : bandStart;
            final int tmpEnd = hasMedian ? Math.min(height, medEnd + 1) : bandEnd;
            final int tmpBaseOffset = tmpStart * width;

            buildBandMask(
                    src,
                    scratch.bandMask,
                    scratch.ring,
                    scratch.columnCounts,
                    width,
                    height,
                    maskExtent,
                    tmpStart,
                    tmpEnd,
                    tmpStart,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            scratch.semi.reset();
            dilateSpiralBand(
                    src,
                    width,
                    height,
                    plan,
                    FILL_WHITE,
                    scratch.bandMask,
                    scratch.bandTmp,
                    tmpStart,
                    tmpEnd,
                    tmpStart,
                    scratch.semi,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            if (scratch.semi.size > 0) {
                compositeSemiTransparentViaJava2d(
                        src,
                        width,
                        height,
                        plan,
                        scratch.bandTmp,
                        tmpBaseOffset,
                        scratch.semi.indices,
                        scratch.semi.startLayers,
                        scratch.semi.size,
                        false,
                        interruptTarget);
                if (interruptTarget != null && interruptTarget.isInterrupted()) {
                    return;
                }
            }
            applyStockAlphaMaskRange(
                    src,
                    scratch.bandTmp,
                    width,
                    height,
                    scratch.bandMask,
                    tmpBaseOffset,
                    tmpBaseOffset,
                    tmpEnd * width,
                    interruptTarget);
            if (interruptTarget != null && interruptTarget.isInterrupted()) {
                return;
            }
            if (bandStart == 0) {
                System.arraycopy(scratch.bandTmp, 0, bandOut, 0, width);
            }
            if (bandEnd == height) {
                System.arraycopy(
                        scratch.bandTmp,
                        (height - 1 - tmpStart) * width,
                        bandOut,
                        (height - 1 - bandStart) * width,
                        width);
            }
            if (hasMedian) {
                applyMedianAndUnblendRows(
                        medStart,
                        medEnd,
                        scratch.bandTmp,
                        tmpStart,
                        width,
                        scratch.bandMask,
                        FILL_WHITE & RGB_MASK,
                        bandOut,
                        bandStart,
                        resetTailScratch,
                        interruptTarget);
            }
        }
    }

    /**
     * Reusable per-band working buffers for the white-background streaming path.
     */
    public static final class WhiteBandScratch {
        private final byte[] bandMask;
        private final int[] bandTmp;
        private final byte[] ring;
        private final int[] columnCounts;
        private final SemiPixelBuffer semi;

        WhiteBandScratch(final int width, final int maxTmpRows, final int maskExtent) {
            WHITE_BAND_SCRATCH_ALLOCATION_COUNT.incrementAndGet();
            final int bandPixels = maxTmpRows * width;
            this.bandMask = new byte[bandPixels];
            this.bandTmp = new int[bandPixels];
            this.ring = new byte[((maskExtent << 1) + 1) * width];
            this.columnCounts = new int[width];
            this.semi = new SemiPixelBuffer(bandPixels);
        }
    }

    /**
     * Compact growable primitive buffer for semi-transparent boundary pixels discovered during dilation.
     */
    private static final class SemiPixelBuffer {
        private static final int[] EMPTY = new int[0];

        private final int maxCapacity;
        private int[] indices = EMPTY;
        private int[] startLayers = EMPTY;
        private int size;

        SemiPixelBuffer(final int maxCapacity) {
            this.maxCapacity = maxCapacity;
        }

        void reset() {
            size = 0;
        }

        void add(final int pixelIndex, final int startLayer) {
            if (size == indices.length) {
                grow();
            }
            indices[size] = pixelIndex;
            startLayers[size] = startLayer;
            size++;
        }

        private void grow() {
            final int nextCapacity;
            if (indices.length == 0) {
                nextCapacity = Math.min(maxCapacity, INITIAL_SEMI_BUFFER_CAPACITY);
            } else {
                final long doubled = (long) indices.length << GROWTH_SHIFT;
                nextCapacity = (int) Math.min(maxCapacity, doubled);
            }
            indices = Arrays.copyOf(indices, nextCapacity);
            startLayers = Arrays.copyOf(startLayers, nextCapacity);
        }
    }
}
