package dev.turboism.adapter.cubism.optimization.meshedit.pit;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Leaf data structures and uniform-grid construction helpers for point-in-triangle acceleration.
 */
public final class TriangleGridSupport {

    private static final int TRI_INDICES_STRIDE = 3;
    private static final int SENTINEL_INDEX = -1;
    private static final int MAX_CELLS_PER_TRIANGLE = 32;
    private static final double MIN_CELL_SPAN = 1.0e-5;
    private static final double AABB_MARGIN_RATIO = 1.0e-4;
    private static final double AABB_MIN_MARGIN = 1.0e-5;
    private static final double THIRD = 1.0 / 3.0;

    private TriangleGridSupport() {}

    /** Computes grid width and height for a mesh bounding span and triangle count. */
    @FunctionalInterface
    public interface GridSizer {
        /**
         * Returns a two-element {@code {gridW, gridH}} array for the given span and count.
         *
         * @param spanX bounding-box X span
         * @param spanY bounding-box Y span
         * @param validCount number of valid triangles
         * @return two-element array {@code {gridW, gridH}}
         */
        int[] gridDimensions(double spanX, double spanY, int validCount);
    }

    /**
     * Builds a uniform spatial triangle grid over {@code positions} and {@code indices}.
     *
     * @param positions vertex coordinate array
     * @param indices triangle index array
     * @param step vertex stride in {@code positions}
     * @param sizer grid dimension sizer
     * @return constructed grid or {@code null} if any vertex index is out of bounds
     */
    public static TriangleGrid buildGrid(
            final float[] positions, final int[] indices, final int step, final GridSizer sizer) {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        int validCount = 0;
        boolean hasSentinelTri = false;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                hasSentinelTri = true;
                continue;
            }
            if (!validateVertexOffset(positions, i0, step)
                    || !validateVertexOffset(positions, i1, step)
                    || !validateVertexOffset(positions, i2, step)) {
                return null;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                continue;
            }
            validCount++;
            final float tMinX = Math.min(ax, Math.min(bx, cx));
            final float tMaxX = Math.max(ax, Math.max(bx, cx));
            final float tMinY = Math.min(ay, Math.min(by, cy));
            final float tMaxY = Math.max(ay, Math.max(by, cy));
            if (tMinX < minX) minX = tMinX;
            if (tMaxX > maxX) maxX = tMaxX;
            if (tMinY < minY) minY = tMinY;
            if (tMaxY > maxY) maxY = tMaxY;
        }
        if (validCount == 0) {
            return new TriangleGrid(
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    1,
                    1,
                    1.0,
                    1.0,
                    new int[1][],
                    collectAllIds(indices, step, positions),
                    hasSentinelTri,
                    new int[1][],
                    new float[] {Float.POSITIVE_INFINITY},
                    new float[] {Float.NEGATIVE_INFINITY},
                    new float[] {Float.POSITIVE_INFINITY},
                    new float[] {Float.NEGATIVE_INFINITY},
                    new float[1],
                    new float[1]);
        }

        final double spanX = Math.max(maxX - minX, MIN_CELL_SPAN);
        final double spanY = Math.max(maxY - minY, MIN_CELL_SPAN);
        final double padX = Math.max(AABB_MIN_MARGIN, spanX * AABB_MARGIN_RATIO);
        final double padY = Math.max(AABB_MIN_MARGIN, spanY * AABB_MARGIN_RATIO);
        final double gMinX = minX - padX;
        final double gMaxX = maxX + padX;
        final double gMinY = minY - padY;
        final double gMaxY = maxY + padY;

        final int[] dims = sizer.gridDimensions(gMaxX - gMinX, gMaxY - gMinY, validCount);
        final int gridW = dims[0];
        final int gridH = dims[1];
        final double invCellW = gridW / (gMaxX - gMinX);
        final double invCellH = gridH / (gMaxY - gMinY);
        final int totalCells = gridW * gridH;

        final int[] counts = new int[totalCells];
        final int[] ownerCounts = new int[totalCells];
        int overflowCount = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                continue;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                overflowCount++;
                continue;
            }
            final int minCx =
                    clampCell((int) Math.floor((Math.min(ax, Math.min(bx, cx)) - padX - gMinX) * invCellW), gridW);
            final int maxCx =
                    clampCell((int) Math.floor((Math.max(ax, Math.max(bx, cx)) + padX - gMinX) * invCellW), gridW);
            final int minCy =
                    clampCell((int) Math.floor((Math.min(ay, Math.min(by, cy)) - padY - gMinY) * invCellH), gridH);
            final int maxCy =
                    clampCell((int) Math.floor((Math.max(ay, Math.max(by, cy)) + padY - gMinY) * invCellH), gridH);
            final int cellSpan = (maxCx - minCx + 1) * (maxCy - minCy + 1);
            if (cellSpan > MAX_CELLS_PER_TRIANGLE) {
                overflowCount++;
                continue;
            }
            for (int cyIdx = minCy; cyIdx <= maxCy; cyIdx++) {
                final int row = cyIdx * gridW;
                for (int cxIdx = minCx; cxIdx <= maxCx; cxIdx++) {
                    counts[row + cxIdx]++;
                }
            }
            final int ownerCx =
                    clampCell((int) Math.floor((((double) ax + bx + cx) * THIRD - gMinX) * invCellW), gridW);
            final int ownerCy =
                    clampCell((int) Math.floor((((double) ay + by + cy) * THIRD - gMinY) * invCellH), gridH);
            ownerCounts[ownerCy * gridW + ownerCx]++;
        }

        final int[][] cells = new int[totalCells][];
        final int[] writePos = new int[totalCells];
        final int[][] ownerCells = new int[totalCells][];
        final int[] ownerWritePos = new int[totalCells];
        final float[] ownerMinX = new float[totalCells];
        final float[] ownerMaxX = new float[totalCells];
        final float[] ownerMinY = new float[totalCells];
        final float[] ownerMaxY = new float[totalCells];
        final float[] ownerMaxSpanX = new float[totalCells];
        final float[] ownerMaxSpanY = new float[totalCells];
        Arrays.fill(ownerMinX, Float.POSITIVE_INFINITY);
        Arrays.fill(ownerMaxX, Float.NEGATIVE_INFINITY);
        Arrays.fill(ownerMinY, Float.POSITIVE_INFINITY);
        Arrays.fill(ownerMaxY, Float.NEGATIVE_INFINITY);
        for (int c = 0; c < totalCells; c++) {
            if (counts[c] > 0) {
                cells[c] = new int[counts[c]];
            }
            if (ownerCounts[c] > 0) {
                ownerCells[c] = new int[ownerCounts[c]];
            }
        }
        final int[] overflow = new int[overflowCount];
        int overflowPos = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                continue;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                overflow[overflowPos++] = t;
                continue;
            }
            final float tMinX = Math.min(ax, Math.min(bx, cx));
            final float tMaxX = Math.max(ax, Math.max(bx, cx));
            final float tMinY = Math.min(ay, Math.min(by, cy));
            final float tMaxY = Math.max(ay, Math.max(by, cy));
            final int minCx = clampCell((int) Math.floor((tMinX - padX - gMinX) * invCellW), gridW);
            final int maxCx = clampCell((int) Math.floor((tMaxX + padX - gMinX) * invCellW), gridW);
            final int minCy = clampCell((int) Math.floor((tMinY - padY - gMinY) * invCellH), gridH);
            final int maxCy = clampCell((int) Math.floor((tMaxY + padY - gMinY) * invCellH), gridH);
            final int cellSpan = (maxCx - minCx + 1) * (maxCy - minCy + 1);
            if (cellSpan > MAX_CELLS_PER_TRIANGLE) {
                overflow[overflowPos++] = t;
                continue;
            }
            for (int cyIdx = minCy; cyIdx <= maxCy; cyIdx++) {
                final int row = cyIdx * gridW;
                for (int cxIdx = minCx; cxIdx <= maxCx; cxIdx++) {
                    final int cellId = row + cxIdx;
                    cells[cellId][writePos[cellId]++] = t;
                }
            }
            final int ownerCx =
                    clampCell((int) Math.floor((((double) ax + bx + cx) * THIRD - gMinX) * invCellW), gridW);
            final int ownerCy =
                    clampCell((int) Math.floor((((double) ay + by + cy) * THIRD - gMinY) * invCellH), gridH);
            final int ownerId = ownerCy * gridW + ownerCx;
            ownerCells[ownerId][ownerWritePos[ownerId]++] = t;
            if (tMinX < ownerMinX[ownerId]) ownerMinX[ownerId] = tMinX;
            if (tMaxX > ownerMaxX[ownerId]) ownerMaxX[ownerId] = tMaxX;
            if (tMinY < ownerMinY[ownerId]) ownerMinY[ownerId] = tMinY;
            if (tMaxY > ownerMaxY[ownerId]) ownerMaxY[ownerId] = tMaxY;
            final float triSpanX = tMaxX - tMinX;
            final float triSpanY = tMaxY - tMinY;
            if (triSpanX > ownerMaxSpanX[ownerId]) ownerMaxSpanX[ownerId] = triSpanX;
            if (triSpanY > ownerMaxSpanY[ownerId]) ownerMaxSpanY[ownerId] = triSpanY;
        }
        return new TriangleGrid(
                gMinX,
                gMaxX,
                gMinY,
                gMaxY,
                gridW,
                gridH,
                invCellW,
                invCellH,
                cells,
                overflow,
                hasSentinelTri,
                ownerCells,
                ownerMinX,
                ownerMaxX,
                ownerMinY,
                ownerMaxY,
                ownerMaxSpanX,
                ownerMaxSpanY);
    }

    /**
     * Checks whether {@code index * step + 1} falls within {@code positions}.
     *
     * @param positions vertex coordinate array
     * @param index vertex index
     * @param step vertex stride
     * @return {@code true} when in bounds
     */
    public static boolean validateVertexOffset(final float[] positions, final int index, final int step) {
        if (index < 0) {
            return false;
        }
        final long offset = (long) index * step;
        return offset + 1L < positions.length;
    }

    /**
     * Clamps {@code cell} into {@code [0, limit - 1]}.
     *
     * @param cell candidate cell index
     * @param limit grid dimension
     * @return clamped cell index
     */
    public static int clampCell(final int cell, final int limit) {
        if (cell < 0) {
            return 0;
        }
        return cell >= limit ? limit - 1 : cell;
    }

    private static int[] collectAllIds(final int[] indices, final int step, final float[] positions) {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        int valid = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!(i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX)
                    && validateVertexOffset(positions, i0, step)
                    && validateVertexOffset(positions, i1, step)
                    && validateVertexOffset(positions, i2, step)) {
                valid++;
            }
        }
        final int[] ids = new int[valid];
        int pos = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!(i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX)) {
                ids[pos++] = t;
            }
        }
        return ids;
    }

    /** Tracks repeated queries against a mesh before promoting it to a full spatial grid. */
    public static final class PendingGridSlot {
        /** Weak reference to the observed vertex position array. */
        public WeakReference<float[]> posRef;
        /** Weak reference to the observed triangle index array. */
        public WeakReference<int[]> idxRef;
        /** Observed position array length. */
        public int posLen;
        /** Observed index array length. */
        public int idxLen;
        /** Observed vertex stride. */
        public int step;
        /** Number of queries observed for this mesh. */
        public int queries;

        /** Creates an empty pending slot. */
        public PendingGridSlot() {}

        /**
         * Resets this slot for a newly observed mesh.
         *
         * @param positions vertex coordinate array
         * @param indices triangle index array
         * @param step vertex stride
         */
        public void reset(final float[] positions, final int[] indices, final int step) {
            this.posRef = new WeakReference<>(positions);
            this.idxRef = new WeakReference<>(indices);
            this.posLen = positions.length;
            this.idxLen = indices.length;
            this.step = step;
            this.queries = 1;
        }

        /** Clears all tracked references and counters. */
        public void clear() {
            this.posRef = null;
            this.idxRef = null;
            this.posLen = 0;
            this.idxLen = 0;
            this.queries = 0;
        }
    }

    /** Thread-local cached spatial grid entry guarded by array identity, fingerprint, and epochs. */
    public static final class GridCacheEntry {
        /** Weak reference to positions array. */
        public final WeakReference<float[]> posRef;
        /** Weak reference to indices array. */
        public final WeakReference<int[]> idxRef;
        /** Vertex stride. */
        public final int step;
        /** Array content fingerprint. */
        public final long digest;
        /** Whether event-driven epoch tracking is active. */
        public final boolean epochTrusted;
        /** Managed positions epoch counter. */
        public final AtomicLong posEpoch;
        /** Managed indices epoch counter. */
        public final AtomicLong idxEpoch;
        /** Positions epoch at build time. */
        public final long capturedPosEpoch;
        /** Indices epoch at build time. */
        public final long capturedIdxEpoch;
        /** Built triangle grid. */
        public final TriangleGrid grid;

        /**
         * Creates a cached spatial grid entry wrapping raw arrays in weak references.
         *
         * @param positions vertex coordinate array
         * @param indices triangle index array
         * @param step vertex stride
         * @param digest array content fingerprint
         * @param epochTrusted whether epoch tracking is active
         * @param posEpoch managed positions epoch counter
         * @param idxEpoch managed indices epoch counter
         * @param capturedPosEpoch positions epoch at build time
         * @param capturedIdxEpoch indices epoch at build time
         * @param grid built triangle grid
         */
        public GridCacheEntry(
                final float[] positions,
                final int[] indices,
                final int step,
                final long digest,
                final boolean epochTrusted,
                final AtomicLong posEpoch,
                final AtomicLong idxEpoch,
                final long capturedPosEpoch,
                final long capturedIdxEpoch,
                final TriangleGrid grid) {
            this.posRef = new WeakReference<>(positions);
            this.idxRef = new WeakReference<>(indices);
            this.step = step;
            this.digest = digest;
            this.epochTrusted = epochTrusted;
            this.posEpoch = posEpoch;
            this.idxEpoch = idxEpoch;
            this.capturedPosEpoch = capturedPosEpoch;
            this.capturedIdxEpoch = capturedIdxEpoch;
            this.grid = grid;
        }
    }

    /** Immutable uniform spatial grid indexing mesh triangles for containment and nearest queries. */
    public static final class TriangleGrid {
        /** Grid minimum X bound. */
        public final double minX;
        /** Grid maximum X bound. */
        public final double maxX;
        /** Grid minimum Y bound. */
        public final double minY;
        /** Grid maximum Y bound. */
        public final double maxY;
        /** Grid cell width count. */
        public final int gridW;
        /** Grid cell height count. */
        public final int gridH;
        /** Inverse X cell width. */
        public final double invCellW;
        /** Inverse Y cell height. */
        public final double invCellH;
        /** Triangle indices per overlapped cell. */
        public final int[][] cells;
        /** Triangles spanning too many cells or with non-finite coordinates. */
        public final int[] overflowTris;
        /** Whether any sentinel {@code (-1,-1,-1)} triangle was present. */
        public final boolean hasSentinelTri;
        /** Triangle indices grouped by centroid owner cell. */
        public final int[][] ownerCells;
        /** Per-owner-cell minimum X. */
        public final float[] ownerMinX;
        /** Per-owner-cell maximum X. */
        public final float[] ownerMaxX;
        /** Per-owner-cell minimum Y. */
        public final float[] ownerMinY;
        /** Per-owner-cell maximum Y. */
        public final float[] ownerMaxY;
        /** Per-owner-cell maximum triangle X span. */
        public final float[] ownerMaxSpanX;
        /** Per-owner-cell maximum triangle Y span. */
        public final float[] ownerMaxSpanY;

        /**
         * Creates an immutable uniform triangle grid.
         *
         * @param minX grid minimum X bound
         * @param maxX grid maximum X bound
         * @param minY grid minimum Y bound
         * @param maxY grid maximum Y bound
         * @param gridW grid cell width count
         * @param gridH grid cell height count
         * @param invCellW inverse X cell width
         * @param invCellH inverse Y cell height
         * @param cells triangle indices per overlapped cell
         * @param overflowTris overflow triangle indices
         * @param hasSentinelTri whether a sentinel triangle was present
         * @param ownerCells triangle indices grouped by centroid owner cell
         * @param ownerMinX per-owner-cell minimum X
         * @param ownerMaxX per-owner-cell maximum X
         * @param ownerMinY per-owner-cell minimum Y
         * @param ownerMaxY per-owner-cell maximum Y
         * @param ownerMaxSpanX per-owner-cell maximum triangle X span
         * @param ownerMaxSpanY per-owner-cell maximum triangle Y span
         */
        public TriangleGrid(
                final double minX,
                final double maxX,
                final double minY,
                final double maxY,
                final int gridW,
                final int gridH,
                final double invCellW,
                final double invCellH,
                final int[][] cells,
                final int[] overflowTris,
                final boolean hasSentinelTri,
                final int[][] ownerCells,
                final float[] ownerMinX,
                final float[] ownerMaxX,
                final float[] ownerMinY,
                final float[] ownerMaxY,
                final float[] ownerMaxSpanX,
                final float[] ownerMaxSpanY) {
            this.minX = minX;
            this.maxX = maxX;
            this.minY = minY;
            this.maxY = maxY;
            this.gridW = gridW;
            this.gridH = gridH;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.cells = cells;
            this.overflowTris = overflowTris;
            this.hasSentinelTri = hasSentinelTri;
            this.ownerCells = ownerCells;
            this.ownerMinX = ownerMinX;
            this.ownerMaxX = ownerMaxX;
            this.ownerMinY = ownerMinY;
            this.ownerMaxY = ownerMaxY;
            this.ownerMaxSpanX = ownerMaxSpanX;
            this.ownerMaxSpanY = ownerMaxSpanY;
        }
    }
}
