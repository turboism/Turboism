package dev.turboism.plugin.declarativemesh.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stateless 2D contour extraction, simplification, resampling, and polygon geometry utilities.
 */
public final class ContourTracer {

    private static final int COORD_SHIFT = 16;
    private static final int COORD_MASK = 0xFFFF;
    private static final int MIN_RING_VERTICES = 3;
    private static final double COLLINEAR_EPS = 1.0e-6;
    private static final double MIN_SEGMENT_LEN_SQ = 1.0e-12;
    private static final double SHOELACE_DIVISOR = 2.0;
    private static final double ON_EDGE_EPS = 1.0e-5;
    private static final int EDGE_KEY_SHIFT = 32;
    private static final long EDGE_KEY_MASK = 0xFFFF_FFFFL;
    private static final double HALF = 0.5;
    private static final int[] NEIGHBOR_DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] NEIGHBOR_DY = {0, 0, 1, -1, 1, -1, 1, -1};
    private static final int FOUR_CONNECTED = 4;
    private static final int EIGHT_CONNECTED = 8;

    private ContourTracer() {}

    /**
     * Traced closed contour ring with outer/hole classification.
     *
     * @param hole {@code true} when the ring bounds an interior hole, {@code false} for an outer boundary
     * @param absArea enclosed unsigned area in square pixels
     * @param points ordered polygon vertices in pixel coordinates
     */
    public record TracedRing(boolean hole, double absArea, List<Point2> points) {}

    /**
     * Traces all closed boundary loops around {@code mask} and simplifies them with Douglas-Peucker.
     *
     * @param mask row-major occupancy mask
     * @param width raster width in pixels
     * @param height raster height in pixels
     * @param simplifyTolerancePx chord deviation tolerance in pixels
     * @param minAreaPx minimum enclosed area in square pixels
     * @return traced outer and hole rings sorted by descending area
     */
    public static List<TracedRing> traceMaskRings(
            final boolean[] mask,
            final int width,
            final int height,
            final double simplifyTolerancePx,
            final double minAreaPx) {
        final Map<Integer, ArrayDeque<Integer>> outgoing = new HashMap<>();
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (!mask[row + x]) {
                    continue;
                }
                if (y == 0 || !mask[(y - 1) * width + x]) {
                    addEdge(outgoing, pack(x, y), pack(x + 1, y));
                }
                if (x + 1 == width || !mask[row + x + 1]) {
                    addEdge(outgoing, pack(x + 1, y), pack(x + 1, y + 1));
                }
                if (y + 1 == height || !mask[(y + 1) * width + x]) {
                    addEdge(outgoing, pack(x + 1, y + 1), pack(x, y + 1));
                }
                if (x == 0 || !mask[row + x - 1]) {
                    addEdge(outgoing, pack(x, y + 1), pack(x, y));
                }
            }
        }
        final List<TracedRing> rings = new ArrayList<>();
        while (!outgoing.isEmpty()) {
            final int start = outgoing.keySet().iterator().next();
            final List<Point2> loop = traceLoop(outgoing, start);
            final List<Point2> cleaned = removeCollinear(loop);
            List<Point2> simplified = simplifyClosedRing(cleaned, Math.max(0.25, simplifyTolerancePx));
            if (simplified.size() >= MIN_RING_VERTICES && !isSimplePolygon(simplified)) {
                simplified = cleaned;
            }
            if (simplified.size() < MIN_RING_VERTICES) {
                continue;
            }
            final double signed = signedArea(simplified);
            final double absArea = Math.abs(signed);
            if (absArea < minAreaPx) {
                continue;
            }
            // In pixel (+Y down) coordinates, clockwise boundary trace around interior pixels yields positive shoelace
            // area.
            final boolean isHole = signed < 0.0;
            rings.add(new TracedRing(isHole, absArea, simplified));
        }
        rings.sort(Comparator.comparingDouble(TracedRing::absArea).reversed());
        return Collections.unmodifiableList(rings);
    }

    /**
     * Extracts the largest 8-connected component from {@code mask}.
     *
     * @param mask row-major occupancy mask
     * @param width raster width
     * @param height raster height
     * @return mask containing only the largest connected component
     */
    public static boolean[] largestComponent(final boolean[] mask, final int width, final int height) {
        final int total = width * height;
        final int[] componentIds = new int[total];
        final int[] queue = new int[total];
        int currentId = 0;
        int bestId = 0;
        int bestCount = 0;
        for (int i = 0; i < total; i++) {
            if (!mask[i] || componentIds[i] != 0) {
                continue;
            }
            currentId++;
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            componentIds[i] = currentId;
            while (head < tail) {
                final int idx = queue[head++];
                final int x = idx % width;
                final int y = idx / width;
                for (int d = 0; d < EIGHT_CONNECTED; d++) {
                    final int nx = x + NEIGHBOR_DX[d];
                    final int ny = y + NEIGHBOR_DY[d];
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
                        continue;
                    }
                    final int nextIdx = ny * width + nx;
                    if (mask[nextIdx] && componentIds[nextIdx] == 0) {
                        componentIds[nextIdx] = currentId;
                        queue[tail++] = nextIdx;
                    }
                }
            }
            if (tail > bestCount) {
                bestCount = tail;
                bestId = currentId;
            }
        }
        final boolean[] out = new boolean[total];
        if (bestId == 0) {
            return out;
        }
        for (int i = 0; i < total; i++) {
            out[i] = componentIds[i] == bestId;
        }
        return out;
    }

    /**
     * Resamples a closed ring so every edge is at most {@code maxSpacingPx} and no consecutive
     * vertices lie closer than {@code minSpacingPx}.
     *
     * @param ring input closed polygon vertices
     * @param maxSpacingPx maximum allowed edge length in pixels
     * @param minSpacingPx minimum allowed distance between consecutive vertices in pixels
     * @return resampled closed ring
     */
    public static List<Point2> resampleClosedRing(
            final List<Point2> ring, final double maxSpacingPx, final double minSpacingPx) {
        if (ring.size() < MIN_RING_VERTICES) {
            return ring;
        }
        final List<Point2> filtered = new ArrayList<>(ring.size());
        for (final Point2 p : ring) {
            if (filtered.isEmpty() || distance(filtered.get(filtered.size() - 1), p) >= minSpacingPx) {
                filtered.add(p);
            }
        }
        while (filtered.size() > MIN_RING_VERTICES
                && distance(filtered.get(0), filtered.get(filtered.size() - 1)) < minSpacingPx) {
            filtered.remove(filtered.size() - 1);
        }
        if (filtered.size() < MIN_RING_VERTICES) {
            return ring;
        }
        final List<Point2> subdivided = new ArrayList<>(filtered.size() * 2);
        final int n = filtered.size();
        for (int i = 0; i < n; i++) {
            final Point2 a = filtered.get(i);
            final Point2 b = filtered.get((i + 1) % n);
            subdivided.add(a);
            final double len = distance(a, b);
            if (len > maxSpacingPx) {
                final int segments = Math.max(2, (int) Math.ceil(len / maxSpacingPx));
                for (int s = 1; s < segments; s++) {
                    final double t = (double) s / segments;
                    subdivided.add(
                            new Point2((float) (a.x() + (b.x() - a.x()) * t), (float) (a.y() + (b.y() - a.y()) * t)));
                }
            }
        }
        return subdivided.size() >= MIN_RING_VERTICES ? Collections.unmodifiableList(subdivided) : filtered;
    }

    /**
     * Adaptively subdivides a closed ring using a spatially varying spacing function {@code spacingFn}.
     *
     * @param ring input closed polygon vertices
     * @param spacingFn spatially varying target edge spacing query
     * @param minSpacingPx minimum allowed edge spacing in pixels
     * @return adaptively subdivided closed ring
     */
    public static List<Point2> resampleClosedRingAdaptive(
            final List<Point2> ring, final SpacingFunction spacingFn, final double minSpacingPx) {
        if (ring.size() < MIN_RING_VERTICES) {
            return ring;
        }
        final List<Point2> out = new ArrayList<>(ring.size() * 2);
        final int n = ring.size();
        for (int i = 0; i < n; i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get((i + 1) % n);
            out.add(a);
            final double len = distance(a, b);
            final double localTarget = Math.max(
                    minSpacingPx,
                    Math.min(
                            spacingFn.targetSpacing((a.x() + b.x()) * HALF, (a.y() + b.y()) * HALF),
                            Math.min(spacingFn.targetSpacing(a.x(), a.y()), spacingFn.targetSpacing(b.x(), b.y()))));
            if (len > localTarget * 1.25) {
                final int segments = Math.max(2, (int) Math.ceil(len / localTarget));
                for (int s = 1; s < segments; s++) {
                    final double t = (double) s / segments;
                    out.add(new Point2((float) (a.x() + (b.x() - a.x()) * t), (float) (a.y() + (b.y() - a.y()) * t)));
                }
            }
        }
        return out.size() >= MIN_RING_VERTICES ? Collections.unmodifiableList(out) : ring;
    }

    /** Target local edge spacing query in crop-local pixel coordinates. */
    @FunctionalInterface
    public interface SpacingFunction {
        /**
         * Returns the desired edge spacing at {@code (x, y)}.
         *
         * @param x crop-local X coordinate
         * @param y crop-local Y coordinate
         * @return desired spacing in pixels
         */
        double targetSpacing(double x, double y);
    }

    /**
     * Reports whether {@code (x, y)} lies inside or on the boundary of {@code ring}.
     *
     * @param ring closed polygon vertices
     * @param x query X coordinate
     * @param y query Y coordinate
     * @return {@code true} if inside or within boundary epsilon of {@code ring}
     */
    public static boolean pointInOrOnPolygon(final List<Point2> ring, final double x, final double y) {
        return pointInPolygon(ring, x, y) || distanceToPolygon(ring, x, y) <= ON_EDGE_EPS;
    }

    /**
     * Reports whether {@code (x, y)} lies strictly inside {@code ring} using ray casting.
     *
     * @param ring closed polygon vertices
     * @param x query X coordinate
     * @param y query Y coordinate
     * @return {@code true} if strictly inside {@code ring}
     */
    public static boolean pointInPolygon(final List<Point2> ring, final double x, final double y) {
        boolean inside = false;
        final int n = ring.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get(j);
            if ((a.y() > y) != (b.y() > y) && x < (b.x() - a.x()) * (y - a.y()) / (b.y() - a.y()) + a.x()) {
                inside = !inside;
            }
        }
        return inside;
    }

    /**
     * Computes the shortest Euclidean distance from {@code (x, y)} to any edge of {@code ring}.
     *
     * @param ring closed polygon vertices
     * @param x query X coordinate
     * @param y query Y coordinate
     * @return minimum Euclidean distance to the polygon boundary
     */
    public static double distanceToPolygon(final List<Point2> ring, final double x, final double y) {
        double best = Double.POSITIVE_INFINITY;
        final int n = ring.size();
        for (int i = 0; i < n; i++) {
            final double dist = pointToSegmentDistance(x, y, ring.get(i), ring.get((i + 1) % n));
            if (dist < best) {
                best = dist;
            }
        }
        return best;
    }

    /**
     * Computes the convex hull area of all {@code true} pixels in {@code mask} via Andrew's monotone chain.
     *
     * @param mask row-major foreground pixel mask
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @return area of the foreground convex hull in square pixels
     */
    public static double convexHullArea(final boolean[] mask, final int width, final int height) {
        final List<Point2> boundary = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (!mask[row + x]) {
                    continue;
                }
                boolean edge = false;
                for (int d = 0; d < FOUR_CONNECTED; d++) {
                    final int nx = x + NEIGHBOR_DX[d];
                    final int ny = y + NEIGHBOR_DY[d];
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height || !mask[ny * width + nx]) {
                        edge = true;
                        break;
                    }
                }
                if (edge) {
                    boundary.add(new Point2(x + (float) HALF, y + (float) HALF));
                }
            }
        }
        if (boundary.size() < MIN_RING_VERTICES) {
            return boundary.size();
        }
        boundary.sort((a, b) -> {
            final int cmp = Float.compare(a.x(), b.x());
            return cmp != 0 ? cmp : Float.compare(a.y(), b.y());
        });
        final List<Point2> hull = new ArrayList<>(boundary.size());
        for (final Point2 p : boundary) {
            while (hull.size() >= 2 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 0.0) {
                hull.remove(hull.size() - 1);
            }
            hull.add(p);
        }
        final int lowerSize = hull.size() + 1;
        for (int i = boundary.size() - 2; i >= 0; i--) {
            final Point2 p = boundary.get(i);
            while (hull.size() >= lowerSize && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 0.0) {
                hull.remove(hull.size() - 1);
            }
            hull.add(p);
        }
        if (hull.size() > 1) {
            hull.remove(hull.size() - 1);
        }
        return Math.abs(signedArea(hull));
    }

    /**
     * Computes the signed shoelace area of {@code ring}.
     *
     * @param ring closed polygon vertices
     * @return signed polygon area
     */
    public static double signedArea(final List<Point2> ring) {
        double sum = 0.0;
        final int n = ring.size();
        for (int i = 0; i < n; i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get((i + 1) % n);
            sum += (double) a.x() * b.y() - (double) b.x() * a.y();
        }
        return sum / SHOELACE_DIVISOR;
    }

    /**
     * Computes the Euclidean distance between two points.
     *
     * @param a first point
     * @param b second point
     * @return Euclidean distance between {@code a} and {@code b}
     */
    public static double distance(final Point2 a, final Point2 b) {
        return Math.hypot(b.x() - a.x(), b.y() - a.y());
    }

    /**
     * Computes the 2D cross product {@code (b - a) x (c - a)}.
     *
     * @param a origin point
     * @param b first endpoint
     * @param c second endpoint
     * @return signed 2D cross product
     */
    public static double cross(final Point2 a, final Point2 b, final Point2 c) {
        return (double) (b.x() - a.x()) * (c.y() - a.y()) - (double) (b.y() - a.y()) * (c.x() - a.x());
    }

    /**
     * Computes distance from point {@code (px, py)} to line segment {@code [a, b]}.
     *
     * @param px query X coordinate
     * @param py query Y coordinate
     * @param a segment start point
     * @param b segment end point
     * @return Euclidean distance from {@code (px, py)} to {@code [a, b]}
     */
    public static double pointToSegmentDistance(final double px, final double py, final Point2 a, final Point2 b) {
        final double dx = b.x() - a.x();
        final double dy = b.y() - a.y();
        final double lenSq = dx * dx + dy * dy;
        if (lenSq <= MIN_SEGMENT_LEN_SQ) {
            return Math.hypot(px - a.x(), py - a.y());
        }
        final double t = Math.max(0.0, Math.min(1.0, ((px - a.x()) * dx + (py - a.y()) * dy) / lenSq));
        return Math.hypot(px - (a.x() + t * dx), py - (a.y() + t * dy));
    }

    /**
     * Reports whether open segments {@code (a, b)} and {@code (c, d)} properly cross.
     *
     * @param a first segment start
     * @param b first segment end
     * @param c second segment start
     * @param d second segment end
     * @return {@code true} if the open segments strictly intersect
     */
    public static boolean segmentsProperlyIntersect(final Point2 a, final Point2 b, final Point2 c, final Point2 d) {
        final double o1 = cross(a, b, c);
        final double o2 = cross(a, b, d);
        final double o3 = cross(c, d, a);
        final double o4 = cross(c, d, b);
        return ((o1 > COLLINEAR_EPS && o2 < -COLLINEAR_EPS) || (o1 < -COLLINEAR_EPS && o2 > COLLINEAR_EPS))
                && ((o3 > COLLINEAR_EPS && o4 < -COLLINEAR_EPS) || (o3 < -COLLINEAR_EPS && o4 > COLLINEAR_EPS));
    }

    private static List<Point2> traceLoop(final Map<Integer, ArrayDeque<Integer>> outgoing, final int start) {
        final List<Point2> points = new ArrayList<>();
        int current = start;
        int prevX = unpackX(start);
        int prevY = unpackY(start);
        boolean hasPrev = false;
        while (true) {
            final ArrayDeque<Integer> edges = outgoing.get(current);
            if (edges == null || edges.isEmpty()) {
                break;
            }
            final int next = pickNextVertex(edges, current, prevX, prevY, hasPrev);
            if (edges.isEmpty()) {
                outgoing.remove(current);
            }
            final int cx = unpackX(current);
            final int cy = unpackY(current);
            points.add(new Point2(cx, cy));
            prevX = cx;
            prevY = cy;
            hasPrev = true;
            current = next;
            if (current == start) {
                break;
            }
        }
        return points;
    }

    /** Resolves 4-way saddle vertices by taking the rightmost turn so traced rings remain simple. */
    private static int pickNextVertex(
            final ArrayDeque<Integer> edges,
            final int current,
            final int prevX,
            final int prevY,
            final boolean hasPrev) {
        if (edges.size() == 1 || !hasPrev) {
            return edges.removeFirst();
        }
        final int cx = unpackX(current);
        final int cy = unpackY(current);
        final int inDx = cx - prevX;
        final int inDy = cy - prevY;
        Integer best = null;
        for (final Integer candidate : edges) {
            final int outDx = unpackX(candidate) - cx;
            final int outDy = unpackY(candidate) - cy;
            final int turn = inDx * outDy - inDy * outDx;
            if (turn > 0) {
                best = candidate;
                break;
            }
        }
        if (best != null) {
            edges.remove(best);
            return best;
        }
        return edges.removeFirst();
    }

    private static List<Point2> removeCollinear(final List<Point2> ring) {
        final int n = ring.size();
        if (n < MIN_RING_VERTICES) {
            return ring;
        }
        final List<Point2> cleaned = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            final Point2 prev = ring.get((i + n - 1) % n);
            final Point2 cur = ring.get(i);
            final Point2 next = ring.get((i + 1) % n);
            if (Math.abs(cross(prev, cur, next)) > COLLINEAR_EPS) {
                cleaned.add(cur);
            }
        }
        return cleaned;
    }

    private static List<Point2> simplifyClosedRing(final List<Point2> ring, final double tolerance) {
        final int n = ring.size();
        if (n <= MIN_RING_VERTICES) {
            return ring;
        }
        int splitIdx = 0;
        double maxDistSq = -1.0;
        final Point2 anchor = ring.get(0);
        for (int i = 1; i < n; i++) {
            final double dx = ring.get(i).x() - anchor.x();
            final double dy = ring.get(i).y() - anchor.y();
            final double dSq = dx * dx + dy * dy;
            if (dSq > maxDistSq) {
                maxDistSq = dSq;
                splitIdx = i;
            }
        }
        if (splitIdx == 0) {
            return ring;
        }
        final List<Point2> firstHalf = new ArrayList<>(splitIdx + 1);
        for (int i = 0; i <= splitIdx; i++) {
            firstHalf.add(ring.get(i));
        }
        final List<Point2> secondHalf = new ArrayList<>(n - splitIdx + 1);
        for (int i = splitIdx; i < n; i++) {
            secondHalf.add(ring.get(i));
        }
        secondHalf.add(anchor);
        final List<Point2> simp1 = rdp(firstHalf, tolerance);
        final List<Point2> simp2 = rdp(secondHalf, tolerance);
        final List<Point2> merged = new ArrayList<>(simp1.size() + simp2.size() - 2);
        merged.addAll(simp1.subList(0, simp1.size() - 1));
        merged.addAll(simp2.subList(0, simp2.size() - 1));
        return Collections.unmodifiableList(merged);
    }

    private static List<Point2> rdp(final List<Point2> points, final double tolerance) {
        final int n = points.size();
        if (n <= 2) {
            return points;
        }
        final Point2 start = points.get(0);
        final Point2 end = points.get(n - 1);
        double maxDist = -1.0;
        int maxIdx = 0;
        for (int i = 1; i < n - 1; i++) {
            final double dist =
                    pointToSegmentDistance(points.get(i).x(), points.get(i).y(), start, end);
            if (dist > maxDist) {
                maxDist = dist;
                maxIdx = i;
            }
        }
        if (maxDist <= tolerance) {
            return List.of(start, end);
        }
        final List<Point2> left = rdp(points.subList(0, maxIdx + 1), tolerance);
        final List<Point2> right = rdp(points.subList(maxIdx, n), tolerance);
        final List<Point2> out = new ArrayList<>(left.size() + right.size() - 1);
        out.addAll(left.subList(0, left.size() - 1));
        out.addAll(right);
        return out;
    }

    /**
     * Reports whether a closed polygon has zero non-adjacent edge self-intersections.
     *
     * @param ring closed polygon vertices
     * @return {@code true} if the polygon is simple
     */
    public static boolean isSimplePolygon(final List<Point2> ring) {
        final int n = ring.size();
        if (n < MIN_RING_VERTICES) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get((i + 1) % n);
            for (int j = i + 2; j < n; j++) {
                if (i == 0 && j == n - 1) {
                    continue;
                }
                final Point2 c = ring.get(j);
                final Point2 d = ring.get((j + 1) % n);
                if (segmentsProperlyIntersect(a, b, c, d)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Filters constraint edges so zero crossing, duplicate, or collinearly overlapping pairs enter
     * {@link dev.turboism.sdk.geometry.ConstrainedDelaunay}, guaranteeing finite edge enforcement.
     *
     * @param vertices vertex list indexed by constraint endpoints
     * @param rawConstraints candidate constraint edge pairs
     * @return filtered non-crossing constraint edge pairs
     */
    public static List<int[]> sanitizeNonCrossingConstraints(
            final List<Point2> vertices, final List<int[]> rawConstraints) {
        final List<int[]> accepted = new ArrayList<>(rawConstraints.size());
        final Set<Long> seen = new HashSet<>(rawConstraints.size() * 2);
        final int vertexCount = vertices.size();
        for (final int[] edge : rawConstraints) {
            if (edge == null || edge.length < 2) {
                continue;
            }
            final int u = edge[0];
            final int v = edge[1];
            if (u == v || u < 0 || v < 0 || u >= vertexCount || v >= vertexCount) {
                continue;
            }
            final int lo = Math.min(u, v);
            final int hi = Math.max(u, v);
            final long key = (((long) lo) << EDGE_KEY_SHIFT) | (hi & EDGE_KEY_MASK);
            if (!seen.add(key)) {
                continue;
            }
            final Point2 pu = vertices.get(u);
            final Point2 pv = vertices.get(v);
            final double dx = pv.x() - pu.x();
            final double dy = pv.y() - pu.y();
            if (dx * dx + dy * dy <= MIN_SEGMENT_LEN_SQ) {
                continue;
            }
            boolean conflicts = false;
            for (final int[] existing : accepted) {
                if (segmentsConflict(
                        u, v, pu, pv, existing[0], existing[1], vertices.get(existing[0]), vertices.get(existing[1]))) {
                    conflicts = true;
                    break;
                }
            }
            if (!conflicts) {
                accepted.add(new int[] {u, v});
            }
        }
        return accepted;
    }

    private static boolean segmentsConflict(
            final int u,
            final int v,
            final Point2 pu,
            final Point2 pv,
            final int a,
            final int b,
            final Point2 pa,
            final Point2 pb) {
        if (u == a || u == b || v == a || v == b) {
            final Point2 shared = (u == a || u == b) ? pu : pv;
            final Point2 other1 = (u == a || u == b) ? pv : pu;
            final Point2 other2 = (a == u || a == v) ? pb : pa;
            final double d1x = other1.x() - shared.x();
            final double d1y = other1.y() - shared.y();
            final double d2x = other2.x() - shared.x();
            final double d2y = other2.y() - shared.y();
            final double crossVal = d1x * d2y - d1y * d2x;
            final double dotVal = d1x * d2x + d1y * d2y;
            return Math.abs(crossVal) <= COLLINEAR_EPS && dotVal > 0.0;
        }
        if (segmentsProperlyIntersect(pu, pv, pa, pb)) {
            return true;
        }
        return pointToSegmentDistance(pu.x(), pu.y(), pa, pb) <= ON_EDGE_EPS
                || pointToSegmentDistance(pv.x(), pv.y(), pa, pb) <= ON_EDGE_EPS
                || pointToSegmentDistance(pa.x(), pa.y(), pu, pv) <= ON_EDGE_EPS
                || pointToSegmentDistance(pb.x(), pb.y(), pu, pv) <= ON_EDGE_EPS;
    }

    private static void addEdge(final Map<Integer, ArrayDeque<Integer>> outgoing, final int from, final int to) {
        outgoing.computeIfAbsent(from, ignored -> new ArrayDeque<>()).addLast(to);
    }

    private static int pack(final int x, final int y) {
        return ((x & COORD_MASK) << COORD_SHIFT) | (y & COORD_MASK);
    }

    private static int unpackX(final int packed) {
        return (packed >>> COORD_SHIFT) & COORD_MASK;
    }

    private static int unpackY(final int packed) {
        return packed & COORD_MASK;
    }
}
