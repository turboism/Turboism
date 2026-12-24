package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java incremental 2D mesh refiner that subdivides interior triangles with Lawson flips.
 *
 * <p>Preserves all existing vertices, boundary edges, and manifold connectivity by performing
 * strictly 1-to-3 interior splits and constrained Delaunay edge flips. Records barycentric
 * coordinates for each inserted vertex so callers can interpolate secondary attribute spaces.
 */
public final class MeshRefiner {

    private static final int TRIANGLE_VERTEX_COUNT = 3;
    private static final int SHARED_EDGE_TRIANGLE_COUNT = 2;
    private static final double EPS = 1.0e-9;
    private static final double MIN_AREA = 1.0e-12;
    private static final double MIN_BARYCENTRIC_MARGIN = 0.1;
    private static final double CENTROID_DIVISOR = 3.0;
    private static final double CIRCUMCENTER_DENOM_SCALE = 2.0;
    private static final double AREA_HALVING_FACTOR = 0.5;
    private static final double DEFAULT_AREA_FRACTION = 0.9;
    private static final double DEFAULT_MAX_ASPECT_RATIO = 1.8;
    private static final double DEFAULT_MIN_SPACING = 0.005;
    private static final int DEFAULT_MAX_ADDED_POINTS = 80;
    private static final int MAX_FLIP_DEPTH = 32;

    private MeshRefiner() {}

    /**
     * Tunable quality thresholds and point budget for one refinement pass.
     *
     * @param areaFraction fraction of mean target area above which triangles qualify for splitting
     * @param maxAspectRatio aspect-ratio threshold above which distorted triangles qualify
     * @param minSpacing minimum spacing between an inserted vertex and any existing vertex
     * @param maxAddedPoints maximum number of vertices inserted in one pass
     */
    public record Options(double areaFraction, double maxAspectRatio, double minSpacing, int maxAddedPoints) {

        /**
         * Creates a new {@code Options} instance.
         *
         * @param areaFraction the area fraction
         * @param maxAspectRatio the max aspect ratio
         * @param minSpacing the min spacing
         * @param maxAddedPoints the max added points
         */
        public Options {
            if (!(areaFraction > 0.0) || !(maxAspectRatio > 1.0)) {
                throw new IllegalArgumentException("areaFraction and maxAspectRatio must be positive and > 1");
            }
            if (!(minSpacing > 0.0) || maxAddedPoints < 1) {
                throw new IllegalArgumentException("minSpacing must be positive and maxAddedPoints >= 1");
            }
        }

        /**
         * Returns balanced default thresholds for interactive mesh refinement.
         *
         * @return the defaults
         */
        public static Options defaults() {
            return new Options(
                    DEFAULT_AREA_FRACTION, DEFAULT_MAX_ASPECT_RATIO, DEFAULT_MIN_SPACING, DEFAULT_MAX_ADDED_POINTS);
        }
    }

    /**
     * Barycentric weights of an inserted vertex inside its parent triangle.
     *
     * @param vertexA first parent vertex index
     * @param vertexB second parent vertex index
     * @param vertexC third parent vertex index
     * @param weightA barycentric weight of {@code vertexA}
     * @param weightB barycentric weight of {@code vertexB}
     * @param weightC barycentric weight of {@code vertexC}
     */
    public record BarycentricWeight(
            int vertexA, int vertexB, int vertexC, double weightA, double weightB, double weightC) {

        /**
         * Interpolates a 2D point from {@code positions} using these barycentric weights.
         *
         * @param positions vertex coordinate list indexed by parent vertex indices
         * @return interpolated 2D point
         */
        public Point2 interpolate(final List<Point2> positions) {
            final Point2 pa = positions.get(vertexA);
            final Point2 pb = positions.get(vertexB);
            final Point2 pc = positions.get(vertexC);
            return new Point2((float) (weightA * pa.x() + weightB * pb.x() + weightC * pc.x()), (float)
                    (weightA * pa.y() + weightB * pb.y() + weightC * pc.y()));
        }
    }

    /**
     * Output of one incremental refinement pass.
     *
     * @param uvs refined UV coordinates
     * @param positions refined interpolated positions
     * @param triangleIndices flat counter-clockwise triangle index triples
     * @param newVertexWeights barycentric interpolation weights for each appended vertex
     * @param originalVertexCount vertex count before refinement
     * @param addedPoints number of vertices inserted
     * @param addedTriangles net triangle count increase
     */
    public record Result(
            List<Point2> uvs,
            List<Point2> positions,
            List<Integer> triangleIndices,
            List<BarycentricWeight> newVertexWeights,
            int originalVertexCount,
            int addedPoints,
            int addedTriangles) {

        /**
         * Creates a new {@code Result} instance.
         *
         * @param uvs the uvs
         * @param positions the positions
         * @param triangleIndices the triangle indices
         * @param newVertexWeights the new vertex weights
         * @param originalVertexCount the original vertex count
         * @param addedPoints the added points
         * @param addedTriangles the added triangles
         */
        public Result {
            uvs = List.copyOf(Objects.requireNonNull(uvs, "uvs"));
            positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
            triangleIndices = List.copyOf(Objects.requireNonNull(triangleIndices, "triangleIndices"));
            newVertexWeights = List.copyOf(Objects.requireNonNull(newVertexWeights, "newVertexWeights"));
        }
    }

    /**
     * Incrementally refines a 2D triangle mesh in UV space and interpolates paired positions.
     *
     * @param sourceUvs input vertex UV coordinates
     * @param sourcePositions input vertex positions paired with {@code sourceUvs}
     * @param sourceTriangleIndices flat triangle vertex index triples
     * @param targetTriangles optional triangle indices restricting refinement, or {@code null}/empty
     *     for the full mesh
     * @param options refinement thresholds and point budget
     * @return refined vertices, triangles, and barycentric weights for inserted vertices
     */
    public static Result refine(
            final List<Point2> sourceUvs,
            final List<Point2> sourcePositions,
            final List<Integer> sourceTriangleIndices,
            final Set<Integer> targetTriangles,
            final Options options) {
        Objects.requireNonNull(sourceUvs, "sourceUvs");
        Objects.requireNonNull(sourcePositions, "sourcePositions");
        Objects.requireNonNull(sourceTriangleIndices, "sourceTriangleIndices");
        Objects.requireNonNull(options, "options");
        if (sourceUvs.size() != sourcePositions.size()) {
            throw new IllegalArgumentException("sourceUvs and sourcePositions must have the same size");
        }
        if (sourceTriangleIndices.size() % TRIANGLE_VERTEX_COUNT != 0) {
            throw new IllegalArgumentException("sourceTriangleIndices size must be a multiple of 3");
        }

        final List<Point2> uvs = new ArrayList<>(sourceUvs);
        final List<Point2> positions = new ArrayList<>(sourcePositions);
        final int numSrcTriangles = sourceTriangleIndices.size() / TRIANGLE_VERTEX_COUNT;
        final int origVertexCount = uvs.size();

        if (numSrcTriangles == 0 || origVertexCount < TRIANGLE_VERTEX_COUNT) {
            return new Result(uvs, positions, sourceTriangleIndices, List.of(), origVertexCount, 0, 0);
        }

        final List<Triangle> triangles = new ArrayList<>(numSrcTriangles);
        final Map<Long, List<Integer>> edgeToTris = new HashMap<>();
        for (int t = 0; t < numSrcTriangles; t++) {
            final int a = sourceTriangleIndices.get(t * TRIANGLE_VERTEX_COUNT);
            final int b = sourceTriangleIndices.get(t * TRIANGLE_VERTEX_COUNT + 1);
            final int c = sourceTriangleIndices.get(t * TRIANGLE_VERTEX_COUNT + 2);
            final Triangle tri = new Triangle(t, a, b, c, uvs);
            triangles.add(tri);
            linkTriangleEdges(edgeToTris, tri);
        }

        final Set<Long> lockedEdges = new HashSet<>();
        for (final Map.Entry<Long, List<Integer>> entry : edgeToTris.entrySet()) {
            if (entry.getValue().size() == 1) {
                lockedEdges.add(entry.getKey());
            }
        }

        double totalArea = 0.0;
        int targetCount = 0;
        for (int t = 0; t < numSrcTriangles; t++) {
            if (targetTriangles == null || targetTriangles.isEmpty() || targetTriangles.contains(t)) {
                totalArea += triangles.get(t).area;
                targetCount++;
            }
        }
        final double avgArea = targetCount > 0 ? totalArea / targetCount : 0.0;
        final double areaThreshold = avgArea * options.areaFraction();

        final List<Candidate> candidates = new ArrayList<>();
        for (int t = 0; t < numSrcTriangles; t++) {
            if (targetTriangles != null && !targetTriangles.isEmpty() && !targetTriangles.contains(t)) {
                continue;
            }
            final Triangle tri = triangles.get(t);
            if (tri.area <= MIN_AREA) {
                continue;
            }
            if (tri.area >= areaThreshold || tri.aspectRatio >= options.maxAspectRatio()) {
                candidates.add(new Candidate(t, tri.area));
            }
        }
        candidates.sort((c1, c2) -> Double.compare(c2.area, c1.area));

        final List<BarycentricWeight> weights = new ArrayList<>();
        final double minSpacingSq = options.minSpacing() * options.minSpacing();
        int added = 0;

        for (final Candidate cand : candidates) {
            if (added >= options.maxAddedPoints()) {
                break;
            }
            final Triangle tri = triangles.get(cand.triangleIndex);
            if (!tri.active) {
                continue;
            }

            final Point2 pa = uvs.get(tri.a);
            final Point2 pb = uvs.get(tri.b);
            final Point2 pc = uvs.get(tri.c);

            double[] uvP = circumcenter(pa, pb, pc);
            double[] bary = uvP != null ? barycentric(pa, pb, pc, uvP[0], uvP[1]) : null;
            if (bary == null
                    || bary[0] < MIN_BARYCENTRIC_MARGIN
                    || bary[1] < MIN_BARYCENTRIC_MARGIN
                    || bary[2] < MIN_BARYCENTRIC_MARGIN) {
                uvP = new double[] {
                    (pa.x() + pb.x() + pc.x()) / CENTROID_DIVISOR, (pa.y() + pb.y() + pc.y()) / CENTROID_DIVISOR
                };
                bary = new double[] {1.0 / CENTROID_DIVISOR, 1.0 / CENTROID_DIVISOR, 1.0 / CENTROID_DIVISOR};
            }

            final Point2 newUv = new Point2((float) uvP[0], (float) uvP[1]);
            if (isTooClose(uvs, newUv, minSpacingSq)) {
                continue;
            }

            final BarycentricWeight weight = new BarycentricWeight(tri.a, tri.b, tri.c, bary[0], bary[1], bary[2]);
            final Point2 newPos = weight.interpolate(positions);

            final int newIdx = uvs.size();
            uvs.add(newUv);
            positions.add(newPos);
            weights.add(weight);
            added++;

            tri.active = false;
            unlinkTriangleEdges(edgeToTris, tri);

            final Triangle tri1 = new Triangle(triangles.size(), tri.a, tri.b, newIdx, uvs);
            triangles.add(tri1);
            linkTriangleEdges(edgeToTris, tri1);

            final Triangle tri2 = new Triangle(triangles.size(), tri.b, tri.c, newIdx, uvs);
            triangles.add(tri2);
            linkTriangleEdges(edgeToTris, tri2);

            final Triangle tri3 = new Triangle(triangles.size(), tri.c, tri.a, newIdx, uvs);
            triangles.add(tri3);
            linkTriangleEdges(edgeToTris, tri3);

            lawsonFlip(triangles, edgeToTris, lockedEdges, uvs, tri.a, tri.b, newIdx);
            lawsonFlip(triangles, edgeToTris, lockedEdges, uvs, tri.b, tri.c, newIdx);
            lawsonFlip(triangles, edgeToTris, lockedEdges, uvs, tri.c, tri.a, newIdx);
        }

        final List<Integer> outIndices = new ArrayList<>();
        for (final Triangle tri : triangles) {
            if (tri.active) {
                outIndices.add(tri.a);
                outIndices.add(tri.b);
                outIndices.add(tri.c);
            }
        }
        final int addedTriangles = (outIndices.size() - sourceTriangleIndices.size()) / TRIANGLE_VERTEX_COUNT;
        return new Result(uvs, positions, outIndices, weights, origVertexCount, added, addedTriangles);
    }

    private static boolean isTooClose(final List<Point2> existing, final Point2 candidate, final double minSpacingSq) {
        for (final Point2 p : existing) {
            final double dx = p.x() - candidate.x();
            final double dy = p.y() - candidate.y();
            if (dx * dx + dy * dy < minSpacingSq) {
                return true;
            }
        }
        return false;
    }

    private static void lawsonFlip(
            final List<Triangle> triangles,
            final Map<Long, List<Integer>> edgeToTris,
            final Set<Long> lockedEdges,
            final List<Point2> uvs,
            final int a,
            final int b,
            final int p) {
        final Deque<FlipEdge> stack = new ArrayDeque<>();
        stack.push(new FlipEdge(a, b, p));

        int depth = 0;
        while (!stack.isEmpty() && depth++ < MAX_FLIP_DEPTH) {
            final FlipEdge fe = stack.pop();
            final long key = DelaunayKernel.edgeKey(fe.a, fe.b);
            if (lockedEdges.contains(key)) {
                continue;
            }
            final List<Integer> inc = edgeToTris.get(key);
            if (inc == null || inc.size() != SHARED_EDGE_TRIANGLE_COUNT) {
                continue;
            }
            final Triangle t1 = triangles.get(inc.get(0));
            final Triangle t2 = triangles.get(inc.get(1));
            if (!t1.active || !t2.active) {
                continue;
            }
            final int d = t1.oppositeVertex(fe.a, fe.b) == fe.p
                    ? t2.oppositeVertex(fe.a, fe.b)
                    : t1.oppositeVertex(fe.a, fe.b);
            if (d < 0 || d == fe.p) {
                continue;
            }
            final Point2 pa = uvs.get(fe.a);
            final Point2 pb = uvs.get(fe.b);
            final Point2 pp = uvs.get(fe.p);
            final Point2 pd = uvs.get(d);
            if (!isStrictlyConvex(pa, pp, pb, pd) || !inCircumcircle(pa, pb, pp, pd)) {
                continue;
            }

            t1.active = false;
            t2.active = false;
            unlinkTriangleEdges(edgeToTris, t1);
            unlinkTriangleEdges(edgeToTris, t2);

            final Triangle newT1 = new Triangle(triangles.size(), fe.a, d, fe.p, uvs);
            triangles.add(newT1);
            linkTriangleEdges(edgeToTris, newT1);

            final Triangle newT2 = new Triangle(triangles.size(), fe.b, fe.p, d, uvs);
            triangles.add(newT2);
            linkTriangleEdges(edgeToTris, newT2);

            stack.push(new FlipEdge(fe.a, d, fe.p));
            stack.push(new FlipEdge(d, fe.b, fe.p));
        }
    }

    private record FlipEdge(int a, int b, int p) {}

    private record Candidate(int triangleIndex, double area) {}

    private static boolean isStrictlyConvex(final Point2 a, final Point2 b, final Point2 c, final Point2 d) {
        final double cp1 = cross(a, b, c);
        final double cp2 = cross(b, c, d);
        final double cp3 = cross(c, d, a);
        final double cp4 = cross(d, a, b);
        return (cp1 > EPS && cp2 > EPS && cp3 > EPS && cp4 > EPS)
                || (cp1 < -EPS && cp2 < -EPS && cp3 < -EPS && cp4 < -EPS);
    }

    private static double cross(final Point2 o, final Point2 a, final Point2 b) {
        return (double) (a.x() - o.x()) * (b.y() - o.y()) - (double) (a.y() - o.y()) * (b.x() - o.x());
    }

    private static boolean inCircumcircle(final Point2 a, final Point2 b, final Point2 c, final Point2 d) {
        Point2 v1 = a;
        Point2 v2 = b;
        Point2 v3 = c;
        if (cross(v1, v2, v3) < 0.0) {
            v2 = c;
            v3 = b;
        }
        final double adx = v1.x() - d.x();
        final double ady = v1.y() - d.y();
        final double bdx = v2.x() - d.x();
        final double bdy = v2.y() - d.y();
        final double cdx = v3.x() - d.x();
        final double cdy = v3.y() - d.y();

        final double det = (adx * adx + ady * ady) * (bdx * cdy - cdx * bdy)
                - (bdx * bdx + bdy * bdy) * (adx * cdy - cdx * ady)
                + (cdx * cdx + cdy * cdy) * (adx * bdy - bdx * ady);
        return det > EPS;
    }

    private static double[] circumcenter(final Point2 a, final Point2 b, final Point2 c) {
        final double d = CIRCUMCENTER_DENOM_SCALE
                * (a.x() * (b.y() - c.y()) + b.x() * (c.y() - a.y()) + c.x() * (a.y() - b.y()));
        if (Math.abs(d) < EPS) {
            return null;
        }
        final double aSq = (double) a.x() * a.x() + (double) a.y() * a.y();
        final double bSq = (double) b.x() * b.x() + (double) b.y() * b.y();
        final double cSq = (double) c.x() * c.x() + (double) c.y() * c.y();
        final double ux = (aSq * (b.y() - c.y()) + bSq * (c.y() - a.y()) + cSq * (a.y() - b.y())) / d;
        final double uy = (aSq * (c.x() - b.x()) + bSq * (a.x() - c.x()) + cSq * (b.x() - a.x())) / d;
        return new double[] {ux, uy};
    }

    private static double[] barycentric(
            final Point2 a, final Point2 b, final Point2 c, final double px, final double py) {
        final double det = (double) (b.y() - c.y()) * (a.x() - c.x()) + (double) (c.x() - b.x()) * (a.y() - c.y());
        if (Math.abs(det) < EPS) {
            return new double[] {1.0 / CENTROID_DIVISOR, 1.0 / CENTROID_DIVISOR, 1.0 / CENTROID_DIVISOR};
        }
        final double l1 = ((double) (b.y() - c.y()) * (px - c.x()) + (double) (c.x() - b.x()) * (py - c.y())) / det;
        final double l2 = ((double) (c.y() - a.y()) * (px - c.x()) + (double) (a.x() - c.x()) * (py - c.y())) / det;
        return new double[] {l1, l2, 1.0 - l1 - l2};
    }

    private static void linkEdge(
            final Map<Long, List<Integer>> edgeToTris, final int a, final int b, final int triIdx) {
        edgeToTris
                .computeIfAbsent(DelaunayKernel.edgeKey(a, b), k -> new ArrayList<>(SHARED_EDGE_TRIANGLE_COUNT))
                .add(triIdx);
    }

    private static void unlinkEdge(
            final Map<Long, List<Integer>> edgeToTris, final int a, final int b, final int triIdx) {
        final long key = DelaunayKernel.edgeKey(a, b);
        final List<Integer> list = edgeToTris.get(key);
        if (list != null) {
            list.remove(Integer.valueOf(triIdx));
            if (list.isEmpty()) {
                edgeToTris.remove(key);
            }
        }
    }

    private static void linkTriangleEdges(final Map<Long, List<Integer>> edgeToTris, final Triangle tri) {
        linkEdge(edgeToTris, tri.a, tri.b, tri.id);
        linkEdge(edgeToTris, tri.b, tri.c, tri.id);
        linkEdge(edgeToTris, tri.c, tri.a, tri.id);
    }

    private static void unlinkTriangleEdges(final Map<Long, List<Integer>> edgeToTris, final Triangle tri) {
        unlinkEdge(edgeToTris, tri.a, tri.b, tri.id);
        unlinkEdge(edgeToTris, tri.b, tri.c, tri.id);
        unlinkEdge(edgeToTris, tri.c, tri.a, tri.id);
    }

    private static final class Triangle {
        final int id;
        final int a;
        final int b;
        final int c;
        final double area;
        final double aspectRatio;
        boolean active = true;

        Triangle(final int id, final int a, final int b, final int c, final List<Point2> uvs) {
            this.id = id;
            final Point2 pa = uvs.get(a);
            final Point2 pb = uvs.get(b);
            final Point2 pc = uvs.get(c);
            final double cp = cross(pa, pb, pc);
            if (cp < 0.0) {
                this.a = a;
                this.b = c;
                this.c = b;
            } else {
                this.a = a;
                this.b = b;
                this.c = c;
            }
            this.area = Math.abs(cp) * AREA_HALVING_FACTOR;
            final double ab = Math.hypot(pb.x() - pa.x(), pb.y() - pa.y());
            final double bc = Math.hypot(pc.x() - pb.x(), pc.y() - pb.y());
            final double ca = Math.hypot(pa.x() - pc.x(), pa.y() - pc.y());
            final double longest = Math.max(ab, Math.max(bc, ca));
            final double shortest = Math.min(ab, Math.min(bc, ca));
            this.aspectRatio = shortest > EPS ? longest / shortest : Double.MAX_VALUE;
        }

        int oppositeVertex(final int u, final int v) {
            if (a != u && a != v) {
                return a;
            }
            if (b != u && b != v) {
                return b;
            }
            if (c != u && c != v) {
                return c;
            }
            return -1;
        }
    }
}
