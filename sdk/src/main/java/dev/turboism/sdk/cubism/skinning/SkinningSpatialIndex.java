package dev.turboism.sdk.cubism.skinning;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight 2D uniform-grid spatial indices for skinning weight transfer sampling.
 */
final class SkinningSpatialIndex {

    private static final float BARYCENTRIC_EPS = 1e-4F;
    private static final double DEGENERATE_AREA_EPS = 1e-12;
    private static final int MAX_GRID_DIM = 64;

    private SkinningSpatialIndex() {}

    record SampleResult(boolean isSingle, int i0, int i1, int i2, float u, float v, float w) {
        static SampleResult single(final int idx) {
            return new SampleResult(true, idx, idx, idx, 1.0F, 0.0F, 0.0F);
        }

        static SampleResult barycentric(
                final int i0, final int i1, final int i2, final float u, final float v, final float w) {
            return new SampleResult(false, i0, i1, i2, u, v, w);
        }
    }

    /** Lightweight 2D Uniform Grid over source mesh triangles for O(1)-average barycentric lookup. */
    static final class TriangleGrid {
        private final float[] vx;
        private final float[] vy;
        private final int[] triIndices;
        private final float minX;
        private final float minY;
        private final float maxX;
        private final float maxY;
        private final float invCellW;
        private final float invCellH;
        private final int cols;
        private final int rows;
        private final int[][] cells;

        private TriangleGrid(
                final float[] vx,
                final float[] vy,
                final int[] triIndices,
                final float minX,
                final float minY,
                final float maxX,
                final float maxY,
                final float invCellW,
                final float invCellH,
                final int cols,
                final int rows,
                final int[][] cells) {
            this.vx = vx;
            this.vy = vy;
            this.triIndices = triIndices;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.cols = cols;
            this.rows = rows;
            this.cells = cells;
        }

        static TriangleGrid build(final float[] vx, final float[] vy, final List<Integer> indices) {
            final int triCount = indices.size() / 3;
            final int[] flat = new int[triCount * 3];
            for (int i = 0; i < flat.length; i++) {
                flat[i] = indices.get(i);
            }
            if (triCount == 0 || vx.length == 0) {
                return new TriangleGrid(vx, vy, flat, 0, 0, 0, 0, 0, 0, 0, 0, new int[0][]);
            }

            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < vx.length; i++) {
                if (vx[i] < minX) minX = vx[i];
                if (vx[i] > maxX) maxX = vx[i];
                if (vy[i] < minY) minY = vy[i];
                if (vy[i] > maxY) maxY = vy[i];
            }

            final int dim = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(Math.sqrt(triCount))));
            final float width = Math.max(maxX - minX, 1e-6F);
            final float height = Math.max(maxY - minY, 1e-6F);
            final float invCellW = dim / width;
            final float invCellH = dim / height;
            final int cellCount = dim * dim;

            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int t = 0; t < triCount; t++) {
                final int i0 = flat[t * 3];
                final int i1 = flat[t * 3 + 1];
                final int i2 = flat[t * 3 + 2];
                final float tMinX = Math.min(vx[i0], Math.min(vx[i1], vx[i2]));
                final float tMaxX = Math.max(vx[i0], Math.max(vx[i1], vx[i2]));
                final float tMinY = Math.min(vy[i0], Math.min(vy[i1], vy[i2]));
                final float tMaxY = Math.max(vy[i0], Math.max(vy[i1], vy[i2]));

                final int c0 = clampCell((int) ((tMinX - minX) * invCellW), dim);
                final int c1 = clampCell((int) ((tMaxX - minX) * invCellW), dim);
                final int r0 = clampCell((int) ((tMinY - minY) * invCellH), dim);
                final int r1 = clampCell((int) ((tMaxY - minY) * invCellH), dim);
                for (int r = r0; r <= r1; r++) {
                    for (int c = c0; c <= c1; c++) {
                        final int cellIdx = r * dim + c;
                        ArrayList<Integer> bucket = buckets.get(cellIdx);
                        if (bucket == null) {
                            bucket = new ArrayList<>(4);
                            buckets.set(cellIdx, bucket);
                        }
                        bucket.add(t);
                    }
                }
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new TriangleGrid(vx, vy, flat, minX, minY, maxX, maxY, invCellW, invCellH, dim, dim, cells);
        }

        SampleResult sample(final float px, final float py) {
            if (cols == 0 || rows == 0) {
                return null;
            }
            if (px < minX - BARYCENTRIC_EPS
                    || px > maxX + BARYCENTRIC_EPS
                    || py < minY - BARYCENTRIC_EPS
                    || py > maxY + BARYCENTRIC_EPS) {
                return null;
            }
            final int c = clampCell((int) ((px - minX) * invCellW), cols);
            final int r = clampCell((int) ((py - minY) * invCellH), rows);
            final int[] candidates = cells[r * cols + c];
            for (final int t : candidates) {
                final int i0 = triIndices[t * 3];
                final int i1 = triIndices[t * 3 + 1];
                final int i2 = triIndices[t * 3 + 2];

                final double ax = vx[i0];
                final double ay = vy[i0];
                final double bx = vx[i1];
                final double by = vy[i1];
                final double cx = vx[i2];
                final double cy = vy[i2];

                final double v0x = bx - ax;
                final double v0y = by - ay;
                final double v1x = cx - ax;
                final double v1y = cy - ay;
                final double denom = v0x * v1y - v1x * v0y;
                if (Math.abs(denom) < DEGENERATE_AREA_EPS) {
                    continue;
                }
                final double v2x = px - ax;
                final double v2y = py - ay;
                final double v = (v2x * v1y - v1x * v2y) / denom;
                final double w = (v0x * v2y - v2x * v0y) / denom;
                final double u = 1.0 - v - w;
                if (u >= -BARYCENTRIC_EPS && v >= -BARYCENTRIC_EPS && w >= -BARYCENTRIC_EPS) {
                    final double cu = Math.max(0.0, u);
                    final double cv = Math.max(0.0, v);
                    final double cw = Math.max(0.0, w);
                    final double sum = cu + cv + cw;
                    if (sum > 0.0) {
                        return SampleResult.barycentric(
                                i0, i1, i2, (float) (cu / sum), (float) (cv / sum), (float) (cw / sum));
                    }
                }
            }
            return null;
        }

        private static int clampCell(final int value, final int dim) {
            return Math.max(0, Math.min(dim - 1, value));
        }
    }

    /** Lightweight 2D Uniform Grid over source vertices for bounded nearest-neighbor search. */
    static final class PointGrid {
        private final float[] vx;
        private final float[] vy;
        private final float minX;
        private final float minY;
        private final float invCellW;
        private final float invCellH;
        private final int cols;
        private final int rows;
        private final int[][] cells;

        private PointGrid(
                final float[] vx,
                final float[] vy,
                final float minX,
                final float minY,
                final float invCellW,
                final float invCellH,
                final int cols,
                final int rows,
                final int[][] cells) {
            this.vx = vx;
            this.vy = vy;
            this.minX = minX;
            this.minY = minY;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.cols = cols;
            this.rows = rows;
            this.cells = cells;
        }

        static PointGrid build(final float[] vx, final float[] vy, final float tolerance) {
            if (vx.length == 0) {
                return new PointGrid(vx, vy, 0, 0, 0, 0, 0, 0, new int[0][]);
            }
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < vx.length; i++) {
                if (vx[i] < minX) minX = vx[i];
                if (vx[i] > maxX) maxX = vx[i];
                if (vy[i] < minY) minY = vy[i];
                if (vy[i] > maxY) maxY = vy[i];
            }

            final int baseDim = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(Math.sqrt(vx.length))));
            final float width = Math.max(maxX - minX, 1e-6F);
            final float height = Math.max(maxY - minY, 1e-6F);
            final float cellW = Math.max(width / baseDim, tolerance > 0.0F ? tolerance : width / baseDim);
            final float cellH = Math.max(height / baseDim, tolerance > 0.0F ? tolerance : height / baseDim);
            final int cols = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(width / cellW)));
            final int rows = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(height / cellH)));
            final float invCellW = cols / width;
            final float invCellH = rows / height;
            final int cellCount = cols * rows;

            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int i = 0; i < vx.length; i++) {
                final int c = Math.max(0, Math.min(cols - 1, (int) ((vx[i] - minX) * invCellW)));
                final int r = Math.max(0, Math.min(rows - 1, (int) ((vy[i] - minY) * invCellH)));
                final int cellIdx = r * cols + c;
                ArrayList<Integer> bucket = buckets.get(cellIdx);
                if (bucket == null) {
                    bucket = new ArrayList<>(4);
                    buckets.set(cellIdx, bucket);
                }
                bucket.add(i);
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new PointGrid(vx, vy, minX, minY, invCellW, invCellH, cols, rows, cells);
        }

        SampleResult findNearest(final float px, final float py, final float tolerance) {
            if (cols == 0 || rows == 0) {
                return null;
            }
            final double maxDistSq = (double) tolerance * (double) tolerance;
            final int cMin = Math.max(0, Math.min(cols - 1, (int) Math.floor((px - tolerance - minX) * invCellW)));
            final int cMax = Math.max(0, Math.min(cols - 1, (int) Math.floor((px + tolerance - minX) * invCellW)));
            final int rMin = Math.max(0, Math.min(rows - 1, (int) Math.floor((py - tolerance - minY) * invCellH)));
            final int rMax = Math.max(0, Math.min(rows - 1, (int) Math.floor((py + tolerance - minY) * invCellH)));

            int bestIdx = -1;
            double bestDistSq = Double.POSITIVE_INFINITY;
            for (int r = rMin; r <= rMax; r++) {
                for (int c = cMin; c <= cMax; c++) {
                    for (final int idx : cells[r * cols + c]) {
                        final double dx = vx[idx] - px;
                        final double dy = vy[idx] - py;
                        final double distSq = dx * dx + dy * dy;
                        if (distSq <= maxDistSq && (distSq < bestDistSq || (distSq == bestDistSq && idx < bestIdx))) {
                            bestDistSq = distSq;
                            bestIdx = idx;
                        }
                    }
                }
            }
            return bestIdx >= 0 ? SampleResult.single(bestIdx) : null;
        }
    }
}
