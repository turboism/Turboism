package dev.turboism.adapter.cubism.optimization.atlas;

import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Partitions ordered atlas tiles into painter-order-preserving waves whose destination bounding
 * boxes within each wave are strictly disjoint.
 */
public final class DisjointTileWavePlanner {

    private static final int MATRIX_LEN = 6;
    private static final int EMPTY_AREA = 0;
    private static final int SMALL_TILE_THRESHOLD = 16;
    private static final int MAX_GRID_DIM = 64;
    private static final int LARGE_TILE_CELL_THRESHOLD = 16;
    private static final int INITIAL_LARGE_CAPACITY = 8;
    private static final int INITIAL_NODE_FACTOR = 4;

    private static final AtomicLong PLAN_WAVES_INVOCATIONS = new AtomicLong();

    private DisjointTileWavePlanner() {}

    /** Package-private test hook returning total {@link #planWaves} invocations. */
    static long planWavesInvocations() {
        return PLAN_WAVES_INVOCATIONS.get();
    }

    /**
     * Clipped integer bounding box {@code [x0, y0, x1, y1)} of a transformed tile on the page.
     *
     * @param x0 the x0
     * @param y0 the y0
     * @param x1 the x1
     * @param y1 the y1
     */
    public record TileBounds(int x0, int y0, int x1, int y1) {

        /** Empty sentinel box when a tile lies completely outside the target atlas page. */
        public static final TileBounds EMPTY = new TileBounds(0, 0, 0, 0);

        /**
         * Returns whether this bounding box covers zero destination pixels.
         *
         * @return {@code true} when width or height is non-positive
         */
        public boolean isEmpty() {
            return x0 >= x1 || y0 >= y1;
        }

        /**
         * Computes the covered destination area in pixels.
         *
         * @return non-negative pixel count
         */
        public long areaPx() {
            return isEmpty() ? EMPTY_AREA : (long) (x1 - x0) * (y1 - y0);
        }

        /**
         * Returns whether this box overlaps {@code other} on at least one destination pixel.
         *
         * @param other comparison bounding box
         * @return {@code true} when both non-empty boxes intersect
         */
        public boolean intersects(final TileBounds other) {
            return !isEmpty() && !other.isEmpty() && x0 < other.x1 && x1 > other.x0 && y0 < other.y1 && y1 > other.y0;
        }
    }

    /**
     * Computes a conservative clipped integer bounding box covering all pixels a transformed tile
     * with optional padding can modify on the destination canvas.
     *
     * @param srcW source width in pixels
     * @param srcH source height in pixels
     * @param transform affine transform applied to the tile
     * @param padPx extra margin in destination pixels (0 for exact grid blits, >= 3 for filtered)
     * @param pageW destination page width
     * @param pageH destination page height
     * @return clamped destination bounds or {@link TileBounds#EMPTY}
     */
    public static TileBounds computeClippedBounds(
            final int srcW,
            final int srcH,
            final AffineTransform transform,
            final int padPx,
            final int pageW,
            final int pageH) {
        if (srcW <= 0 || srcH <= 0 || pageW <= 0 || pageH <= 0 || transform == null) {
            return TileBounds.EMPTY;
        }
        final double[] m = new double[MATRIX_LEN];
        transform.getMatrix(m);
        final double m00 = m[0];
        final double m10 = m[1];
        final double m01 = m[2];
        final double m11 = m[3];
        final double m02 = m[4];
        final double m12 = m[5];
        if (!Double.isFinite(m00)
                || !Double.isFinite(m10)
                || !Double.isFinite(m01)
                || !Double.isFinite(m11)
                || !Double.isFinite(m02)
                || !Double.isFinite(m12)) {
            return new TileBounds(0, 0, pageW, pageH);
        }
        final double x00 = m02;
        final double y00 = m12;
        final double x10 = m00 * srcW + m02;
        final double y10 = m10 * srcW + m12;
        final double x01 = m01 * srcH + m02;
        final double y01 = m11 * srcH + m12;
        final double x11 = m00 * srcW + m01 * srcH + m02;
        final double y11 = m10 * srcW + m11 * srcH + m12;

        final double minX = Math.min(Math.min(x00, x10), Math.min(x01, x11));
        final double maxX = Math.max(Math.max(x00, x10), Math.max(x01, x11));
        final double minY = Math.min(Math.min(y00, y10), Math.min(y01, y11));
        final double maxY = Math.max(Math.max(y00, y10), Math.max(y01, y11));

        final int margin = Math.max(0, padPx);
        final int bx0 = Math.max(0, (int) Math.floor(minX) - margin);
        final int by0 = Math.max(0, (int) Math.floor(minY) - margin);
        final int bx1 = Math.min(pageW, (int) Math.ceil(maxX) + margin);
        final int by1 = Math.min(pageH, (int) Math.ceil(maxY) + margin);
        if (bx0 >= bx1 || by0 >= by1) {
            return TileBounds.EMPTY;
        }
        return new TileBounds(bx0, by0, bx1, by1);
    }

    /**
     * Groups tile indices {@code 0..boxes.size()-1} into sequential waves so all tiles inside any
     * single wave have pairwise disjoint bounds while every overlapping earlier tile finishes in an
     * earlier wave.
     *
     * @param boxes ordered destination bounds in painter's order
     * @return list of disjoint tile-index waves in execution order
     */
    public static List<int[]> planWaves(final List<TileBounds> boxes) {
        PLAN_WAVES_INVOCATIONS.incrementAndGet();
        if (boxes == null || boxes.isEmpty()) {
            return List.of();
        }
        final int count = boxes.size();
        final int[] bx0 = new int[count];
        final int[] by0 = new int[count];
        final int[] bx1 = new int[count];
        final int[] by1 = new int[count];
        final boolean[] empty = new boolean[count];

        int nonEmptyCount = 0;
        int onlyNonEmptyIdx = -1;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        long sumW = 0L;
        long sumH = 0L;

        for (int i = 0; i < count; i++) {
            final TileBounds b = boxes.get(i);
            if (b == null || b.isEmpty()) {
                empty[i] = true;
                continue;
            }
            final int x0 = b.x0();
            final int y0 = b.y0();
            final int x1 = b.x1();
            final int y1 = b.y1();
            bx0[i] = x0;
            by0[i] = y0;
            bx1[i] = x1;
            by1[i] = y1;
            nonEmptyCount++;
            onlyNonEmptyIdx = i;
            if (x0 < minX) minX = x0;
            if (y0 < minY) minY = y0;
            if (x1 > maxX) maxX = x1;
            if (y1 > maxY) maxY = y1;
            sumW += (long) x1 - x0;
            sumH += (long) y1 - y0;
        }

        if (nonEmptyCount == 0) {
            return List.of();
        }
        if (nonEmptyCount == 1) {
            return List.of(new int[] {onlyNonEmptyIdx});
        }

        final int[] assignedWave = new int[count];
        final int maxWave;
        if (nonEmptyCount <= SMALL_TILE_THRESHOLD) {
            maxWave = assignWavesDirect(count, bx0, by0, bx1, by1, empty, assignedWave);
        } else {
            maxWave = assignWavesSpatialGrid(
                    count, nonEmptyCount, bx0, by0, bx1, by1, empty, minX, minY, maxX, maxY, sumW, sumH, assignedWave);
        }

        return packWavesPrimitive(count, empty, assignedWave, maxWave);
    }

    private static int assignWavesDirect(
            final int count,
            final int[] bx0,
            final int[] by0,
            final int[] bx1,
            final int[] by1,
            final boolean[] empty,
            final int[] assignedWave) {
        int maxWave = 0;
        for (int j = 0; j < count; j++) {
            if (empty[j]) {
                continue;
            }
            final int jx0 = bx0[j];
            final int jy0 = by0[j];
            final int jx1 = bx1[j];
            final int jy1 = by1[j];
            int wave = 0;
            for (int i = 0; i < j; i++) {
                if (!empty[i]
                        && assignedWave[i] + 1 > wave
                        && jx0 < bx1[i]
                        && jx1 > bx0[i]
                        && jy0 < by1[i]
                        && jy1 > by0[i]) {
                    wave = assignedWave[i] + 1;
                }
            }
            assignedWave[j] = wave;
            if (wave > maxWave) {
                maxWave = wave;
            }
        }
        return maxWave;
    }

    private static int assignWavesSpatialGrid(
            final int count,
            final int nonEmptyCount,
            final int[] bx0,
            final int[] by0,
            final int[] bx1,
            final int[] by1,
            final boolean[] empty,
            final int minX,
            final int minY,
            final int maxX,
            final int maxY,
            final long sumW,
            final long sumH,
            final int[] assignedWave) {
        final long spanX = Math.max(1L, (long) maxX - minX);
        final long spanY = Math.max(1L, (long) maxY - minY);
        final long avgW = Math.max(1L, sumW / nonEmptyCount);
        final long avgH = Math.max(1L, sumH / nonEmptyCount);

        final int targetCols = (int) Math.min(MAX_GRID_DIM, Math.max(1L, (spanX + avgW - 1L) / avgW));
        final int targetRows = (int) Math.min(MAX_GRID_DIM, Math.max(1L, (spanY + avgH - 1L) / avgH));
        final long cellW = Math.max(1L, (spanX + targetCols - 1L) / targetCols);
        final long cellH = Math.max(1L, (spanY + targetRows - 1L) / targetRows);
        final int gridCols = (int) ((spanX - 1L) / cellW) + 1;
        final int gridRows = (int) ((spanY - 1L) / cellH) + 1;
        final int numCells = gridCols * gridRows;

        final int[] cellHead = new int[numCells];
        Arrays.fill(cellHead, -1);
        int[] nodeTile = new int[Math.max(SMALL_TILE_THRESHOLD, nonEmptyCount * INITIAL_NODE_FACTOR)];
        int[] nodeNext = new int[nodeTile.length];
        int nodeCount = 0;

        int[] largeTiles = new int[INITIAL_LARGE_CAPACITY];
        int largeCount = 0;
        final int[] seenStamp = new int[count];
        int maxWave = 0;

        for (int j = 0; j < count; j++) {
            if (empty[j]) {
                continue;
            }
            final int jx0 = bx0[j];
            final int jy0 = by0[j];
            final int jx1 = bx1[j];
            final int jy1 = by1[j];

            final int c0 = (int) (((long) jx0 - minX) / cellW);
            final int c1 = (int) (((long) jx1 - 1L - minX) / cellW);
            final int r0 = (int) (((long) jy0 - minY) / cellH);
            final int r1 = (int) (((long) jy1 - 1L - minY) / cellH);
            final int coveredCells = (c1 - c0 + 1) * (r1 - r0 + 1);
            final boolean isLarge = coveredCells > LARGE_TILE_CELL_THRESHOLD;

            int wave = 0;
            if (isLarge) {
                for (int i = 0; i < j; i++) {
                    if (!empty[i]
                            && assignedWave[i] + 1 > wave
                            && jx0 < bx1[i]
                            && jx1 > bx0[i]
                            && jy0 < by1[i]
                            && jy1 > by0[i]) {
                        wave = assignedWave[i] + 1;
                    }
                }
                if (largeCount == largeTiles.length) {
                    largeTiles = Arrays.copyOf(largeTiles, largeTiles.length * 2);
                }
                largeTiles[largeCount++] = j;
            } else {
                for (int k = 0; k < largeCount; k++) {
                    final int i = largeTiles[k];
                    if (assignedWave[i] + 1 > wave && jx0 < bx1[i] && jx1 > bx0[i] && jy0 < by1[i] && jy1 > by0[i]) {
                        wave = assignedWave[i] + 1;
                    }
                }
                final int stamp = j + 1;
                for (int r = r0; r <= r1; r++) {
                    final int rowOffset = r * gridCols;
                    for (int c = c0; c <= c1; c++) {
                        final int cellIdx = rowOffset + c;
                        for (int node = cellHead[cellIdx]; node != -1; node = nodeNext[node]) {
                            final int i = nodeTile[node];
                            if (seenStamp[i] == stamp) {
                                continue;
                            }
                            seenStamp[i] = stamp;
                            if (assignedWave[i] + 1 > wave
                                    && jx0 < bx1[i]
                                    && jx1 > bx0[i]
                                    && jy0 < by1[i]
                                    && jy1 > by0[i]) {
                                wave = assignedWave[i] + 1;
                            }
                        }
                        if (nodeCount == nodeTile.length) {
                            final int newCap = nodeTile.length * 2;
                            nodeTile = Arrays.copyOf(nodeTile, newCap);
                            nodeNext = Arrays.copyOf(nodeNext, newCap);
                        }
                        nodeTile[nodeCount] = j;
                        nodeNext[nodeCount] = cellHead[cellIdx];
                        cellHead[cellIdx] = nodeCount++;
                    }
                }
            }

            assignedWave[j] = wave;
            if (wave > maxWave) {
                maxWave = wave;
            }
        }
        return maxWave;
    }

    private static List<int[]> packWavesPrimitive(
            final int count, final boolean[] empty, final int[] assignedWave, final int maxWave) {
        final int waveCount = maxWave + 1;
        final int[] waveSizes = new int[waveCount];
        for (int idx = 0; idx < count; idx++) {
            if (!empty[idx]) {
                waveSizes[assignedWave[idx]]++;
            }
        }
        final int[][] waveArrays = new int[waveCount][];
        int nonEmptyWaves = 0;
        for (int w = 0; w < waveCount; w++) {
            if (waveSizes[w] > 0) {
                waveArrays[w] = new int[waveSizes[w]];
                nonEmptyWaves++;
            }
        }
        final int[] waveOffsets = new int[waveCount];
        for (int idx = 0; idx < count; idx++) {
            if (!empty[idx]) {
                final int w = assignedWave[idx];
                waveArrays[w][waveOffsets[w]++] = idx;
            }
        }
        final List<int[]> waves = new ArrayList<>(nonEmptyWaves);
        for (int w = 0; w < waveCount; w++) {
            if (waveArrays[w] != null) {
                waves.add(waveArrays[w]);
            }
        }
        return waves;
    }
}
