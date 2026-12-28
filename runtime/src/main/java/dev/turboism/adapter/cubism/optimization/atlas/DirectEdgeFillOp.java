package dev.turboism.adapter.cubism.optimization.atlas;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

/**
 * Row-major implementation of Cubism's {@code edgeFill} filter ({@code jp.noids.graphics.h.a}).
 *
 * <p>Replaces column-major vertical passes with sequential row-by-row column state sweeps in
 * L1/L2 cache and parallelizes large buffers across row chunks and column strips.</p>
 */
public final class DirectEdgeFillOp {

    /** Result of attempting an in-place {@link DirectEdgeFillOp} pass while tracking pixel changes. */
    enum EdgeFillOutcome {
        /** Image is null or not backed by {@code DataBufferInt}; caller must invoke host fallback. */
        UNSUPPORTED,
        /** Pass completed directly and every pixel remained bit-identical. */
        UNCHANGED,
        /** Pass completed directly and at least one pixel changed value. */
        MODIFIED
    }

    private static final int ALPHA_THRESHOLD = 3;
    private static final int ALPHA_SHIFT = 24;
    private static final int BYTE_MASK = 0xFF;
    private static final int RGB_MASK = 0x00FF_FFFF;
    private static final int ALPHA_MASK = 0xFF00_0000;
    private static final int FALLBACK_GREY = 0x0080_8080;
    private static final int NO_COLOR = -1;
    private static final long PARALLEL_PIXEL_THRESHOLD = 65_536L;
    private static final int ROW_CHUNK_SIZE = 64;
    private static final int COL_STRIP_WIDTH = 512;

    private static final ThreadLocal<BufferedImage> PRE_EDGE_FILLED_SOURCE = new ThreadLocal<>();

    private DirectEdgeFillOp() {}

    /**
     * Marks {@code src} as already edge-filled on the current thread for the duration of a single
     * host draw call so downstream tile-bbox delegates can skip redundant {@code edgeFill(s7, 3)}
     * while preserving RGB/Alpha separation and resampling.
     *
     * @param src pre-edge-filled source image, or {@code null} to clear
     * @return previously active source marker to pass to {@link #exitPreEdgeFilledSource}
     */
    public static BufferedImage enterPreEdgeFilledSource(final BufferedImage src) {
        final BufferedImage previous = PRE_EDGE_FILLED_SOURCE.get();
        if (src == null) {
            PRE_EDGE_FILLED_SOURCE.remove();
        } else {
            PRE_EDGE_FILLED_SOURCE.set(src);
        }
        return previous;
    }

    /**
     * Restores the pre-edge-filled source marker previously returned by
     * {@link #enterPreEdgeFilledSource}.
     *
     * @param previous previous marker to restore, or {@code null} to clear the thread-local
     */
    public static void exitPreEdgeFilledSource(final BufferedImage previous) {
        if (previous == null) {
            PRE_EDGE_FILLED_SOURCE.remove();
        } else {
            PRE_EDGE_FILLED_SOURCE.set(previous);
        }
    }

    /**
     * Returns whether {@code src} is the exact source image instance marked as pre-edge-filled on
     * the current thread.
     *
     * @param src candidate source image
     * @return {@code true} when {@code src} matches the active pre-edge-filled marker by identity
     */
    public static boolean isPreEdgeFilledSource(final BufferedImage src) {
        return src != null && PRE_EDGE_FILLED_SOURCE.get() == src;
    }

    /**
     * Executes bit-identical horizontal and vertical edge fill in row-major memory order.
     *
     * @param image target {@code BufferedImage}
     * @param distance fill distance threshold
     * @return {@code true} when backed by {@code DataBufferInt}, or {@code false} to use native
     */
    public static boolean tryEdgeFill(final BufferedImage image, final int distance) {
        return tryEdgeFill(image, distance, true);
    }

    /**
     * Executes bit-identical horizontal and vertical edge fill in row-major memory order with
     * explicit control over intra-image parallel splitting.
     *
     * @param image target {@code BufferedImage}
     * @param distance fill distance threshold
     * @param allowInternalParallel whether large images may split row/column passes across the common pool
     * @return {@code true} when backed by {@code DataBufferInt}, or {@code false} to use native
     */
    public static boolean tryEdgeFill(
            final BufferedImage image, final int distance, final boolean allowInternalParallel) {
        return tryEdgeFillTrackingMutation(image, distance, allowInternalParallel) != EdgeFillOutcome.UNSUPPORTED;
    }

    /**
     * Executes bit-identical horizontal and vertical edge fill in row-major memory order while
     * reporting whether at least one pixel value changed.
     *
     * @param image target {@code BufferedImage}
     * @param distance fill distance threshold
     * @param allowInternalParallel whether large images may split row/column passes across the common pool
     * @return {@link EdgeFillOutcome#UNSUPPORTED}, {@link EdgeFillOutcome#UNCHANGED}, or
     *     {@link EdgeFillOutcome#MODIFIED}
     */
    static EdgeFillOutcome tryEdgeFillTrackingMutation(
            final BufferedImage image, final int distance, final boolean allowInternalParallel) {
        if (image == null) {
            return EdgeFillOutcome.UNSUPPORTED;
        }
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferInt intBuffer)) {
            return EdgeFillOutcome.UNSUPPORTED;
        }
        final boolean modified = edgeFillRowMajorTrackingMutation(
                intBuffer.getData(), image.getWidth(), image.getHeight(), distance, allowInternalParallel);
        return modified ? EdgeFillOutcome.MODIFIED : EdgeFillOutcome.UNCHANGED;
    }

    /**
     * Executes horizontal and vertical edge fill directly over raw ARGB {@code int[]} pixels.
     *
     * @param pixels the pixels
     * @param width the width
     * @param height the height
     * @param distance the distance
     */
    public static void edgeFillRowMajor(final int[] pixels, final int width, final int height, final int distance) {
        edgeFillRowMajor(pixels, width, height, distance, true);
    }

    /**
     * Executes horizontal and vertical edge fill directly over raw ARGB {@code int[]} pixels with
     * explicit control over intra-image parallel splitting.
     *
     * @param pixels target ARGB pixel array in row-major order
     * @param width image width in pixels
     * @param height image height in pixels
     * @param distance fill distance threshold
     * @param allowInternalParallel whether large images may split row/column passes across the common pool
     */
    public static void edgeFillRowMajor(
            final int[] pixels,
            final int width,
            final int height,
            final int distance,
            final boolean allowInternalParallel) {
        edgeFillRowMajorTrackingMutation(pixels, width, height, distance, allowInternalParallel);
    }

    private static boolean edgeFillRowMajorTrackingMutation(
            final int[] pixels,
            final int width,
            final int height,
            final int distance,
            final boolean allowInternalParallel) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (!allowInternalParallel || (long) width * height < PARALLEL_PIXEL_THRESHOLD) {
            boolean modified = sweepHorizontalRange(pixels, width, 0, height, distance);
            modified |= sweepVerticalStrip(pixels, width, height, 0, width, distance);
            return modified;
        }

        final AtomicBoolean modified = new AtomicBoolean(false);
        final int rowChunks = (height + ROW_CHUNK_SIZE - 1) / ROW_CHUNK_SIZE;
        IntStream.range(0, rowChunks).parallel().forEach(chunk -> {
            final int y0 = chunk * ROW_CHUNK_SIZE;
            final int y1 = Math.min(height, y0 + ROW_CHUNK_SIZE);
            if (sweepHorizontalRange(pixels, width, y0, y1, distance)) {
                modified.set(true);
            }
        });

        final int colStrips = (width + COL_STRIP_WIDTH - 1) / COL_STRIP_WIDTH;
        if (colStrips <= 1) {
            if (sweepVerticalStrip(pixels, width, height, 0, width, distance)) {
                modified.set(true);
            }
        } else {
            IntStream.range(0, colStrips).parallel().forEach(strip -> {
                final int x0 = strip * COL_STRIP_WIDTH;
                final int x1 = Math.min(width, x0 + COL_STRIP_WIDTH);
                if (sweepVerticalStrip(pixels, width, height, x0, x1, distance)) {
                    modified.set(true);
                }
            });
        }
        return modified.get();
    }

    private static boolean sweepHorizontalRange(
            final int[] pixels, final int width, final int yStart, final int yEnd, final int distance) {
        boolean modified = false;
        for (int y = yStart, rowOff = yStart * width; y < yEnd; y++, rowOff += width) {
            int dist = 0;
            int rgb = NO_COLOR;
            for (int x = 0; x < width; x++) {
                final int idx = rowOff + x;
                final int px = pixels[idx];
                final int alpha = (px >>> ALPHA_SHIFT) & BYTE_MASK;
                if (alpha > ALPHA_THRESHOLD) {
                    dist = 0;
                    rgb = px & RGB_MASK;
                } else if (rgb != NO_COLOR && dist < distance) {
                    final int nextPx = (px & ALPHA_MASK) | rgb;
                    if (nextPx != px) {
                        pixels[idx] = nextPx;
                        modified = true;
                    }
                    if (alpha == 0) dist++;
                } else {
                    if (px != FALLBACK_GREY) {
                        pixels[idx] = FALLBACK_GREY;
                        modified = true;
                    }
                }
            }

            dist = 0;
            rgb = NO_COLOR;
            for (int x = width - 1; x >= 0; x--) {
                final int idx = rowOff + x;
                final int px = pixels[idx];
                final int alpha = (px >>> ALPHA_SHIFT) & BYTE_MASK;
                if (alpha > ALPHA_THRESHOLD) {
                    dist = 0;
                    rgb = px & RGB_MASK;
                } else if (rgb != NO_COLOR && dist < distance) {
                    final int nextPx = (px & ALPHA_MASK) | rgb;
                    if (nextPx != px) {
                        pixels[idx] = nextPx;
                        modified = true;
                    }
                    if (alpha == 0) dist++;
                }
            }
        }
        return modified;
    }

    private static boolean sweepVerticalStrip(
            final int[] pixels,
            final int width,
            final int height,
            final int xStart,
            final int xEnd,
            final int distance) {
        final int stripWidth = xEnd - xStart;
        if (stripWidth <= 0) {
            return false;
        }
        boolean modified = false;
        final int[] colRgb = new int[stripWidth];
        final int[] colDist = new int[stripWidth];
        Arrays.fill(colRgb, NO_COLOR);
        for (int y = 0, rowOff = xStart; y < height; y++, rowOff += width) {
            modified |= sweepVerticalRowStrip(pixels, rowOff, stripWidth, distance, colRgb, colDist);
        }

        Arrays.fill(colRgb, NO_COLOR);
        Arrays.fill(colDist, 0);
        for (int y = height - 1, rowOff = y * width + xStart; y >= 0; y--, rowOff -= width) {
            modified |= sweepVerticalRowStrip(pixels, rowOff, stripWidth, distance, colRgb, colDist);
        }
        return modified;
    }

    private static boolean sweepVerticalRowStrip(
            final int[] pixels,
            final int rowOff,
            final int stripWidth,
            final int distance,
            final int[] colRgb,
            final int[] colDist) {
        boolean modified = false;
        for (int x = 0; x < stripWidth; x++) {
            final int idx = rowOff + x;
            final int px = pixels[idx];
            final int alpha = (px >>> ALPHA_SHIFT) & BYTE_MASK;
            if (alpha > ALPHA_THRESHOLD) {
                colDist[x] = 0;
                colRgb[x] = px & RGB_MASK;
            } else {
                final int rgb = colRgb[x];
                final int dist = colDist[x];
                if (rgb != NO_COLOR && dist < distance) {
                    final int nextPx = (px & ALPHA_MASK) | rgb;
                    if (nextPx != px) {
                        pixels[idx] = nextPx;
                        modified = true;
                    }
                    if (alpha == 0) {
                        colDist[x] = dist + 1;
                    }
                }
            }
        }
        return modified;
    }
}
