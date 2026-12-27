package dev.turboism.adapter.cubism.textureatlas;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Linear-time directed half-edge boundary extractor for planar triangle meshes.
 *
 * <p>Adjacent triangles that share an interior edge cancel their opposing directed half-edges,
 * leaving only outer (CCW) and hole (CW) boundary loops. Any non-manifold edge or vertex,
 * same-orientation overlap, or boundary self-intersection returns {@code null} so callers
 * deterministically fall back to {@link java.awt.geom.Area} CSG union.</p>
 */
final class TriangleMeshBoundaryExtractor {

    private static final double DEGENERATE_CROSS_EPS = 1e-12;
    private static final double COLLINEAR_DIST_EPS = 1e-9;
    private static final double INTERSECT_EPS = 1e-9;
    private static final int MAX_SWEEP_PAIR_CHECKS = 200_000;

    private TriangleMeshBoundaryExtractor() {}

    /** Extracted simple, non-self-intersecting boundary loops of one planar triangle mesh. */
    record MeshBoundary(
            List<double[][]> outerRings,
            List<double[][]> holeRings,
            double minX,
            double minY,
            double maxX,
            double maxY) {
        boolean isWithinBounds(final double width, final double height) {
            return minX >= 0.0 && minY >= 0.0 && maxX <= width && maxY <= height;
        }

        boolean hasHoles() {
            return !holeRings.isEmpty();
        }

        List<double[][]> allRings() {
            if (holeRings.isEmpty()) {
                return outerRings;
            }
            final List<double[][]> combined = new ArrayList<>(outerRings.size() + holeRings.size());
            combined.addAll(outerRings);
            combined.addAll(holeRings);
            return combined;
        }

        /** Builds a single {@link Area} from the compact boundary rings using non-zero winding. */
        Area toArea() {
            final Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);
            for (final double[][] ring : outerRings) {
                appendRing(path, ring);
            }
            for (final double[][] ring : holeRings) {
                appendRing(path, ring);
            }
            return new Area(path);
        }
    }

    /**
     * Extracts boundary loops from an indexed triangle mesh in local coordinates.
     *
     * <p>When {@code clipWidth > 0 && clipHeight > 0}, triangles whose AABB lies completely
     * outside {@code [0, clipWidth] x [0, clipHeight]} are skipped. Pass {@code <= 0} to disable
     * bounds culling.</p>
     *
     * @return the extracted boundary, an empty {@link MeshBoundary} when all triangles were culled
     *         or degenerate, or {@code null} when the mesh is non-manifold, overlapping, or
     *         self-intersecting and requires {@link Area} fallback
     */
    static MeshBoundary extractIndexed(
            final double[] localXy, final int[] triangles, final double clipWidth, final double clipHeight) {
        final int triangleCount = triangles.length / 3;
        if (triangleCount == 0) {
            return emptyBoundary();
        }
        final int vertexCount = localXy.length / 2;
        final boolean cullByBounds = clipWidth > 0.0 && clipHeight > 0.0;

        // Canonicalize vertices by exact (x, y) coordinates so duplicated seam vertices cancel edges.
        final int[] canonicalOf = new int[vertexCount];
        Arrays.fill(canonicalOf, -1);
        final VertexTable vertexTable = new VertexTable(Math.min(vertexCount, triangleCount * 3));
        final EdgeTable edgeTable = new EdgeTable(Math.max(16, triangleCount * 2));

        int validTriangles = 0;
        for (int i = 0; i < triangles.length; i += 3) {
            final int raw0 = triangles[i];
            final int raw1 = triangles[i + 1];
            final int raw2 = triangles[i + 2];

            final double x0 = normalizeZero(localXy[raw0 * 2]);
            final double y0 = normalizeZero(localXy[raw0 * 2 + 1]);
            final double x1 = normalizeZero(localXy[raw1 * 2]);
            final double y1 = normalizeZero(localXy[raw1 * 2 + 1]);
            final double x2 = normalizeZero(localXy[raw2 * 2]);
            final double y2 = normalizeZero(localXy[raw2 * 2 + 1]);

            if (cullByBounds) {
                final double tMinX = Math.min(x0, Math.min(x1, x2));
                final double tMaxX = Math.max(x0, Math.max(x1, x2));
                final double tMinY = Math.min(y0, Math.min(y1, y2));
                final double tMaxY = Math.max(y0, Math.max(y1, y2));
                if (tMaxX <= 0.0 || tMinX >= clipWidth || tMaxY <= 0.0 || tMinY >= clipHeight) {
                    continue;
                }
            }

            final double cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (!Double.isFinite(cross) || Math.abs(cross) <= DEGENERATE_CROSS_EPS) {
                continue;
            }

            int v0 = canonicalOf[raw0];
            if (v0 < 0) {
                v0 = vertexTable.intern(x0, y0);
                canonicalOf[raw0] = v0;
            }
            int v1 = canonicalOf[raw1];
            if (v1 < 0) {
                v1 = vertexTable.intern(x1, y1);
                canonicalOf[raw1] = v1;
            }
            int v2 = canonicalOf[raw2];
            if (v2 < 0) {
                v2 = vertexTable.intern(x2, y2);
                canonicalOf[raw2] = v2;
            }
            if (v0 == v1 || v1 == v2 || v2 == v0) {
                continue;
            }

            // Normalize winding to CCW (cross > 0) so adjacent reversed-winding triangles cancel.
            if (cross < 0.0) {
                final int tmp = v1;
                v1 = v2;
                v2 = tmp;
            }

            if (!edgeTable.addDirected(v0, v1) || !edgeTable.addDirected(v1, v2) || !edgeTable.addDirected(v2, v0)) {
                // Same-orientation overlap, duplicate triangle, or non-manifold edge (> 2 incident).
                return null;
            }
            validTriangles++;
        }

        if (validTriangles == 0) {
            return emptyBoundary();
        }
        return traceAndValidate(vertexTable, edgeTable);
    }

    /**
     * Extracts boundary loops from flat unindexed triangle coordinates {@code [x0, y0, x1, y1, x2, y2, ...]}.
     *
     * @return the extracted boundary, an empty {@link MeshBoundary} when all triangles were
     *         degenerate, or {@code null} when fallback to {@link Area} is required
     */
    static MeshBoundary extractFlatTriangles(final double[] triangleCoords, final int triangleCount) {
        if (triangleCount == 0) {
            return emptyBoundary();
        }
        final VertexTable vertexTable = new VertexTable(Math.max(16, triangleCount));
        final EdgeTable edgeTable = new EdgeTable(Math.max(16, triangleCount * 2));

        int validTriangles = 0;
        for (int t = 0; t < triangleCount; t++) {
            final int base = t * 6;
            final double x0 = normalizeZero(triangleCoords[base]);
            final double y0 = normalizeZero(triangleCoords[base + 1]);
            final double x1 = normalizeZero(triangleCoords[base + 2]);
            final double y1 = normalizeZero(triangleCoords[base + 3]);
            final double x2 = normalizeZero(triangleCoords[base + 4]);
            final double y2 = normalizeZero(triangleCoords[base + 5]);

            final double cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
            if (!Double.isFinite(cross) || Math.abs(cross) <= DEGENERATE_CROSS_EPS) {
                continue;
            }

            int v0 = vertexTable.intern(x0, y0);
            int v1 = vertexTable.intern(x1, y1);
            int v2 = vertexTable.intern(x2, y2);
            if (v0 == v1 || v1 == v2 || v2 == v0) {
                continue;
            }
            if (cross < 0.0) {
                final int tmp = v1;
                v1 = v2;
                v2 = tmp;
            }
            if (!edgeTable.addDirected(v0, v1) || !edgeTable.addDirected(v1, v2) || !edgeTable.addDirected(v2, v0)) {
                return null;
            }
            validTriangles++;
        }

        if (validTriangles == 0) {
            return emptyBoundary();
        }
        return traceAndValidate(vertexTable, edgeTable);
    }

    /**
     * Clips a single-outer-ring (hole-free) boundary analytically against {@code [0, width] x [0, height]}
     * using Sutherland-Hodgman. Returns {@code null} if clipping yields a degenerate or non-simple
     * polygon (e.g. concave ring split into multiple touching components along the clip edge) so the
     * caller can fall back to compact ring-level {@link Area#intersect}.
     */
    static double[][] clipSimpleRingToRect(final double[][] ring, final double width, final double height) {
        double[][] poly = ring;
        poly = clipHalfPlane(poly, 0, 0.0); // x >= 0
        if (poly.length < 3) return new double[0][];
        poly = clipHalfPlane(poly, 1, width); // x <= width
        if (poly.length < 3) return new double[0][];
        poly = clipHalfPlane(poly, 2, 0.0); // y >= 0
        if (poly.length < 3) return new double[0][];
        poly = clipHalfPlane(poly, 3, height); // y <= height
        if (poly.length < 3) return new double[0][];
        poly = simplifyCollinear(poly);
        if (poly.length < 3) return new double[0][];
        if (hasBoundarySelfIntersections(List.<double[][]>of(poly))) {
            return null;
        }
        return poly;
    }

    /** Clips a boundary against {@code [0, width] x [0, height]} using compact ring-level {@link Area#intersect}. */
    static Area clipBoundaryWithArea(final MeshBoundary boundary, final double width, final double height) {
        final Area area = boundary.toArea();
        if (area.isEmpty()) {
            return area;
        }
        area.intersect(new Area(new Rectangle2D.Double(0.0, 0.0, width, height)));
        return area;
    }

    private static MeshBoundary traceAndValidate(final VertexTable vertexTable, final EdgeTable edgeTable) {
        final int uniqueVertices = vertexTable.size();
        final int[] nextVertex = new int[uniqueVertices];
        final int[] inDegree = new int[uniqueVertices];
        Arrays.fill(nextVertex, -1);

        int boundaryEdgeCount = 0;
        final long[] keys = edgeTable.keys;
        final byte[] states = edgeTable.states;
        for (int i = 0; i < keys.length; i++) {
            final byte state = states[i];
            if (state == 0 || state == EdgeTable.CANCELLED) {
                continue;
            }
            final long key = keys[i];
            final int lo = (int) (key >>> 32);
            final int hi = (int) key;
            final int from;
            final int to;
            if (state == EdgeTable.FORWARD_ONLY) {
                from = lo;
                to = hi;
            } else if (state == EdgeTable.REVERSE_ONLY) {
                from = hi;
                to = lo;
            } else {
                return null;
            }
            if (nextVertex[from] != -1) {
                // Non-manifold / pinch vertex with out-degree > 1.
                return null;
            }
            nextVertex[from] = to;
            inDegree[to]++;
            if (inDegree[to] > 1) {
                // Non-manifold / pinch vertex with in-degree > 1.
                return null;
            }
            boundaryEdgeCount++;
        }

        if (boundaryEdgeCount == 0) {
            return emptyBoundary();
        }

        // Verify every boundary vertex has balanced in/out degree == 1.
        for (int v = 0; v < uniqueVertices; v++) {
            if ((nextVertex[v] != -1) != (inDegree[v] == 1)) {
                return null;
            }
        }

        final boolean[] visited = new boolean[uniqueVertices];
        final List<double[][]> outerRings = new ArrayList<>();
        final List<double[][]> holeRings = new ArrayList<>();
        final List<double[][]> allRings = new ArrayList<>();

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (int start = 0; start < uniqueVertices; start++) {
            if (nextVertex[start] == -1 || visited[start]) {
                continue;
            }
            int len = 0;
            int cur = start;
            while (!visited[cur]) {
                visited[cur] = true;
                len++;
                cur = nextVertex[cur];
                if (cur < 0) {
                    return null;
                }
            }
            if (cur != start || len < 3) {
                return null;
            }
            final double[][] rawRing = new double[len][2];
            cur = start;
            for (int i = 0; i < len; i++) {
                final double x = vertexTable.x[cur];
                final double y = vertexTable.y[cur];
                rawRing[i][0] = x;
                rawRing[i][1] = y;
                if (x < minX) minX = x;
                if (y < minY) minY = y;
                if (x > maxX) maxX = x;
                if (y > maxY) maxY = y;
                cur = nextVertex[cur];
            }
            final double[][] simplified = simplifyCollinear(rawRing);
            if (simplified.length < 3) {
                continue;
            }
            final double area = signedArea(simplified);
            if (Math.abs(area) <= DEGENERATE_CROSS_EPS * 0.5) {
                continue;
            }
            allRings.add(simplified);
            if (area > 0.0) {
                outerRings.add(simplified);
            } else {
                holeRings.add(simplified);
            }
        }

        if (outerRings.isEmpty()) {
            return holeRings.isEmpty() ? emptyBoundary() : null;
        }
        if (hasBoundarySelfIntersections(allRings)) {
            return null;
        }
        return new MeshBoundary(List.copyOf(outerRings), List.copyOf(holeRings), minX, minY, maxX, maxY);
    }

    private static double[][] simplifyCollinear(final double[][] ring) {
        final int n = ring.length;
        if (n <= 3) {
            return ring;
        }
        final List<double[]> kept = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            final double[] prev = ring[(i - 1 + n) % n];
            final double[] curr = ring[i];
            final double[] next = ring[(i + 1) % n];
            final double dx1 = curr[0] - prev[0];
            final double dy1 = curr[1] - prev[1];
            final double dx2 = next[0] - curr[0];
            final double dy2 = next[1] - curr[1];
            final double dot = dx1 * dx2 + dy1 * dy2;
            if (dot > 0.0) {
                final double spanX = next[0] - prev[0];
                final double spanY = next[1] - prev[1];
                final double spanLenSq = spanX * spanX + spanY * spanY;
                if (spanLenSq > 0.0) {
                    final double cross = dx1 * dy2 - dy1 * dx2;
                    if (cross * cross <= COLLINEAR_DIST_EPS * COLLINEAR_DIST_EPS * spanLenSq) {
                        continue;
                    }
                }
            }
            kept.add(curr);
        }
        if (kept.size() == n) {
            return ring;
        }
        return kept.toArray(new double[0][]);
    }

    /**
     * Sweep-line check for any self-intersection, 180-degree spike, or non-adjacent touching edge
     * across all extracted rings. Returns {@code true} if an intersection is found or the check
     * budget is exceeded (triggering safe {@link Area} fallback).
     */
    private static boolean hasBoundarySelfIntersections(final List<double[][]> rings) {
        int totalEdges = 0;
        for (final double[][] ring : rings) {
            totalEdges += ring.length;
        }
        if (totalEdges < 3) {
            return false;
        }

        // First check adjacent edges for 180-degree fold-back spikes.
        for (final double[][] ring : rings) {
            final int n = ring.length;
            for (int i = 0; i < n; i++) {
                final double[] a = ring[i];
                final double[] b = ring[(i + 1) % n];
                final double[] c = ring[(i + 2) % n];
                final double dx1 = b[0] - a[0];
                final double dy1 = b[1] - a[1];
                final double dx2 = c[0] - b[0];
                final double dy2 = c[1] - b[1];
                final double cross = dx1 * dy2 - dy1 * dx2;
                final double dot = dx1 * dx2 + dy1 * dy2;
                if (Math.abs(cross) <= INTERSECT_EPS && dot < 0.0) {
                    return true;
                }
            }
        }

        final Segment[] segments = new Segment[totalEdges];
        int s = 0;
        for (int r = 0; r < rings.size(); r++) {
            final double[][] ring = rings.get(r);
            final int n = ring.length;
            for (int i = 0; i < n; i++) {
                final double[] a = ring[i];
                final double[] b = ring[(i + 1) % n];
                segments[s++] = new Segment(r, i, n, a[0], a[1], b[0], b[1]);
            }
        }
        Arrays.sort(segments, (u, v) -> Double.compare(u.minX, v.minX));

        int checks = 0;
        for (int i = 0; i < segments.length; i++) {
            final Segment a = segments[i];
            final double aMaxX = a.maxX + INTERSECT_EPS;
            for (int j = i + 1; j < segments.length; j++) {
                final Segment b = segments[j];
                if (b.minX > aMaxX) {
                    break;
                }
                if (b.maxY < a.minY - INTERSECT_EPS || b.minY > a.maxY + INTERSECT_EPS) {
                    continue;
                }
                if (a.isAdjacentTo(b)) {
                    continue;
                }
                if (++checks > MAX_SWEEP_PAIR_CHECKS) {
                    return true;
                }
                if (segmentsIntersect(a, b)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean segmentsIntersect(final Segment a, final Segment b) {
        final double o1 = orient(a.x1, a.y1, a.x2, a.y2, b.x1, b.y1);
        final double o2 = orient(a.x1, a.y1, a.x2, a.y2, b.x2, b.y2);
        final double o3 = orient(b.x1, b.y1, b.x2, b.y2, a.x1, a.y1);
        final double o4 = orient(b.x1, b.y1, b.x2, b.y2, a.x2, a.y2);

        if (((o1 > INTERSECT_EPS && o2 < -INTERSECT_EPS) || (o1 < -INTERSECT_EPS && o2 > INTERSECT_EPS))
                && ((o3 > INTERSECT_EPS && o4 < -INTERSECT_EPS) || (o3 < -INTERSECT_EPS && o4 > INTERSECT_EPS))) {
            return true;
        }
        if (Math.abs(o1) <= INTERSECT_EPS && onSegment(a, b.x1, b.y1)) return true;
        if (Math.abs(o2) <= INTERSECT_EPS && onSegment(a, b.x2, b.y2)) return true;
        if (Math.abs(o3) <= INTERSECT_EPS && onSegment(b, a.x1, a.y1)) return true;
        if (Math.abs(o4) <= INTERSECT_EPS && onSegment(b, a.x2, a.y2)) return true;
        return false;
    }

    private static double orient(
            final double ax, final double ay, final double bx, final double by, final double cx, final double cy) {
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    }

    private static boolean onSegment(final Segment seg, final double px, final double py) {
        return px >= seg.minX - INTERSECT_EPS
                && px <= seg.maxX + INTERSECT_EPS
                && py >= seg.minY - INTERSECT_EPS
                && py <= seg.maxY + INTERSECT_EPS;
    }

    /**
     * Clips polygon against one axis-aligned half-plane:
     * edge 0: {@code x >= bound}, edge 1: {@code x <= bound},
     * edge 2: {@code y >= bound}, edge 3: {@code y <= bound}.
     */
    private static double[][] clipHalfPlane(final double[][] poly, final int edge, final double bound) {
        final int n = poly.length;
        if (n < 3) {
            return new double[0][];
        }
        final List<double[]> out = new ArrayList<>(n + 2);
        double[] prev = poly[n - 1];
        boolean prevInside = isInside(prev, edge, bound);
        for (int i = 0; i < n; i++) {
            final double[] curr = poly[i];
            final boolean currInside = isInside(curr, edge, bound);
            if (currInside) {
                if (!prevInside) {
                    addDistinct(out, intersectEdge(prev, curr, edge, bound));
                }
                addDistinct(out, curr);
            } else if (prevInside) {
                addDistinct(out, intersectEdge(prev, curr, edge, bound));
            }
            prev = curr;
            prevInside = currInside;
        }
        if (out.size() >= 2 && samePoint(out.get(0), out.get(out.size() - 1))) {
            out.remove(out.size() - 1);
        }
        return out.toArray(new double[0][]);
    }

    private static boolean isInside(final double[] p, final int edge, final double bound) {
        return switch (edge) {
            case 0 -> p[0] >= bound;
            case 1 -> p[0] <= bound;
            case 2 -> p[1] >= bound;
            default -> p[1] <= bound;
        };
    }

    private static double[] intersectEdge(final double[] a, final double[] b, final int edge, final double bound) {
        if (edge == 0 || edge == 1) {
            final double dx = b[0] - a[0];
            if (Math.abs(dx) <= 1e-15) {
                return new double[] {bound, a[1]};
            }
            final double t = (bound - a[0]) / dx;
            return new double[] {bound, a[1] + t * (b[1] - a[1])};
        }
        final double dy = b[1] - a[1];
        if (Math.abs(dy) <= 1e-15) {
            return new double[] {a[0], bound};
        }
        final double t = (bound - a[1]) / dy;
        return new double[] {a[0] + t * (b[0] - a[0]), bound};
    }

    private static void addDistinct(final List<double[]> out, final double[] point) {
        if (out.isEmpty() || !samePoint(out.get(out.size() - 1), point)) {
            out.add(point);
        }
    }

    private static boolean samePoint(final double[] a, final double[] b) {
        return Math.abs(a[0] - b[0]) <= 1e-12 && Math.abs(a[1] - b[1]) <= 1e-12;
    }

    private static void appendRing(final Path2D.Double path, final double[][] ring) {
        path.moveTo(ring[0][0], ring[0][1]);
        for (int i = 1; i < ring.length; i++) {
            path.lineTo(ring[i][0], ring[i][1]);
        }
        path.closePath();
    }

    private static double signedArea(final double[][] ring) {
        double sum = 0.0;
        for (int i = 0; i < ring.length; i++) {
            final double[] a = ring[i];
            final double[] b = ring[(i + 1) % ring.length];
            sum += a[0] * b[1] - b[0] * a[1];
        }
        return sum * 0.5;
    }

    private static double normalizeZero(final double value) {
        return value == 0.0 ? 0.0 : value;
    }

    private static MeshBoundary emptyBoundary() {
        return new MeshBoundary(List.of(), List.of(), 0.0, 0.0, 0.0, 0.0);
    }

    private static final class Segment {
        final int ringIndex;
        final int edgeIndex;
        final int ringLength;
        final double x1;
        final double y1;
        final double x2;
        final double y2;
        final double minX;
        final double maxX;
        final double minY;
        final double maxY;

        Segment(
                final int ringIndex,
                final int edgeIndex,
                final int ringLength,
                final double x1,
                final double y1,
                final double x2,
                final double y2) {
            this.ringIndex = ringIndex;
            this.edgeIndex = edgeIndex;
            this.ringLength = ringLength;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.minX = Math.min(x1, x2);
            this.maxX = Math.max(x1, x2);
            this.minY = Math.min(y1, y2);
            this.maxY = Math.max(y1, y2);
        }

        boolean isAdjacentTo(final Segment other) {
            if (ringIndex != other.ringIndex) {
                return false;
            }
            final int diff = Math.abs(edgeIndex - other.edgeIndex);
            return diff <= 1 || diff == ringLength - 1;
        }
    }

    /** Compact primitive open-addressing vertex deduplication table. */
    private static final class VertexTable {
        double[] x;
        double[] y;
        private int count;
        private int[] slots;
        private int mask;
        private int resizeThreshold;

        VertexTable(final int expected) {
            final int cap = Math.max(16, Integer.highestOneBit(Math.max(16, expected * 2) - 1) << 1);
            this.x = new double[Math.max(16, expected)];
            this.y = new double[Math.max(16, expected)];
            this.slots = new int[cap];
            Arrays.fill(this.slots, -1);
            this.mask = cap - 1;
            this.resizeThreshold = (int) (cap * 0.65);
        }

        int size() {
            return count;
        }

        int intern(final double vx, final double vy) {
            final long bx = Double.doubleToRawLongBits(vx);
            final long by = Double.doubleToRawLongBits(vy);
            int idx = mix(bx, by) & mask;
            while (true) {
                final int existing = slots[idx];
                if (existing == -1) {
                    final int id = count++;
                    if (id == x.length) {
                        final int newLen = x.length * 2;
                        x = Arrays.copyOf(x, newLen);
                        y = Arrays.copyOf(y, newLen);
                    }
                    x[id] = vx;
                    y[id] = vy;
                    slots[idx] = id;
                    if (count >= resizeThreshold) {
                        rehash();
                    }
                    return id;
                }
                if (Double.doubleToRawLongBits(x[existing]) == bx && Double.doubleToRawLongBits(y[existing]) == by) {
                    return existing;
                }
                idx = (idx + 1) & mask;
            }
        }

        private void rehash() {
            final int newCap = slots.length * 2;
            final int[] newSlots = new int[newCap];
            Arrays.fill(newSlots, -1);
            final int newMask = newCap - 1;
            for (int id = 0; id < count; id++) {
                int idx = mix(Double.doubleToRawLongBits(x[id]), Double.doubleToRawLongBits(y[id])) & newMask;
                while (newSlots[idx] != -1) {
                    idx = (idx + 1) & newMask;
                }
                newSlots[idx] = id;
            }
            this.slots = newSlots;
            this.mask = newMask;
            this.resizeThreshold = (int) (newCap * 0.65);
        }

        private static int mix(final long a, final long b) {
            long h = a * 0x9E3779B97F4A7C15L ^ (b * 0xBF58476D1CE4E5B9L);
            h ^= (h >>> 30);
            h *= 0xBF58476D1CE4E5B9L;
            h ^= (h >>> 27);
            return (int) (h ^ (h >>> 31));
        }
    }

    /** Compact primitive open-addressing undirected edge state table for half-edge cancellation. */
    private static final class EdgeTable {
        static final byte FORWARD_ONLY = 1;
        static final byte REVERSE_ONLY = 2;
        static final byte CANCELLED = 3;

        long[] keys;
        byte[] states;
        private int count;
        private int mask;
        private int resizeThreshold;

        EdgeTable(final int expected) {
            final int cap = Math.max(16, Integer.highestOneBit(Math.max(16, expected * 2) - 1) << 1);
            this.keys = new long[cap];
            this.states = new byte[cap];
            this.mask = cap - 1;
            this.resizeThreshold = (int) (cap * 0.65);
        }

        boolean addDirected(final int from, final int to) {
            final boolean forward = from < to;
            final int lo = forward ? from : to;
            final int hi = forward ? to : from;
            final long key = (((long) lo) << 32) | (hi & 0xFFFFFFFFL);
            final byte dirBit = forward ? FORWARD_ONLY : REVERSE_ONLY;

            int idx = mix64(key) & mask;
            while (true) {
                final byte state = states[idx];
                if (state == 0) {
                    keys[idx] = key;
                    states[idx] = dirBit;
                    if (++count >= resizeThreshold) {
                        rehash();
                    }
                    return true;
                }
                if (keys[idx] == key) {
                    if ((state & dirBit) != 0) {
                        // Same-direction duplicate edge or >2 triangles sharing an edge.
                        return false;
                    }
                    states[idx] = (byte) (state | dirBit); // becomes CANCELLED (3)
                    return true;
                }
                idx = (idx + 1) & mask;
            }
        }

        private void rehash() {
            final int newCap = keys.length * 2;
            final long[] newKeys = new long[newCap];
            final byte[] newStates = new byte[newCap];
            final int newMask = newCap - 1;
            for (int i = 0; i < keys.length; i++) {
                final byte state = states[i];
                if (state == 0) {
                    continue;
                }
                final long key = keys[i];
                int idx = mix64(key) & newMask;
                while (newStates[idx] != 0) {
                    idx = (idx + 1) & newMask;
                }
                newKeys[idx] = key;
                newStates[idx] = state;
            }
            this.keys = newKeys;
            this.states = newStates;
            this.mask = newMask;
            this.resizeThreshold = (int) (newCap * 0.65);
        }

        private static int mix64(long z) {
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return (int) (z ^ (z >>> 31));
        }
    }
}
