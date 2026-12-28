package dev.turboism.plugin.turbomesh.domain;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.Arrays;
import java.util.List;

/**
 * Maps a UV sample to the ArtMesh's local position space. Primary lookup is barycentric
 * interpolation inside the existing mesh triangle containing the UV point — that preserves the
 * mesh's exact UV→position semantics. Points outside every triangle (or a degenerate source
 * mesh) fall back to a least-squares affine fit over all existing vertices, matching the
 * previous engine's approach.
 */
public final class UvToPosition {

    private static final double BBOX_EPS = 1.0e-6;
    private static final double DET_EPS = 1.0e-12;
    private static final double BARY_EPS = -1.0e-4;
    private static final int UV_STRIDE = 11;
    private static final int POS_STRIDE = 6;
    private static final int GRID_MIN_TRIANGLES = 16;
    private static final int MAX_GRID_AXIS = 256;
    private static final int MAX_GRID_CELLS = 16_384;
    private static final int MAX_GRID_ENTRIES_PER_TRIANGLE = 16;
    private static final int MIN_GRID_ENTRIES_CAP = 4_096;
    private static final double[] EMPTY_DOUBLES = new double[0];
    private static final float[] EMPTY_FLOATS = new float[0];

    private final int triangleCount;
    private final double[] triUvData;
    private final float[] triPosData;
    private final double globalMinU;
    private final double globalMaxU;
    private final double globalMinV;
    private final double globalMaxV;
    private final int gridCols;
    private final int gridRows;
    private final double invCellWidth;
    private final double invCellHeight;
    private final int[] cellOffsets;
    private final int[] cellTriangles;
    private final UvAffine affine;

    private UvToPosition(
            final int triangleCount,
            final double[] triUvData,
            final float[] triPosData,
            final double globalMinU,
            final double globalMaxU,
            final double globalMinV,
            final double globalMaxV,
            final int gridCols,
            final int gridRows,
            final double invCellWidth,
            final double invCellHeight,
            final int[] cellOffsets,
            final int[] cellTriangles,
            final UvAffine affine) {
        this.triangleCount = triangleCount;
        this.triUvData = triUvData;
        this.triPosData = triPosData;
        this.globalMinU = globalMinU;
        this.globalMaxU = globalMaxU;
        this.globalMinV = globalMinV;
        this.globalMaxV = globalMaxV;
        this.gridCols = gridCols;
        this.gridRows = gridRows;
        this.invCellWidth = invCellWidth;
        this.invCellHeight = invCellHeight;
        this.cellOffsets = cellOffsets;
        this.cellTriangles = cellTriangles;
        this.affine = affine;
    }

    /**
     * Builds a UV→position mapper: least-squares affine fit, then per-triangle barycentric
     * correction for UVs that fall outside the affine's reliable region.
     *
     * @param uvs the uvs
     * @param positions the positions
     * @param indices the indices
     * @return the resulting uv to position
     */
    public static UvToPosition of(final List<Point2> uvs, final List<Point2> positions, final List<Integer> indices) {
        final UvAffine affine = UvAffine.fit(uvs, positions);
        final int maxTriangles = indices.size() / 3;
        if (maxTriangles == 0) {
            return new UvToPosition(
                    0, EMPTY_DOUBLES, EMPTY_FLOATS, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0.0, null, null, affine);
        }

        double[] uvData = new double[maxTriangles * UV_STRIDE];
        float[] posData = new float[maxTriangles * POS_STRIDE];
        int validCount = 0;
        double gMinU = Double.POSITIVE_INFINITY;
        double gMaxU = Double.NEGATIVE_INFINITY;
        double gMinV = Double.POSITIVE_INFINITY;
        double gMaxV = Double.NEGATIVE_INFINITY;

        for (int t = 0; t + 2 < indices.size(); t += 3) {
            final int ia = indices.get(t);
            final int ib = indices.get(t + 1);
            final int ic = indices.get(t + 2);
            final Point2 a = uvs.get(ia);
            final Point2 b = uvs.get(ib);
            final Point2 c = uvs.get(ic);
            final float ax = a.x();
            final float ay = a.y();
            final float bx = b.x();
            final float by = b.y();
            final float cx = c.x();
            final float cy = c.y();
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                continue;
            }
            final float byCy = by - cy;
            final float axCx = ax - cx;
            final float cxBx = cx - bx;
            final float ayCy = ay - cy;
            final double det = byCy * axCx + cxBx * ayCy;
            if (!Double.isFinite(det) || Math.abs(det) < DET_EPS) {
                continue;
            }
            final float cyAy = cy - ay;
            final double minU = Math.min(ax, Math.min(bx, cx)) - BBOX_EPS;
            final double maxU = Math.max(ax, Math.max(bx, cx)) + BBOX_EPS;
            final double minV = Math.min(ay, Math.min(by, cy)) - BBOX_EPS;
            final double maxV = Math.max(ay, Math.max(by, cy)) + BBOX_EPS;

            final int uvOff = validCount * UV_STRIDE;
            uvData[uvOff] = minU;
            uvData[uvOff + 1] = maxU;
            uvData[uvOff + 2] = minV;
            uvData[uvOff + 3] = maxV;
            uvData[uvOff + 4] = byCy;
            uvData[uvOff + 5] = cxBx;
            uvData[uvOff + 6] = cyAy;
            uvData[uvOff + 7] = axCx;
            uvData[uvOff + 8] = cx;
            uvData[uvOff + 9] = cy;
            uvData[uvOff + 10] = det;

            final Point2 pa = positions.get(ia);
            final Point2 pb = positions.get(ib);
            final Point2 pc = positions.get(ic);
            final int posOff = validCount * POS_STRIDE;
            posData[posOff] = pa.x();
            posData[posOff + 1] = pa.y();
            posData[posOff + 2] = pb.x();
            posData[posOff + 3] = pb.y();
            posData[posOff + 4] = pc.x();
            posData[posOff + 5] = pc.y();

            if (minU < gMinU) {
                gMinU = minU;
            }
            if (maxU > gMaxU) {
                gMaxU = maxU;
            }
            if (minV < gMinV) {
                gMinV = minV;
            }
            if (maxV > gMaxV) {
                gMaxV = maxV;
            }
            validCount++;
        }

        if (validCount == 0) {
            return new UvToPosition(
                    0, EMPTY_DOUBLES, EMPTY_FLOATS, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0.0, null, null, affine);
        }

        if (validCount < maxTriangles) {
            uvData = Arrays.copyOf(uvData, validCount * UV_STRIDE);
            posData = Arrays.copyOf(posData, validCount * POS_STRIDE);
        }

        int gridCols = 0;
        int gridRows = 0;
        double invCellWidth = 0.0;
        double invCellHeight = 0.0;
        int[] cellOffsets = null;
        int[] cellTriangles = null;

        final double spanU = gMaxU - gMinU;
        final double spanV = gMaxV - gMinV;
        if (validCount > GRID_MIN_TRIANGLES
                && Double.isFinite(spanU)
                && Double.isFinite(spanV)
                && spanU > 0.0
                && spanV > 0.0) {
            final int targetCells = Math.min(MAX_GRID_CELLS, Math.max(4, validCount));
            final double aspect = Math.max(1.0 / MAX_GRID_AXIS, Math.min(MAX_GRID_AXIS, spanU / spanV));
            int cols = clamp((int) Math.round(Math.sqrt(targetCells * aspect)), 1, MAX_GRID_AXIS);
            int rows = clamp((int) Math.round(Math.sqrt(targetCells / aspect)), 1, MAX_GRID_AXIS);
            if (cols * rows > MAX_GRID_CELLS) {
                rows = Math.max(1, MAX_GRID_CELLS / cols);
            }
            final double invW = cols / spanU;
            final double invH = rows / spanV;
            final int cellCount = cols * rows;
            final int[] counts = new int[cellCount];
            final long maxEntries =
                    Math.max((long) MIN_GRID_ENTRIES_CAP, (long) validCount * MAX_GRID_ENTRIES_PER_TRIANGLE);
            long totalEntries = 0L;
            boolean overflow = false;

            for (int i = 0; i < validCount; i++) {
                final int uvOff = i * UV_STRIDE;
                final int c0 = clampCell((int) ((uvData[uvOff] - gMinU) * invW), cols);
                final int c1 = clampCell((int) ((uvData[uvOff + 1] - gMinU) * invW), cols);
                final int r0 = clampCell((int) ((uvData[uvOff + 2] - gMinV) * invH), rows);
                final int r1 = clampCell((int) ((uvData[uvOff + 3] - gMinV) * invH), rows);
                totalEntries += (long) (c1 - c0 + 1) * (r1 - r0 + 1);
                if (totalEntries > maxEntries) {
                    overflow = true;
                    break;
                }
                for (int r = r0; r <= r1; r++) {
                    final int rowBase = r * cols;
                    for (int c = c0; c <= c1; c++) {
                        counts[rowBase + c]++;
                    }
                }
            }

            if (!overflow) {
                final int[] offsets = new int[cellCount + 1];
                int sum = 0;
                for (int cell = 0; cell < cellCount; cell++) {
                    offsets[cell] = sum;
                    final int count = counts[cell];
                    counts[cell] = sum; // reuse as write cursor for pass 2
                    sum += count;
                }
                offsets[cellCount] = sum;

                final int[] tris = new int[sum];
                for (int i = 0; i < validCount; i++) {
                    final int uvOff = i * UV_STRIDE;
                    final int c0 = clampCell((int) ((uvData[uvOff] - gMinU) * invW), cols);
                    final int c1 = clampCell((int) ((uvData[uvOff + 1] - gMinU) * invW), cols);
                    final int r0 = clampCell((int) ((uvData[uvOff + 2] - gMinV) * invH), rows);
                    final int r1 = clampCell((int) ((uvData[uvOff + 3] - gMinV) * invH), rows);
                    for (int r = r0; r <= r1; r++) {
                        final int rowBase = r * cols;
                        for (int c = c0; c <= c1; c++) {
                            tris[counts[rowBase + c]++] = i;
                        }
                    }
                }

                gridCols = cols;
                gridRows = rows;
                invCellWidth = invW;
                invCellHeight = invH;
                cellOffsets = offsets;
                cellTriangles = tris;
            }
        }

        return new UvToPosition(
                validCount,
                uvData,
                posData,
                gMinU,
                gMaxU,
                gMinV,
                gMaxV,
                gridCols,
                gridRows,
                invCellWidth,
                invCellHeight,
                cellOffsets,
                cellTriangles,
                affine);
    }

    /**
     * Maps {@code (u, v)} into position space.
     *
     * @param u the u-coordinate
     * @param v the v-coordinate
     * @return the map
     */
    public Point2 map(final double u, final double v) {
        if (triangleCount == 0
                || !Double.isFinite(u)
                || !Double.isFinite(v)
                || u < globalMinU
                || u > globalMaxU
                || v < globalMinV
                || v > globalMaxV) {
            return affine.map(u, v);
        }

        if (cellOffsets != null) {
            final int col = clampCell((int) ((u - globalMinU) * invCellWidth), gridCols);
            final int row = clampCell((int) ((v - globalMinV) * invCellHeight), gridRows);
            final int cell = row * gridCols + col;
            final int start = cellOffsets[cell];
            final int end = cellOffsets[cell + 1];
            for (int idx = start; idx < end; idx++) {
                final Point2 hit = tryMapTriangle(cellTriangles[idx], u, v);
                if (hit != null) {
                    return hit;
                }
            }
            return affine.map(u, v);
        }

        for (int i = 0; i < triangleCount; i++) {
            final Point2 hit = tryMapTriangle(i, u, v);
            if (hit != null) {
                return hit;
            }
        }
        return affine.map(u, v);
    }

    private Point2 tryMapTriangle(final int triIndex, final double u, final double v) {
        final int uvOff = triIndex * UV_STRIDE;
        final double[] data = this.triUvData;
        if (u < data[uvOff] || u > data[uvOff + 1] || v < data[uvOff + 2] || v > data[uvOff + 3]) {
            return null;
        }
        final double du = u - data[uvOff + 8];
        final double dv = v - data[uvOff + 9];
        final double det = data[uvOff + 10];
        final double w0 = (data[uvOff + 4] * du + data[uvOff + 5] * dv) / det;
        final double w1 = (data[uvOff + 6] * du + data[uvOff + 7] * dv) / det;
        final double w2 = 1.0 - w0 - w1;
        if (w0 >= BARY_EPS && w1 >= BARY_EPS && w2 >= BARY_EPS) {
            final int posOff = triIndex * POS_STRIDE;
            final float[] pos = this.triPosData;
            return new Point2((float) (w0 * pos[posOff] + w1 * pos[posOff + 2] + w2 * pos[posOff + 4]), (float)
                    (w0 * pos[posOff + 1] + w1 * pos[posOff + 3] + w2 * pos[posOff + 5]));
        }
        return null;
    }

    private static int clamp(final int value, final int min, final int max) {
        return value < min ? min : Math.min(value, max);
    }

    private static int clampCell(final int cell, final int limit) {
        if (cell < 0) {
            return 0;
        }
        return cell >= limit ? limit - 1 : cell;
    }

    /** Least-squares affine {@code (u, v) -> (x, y)} fit over the given correspondences. */
    public static final class UvAffine {
        private final double a, b, tx, c, d, ty;

        private UvAffine(
                final double a, final double b, final double tx, final double c, final double d, final double ty) {
            this.a = a;
            this.b = b;
            this.tx = tx;
            this.c = c;
            this.d = d;
            this.ty = ty;
        }

        /** Fits {@code pos ≈ [a b tx; c d ty] * [u v 1]} by normal equations. */
        static UvAffine fit(final List<Point2> uv, final List<Point2> pos) {
            if (uv.size() < 3 || uv.size() != pos.size()) {
                return boundsFallback(uv, pos);
            }
            double su = 0, sv = 0, suu = 0, suv = 0, svv = 0;
            double sx = 0, sy = 0, sux = 0, svx = 0, suy = 0, svy = 0;
            for (int i = 0; i < uv.size(); i++) {
                final double u = uv.get(i).x();
                final double v = uv.get(i).y();
                final double x = pos.get(i).x();
                final double y = pos.get(i).y();
                su += u;
                sv += v;
                suu += u * u;
                suv += u * v;
                svv += v * v;
                sx += x;
                sy += y;
                sux += u * x;
                svx += v * x;
                suy += u * y;
                svy += v * y;
            }
            final double n = uv.size();
            final double[][] m = {
                {suu, suv, su, sux},
                {suv, svv, sv, svx},
                {su, sv, n, sx}
            };
            final double[] xRow = solve3x3(m);
            final double[][] m2 = {
                {suu, suv, su, suy},
                {suv, svv, sv, svy},
                {su, sv, n, sy}
            };
            final double[] yRow = solve3x3(m2);
            if (xRow == null || yRow == null) {
                return boundsFallback(uv, pos);
            }
            return new UvAffine(xRow[0], xRow[1], xRow[2], yRow[0], yRow[1], yRow[2]);
        }

        /** Scales the UV bounding box onto the position bounding box when a fit is impossible. */
        private static UvAffine boundsFallback(final List<Point2> uv, final List<Point2> pos) {
            if (uv.isEmpty()) {
                return new UvAffine(1, 0, 0, 0, 1, 0);
            }
            double minU = Double.MAX_VALUE, maxU = -Double.MAX_VALUE;
            double minV = Double.MAX_VALUE, maxV = -Double.MAX_VALUE;
            double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
            double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int i = 0; i < uv.size(); i++) {
                minU = Math.min(minU, uv.get(i).x());
                maxU = Math.max(maxU, uv.get(i).x());
                minV = Math.min(minV, uv.get(i).y());
                maxV = Math.max(maxV, uv.get(i).y());
                minX = Math.min(minX, pos.get(i).x());
                maxX = Math.max(maxX, pos.get(i).x());
                minY = Math.min(minY, pos.get(i).y());
                maxY = Math.max(maxY, pos.get(i).y());
            }
            final double su = maxU - minU;
            final double sv = maxV - minV;
            final double a = su > 1.0e-9 ? (maxX - minX) / su : 0;
            final double d = sv > 1.0e-9 ? (maxY - minY) / sv : 0;
            return new UvAffine(a, 0, minX - a * minU, 0, d, minY - d * minV);
        }

        /**
         * Applies the fitted transform to {@code (u, v)}.
         *
         * @param u the u-coordinate
         * @param v the v-coordinate
         * @return the map
         */
        public Point2 map(final double u, final double v) {
            return new Point2((float) (a * u + b * v + tx), (float) (c * u + d * v + ty));
        }

        private static double[] solve3x3(final double[][] m) {
            for (int col = 0; col < 3; col++) {
                int pivot = col;
                for (int r = col + 1; r < 3; r++) {
                    if (Math.abs(m[r][col]) > Math.abs(m[pivot][col])) {
                        pivot = r;
                    }
                }
                if (Math.abs(m[pivot][col]) < 1.0e-14) {
                    return null;
                }
                final double[] tmp = m[pivot];
                m[pivot] = m[col];
                m[col] = tmp;
                for (int r = col + 1; r < 3; r++) {
                    final double f = m[r][col] / m[col][col];
                    for (int k = col; k < 4; k++) {
                        m[r][k] -= f * m[col][k];
                    }
                }
            }
            final double[] out = new double[3];
            for (int r = 2; r >= 0; r--) {
                double acc = m[r][3];
                for (int k = r + 1; k < 3; k++) {
                    acc -= m[r][k] * out[k];
                }
                out[r] = acc / m[r][r];
            }
            return out;
        }
    }
}
