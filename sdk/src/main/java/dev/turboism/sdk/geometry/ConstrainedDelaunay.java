package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java 2D constrained Delaunay triangulator with sliver repair and domain filtering.
 *
 * <p>Preserves caller site indices in the returned point list and enforces requested constraint
 * segments without injecting synthetic vertices. Collinear zero-area slivers are repaired or
 * dropped before optional ring-domain and predicate filters run. Neither filter drops the last
 * triangle carrying a constrained edge.
 */
public final class ConstrainedDelaunay {

    private static final double ON_EPS = 1.0e-6;
    private static final int TRIANGLE_VERTEX_COUNT = 3;
    private static final int SEGMENT_ENDPOINT_COUNT = 2;
    private static final double VERTEX_AVERAGE_DIVISOR = 3.0;
    private static final double MIDPOINT_DIVISOR = 2.0;
    private static final double SHOELACE_DIVISOR = 2.0;
    private static final double MIN_RING_AREA = 1.0e-12;
    private static final double COLLAPSED_LENGTH_SQ = 1.0e-24;
    private static final double COLLAPSED_HEIGHT = ON_EPS;
    private static final double FLOAT_SLIVER_HEIGHT_ULPS = 4.0;
    private static final double BOUNDARY_ALTITUDE_THRESHOLD = 4.0 * ON_EPS;
    private static final int MANIFOLD_EDGE_OWNER_LIMIT = 2;
    private static final int EVEN_ODD_MODULUS = 2;

    private ConstrainedDelaunay() {}

    /**
     * Predicate that decides whether a triangle centroid lies inside the caller's target domain.
     */
    @FunctionalInterface
    public interface DomainFilter {
        /**
         * Reports whether the domain accepts the point {@code (x, y)}.
         *
         * @param x horizontal coordinate
         * @param y vertical coordinate
         * @return {@code true} when the domain retains a triangle with this centroid
         */
        boolean accepts(double x, double y);
    }

    /**
     * Triangulation output preserving caller point indices and counter-clockwise winding.
     *
     * @param points immutable site list in caller order
     * @param triangleIndices flat counter-clockwise vertex index triples into {@code points}
     */
    public record Result(List<Point2> points, List<Integer> triangleIndices) {
        /**
         * Creates a new {@code Result} instance.
         *
         * @param points the points
         * @param triangleIndices the triangle indices
         */
        public Result {
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            triangleIndices = List.copyOf(Objects.requireNonNull(triangleIndices, "triangleIndices"));
        }
    }

    /**
     * Computes an unconstrained Delaunay triangulation for {@code points}.
     *
     * @param points 2D sites to triangulate
     * @return triangulation result, or empty triangle indices when fewer than three non-collinear
     *     sites exist
     */
    public static Result triangulate(final List<Point2> points) {
        return triangulate(points, List.of(), null, List.of());
    }

    /**
     * Computes a constrained Delaunay triangulation for {@code points} and {@code constraints}.
     *
     * @param points 2D sites to triangulate
     * @param constraints pairs of site indices that must appear as edges
     * @return triangulation result, or empty triangle indices when no non-degenerate triangle forms
     */
    public static Result triangulate(final List<Point2> points, final List<int[]> constraints) {
        return triangulate(points, constraints, null, List.of());
    }

    /**
     * Computes a constrained Delaunay triangulation with optional domain-ring and centroid filters.
     *
     * @param points 2D sites to triangulate
     * @param constraints pairs of site indices that must appear as edges
     * @param filter optional centroid predicate, or {@code null} to keep all domain triangles
     * @param domainRings closed site-index loops bounding silhouettes and holes; may be empty
     * @return triangulation result preserving caller site order and counter-clockwise triangles
     */
    public static Result triangulate(
            final List<Point2> points,
            final List<int[]> constraints,
            final DomainFilter filter,
            final List<int[]> domainRings) {
        Objects.requireNonNull(points, "points");
        final List<int[]> safeConstraints = constraints == null ? List.of() : constraints;
        final List<int[]> safeRings = domainRings == null ? List.of() : domainRings;
        final Mesh mesh = new Mesh(points);
        if (mesh.pts.size() < TRIANGLE_VERTEX_COUNT) {
            return new Result(mesh.pts, List.of());
        }
        final ConstraintChains built = buildConstraintChains(mesh.pts, safeConstraints);
        final DelaunayKernel.Output raw = DelaunayKernel.triangulate(mesh.pts, built.chains());
        mesh.constrained.addAll(raw.constrainedEdges());
        for (final int[] tri : raw.triangles()) {
            mesh.tris.add(oriented(mesh.pts, tri[0], tri[1], tri[2]));
        }
        final Map<Long, List<Integer>> carriers = repairCollapsedTriangles(mesh);
        classifyDomain(mesh, safeRings, built.byX(), built.byY(), carriers);
        if (filter != null) {
            applyFilter(mesh, filter);
        }
        return new Result(mesh.pts, mesh.flattenTriangles());
    }

    /** Splits each valid constraint segment at any intermediate site lying along that segment. */
    private static ConstraintChains buildConstraintChains(final List<Point2> pts, final List<int[]> constraints) {
        if (constraints.isEmpty()) {
            return new ConstraintChains(List.of(), null, null);
        }
        final List<int[]> out = new ArrayList<>(constraints.size());
        final int[] byX = sitesSortedBy(pts, true);
        final int[] byY = sitesSortedBy(pts, false);
        for (final int[] pair : constraints) {
            if (pair == null || pair.length < SEGMENT_ENDPOINT_COUNT) {
                continue;
            }
            final int first = pair[0];
            final int second = pair[1];
            if (first == second || first < 0 || second < 0 || first >= pts.size() || second >= pts.size()) {
                continue;
            }
            if (lengthSquared(pts, first, second) <= 0.0) {
                continue;
            }
            final List<OnSegment> hits = onSegmentSites(pts, byX, byY, first, second);
            if (hits.isEmpty()) {
                out.add(new int[] {first, second});
            } else {
                final int[] chain = new int[hits.size() + SEGMENT_ENDPOINT_COUNT];
                chain[0] = first;
                for (int i = 0; i < hits.size(); i++) {
                    chain[i + 1] = hits.get(i).site();
                }
                chain[chain.length - 1] = second;
                out.add(chain);
            }
        }
        return new ConstraintChains(out, byX, byY);
    }

    private static List<OnSegment> onSegmentSites(
            final List<Point2> pts, final int[] byX, final int[] byY, final int first, final int second) {
        final Point2 a = pts.get(first);
        final Point2 b = pts.get(second);
        final double dx = b.x() - a.x();
        final double dy = b.y() - a.y();
        final double length = Math.hypot(dx, dy);
        if (length <= 0.0) {
            return List.of();
        }
        final boolean alongX = Math.abs(dx) >= Math.abs(dy);
        final double low = alongX ? Math.min(a.x(), b.x()) : Math.min(a.y(), b.y());
        final double high = alongX ? Math.max(a.x(), b.x()) : Math.max(a.y(), b.y());
        final int[] ordered = alongX ? byX : byY;
        final int start = lowerBound(pts, ordered, alongX, low);
        final List<OnSegment> hits = new ArrayList<>();
        for (int i = start; i < ordered.length; i++) {
            final int site = ordered[i];
            if (site == first || site == second) {
                continue;
            }
            final Point2 p = pts.get(site);
            final double position = alongX ? p.x() : p.y();
            if (position > high) {
                break;
            }
            final double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / (length * length);
            if (t * length <= ON_EPS || (1.0 - t) * length <= ON_EPS) {
                continue;
            }
            final double offset = Math.abs((p.x() - a.x()) * dy - (p.y() - a.y()) * dx) / length;
            if (offset <= ON_EPS) {
                hits.add(new OnSegment(site, t));
            }
        }
        hits.sort((left, right) -> Double.compare(left.t(), right.t()));
        return hits;
    }

    private static int lowerBound(final List<Point2> pts, final int[] ordered, final boolean alongX, final double low) {
        int lo = 0;
        int hi = ordered.length;
        while (lo < hi) {
            final int mid = (lo + hi) >>> 1;
            final Point2 p = pts.get(ordered[mid]);
            final double position = alongX ? p.x() : p.y();
            if (position < low) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private static int[] sitesSortedBy(final List<Point2> pts, final boolean byX) {
        final List<Integer> order = new ArrayList<>(pts.size());
        for (int i = 0; i < pts.size(); i++) {
            order.add(i);
        }
        order.sort((left, right) -> Double.compare(
                byX ? pts.get(left).x() : pts.get(left).y(),
                byX ? pts.get(right).x() : pts.get(right).y()));
        final int[] sorted = new int[order.size()];
        for (int i = 0; i < sorted.length; i++) {
            sorted[i] = order.get(i);
        }
        return sorted;
    }

    /** Repairs or removes zero-area sliver triangles while preserving constrained boundaries. */
    private static Map<Long, List<Integer>> repairCollapsedTriangles(final Mesh mesh) {
        final Map<Long, List<Integer>> carriers = edgeCarriers(mesh.tris);
        final Set<Integer> dropped = new LinkedHashSet<>();
        for (int i = 0; i < mesh.tris.size(); i++) {
            final int[] sliver = mesh.tris.get(i);
            final int[] longEdge = collapsedLongEdge(mesh.pts, sliver);
            if (longEdge == null) {
                continue;
            }
            if (replantMiddle(mesh, carriers, dropped, i, sliver, longEdge)) {
                continue;
            }
            if (canDrop(mesh, carriers, dropped, i, sliver)) {
                dropped.add(i);
            }
        }
        if (dropped.isEmpty()) {
            return carriers;
        }
        final int[] cursor = {0};
        mesh.tris.removeIf(t -> dropped.contains(cursor[0]++));
        return null;
    }

    private static boolean replantMiddle(
            final Mesh mesh,
            final Map<Long, List<Integer>> carriers,
            final Set<Integer> dropped,
            final int index,
            final int[] sliver,
            final int[] longEdge) {
        final long key = DelaunayKernel.edgeKey(longEdge[0], longEdge[1]);
        if (mesh.constrained.contains(key)) {
            return false;
        }
        final Integer partner = survivingCarrier(carriers.get(key), index, dropped);
        if (partner == null) {
            return false;
        }
        final int[] neighbour = mesh.tris.get(partner);
        final int middle = thirdSite(sliver, longEdge[0], longEdge[1]);
        final int apex = thirdSite(neighbour, longEdge[0], longEdge[1]);
        if (middle < 0 || apex < 0 || !liesBetween(mesh.pts, longEdge[0], middle, longEdge[1])) {
            return false;
        }
        final int[] first = oriented(mesh.pts, longEdge[0], middle, apex);
        final int[] second = oriented(mesh.pts, middle, longEdge[1], apex);
        if (collapsedLongEdge(mesh.pts, first) != null || collapsedLongEdge(mesh.pts, second) != null) {
            return false;
        }
        unlinkEdges(carriers, index, sliver);
        unlinkEdges(carriers, partner, neighbour);
        mesh.tris.set(index, first);
        mesh.tris.set(partner, second);
        linkEdges(carriers, index, first);
        linkEdges(carriers, partner, second);
        return true;
    }

    private static boolean canDrop(
            final Mesh mesh,
            final Map<Long, List<Integer>> carriers,
            final Set<Integer> dropped,
            final int index,
            final int[] sliver) {
        boolean chainPromoted = false;
        final List<Long> retired = new ArrayList<>(TRIANGLE_VERTEX_COUNT);
        final List<Long> promoted = new ArrayList<>(TRIANGLE_VERTEX_COUNT * TRIANGLE_VERTEX_COUNT);
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            final int u = sliver[e];
            final int v = sliver[(e + 1) % TRIANGLE_VERTEX_COUNT];
            final long key = DelaunayKernel.edgeKey(u, v);
            if (!mesh.constrained.contains(key) || survivingCarrier(carriers.get(key), index, dropped) != null) {
                continue;
            }
            final int middle = thirdSite(sliver, u, v);
            if (middle < 0
                    || !liesBetween(mesh.pts, u, middle, v)
                    || survivingCarrier(carriers.get(DelaunayKernel.edgeKey(u, middle)), index, dropped) == null
                    || survivingCarrier(carriers.get(DelaunayKernel.edgeKey(middle, v)), index, dropped) == null) {
                return false;
            }
            retired.add(key);
            promoted.add(DelaunayKernel.edgeKey(u, middle));
            promoted.add(DelaunayKernel.edgeKey(middle, v));
            chainPromoted = true;
        }
        if (!chainPromoted) {
            return true;
        }
        mesh.constrained.removeAll(retired);
        mesh.constrained.addAll(promoted);
        return true;
    }

    private static int[] collapsedLongEdge(final List<Point2> pts, final int[] triangle) {
        int best = -1;
        double bestLengthSq = -1.0;
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            final int u = triangle[e];
            final int v = triangle[(e + 1) % TRIANGLE_VERTEX_COUNT];
            final double lengthSq = lengthSquared(pts, u, v);
            if (lengthSq > bestLengthSq) {
                bestLengthSq = lengthSq;
                best = e;
            }
        }
        if (best < 0 || bestLengthSq <= 0.0) {
            return null;
        }
        final int u = triangle[best];
        final int v = triangle[(best + 1) % TRIANGLE_VERTEX_COUNT];
        final int w = triangle[(best + 2) % TRIANGLE_VERTEX_COUNT];
        final double doubledArea = Math.abs(orient(pts.get(u), pts.get(v), pts.get(w)));
        return doubledArea / Math.sqrt(bestLengthSq) <= collapsedHeightTolerance(pts, u, v, w)
                ? new int[] {u, v}
                : null;
    }

    /**
     * Returns the sliver height below which float rounding, not geometry, decides winding.
     *
     * <p>Input points use 32-bit floats. At coordinates around 200 a collinear point from
     * interpolation already carries about one float ULP of deviation, so an absolute epsilon alone
     * lets almost-collinear boundary triangles survive and flip sign after later affine mapping.</p>
     */
    private static double collapsedHeightTolerance(
            final List<Point2> pts, final int first, final int second, final int third) {
        final Point2 a = pts.get(first);
        final Point2 b = pts.get(second);
        final Point2 c = pts.get(third);
        final double scale = Math.max(
                1.0,
                Math.max(
                        Math.max(Math.abs(a.x()), Math.abs(a.y())),
                        Math.max(
                                Math.max(Math.abs(b.x()), Math.abs(b.y())),
                                Math.max(Math.abs(c.x()), Math.abs(c.y())))));
        final double floatUlp = Math.ulp((float) scale);
        return Math.max(COLLAPSED_HEIGHT, floatUlp * FLOAT_SLIVER_HEIGHT_ULPS);
    }

    private static double lengthSquared(final List<Point2> pts, final int u, final int v) {
        return lengthSquared(pts.get(u), pts.get(v));
    }

    private static double lengthSquared(final Point2 a, final Point2 b) {
        final double dx = b.x() - a.x();
        final double dy = b.y() - a.y();
        return dx * dx + dy * dy;
    }

    private static double minTriangleAltitude(final List<Point2> pts, final int[] triangle) {
        final Point2 a = pts.get(triangle[0]);
        final Point2 b = pts.get(triangle[1]);
        final Point2 c = pts.get(triangle[2]);
        final double maxLengthSq = Math.max(lengthSquared(a, b), Math.max(lengthSquared(b, c), lengthSquared(c, a)));
        if (maxLengthSq <= 0.0) {
            return 0.0;
        }
        return Math.abs(orient(a, b, c)) / Math.sqrt(maxLengthSq);
    }

    private static int thirdSite(final int[] triangle, final int u, final int v) {
        for (final int site : triangle) {
            if (site != u && site != v) {
                return site;
            }
        }
        return -1;
    }

    private static boolean liesBetween(final List<Point2> pts, final int u, final int site, final int v) {
        final double lengthSq = lengthSquared(pts, u, v);
        if (lengthSq <= 0.0) {
            return false;
        }
        final double ex = pts.get(v).x() - pts.get(u).x();
        final double ey = pts.get(v).y() - pts.get(u).y();
        final double t = ((pts.get(site).x() - pts.get(u).x()) * ex
                        + (pts.get(site).y() - pts.get(u).y()) * ey)
                / lengthSq;
        return t > 0.0 && t < 1.0;
    }

    private static Map<Long, List<Integer>> edgeCarriers(final List<int[]> triangles) {
        final Map<Long, List<Integer>> carriers = new HashMap<>(triangles.size() * MANIFOLD_EDGE_OWNER_LIMIT + 1);
        for (int i = 0; i < triangles.size(); i++) {
            linkEdges(carriers, i, triangles.get(i));
        }
        return carriers;
    }

    private static void linkEdges(final Map<Long, List<Integer>> carriers, final int triangle, final int[] sites) {
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            carriers.computeIfAbsent(
                            DelaunayKernel.edgeKey(sites[e], sites[(e + 1) % TRIANGLE_VERTEX_COUNT]),
                            k -> new ArrayList<>(MANIFOLD_EDGE_OWNER_LIMIT))
                    .add(triangle);
        }
    }

    private static void unlinkEdges(final Map<Long, List<Integer>> carriers, final int triangle, final int[] sites) {
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            final long key = DelaunayKernel.edgeKey(sites[e], sites[(e + 1) % TRIANGLE_VERTEX_COUNT]);
            final List<Integer> owners = carriers.get(key);
            if (owners != null) {
                owners.remove(Integer.valueOf(triangle));
                if (owners.isEmpty()) {
                    carriers.remove(key);
                }
            }
        }
    }

    private static Integer survivingCarrier(final List<Integer> owners, final int self, final Set<Integer> dropped) {
        if (owners == null) {
            return null;
        }
        for (final Integer owner : owners) {
            if (owner.intValue() != self && !dropped.contains(owner)) {
                return owner;
            }
        }
        return null;
    }

    /** Drops triangles outside outer rings or inside hole rings, rescuing constrained-edge carriers. */
    private static void classifyDomain(
            final Mesh mesh,
            final List<int[]> rings,
            final int[] byX,
            final int[] byY,
            final Map<Long, List<Integer>> existingCarriers) {
        if (rings.isEmpty()) {
            return;
        }
        final List<RingBox> outer = new ArrayList<>();
        final List<RingBox> holes = new ArrayList<>();
        final List<RingBox> usable = new ArrayList<>();
        for (final int[] ring : rings) {
            if (ring != null
                    && ring.length >= TRIANGLE_VERTEX_COUNT
                    && Math.abs(ringArea(mesh.pts, ring)) > MIN_RING_AREA) {
                usable.add(RingBox.of(mesh.pts, ring));
            }
        }
        for (int i = 0; i < usable.size(); i++) {
            int depth = 0;
            for (int j = 0; j < usable.size(); j++) {
                if (i != j
                        && ringContainsRing(
                                mesh.pts, usable.get(j), usable.get(i).ring())) {
                    depth++;
                }
            }
            (depth % EVEN_ODD_MODULUS == 0 ? outer : holes).add(usable.get(i));
        }
        if (outer.isEmpty()) {
            return;
        }
        final int triCount = mesh.tris.size();
        final Map<Long, List<Integer>> carriers = existingCarriers != null ? existingCarriers : edgeCarriers(mesh.tris);
        final boolean[] drop = new boolean[triCount];
        int ringEdgeCapacity = 0;
        for (final RingBox box : outer) {
            ringEdgeCapacity += box.ring().length;
        }
        final Set<Long> outerBarrierEdges = new HashSet<>(ringEdgeCapacity * MANIFOLD_EDGE_OWNER_LIMIT + 1);
        for (final RingBox box : holes) {
            ringEdgeCapacity += box.ring().length;
        }
        final Set<Long> barrierEdges = new HashSet<>(ringEdgeCapacity * MANIFOLD_EDGE_OWNER_LIMIT + 1);
        if (isManifold(carriers)
                && collectRingBarriers(mesh.pts, outer, holes, carriers, byX, byY, barrierEdges, outerBarrierEdges)) {
            classifyByFloodFill(mesh, outer, holes, carriers, barrierEdges, outerBarrierEdges, drop);
        } else {
            classifyByBoundingBoxes(mesh, outer, holes, drop);
        }
        final boolean[] rescued = new boolean[triCount];
        for (final long edge : mesh.constrained) {
            final List<Integer> tris = carriers.get(edge);
            if (tris == null) {
                continue;
            }
            boolean hasSurvivor = false;
            for (final int ti : tris) {
                if (!drop[ti]) {
                    hasSurvivor = true;
                    break;
                }
            }
            if (!hasSurvivor) {
                rescued[tris.get(0)] = true;
            }
        }
        boolean anyDropped = false;
        for (int i = 0; i < triCount; i++) {
            if (drop[i] && !rescued[i]) {
                anyDropped = true;
                break;
            }
        }
        if (anyDropped) {
            final int[] cursor = {0};
            mesh.tris.removeIf(t -> {
                final int index = cursor[0]++;
                return drop[index] && !rescued[index];
            });
        }
    }

    private static boolean isManifold(final Map<Long, List<Integer>> carriers) {
        for (final List<Integer> owners : carriers.values()) {
            if (owners.size() > MANIFOLD_EDGE_OWNER_LIMIT) {
                return false;
            }
        }
        return true;
    }

    private static boolean collectRingBarriers(
            final List<Point2> pts,
            final List<RingBox> outer,
            final List<RingBox> holes,
            final Map<Long, List<Integer>> carriers,
            final int[] initialByX,
            final int[] initialByY,
            final Set<Long> barrierEdges,
            final Set<Long> outerBarrierEdges) {
        int[] byX = initialByX;
        int[] byY = initialByY;
        final List<RingBox> allRings = new ArrayList<>(outer.size() + holes.size());
        allRings.addAll(outer);
        allRings.addAll(holes);
        for (int r = 0; r < allRings.size(); r++) {
            final boolean isOuter = r < outer.size();
            final int[] ring = allRings.get(r).ring();
            for (int i = 0; i < ring.length; i++) {
                final int u = ring[i];
                final int v = ring[(i + 1) % ring.length];
                if (u == v || lengthSquared(pts, u, v) <= 0.0) {
                    continue;
                }
                final long directKey = DelaunayKernel.edgeKey(u, v);
                if (carriers.containsKey(directKey)) {
                    barrierEdges.add(directKey);
                    if (isOuter) {
                        outerBarrierEdges.add(directKey);
                    }
                    continue;
                }
                if (byX == null) {
                    byX = sitesSortedBy(pts, true);
                    byY = sitesSortedBy(pts, false);
                }
                final List<OnSegment> hits = onSegmentSites(pts, byX, byY, u, v);
                if (hits.isEmpty()) {
                    return false;
                }
                int prev = u;
                for (final OnSegment hit : hits) {
                    final int next = hit.site();
                    final long subKey = DelaunayKernel.edgeKey(prev, next);
                    if (!carriers.containsKey(subKey)) {
                        return false;
                    }
                    barrierEdges.add(subKey);
                    if (isOuter) {
                        outerBarrierEdges.add(subKey);
                    }
                    prev = next;
                }
                final long lastKey = DelaunayKernel.edgeKey(prev, v);
                if (!carriers.containsKey(lastKey)) {
                    return false;
                }
                barrierEdges.add(lastKey);
                if (isOuter) {
                    outerBarrierEdges.add(lastKey);
                }
            }
        }
        return true;
    }

    private static void classifyByFloodFill(
            final Mesh mesh,
            final List<RingBox> outer,
            final List<RingBox> holes,
            final Map<Long, List<Integer>> carriers,
            final Set<Long> barrierEdges,
            final Set<Long> outerBarrierEdges,
            final boolean[] drop) {
        final int triCount = mesh.tris.size();
        final boolean[] visited = new boolean[triCount];
        final int[] queue = new int[triCount];
        final List<Integer> component = new ArrayList<>();
        for (int seed = 0; seed < triCount; seed++) {
            if (visited[seed]) {
                continue;
            }
            visited[seed] = true;
            int head = 0;
            int tail = 0;
            queue[tail++] = seed;
            component.clear();
            while (head < tail) {
                final int current = queue[head++];
                component.add(current);
                final int[] tri = mesh.tris.get(current);
                for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
                    final Long edgeKey = DelaunayKernel.edgeKey(tri[e], tri[(e + 1) % TRIANGLE_VERTEX_COUNT]);
                    if (barrierEdges.contains(edgeKey)) {
                        continue;
                    }
                    final List<Integer> owners = carriers.get(edgeKey);
                    if (owners == null) {
                        continue;
                    }
                    for (final int neighbor : owners) {
                        if (!visited[neighbor]) {
                            visited[neighbor] = true;
                            queue[tail++] = neighbor;
                        }
                    }
                }
            }
            classifyComponent(mesh, outer, holes, outerBarrierEdges, component, drop);
        }
    }

    private static void classifyComponent(
            final Mesh mesh,
            final List<RingBox> outer,
            final List<RingBox> holes,
            final Set<Long> outerBarrierEdges,
            final List<Integer> component,
            final boolean[] drop) {
        int repIndex = -1;
        double bestMinAltitude = -1.0;
        for (final int ti : component) {
            final double altitude = minTriangleAltitude(mesh.pts, mesh.tris.get(ti));
            if (altitude > bestMinAltitude) {
                bestMinAltitude = altitude;
                repIndex = ti;
            }
        }
        if (bestMinAltitude <= BOUNDARY_ALTITUDE_THRESHOLD) {
            for (final int ti : component) {
                if (shouldDropExact(mesh.pts, mesh.tris.get(ti), outer, holes)) {
                    drop[ti] = true;
                }
            }
            return;
        }
        final Centroid repCentroid = centroid(mesh.pts, mesh.tris.get(repIndex));
        final boolean inOuter = insideAnyRing(mesh.pts, outer, repCentroid.x(), repCentroid.y());
        final boolean inHole = insideAnyRingStrict(mesh.pts, holes, repCentroid.x(), repCentroid.y());
        if (inOuter && !inHole) {
            return;
        }
        for (final int ti : component) {
            final int[] tri = mesh.tris.get(ti);
            if (minTriangleAltitude(mesh.pts, tri) > BOUNDARY_ALTITUDE_THRESHOLD) {
                drop[ti] = true;
                continue;
            }
            if (!inHole && isCentroidNearEdgeSet(mesh.pts, tri, outerBarrierEdges)) {
                continue;
            }
            if (shouldDropExact(mesh.pts, tri, outer, holes)) {
                drop[ti] = true;
            }
        }
    }

    private static void classifyByBoundingBoxes(
            final Mesh mesh, final List<RingBox> outer, final List<RingBox> holes, final boolean[] drop) {
        for (int i = 0; i < mesh.tris.size(); i++) {
            if (shouldDropExact(mesh.pts, mesh.tris.get(i), outer, holes)) {
                drop[i] = true;
            }
        }
    }

    private static boolean shouldDropExact(
            final List<Point2> pts, final int[] tri, final List<RingBox> outer, final List<RingBox> holes) {
        final Centroid centroid = centroid(pts, tri);
        return !insideAnyRing(pts, outer, centroid.x(), centroid.y())
                || insideAnyRingStrict(pts, holes, centroid.x(), centroid.y());
    }

    private static boolean isCentroidNearEdgeSet(final List<Point2> pts, final int[] tri, final Set<Long> edgeSet) {
        final Centroid centroid = centroid(pts, tri);
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            final int u = tri[e];
            final int v = tri[(e + 1) % TRIANGLE_VERTEX_COUNT];
            if (edgeSet.contains(DelaunayKernel.edgeKey(u, v))
                    && nearSegment(pts.get(u), pts.get(v), centroid.x(), centroid.y())) {
                return true;
            }
        }
        return false;
    }

    /** Drops unconstrained triangles rejected by {@code filter}. */
    private static void applyFilter(final Mesh mesh, final DomainFilter filter) {
        mesh.tris.removeIf(t -> {
            if (carriesConstraint(mesh, t)) {
                return false;
            }
            final Centroid centroid = centroid(mesh.pts, t);
            return !filter.accepts(centroid.x(), centroid.y());
        });
    }

    private static boolean carriesConstraint(final Mesh mesh, final int[] triangle) {
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            if (mesh.constrained.contains(
                    DelaunayKernel.edgeKey(triangle[e], triangle[(e + 1) % TRIANGLE_VERTEX_COUNT]))) {
                return true;
            }
        }
        return false;
    }

    private static Centroid centroid(final List<Point2> pts, final int[] triangle) {
        final Point2 a = pts.get(triangle[0]);
        final Point2 b = pts.get(triangle[1]);
        final Point2 c = pts.get(triangle[2]);
        return new Centroid(
                (a.x() + b.x() + c.x()) / VERTEX_AVERAGE_DIVISOR, (a.y() + b.y() + c.y()) / VERTEX_AVERAGE_DIVISOR);
    }

    private static boolean ringContainsRing(final List<Point2> pts, final RingBox ring, final int[] inner) {
        final Point2 a = pts.get(inner[0]);
        final Point2 b = pts.get(inner[1 % inner.length]);
        final double mx = (a.x() + b.x()) / MIDPOINT_DIVISOR;
        final double my = (a.y() + b.y()) / MIDPOINT_DIVISOR;
        return ring.mayContainOrNear(mx, my) && pointInOrOnRing(pts, ring.ring(), mx, my);
    }

    private static double ringArea(final List<Point2> pts, final int[] ring) {
        double area = 0.0;
        for (int i = 0; i < ring.length; i++) {
            final Point2 p = pts.get(ring[i]);
            final Point2 q = pts.get(ring[(i + 1) % ring.length]);
            area += p.x() * q.y() - q.x() * p.y();
        }
        return area / SHOELACE_DIVISOR;
    }

    private static boolean insideAnyRing(
            final List<Point2> pts, final List<RingBox> rings, final double x, final double y) {
        for (final RingBox ring : rings) {
            if (ring.mayContainOrNear(x, y) && pointInOrOnRing(pts, ring.ring(), x, y)) {
                return true;
            }
        }
        return false;
    }

    private static boolean insideAnyRingStrict(
            final List<Point2> pts, final List<RingBox> rings, final double x, final double y) {
        for (final RingBox ring : rings) {
            if (ring.mayContainOrNear(x, y)
                    && pointInRing(pts, ring.ring(), x, y)
                    && !nearRing(pts, ring.ring(), x, y)) {
                return true;
            }
        }
        return false;
    }

    private static boolean pointInOrOnRing(final List<Point2> pts, final int[] ring, final double x, final double y) {
        return pointInRing(pts, ring, x, y) || nearRing(pts, ring, x, y);
    }

    private static boolean pointInRing(final List<Point2> pts, final int[] ring, final double x, final double y) {
        boolean inside = false;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            final Point2 a = pts.get(ring[i]);
            final Point2 b = pts.get(ring[j]);
            if ((a.y() > y) != (b.y() > y) && x < (b.x() - a.x()) * (y - a.y()) / (b.y() - a.y()) + a.x()) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean nearRing(final List<Point2> pts, final int[] ring, final double x, final double y) {
        for (int i = 0; i < ring.length; i++) {
            final Point2 a = pts.get(ring[i]);
            final Point2 b = pts.get(ring[(i + 1) % ring.length]);
            if (nearSegment(a, b, x, y)) {
                return true;
            }
        }
        return false;
    }

    private static boolean nearSegment(final Point2 a, final Point2 b, final double x, final double y) {
        final double ex = b.x() - a.x();
        final double ey = b.y() - a.y();
        final double lenSq = ex * ex + ey * ey;
        if (lenSq < COLLAPSED_LENGTH_SQ) {
            return Math.hypot(x - a.x(), y - a.y()) < ON_EPS;
        }
        final double t = Math.max(0.0, Math.min(1.0, ((x - a.x()) * ex + (y - a.y()) * ey) / lenSq));
        final double dx = x - (a.x() + t * ex);
        final double dy = y - (a.y() + t * ey);
        return dx * dx + dy * dy < ON_EPS * ON_EPS;
    }

    private static int[] oriented(final List<Point2> pts, final int a, final int b, final int c) {
        if (orient(pts.get(a), pts.get(b), pts.get(c)) < 0.0) {
            return new int[] {a, c, b};
        }
        return new int[] {a, b, c};
    }

    private static double orient(final Point2 a, final Point2 b, final Point2 c) {
        return (double) (b.x() - a.x()) * (c.y() - a.y()) - (double) (b.y() - a.y()) * (c.x() - a.x());
    }

    private record Centroid(double x, double y) {}

    private record OnSegment(int site, double t) {}

    private record ConstraintChains(List<int[]> chains, int[] byX, int[] byY) {}

    private record RingBox(int[] ring, double minX, double maxX, double minY, double maxY) {
        static RingBox of(final List<Point2> pts, final int[] ring) {
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (final int site : ring) {
                final Point2 p = pts.get(site);
                final double x = p.x();
                final double y = p.y();
                if (x < minX) {
                    minX = x;
                }
                if (x > maxX) {
                    maxX = x;
                }
                if (y < minY) {
                    minY = y;
                }
                if (y > maxY) {
                    maxY = y;
                }
            }
            return new RingBox(ring, minX, maxX, minY, maxY);
        }

        boolean mayContainOrNear(final double x, final double y) {
            return x >= minX - ON_EPS && x <= maxX + ON_EPS && y >= minY - ON_EPS && y <= maxY + ON_EPS;
        }
    }

    private static final class Mesh {
        final List<Point2> pts;
        final List<int[]> tris = new ArrayList<>();
        final Set<Long> constrained = new LinkedHashSet<>();

        Mesh(final List<Point2> points) {
            this.pts = new ArrayList<>(points);
        }

        List<Integer> flattenTriangles() {
            final List<Integer> out = new ArrayList<>(tris.size() * TRIANGLE_VERTEX_COUNT);
            for (final int[] t : tris) {
                for (final int site : t) {
                    out.add(site);
                }
            }
            return out;
        }
    }
}
