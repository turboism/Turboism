package dev.turboism.adapter.cubism.mesh;

import java.util.Arrays;
import java.util.List;

/** Shared vertex matching; host references, coordinate transforms and undo stay with the adapters. */
public final class MeshMirrorVertexResolver {
    private static final double TIE_EPSILON = 1e-12;
    private static final double MAX_CELL_INDEX = 9e18;
    private static final int MIN_HASH_BUCKETS = 16;

    private MeshMirrorVertexResolver() {}

    /**
     * Computes the distance from a candidate to a reflected source vertex.
     *
     * @param <T> the element or value type
     */
    @FunctionalInterface
    public interface Distance<T> {
        /**
         * Returns the candidate distance, or a non-finite value when it cannot be measured.
         *
         * @param candidate the candidate
         * @return the resulting double
         * @throws java.lang.ReflectiveOperationException if an error occurs
         */
        double from(T candidate) throws ReflectiveOperationException;
    }

    /**
     * Preserves the native topology editor's first-nearest and strict tolerance semantics.
     *
     * @param <T> the element or value type
     * @param candidates the candidates
     * @param tolerance the tolerance
     * @param distance the distance
     * @return the nearest
     * @throws java.lang.ReflectiveOperationException if an error occurs
     */
    public static <T> T nearest(Iterable<T> candidates, float tolerance, Distance<T> distance)
            throws ReflectiveOperationException {
        T nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (T candidate : candidates) {
            double value = distance.from(candidate);
            if (value >= 0 && value < best) {
                best = value;
                nearest = candidate;
            }
        }
        return nearest != null && best < tolerance ? nearest : null;
    }

    /**
     * Builds mutual, unambiguous pairs for a fixed gesture snapshot. On-axis points map to -1.
     * A tolerance-sized spatial index avoids scanning the entire mesh for each vertex.
     *
     * @param points the points
     * @param axis the axis
     * @param tolerance the tolerance
     * @return the pairs
     */
    public static int[] pairs(List<MeshMirrorGeometry.Point> points, MeshMirrorGeometry.Line axis, float tolerance) {
        int count = points.size();
        float[] xy = new float[count * 2];
        for (int i = 0; i < count; i++) {
            MeshMirrorGeometry.Point point = points.get(i);
            xy[i * 2] = point.x();
            xy[i * 2 + 1] = point.y();
        }
        return pairs(
                xy,
                count,
                axis.anchor().x(),
                axis.anchor().y(),
                axis.direction().x(),
                axis.direction().y(),
                tolerance);
    }

    /**
     * Builds mutual, unambiguous pairs directly from packed {@code [x0, y0, x1, y1, ...]} coordinates
     * using primitive spatial-hash buckets to avoid per-vertex object allocations.
     *
     * @param xy the xy
     * @param count the count
     * @param anchorX the anchor x
     * @param anchorY the anchor y
     * @param dirX the dir x
     * @param dirY the dir y
     * @param tolerance the tolerance
     * @return the pairs
     */
    public static int[] pairs(
            float[] xy, int count, float anchorX, float anchorY, float dirX, float dirY, float tolerance) {
        if (!Float.isFinite(tolerance) || tolerance <= 0) throw new IllegalArgumentException("invalid tolerance");
        if (xy == null || count < 0 || xy.length < count * 2) throw new IllegalArgumentException("invalid points");
        if (count == 0) return new int[0];

        int bucketCount = tableSize(count);
        int mask = bucketCount - 1;
        int[] head = new int[bucketCount];
        Arrays.fill(head, -1);
        int[] next = new int[count];
        long[] cellX = new long[count];
        long[] cellY = new long[count];
        double cellSize = tolerance;

        for (int i = 0; i < count; i++) {
            float px = xy[i * 2];
            float py = xy[i * 2 + 1];
            if (!Float.isFinite(px) || !Float.isFinite(py)) throw new IllegalArgumentException("invalid point");
            long cx = cellCoord(px, cellSize);
            long cy = cellCoord(py, cellSize);
            cellX[i] = cx;
            cellY[i] = cy;
            int slot = cellHash(cx, cy) & mask;
            next[i] = head[slot];
            head[slot] = i;
        }

        int[] nearest = new int[count];
        Arrays.fill(nearest, -1);
        double limit = (double) tolerance * tolerance;
        float normalX = -dirY;
        float normalY = dirX;

        for (int i = 0; i < count; i++) {
            float px = xy[i * 2];
            float py = xy[i * 2 + 1];
            float signedDistance = (px - anchorX) * normalX + (py - anchorY) * normalY;
            float rx = px - 2.0f * signedDistance * normalX;
            float ry = py - 2.0f * signedDistance * normalY;
            long rcx = cellCoord(rx, cellSize);
            long rcy = cellCoord(ry, cellSize);
            double best = limit;
            boolean ambiguous = false;
            for (long x = rcx - 1; x <= rcx + 1; x++) {
                for (long y = rcy - 1; y <= rcy + 1; y++) {
                    for (int j = head[cellHash(x, y) & mask]; j >= 0; j = next[j]) {
                        if (cellX[j] != x || cellY[j] != y) continue;
                        double dx = rx - xy[j * 2];
                        double dy = ry - xy[j * 2 + 1];
                        double value = dx * dx + dy * dy;
                        if (value < best - TIE_EPSILON) {
                            nearest[i] = j;
                            best = value;
                            ambiguous = false;
                        } else if (Math.abs(value - best) <= TIE_EPSILON) {
                            ambiguous = true;
                        }
                    }
                }
            }
            if (ambiguous) nearest[i] = -1;
        }

        int[] pairs = new int[count];
        Arrays.fill(pairs, -1);
        for (int i = 0; i < count; i++) {
            int j = nearest[i];
            if (j >= 0 && j != i && nearest[j] == i) pairs[i] = j;
        }
        return pairs;
    }

    private static int tableSize(int count) {
        int desired = Math.max(MIN_HASH_BUCKETS, count * 2);
        int highest = Integer.highestOneBit(desired - 1) << 1;
        return highest > 0 ? highest : 1 << 30;
    }

    private static int cellHash(long x, long y) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL;
        return (int) (h ^ (h >>> 32));
    }

    private static long cellCoord(float value, double cellSize) {
        double scaled = Math.floor(value / cellSize);
        if (Math.abs(scaled) > MAX_CELL_INDEX) throw new IllegalArgumentException("coordinate range");
        return (long) scaled;
    }

    /**
     * Builds a reusable primitive spatial hash index for single-target nearest-neighbor queries.
     *
     * <p>Preserves {@link #nearest}'s strict {@code < tolerance} and first-in-enumeration-order
     * tie-breaking semantics. Non-finite candidate coordinates are skipped, {@code tolerance <= 0}
     * or {@code NaN} yields an empty index that always returns {@code -1}, and infinite tolerances
     * or coordinates exceeding {@link #MAX_CELL_INDEX} safely fall back to a zero-reflection linear
     * scan over the primitive array without throwing.
     */
    static SpatialIndex spatialIndex(float[] xy, int count, float tolerance) {
        if (xy == null || count <= 0 || xy.length < count * 2 || Float.isNaN(tolerance) || tolerance <= 0.0f) {
            return SpatialIndex.EMPTY;
        }
        if (!Float.isFinite(tolerance)) {
            return SpatialIndex.linear(xy, count, tolerance);
        }

        int bucketCount = tableSize(count);
        int mask = bucketCount - 1;
        int[] head = new int[bucketCount];
        Arrays.fill(head, -1);
        int[] next = new int[count];
        long[] cellX = new long[count];
        long[] cellY = new long[count];
        double cellSize = tolerance;
        double safeCellLimit = MAX_CELL_INDEX - 1.0;

        for (int i = 0; i < count; i++) {
            float px = xy[i * 2];
            float py = xy[i * 2 + 1];
            if (!Float.isFinite(px) || !Float.isFinite(py)) continue;
            double scaledX = Math.floor(px / cellSize);
            double scaledY = Math.floor(py / cellSize);
            if (!Double.isFinite(scaledX)
                    || !Double.isFinite(scaledY)
                    || Math.abs(scaledX) > safeCellLimit
                    || Math.abs(scaledY) > safeCellLimit) {
                return SpatialIndex.linear(xy, count, tolerance);
            }
            long cx = (long) scaledX;
            long cy = (long) scaledY;
            cellX[i] = cx;
            cellY[i] = cy;
            int slot = cellHash(cx, cy) & mask;
            next[i] = head[slot];
            head[slot] = i;
        }

        return new SpatialIndex(xy, count, tolerance, head, next, cellX, cellY, mask);
    }

    /** Per-frame primitive spatial hash index supporting amortized O(1) nearest-neighbor lookup. */
    static final class SpatialIndex {
        static final SpatialIndex EMPTY = new SpatialIndex(null, 0, 0.0f, null, null, null, null, 0);

        private final float[] xy;
        private final int count;
        private final float tolerance;
        private final double limitSq;
        private final int[] head;
        private final int[] next;
        private final long[] cellX;
        private final long[] cellY;
        private final int mask;

        private SpatialIndex(
                float[] xy, int count, float tolerance, int[] head, int[] next, long[] cellX, long[] cellY, int mask) {
            this.xy = xy;
            this.count = count;
            this.tolerance = tolerance;
            this.limitSq = (double) tolerance * tolerance;
            this.head = head;
            this.next = next;
            this.cellX = cellX;
            this.cellY = cellY;
            this.mask = mask;
        }

        private static SpatialIndex linear(float[] xy, int count, float tolerance) {
            return new SpatialIndex(xy, count, tolerance, null, null, null, null, 0);
        }

        float tolerance() {
            return tolerance;
        }

        /**
         * Returns the index of the first-in-enumeration-order candidate strictly within tolerance of
         * {@code (targetX, targetY)}, or {@code -1} when none qualifies.
         */
        int nearestIndex(float targetX, float targetY) {
            if (xy == null || count == 0 || Float.isNaN(tolerance) || tolerance <= 0.0f) {
                return -1;
            }
            if (!Float.isFinite(targetX) || !Float.isFinite(targetY)) {
                return -1;
            }
            if (head == null) {
                return nearestLinear(targetX, targetY);
            }

            double cellSize = tolerance;
            double scaledX = Math.floor(targetX / cellSize);
            double scaledY = Math.floor(targetY / cellSize);
            if (!Double.isFinite(scaledX)
                    || !Double.isFinite(scaledY)
                    || Math.abs(scaledX) > MAX_CELL_INDEX - 1.0
                    || Math.abs(scaledY) > MAX_CELL_INDEX - 1.0) {
                return nearestLinear(targetX, targetY);
            }

            long rcx = (long) scaledX;
            long rcy = (long) scaledY;
            double best = limitSq;
            int bestIndex = -1;
            for (long x = rcx - 1; x <= rcx + 1; x++) {
                for (long y = rcy - 1; y <= rcy + 1; y++) {
                    for (int j = head[cellHash(x, y) & mask]; j >= 0; j = next[j]) {
                        if (cellX[j] != x || cellY[j] != y) continue;
                        double dx = targetX - xy[j * 2];
                        double dy = targetY - xy[j * 2 + 1];
                        double distSq = dx * dx + dy * dy;
                        if (distSq < best || (distSq == best && bestIndex >= 0 && j < bestIndex)) {
                            best = distSq;
                            bestIndex = j;
                        }
                    }
                }
            }
            return bestIndex;
        }

        private int nearestLinear(float targetX, float targetY) {
            double best = Double.POSITIVE_INFINITY;
            int bestIndex = -1;
            for (int i = 0; i < count; i++) {
                float px = xy[i * 2];
                float py = xy[i * 2 + 1];
                if (!Float.isFinite(px) || !Float.isFinite(py)) continue;
                double dist = Math.hypot((double) px - targetX, (double) py - targetY);
                if (dist >= 0.0 && dist < best) {
                    best = dist;
                    bestIndex = i;
                }
            }
            return bestIndex >= 0 && best < tolerance ? bestIndex : -1;
        }
    }
}
