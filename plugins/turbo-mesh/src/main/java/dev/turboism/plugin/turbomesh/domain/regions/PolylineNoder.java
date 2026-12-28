package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Splits polylines at every point where they meet.
 *
 * <p>Texture borders and direction guides must share junction vertices before the mesh builder
 * sees them. Without noding, a guide would end on the interior of a border edge, and the
 * triangulator would have to invent a Steiner point that no region owns.</p>
 */
final class PolylineNoder {

    /** Number of loop steps between cooperative cancellation checks, matching {@link SiteMerger}. */
    private static final int CANCELLATION_CHECK_STRIDE = 64;

    /** Maximum cells a single segment may occupy before being routed to the overflow list. */
    private static final int MAX_CELLS_PER_SEGMENT = 16;

    /** Maximum cell span in one axis for a regular grid-indexed segment. */
    private static final int MAX_SEGMENT_CELL_SPAN = 4;

    /** Minimum cell size floor to avoid division by zero or cell explosion on tiny/degenerate segments. */
    private static final double MIN_CELL_SIZE = 1.0e-5;

    private PolylineNoder() {}

    /** @return paths re-cut so that any two of them meet only at shared endpoints */
    static List<BoundaryPath> node(final List<BoundaryPath> paths) {
        return node(paths, null);
    }

    /**
     * Re-cuts paths so that any two of them meet only at shared endpoints, checking {@code cancelled}
     * cooperatively.
     *
     * @param paths boundary polylines to node
     * @param cancelled optional cancellation predicate; when true, throws {@link CancellationException}
     * @return paths re-cut so that any two of them meet only at shared endpoints
     */
    static List<BoundaryPath> node(final List<BoundaryPath> paths, final BooleanSupplier cancelled) {
        checkCancelled(cancelled);
        int segmentCount = 0;
        for (final BoundaryPath path : paths) {
            segmentCount += path.line().segmentCount();
        }

        final double[] ax = new double[segmentCount];
        final double[] ay = new double[segmentCount];
        final double[] bx = new double[segmentCount];
        final double[] by = new double[segmentCount];
        final double[] minX = new double[segmentCount];
        final double[] maxX = new double[segmentCount];
        final double[] minY = new double[segmentCount];
        final double[] maxY = new double[segmentCount];

        int s = 0;
        for (final BoundaryPath path : paths) {
            final Polyline line = path.line();
            final int count = line.segmentCount();
            for (int i = 0; i < count; i++) {
                if ((s & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                    checkCancelled(cancelled);
                }
                final int next = line.nextIndex(i);
                final double x0 = line.x(i);
                final double y0 = line.y(i);
                final double x1 = line.x(next);
                final double y1 = line.y(next);
                ax[s] = x0;
                ay[s] = y0;
                bx[s] = x1;
                by[s] = y1;
                minX[s] = Math.min(x0, x1) - PixelGeometry.ON_SEGMENT_EPS;
                maxX[s] = Math.max(x0, x1) + PixelGeometry.ON_SEGMENT_EPS;
                minY[s] = Math.min(y0, y1) - PixelGeometry.ON_SEGMENT_EPS;
                maxY[s] = Math.max(y0, y1) + PixelGeometry.ON_SEGMENT_EPS;
                s++;
            }
        }

        final SplitPoints[] splits = new SplitPoints[segmentCount];

        if (segmentCount > 1) {
            final double cellSize = computeCellSize(ax, ay, bx, by, segmentCount);
            final Map<Long, IntList> grid = new HashMap<>(Math.max(16, segmentCount * 2));
            final IntList overflow = new IntList(16);
            final boolean[] inOverflow = new boolean[segmentCount];
            final long[] cx0 = new long[segmentCount];
            final long[] cx1 = new long[segmentCount];
            final long[] cy0 = new long[segmentCount];
            final long[] cy1 = new long[segmentCount];

            for (int i = 0; i < segmentCount; i++) {
                if ((i & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                    checkCancelled(cancelled);
                }
                final double fx0 = Math.floor(minX[i] / cellSize);
                final double fx1 = Math.floor(maxX[i] / cellSize);
                final double fy0 = Math.floor(minY[i] / cellSize);
                final double fy1 = Math.floor(maxY[i] / cellSize);
                if (Double.isFinite(fx0)
                        && Double.isFinite(fx1)
                        && Double.isFinite(fy0)
                        && Double.isFinite(fy1)
                        && fx1 - fx0 < MAX_SEGMENT_CELL_SPAN
                        && fy1 - fy0 < MAX_SEGMENT_CELL_SPAN) {
                    final long x0 = (long) fx0;
                    final long x1 = (long) fx1;
                    final long y0 = (long) fy0;
                    final long y1 = (long) fy1;
                    final long spanX = x1 - x0 + 1;
                    final long spanY = y1 - y0 + 1;
                    if (spanX > 0 && spanY > 0 && spanX * spanY <= MAX_CELLS_PER_SEGMENT) {
                        cx0[i] = x0;
                        cx1[i] = x1;
                        cy0[i] = y0;
                        cy1[i] = y1;
                        for (long x = x0; x <= x1; x++) {
                            for (long y = y0; y <= y1; y++) {
                                grid.computeIfAbsent(RegionArrays.cellKey(x, y), ignored -> new IntList(4))
                                        .add(i);
                            }
                        }
                        continue;
                    }
                }
                inOverflow[i] = true;
                overflow.add(i);
            }

            final int[] visitedStamp = new int[segmentCount];
            int stamp = 0;
            int steps = 0;
            final int overflowSize = overflow.size();

            for (int i = 0; i < segmentCount; i++) {
                if ((++steps & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                    checkCancelled(cancelled);
                }
                final double iMinX = minX[i];
                final double iMaxX = maxX[i];
                final double iMinY = minY[i];
                final double iMaxY = maxY[i];

                if (!inOverflow[i]) {
                    stamp = nextStamp(visitedStamp, stamp);
                    for (long x = cx0[i]; x <= cx1[i]; x++) {
                        for (long y = cy0[i]; y <= cy1[i]; y++) {
                            final IntList bucket = grid.get(RegionArrays.cellKey(x, y));
                            if (bucket == null) {
                                continue;
                            }
                            final int bucketSize = bucket.size();
                            for (int k = 0; k < bucketSize; k++) {
                                final int j = bucket.get(k);
                                if (j <= i || visitedStamp[j] == stamp) {
                                    continue;
                                }
                                visitedStamp[j] = stamp;
                                if ((++steps & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                                    checkCancelled(cancelled);
                                }
                                if (iMaxX < minX[j] || maxX[j] < iMinX || iMaxY < minY[j] || maxY[j] < iMinY) {
                                    continue;
                                }
                                splitAtSharedPoints(i, j, ax, ay, bx, by, splits);
                            }
                        }
                    }
                    for (int k = 0; k < overflowSize; k++) {
                        final int o = overflow.get(k);
                        if ((++steps & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                            checkCancelled(cancelled);
                        }
                        if (iMaxX < minX[o] || maxX[o] < iMinX || iMaxY < minY[o] || maxY[o] < iMinY) {
                            continue;
                        }
                        if (o < i) {
                            splitAtSharedPoints(o, i, ax, ay, bx, by, splits);
                        } else {
                            splitAtSharedPoints(i, o, ax, ay, bx, by, splits);
                        }
                    }
                } else {
                    for (int k = 0; k < overflowSize; k++) {
                        final int o = overflow.get(k);
                        if (o <= i) {
                            continue;
                        }
                        if ((++steps & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                            checkCancelled(cancelled);
                        }
                        if (iMaxX < minX[o] || maxX[o] < iMinX || iMaxY < minY[o] || maxY[o] < iMinY) {
                            continue;
                        }
                        splitAtSharedPoints(i, o, ax, ay, bx, by, splits);
                    }
                }
            }
        }

        final List<BoundaryPath> out = new ArrayList<>(paths.size());
        int segmentIndex = 0;
        for (final BoundaryPath source : paths) {
            final Polyline line = source.line();
            final int count = line.segmentCount();
            final List<double[]> chain = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                if ((segmentIndex & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                    checkCancelled(cancelled);
                }
                final int seg = segmentIndex++;
                if (chain.isEmpty()) {
                    chain.add(new double[] {line.x(i), line.y(i)});
                }
                final SplitPoints splitBucket = splits[seg];
                if (splitBucket != null) {
                    final List<double[]> points = splitBucket.points();
                    if (points.size() > 1) {
                        final double sax = ax[seg];
                        final double say = ay[seg];
                        final double sbx = bx[seg];
                        final double sby = by[seg];
                        points.sort((first, second) -> Double.compare(
                                PixelGeometry.projection(sax, say, sbx, sby, first[0], first[1]),
                                PixelGeometry.projection(sax, say, sbx, sby, second[0], second[1])));
                    }
                    for (final double[] point : points) {
                        append(chain, point);
                    }
                }
                final int next = line.nextIndex(i);
                append(chain, new double[] {line.x(next), line.y(next)});
            }
            final Polyline noded = toPolyline(chain, line.closed());
            if (noded != null) {
                out.add(source.withLine(noded));
            }
        }
        return out;
    }

    private static double computeCellSize(
            final double[] ax, final double[] ay, final double[] bx, final double[] by, final int segmentCount) {
        final double[] lengths = new double[segmentCount];
        int positiveCount = 0;
        for (int i = 0; i < segmentCount; i++) {
            final double dx = bx[i] - ax[i];
            final double dy = by[i] - ay[i];
            final double len2 = dx * dx + dy * dy;
            if (len2 > 0.0 && Double.isFinite(len2)) {
                lengths[positiveCount++] = Math.sqrt(len2);
            }
        }
        if (positiveCount == 0) {
            return 1.0;
        }
        Arrays.sort(lengths, 0, positiveCount);
        final double median = lengths[positiveCount / 2];
        if (median > 0.0 && Double.isFinite(median)) {
            return Math.max(median, MIN_CELL_SIZE);
        }
        return 1.0;
    }

    private static void splitAtSharedPoints(
            final int firstIndex,
            final int secondIndex,
            final double[] axArr,
            final double[] ayArr,
            final double[] bxArr,
            final double[] byArr,
            final SplitPoints[] splits) {
        final double ax = axArr[firstIndex];
        final double ay = ayArr[firstIndex];
        final double bx = bxArr[firstIndex];
        final double by = byArr[firstIndex];
        final double cx = axArr[secondIndex];
        final double cy = ayArr[secondIndex];
        final double dx = bxArr[secondIndex];
        final double dy = byArr[secondIndex];
        final boolean cOnFirst = isInterior(ax, ay, bx, by, cx, cy);
        final boolean dOnFirst = isInterior(ax, ay, bx, by, dx, dy);
        final boolean aOnSecond = isInterior(cx, cy, dx, dy, ax, ay);
        final boolean bOnSecond = isInterior(cx, cy, dx, dy, bx, by);
        if (cOnFirst) {
            addSplit(splits, firstIndex, new double[] {cx, cy});
        }
        if (dOnFirst) {
            addSplit(splits, firstIndex, new double[] {dx, dy});
        }
        if (aOnSecond) {
            addSplit(splits, secondIndex, new double[] {ax, ay});
        }
        if (bOnSecond) {
            addSplit(splits, secondIndex, new double[] {bx, by});
        }
        if (cOnFirst || dOnFirst || aOnSecond || bOnSecond) {
            return;
        }
        if (!PixelGeometry.properCrossing(ax, ay, bx, by, cx, cy, dx, dy)) {
            return;
        }
        final double[] hit = PixelGeometry.intersectionPoint(ax, ay, bx, by, cx, cy, dx, dy);
        if (hit != null) {
            addSplit(splits, firstIndex, hit);
            addSplit(splits, secondIndex, hit);
        }
    }

    private static void addSplit(final SplitPoints[] splits, final int index, final double[] point) {
        SplitPoints bucket = splits[index];
        if (bucket == null) {
            bucket = new SplitPoints();
            splits[index] = bucket;
        }
        bucket.add(point);
    }

    /** True when the point lies inside the segment, excluding both endpoints. */
    private static boolean isInterior(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        if (px < Math.min(ax, bx) - PixelGeometry.ON_SEGMENT_EPS
                || px > Math.max(ax, bx) + PixelGeometry.ON_SEGMENT_EPS
                || py < Math.min(ay, by) - PixelGeometry.ON_SEGMENT_EPS
                || py > Math.max(ay, by) + PixelGeometry.ON_SEGMENT_EPS) {
            return false;
        }
        final double dx = bx - ax;
        final double dy = by - ay;
        final double len2 = dx * dx + dy * dy;
        if (len2 <= 0.0) {
            return false;
        }
        final double pxa = px - ax;
        final double pya = py - ay;
        final double cross = dx * pya - dy * pxa;
        final double epsSqLen2 = PixelGeometry.ON_SEGMENT_EPS_SQ * len2;
        if (cross * cross > epsSqLen2) {
            return false;
        }
        final double dot = pxa * dx + pya * dy;
        if (dot <= 0.0) {
            return false;
        }
        final double rem = len2 - dot;
        if (rem <= 0.0) {
            return false;
        }
        return dot * dot > epsSqLen2 && rem * rem > epsSqLen2;
    }

    private static int nextStamp(final int[] stamps, final int current) {
        final int next = current + 1;
        if (next != 0) {
            return next;
        }
        Arrays.fill(stamps, 0);
        return 1;
    }

    private static void checkCancelled(final BooleanSupplier cancelled) {
        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.getAsBoolean())) {
            throw new CancellationException("polyline noding was cancelled");
        }
    }

    private static void append(final List<double[]> chain, final double[] point) {
        if (!chain.isEmpty()) {
            final double[] last = chain.get(chain.size() - 1);
            if (Math.abs(last[0] - point[0]) <= PixelGeometry.ON_SEGMENT_EPS
                    && Math.abs(last[1] - point[1]) <= PixelGeometry.ON_SEGMENT_EPS) {
                return;
            }
        }
        chain.add(point);
    }

    private static Polyline toPolyline(final List<double[]> chain, final boolean closed) {
        if (chain.isEmpty()) {
            return null;
        }
        final double[] xs = new double[chain.size()];
        final double[] ys = new double[chain.size()];
        for (int i = 0; i < chain.size(); i++) {
            xs[i] = chain.get(i)[0];
            ys[i] = chain.get(i)[1];
        }
        if (closed && xs.length > 2) {
            return Polyline.closedFromRepeated(xs, ys);
        }
        return new Polyline(xs, ys, false);
    }

    /** Lazily allocated per-segment split points, avoiding unchecked generic array creation. */
    private static final class SplitPoints {
        private final List<double[]> points = new ArrayList<>(2);

        void add(final double[] point) {
            points.add(point);
        }

        List<double[]> points() {
            return points;
        }
    }

    /** Lightweight primitive int list to avoid boxing overhead in spatial buckets. */
    private static final class IntList {
        private int[] data;
        private int size;

        IntList(final int initialCapacity) {
            this.data = new int[initialCapacity];
        }

        int size() {
            return size;
        }

        int get(final int index) {
            return data[index];
        }

        void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, Math.max(4, data.length * 2));
            }
            data[size++] = value;
        }
    }
}
