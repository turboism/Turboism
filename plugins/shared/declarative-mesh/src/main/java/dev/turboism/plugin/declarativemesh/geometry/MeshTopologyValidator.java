package dev.turboism.plugin.declarativemesh.geometry;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Verifies manifold topology, winding consistency, non-overlap, UV bounds, and alpha-mask
 * coverage before any ArtMesh write is permitted.
 */
public final class MeshTopologyValidator {

    private static final int TRIANGLE_STRIDE = 3;
    private static final double MIN_RELATIVE_AREA = 1.0e-11;
    private static final double MIN_ABSOLUTE_AREA = 1.0e-9;
    private static final double UV_MIN = -1.0e-4;
    private static final double UV_MAX = 1.0 + 1.0e-4;
    private static final double STRICT_EPS = 1.0e-7;
    private static final double BARYCENTRIC_EPS = 1.0e-6;
    private static final double HALF_PIXEL = 0.5;
    private static final long EDGE_MASK = 0xFFFF_FFFFL;
    private static final int EDGE_SHIFT = 32;
    private static final int FULL_ANGLE_DEG = 180;
    private static final double FULL_RAD = Math.PI;
    private static final double COS_CLAMP = 1.0;

    private MeshTopologyValidator() {}

    /**
     * Immutable topology quality and manifold validation report.
     *
     * @param passed {@code true} when all manifold and geometry checks passed with zero violations
     * @param vertexCount total number of vertices in the validated mesh
     * @param triangleCount total number of triangles in the validated mesh
     * @param outerBoundaryEdgeCount count of edges shared by exactly one triangle
     * @param orphanVertexCount count of vertices not referenced by any triangle
     * @param degenerateTriangleCount count of zero-area or collapsed triangles
     * @param flippedTriangleCount count of triangles with clockwise (negative) signed area
     * @param consistentCcwWinding {@code true} when all triangles have consistent CCW orientation
     * @param nonManifoldEdgeCount count of edges shared by more than two triangles or with conflicting winding
     * @param duplicateTriangleCount count of triangles sharing an identical vertex triple
     * @param selfIntersectingTrianglePairs count of triangle pairs whose interiors overlap
     * @param uvBoundsValid {@code true} when every vertex UV lies within legal {@code [0, 1]} bounds
     * @param minInteriorAngleDeg smallest interior triangle angle in degrees across valid triangles
     * @param maxInteriorAngleDeg largest interior triangle angle in degrees across valid triangles
     * @param meanMinAngleDeg mean of each valid triangle's minimum interior angle in degrees
     * @param opaqueCoverageRatio fraction of opaque alpha-mask pixels enclosed by the mesh
     * @param violations immutable list of machine-readable violation messages
     */
    public record QualityReport(
            boolean passed,
            int vertexCount,
            int triangleCount,
            int outerBoundaryEdgeCount,
            int orphanVertexCount,
            int degenerateTriangleCount,
            int flippedTriangleCount,
            boolean consistentCcwWinding,
            int nonManifoldEdgeCount,
            int duplicateTriangleCount,
            int selfIntersectingTrianglePairs,
            boolean uvBoundsValid,
            double minInteriorAngleDeg,
            double maxInteriorAngleDeg,
            double meanMinAngleDeg,
            double opaqueCoverageRatio,
            List<String> violations) {

        /**
         * Serializes this quality report into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this quality report
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("passed", passed);
            map.put("vertexCount", vertexCount);
            map.put("triangleCount", triangleCount);
            map.put("outerBoundaryEdgeCount", outerBoundaryEdgeCount);
            map.put("orphanVertexCount", orphanVertexCount);
            map.put("degenerateTriangleCount", degenerateTriangleCount);
            map.put("flippedTriangleCount", flippedTriangleCount);
            map.put("consistentCcwWinding", consistentCcwWinding);
            map.put("nonManifoldEdgeCount", nonManifoldEdgeCount);
            map.put("duplicateTriangleCount", duplicateTriangleCount);
            map.put("selfIntersectingTrianglePairs", selfIntersectingTrianglePairs);
            map.put("uvBoundsValid", uvBoundsValid);
            map.put("minInteriorAngleDeg", minInteriorAngleDeg);
            map.put("maxInteriorAngleDeg", maxInteriorAngleDeg);
            map.put("meanMinAngleDeg", meanMinAngleDeg);
            map.put("opaqueCoverageRatio", opaqueCoverageRatio);
            map.put("violations", violations);
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Runs the complete manifold self-check and alpha-coverage measurement on a solved ArtMesh.
     *
     * @param geometry Level 4 Cubism ArtMesh geometry
     * @param cropLocalVertices corresponding crop-local pixel vertices for coverage measurement
     * @param rawAlphaMask original non-zero alpha mask in crop-local pixels
     * @param cropWidth crop width in pixels
     * @param cropHeight crop height in pixels
     * @return immutable validation report with explicit violations if any gate fails
     */
    public static QualityReport validate(
            final ArtMeshGeometry geometry,
            final List<Point2> cropLocalVertices,
            final boolean[] rawAlphaMask,
            final int cropWidth,
            final int cropHeight) {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(cropLocalVertices, "cropLocalVertices");
        Objects.requireNonNull(rawAlphaMask, "rawAlphaMask");

        final List<Point2> positions = geometry.positions();
        final List<Point2> uvs = geometry.uvs();
        final List<Integer> indices = geometry.triangleIndices();
        final int vertexCount = positions.size();
        final int triangleCount = indices.size() / TRIANGLE_STRIDE;

        final List<String> violations = new ArrayList<>();
        if (vertexCount < TRIANGLE_STRIDE || triangleCount < 1) {
            violations.add("EMPTY_GEOMETRY: mesh must contain at least 3 vertices and 1 triangle");
        }

        boolean uvBoundsValid = true;
        for (int i = 0; i < uvs.size(); i++) {
            final Point2 uv = uvs.get(i);
            if (!Float.isFinite(uv.x())
                    || !Float.isFinite(uv.y())
                    || uv.x() < UV_MIN
                    || uv.x() > UV_MAX
                    || uv.y() < UV_MIN
                    || uv.y() > UV_MAX) {
                uvBoundsValid = false;
                break;
            }
        }
        if (!uvBoundsValid) {
            violations.add("UV_OUT_OF_BOUNDS: one or more vertex UVs lie outside legal [0, 1] texture bounds");
        }

        final boolean[] used = new boolean[vertexCount];
        final Map<Long, EdgeStats> edges = new HashMap<>();
        final Set<TriKey> seenTriangles = new HashSet<>();

        final double areaThreshold = Math.max(MIN_ABSOLUTE_AREA, diagonalSquared(positions) * MIN_RELATIVE_AREA);
        int degenerateCount = 0;
        int flippedCount = 0;
        int duplicateCount = 0;
        double minAngleDeg = Double.POSITIVE_INFINITY;
        double maxAngleDeg = 0.0;
        double sumMinAnglesDeg = 0.0;
        int validAngleCount = 0;

        for (int t = 0; t < triangleCount; t++) {
            final int a = indices.get(t * TRIANGLE_STRIDE);
            final int b = indices.get(t * TRIANGLE_STRIDE + 1);
            final int c = indices.get(t * TRIANGLE_STRIDE + 2);
            used[a] = true;
            used[b] = true;
            used[c] = true;

            if (a == b || b == c || c == a) {
                degenerateCount++;
                continue;
            }
            final int[] sorted = new int[] {a, b, c};
            Arrays.sort(sorted);
            if (!seenTriangles.add(new TriKey(sorted[0], sorted[1], sorted[2]))) {
                duplicateCount++;
            }

            final Point2 pa = positions.get(a);
            final Point2 pb = positions.get(b);
            final Point2 pc = positions.get(c);
            final double signedDoubleArea = ContourTracer.cross(pa, pb, pc);
            if (!Double.isFinite(signedDoubleArea) || Math.abs(signedDoubleArea) <= areaThreshold) {
                degenerateCount++;
            } else if (signedDoubleArea < 0.0) {
                flippedCount++;
            }

            recordEdge(edges, a, b);
            recordEdge(edges, b, c);
            recordEdge(edges, c, a);

            // Compute triangle interior angles in crop-local pixel space (aspect-neutral) for quality reporting.
            final Point2 qa = cropLocalVertices.get(a);
            final Point2 qb = cropLocalVertices.get(b);
            final Point2 qc = cropLocalVertices.get(c);
            final double[] angles = triangleAnglesDeg(qa, qb, qc);
            if (angles != null) {
                final double triMin = Math.min(angles[0], Math.min(angles[1], angles[2]));
                final double triMax = Math.max(angles[0], Math.max(angles[1], angles[2]));
                minAngleDeg = Math.min(minAngleDeg, triMin);
                maxAngleDeg = Math.max(maxAngleDeg, triMax);
                sumMinAnglesDeg += triMin;
                validAngleCount++;
            }
        }

        int orphanCount = 0;
        for (int i = 0; i < vertexCount; i++) {
            if (!used[i]) {
                orphanCount++;
            }
        }

        int nonManifoldEdges = 0;
        int boundaryEdges = 0;
        boolean consistentWinding = flippedCount == 0;
        for (final EdgeStats edge : edges.values()) {
            if (edge.count == 1) {
                boundaryEdges++;
            } else if (edge.count == 2) {
                if (edge.balance != 0) {
                    nonManifoldEdges++;
                    consistentWinding = false;
                }
            } else {
                nonManifoldEdges++;
            }
        }

        final int overlapPairs = countInteriorOverlaps(cropLocalVertices, indices);
        final double coverage = measureOpaqueCoverage(cropLocalVertices, indices, rawAlphaMask, cropWidth, cropHeight);

        if (orphanCount > 0) {
            violations.add("ORPHAN_VERTICES: " + orphanCount + " unreferenced vertices found");
        }
        if (degenerateCount > 0) {
            violations.add("DEGENERATE_TRIANGLES: " + degenerateCount + " zero-area or collapsed triangles found");
        }
        if (flippedCount > 0 || !consistentWinding) {
            violations.add("INCONSISTENT_WINDING: " + flippedCount + " flipped triangles or inconsistent half-edges");
        }
        if (nonManifoldEdges > 0) {
            violations.add("NON_MANIFOLD_EDGES: " + nonManifoldEdges + " non-manifold edges detected");
        }
        if (duplicateCount > 0) {
            violations.add("DUPLICATE_TRIANGLES: " + duplicateCount + " duplicate triangles detected");
        }
        if (overlapPairs > 0) {
            violations.add("SELF_INTERSECTING_TRIANGLES: " + overlapPairs + " overlapping triangle pairs detected");
        }

        final double reportedMinAngle = validAngleCount > 0 ? minAngleDeg : 0.0;
        final double reportedMaxAngle = validAngleCount > 0 ? maxAngleDeg : 0.0;
        final double reportedMeanMin = validAngleCount > 0 ? sumMinAnglesDeg / validAngleCount : 0.0;
        final boolean passed = violations.isEmpty();

        return new QualityReport(
                passed,
                vertexCount,
                triangleCount,
                boundaryEdges,
                orphanCount,
                degenerateCount,
                flippedCount,
                consistentWinding,
                nonManifoldEdges,
                duplicateCount,
                overlapPairs,
                uvBoundsValid,
                reportedMinAngle,
                reportedMaxAngle,
                reportedMeanMin,
                coverage,
                List.copyOf(violations));
    }

    /**
     * Rasterizes pixel-space triangles to measure the fraction of {@code rawAlphaMask} pixels enclosed.
     *
     * @param cropLocalVertices mesh vertices in crop-local pixel coordinates
     * @param indices flat triangle vertex index triples
     * @param rawAlphaMask boolean mask of opaque pixels in row-major order
     * @param width crop raster width in pixels
     * @param height crop raster height in pixels
     * @return fraction of opaque pixels covered by the rasterized triangles in {@code [0, 1]}
     */
    public static double measureOpaqueCoverage(
            final List<Point2> cropLocalVertices,
            final List<Integer> indices,
            final boolean[] rawAlphaMask,
            final int width,
            final int height) {
        final boolean[] covered = rasterizeTriangles(cropLocalVertices, indices, width, height);
        int opaqueTotal = 0;
        int opaqueCovered = 0;
        for (int i = 0; i < width * height; i++) {
            if (rawAlphaMask[i]) {
                opaqueTotal++;
                if (covered[i]) {
                    opaqueCovered++;
                }
            }
        }
        return opaqueTotal > 0 ? (double) opaqueCovered / opaqueTotal : 1.0;
    }

    /**
     * Rasterizes pixel-space triangles onto a boolean occupancy raster of size {@code width * height}.
     *
     * @param vertices mesh vertices in crop-local pixel coordinates
     * @param indices flat triangle vertex index triples
     * @param width target raster width in pixels
     * @param height target raster height in pixels
     * @return row-major boolean occupancy mask where {@code true} marks pixels covered by a triangle
     */
    public static boolean[] rasterizeTriangles(
            final List<Point2> vertices, final List<Integer> indices, final int width, final int height) {
        final boolean[] covered = new boolean[width * height];
        for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
            final Point2 a = vertices.get(indices.get(i));
            final Point2 b = vertices.get(indices.get(i + 1));
            final Point2 c = vertices.get(indices.get(i + 2));
            final double area = ContourTracer.cross(a, b, c);
            if (Math.abs(area) < MIN_ABSOLUTE_AREA) {
                continue;
            }
            final int x0 = Math.max(0, (int) Math.floor(Math.min(a.x(), Math.min(b.x(), c.x()))));
            final int x1 = Math.min(width - 1, (int) Math.ceil(Math.max(a.x(), Math.max(b.x(), c.x()))));
            final int y0 = Math.max(0, (int) Math.floor(Math.min(a.y(), Math.min(b.y(), c.y()))));
            final int y1 = Math.min(height - 1, (int) Math.ceil(Math.max(a.y(), Math.max(b.y(), c.y()))));
            for (int y = y0; y <= y1; y++) {
                final double py = y + HALF_PIXEL;
                final int row = y * width;
                for (int x = x0; x <= x1; x++) {
                    final double px = x + HALF_PIXEL;
                    final double e0 = edgeCross(a, b, px, py);
                    final double e1 = edgeCross(b, c, px, py);
                    final double e2 = edgeCross(c, a, px, py);
                    if (area > 0.0) {
                        if (e0 >= -BARYCENTRIC_EPS && e1 >= -BARYCENTRIC_EPS && e2 >= -BARYCENTRIC_EPS) {
                            covered[row + x] = true;
                        }
                    } else if (e0 <= BARYCENTRIC_EPS && e1 <= BARYCENTRIC_EPS && e2 <= BARYCENTRIC_EPS) {
                        covered[row + x] = true;
                    }
                }
            }
        }
        return covered;
    }

    private static int countInteriorOverlaps(final List<Point2> pts, final List<Integer> indices) {
        final int triCount = indices.size() / TRIANGLE_STRIDE;
        if (triCount < 2) {
            return 0;
        }
        final double[] minX = new double[triCount];
        final double[] maxX = new double[triCount];
        final double[] minY = new double[triCount];
        final double[] maxY = new double[triCount];
        final Integer[] order = new Integer[triCount];
        for (int t = 0; t < triCount; t++) {
            order[t] = t;
            final Point2 a = pts.get(indices.get(t * TRIANGLE_STRIDE));
            final Point2 b = pts.get(indices.get(t * TRIANGLE_STRIDE + 1));
            final Point2 c = pts.get(indices.get(t * TRIANGLE_STRIDE + 2));
            minX[t] = Math.min(a.x(), Math.min(b.x(), c.x()));
            maxX[t] = Math.max(a.x(), Math.max(b.x(), c.x()));
            minY[t] = Math.min(a.y(), Math.min(b.y(), c.y()));
            maxY[t] = Math.max(a.y(), Math.max(b.y(), c.y()));
        }
        Arrays.sort(order, (i, j) -> Double.compare(minX[i], minX[j]));
        int overlaps = 0;
        for (int ii = 0; ii < triCount; ii++) {
            final int t1 = order[ii];
            final int a1 = indices.get(t1 * TRIANGLE_STRIDE);
            final int b1 = indices.get(t1 * TRIANGLE_STRIDE + 1);
            final int c1 = indices.get(t1 * TRIANGLE_STRIDE + 2);
            for (int jj = ii + 1; jj < triCount; jj++) {
                final int t2 = order[jj];
                if (minX[t2] >= maxX[t1] - STRICT_EPS) {
                    break;
                }
                if (maxY[t2] <= minY[t1] + STRICT_EPS || minY[t2] >= maxY[t1] - STRICT_EPS) {
                    continue;
                }
                final int a2 = indices.get(t2 * TRIANGLE_STRIDE);
                final int b2 = indices.get(t2 * TRIANGLE_STRIDE + 1);
                final int c2 = indices.get(t2 * TRIANGLE_STRIDE + 2);
                if (trianglesInteriorOverlap(
                        pts.get(a1), pts.get(b1), pts.get(c1), pts.get(a2), pts.get(b2), pts.get(c2))) {
                    overlaps++;
                }
            }
        }
        return overlaps;
    }

    private static boolean trianglesInteriorOverlap(
            final Point2 a1, final Point2 b1, final Point2 c1, final Point2 a2, final Point2 b2, final Point2 c2) {
        final Point2[] tri1 = new Point2[] {a1, b1, c1};
        final Point2[] tri2 = new Point2[] {a2, b2, c2};
        for (int i = 0; i < TRIANGLE_STRIDE; i++) {
            final Point2 p1 = tri1[i];
            final Point2 q1 = tri1[(i + 1) % TRIANGLE_STRIDE];
            for (int j = 0; j < TRIANGLE_STRIDE; j++) {
                final Point2 p2 = tri2[j];
                final Point2 q2 = tri2[(j + 1) % TRIANGLE_STRIDE];
                if (ContourTracer.segmentsProperlyIntersect(p1, q1, p2, q2)) {
                    return true;
                }
            }
        }
        // Check strictly interior vertices or triangle centroids to catch containment or shared-edge folding.
        for (final Point2 p : tri1) {
            if (strictlyInsideTriangle(p.x(), p.y(), a2, b2, c2)) {
                return true;
            }
        }
        for (final Point2 p : tri2) {
            if (strictlyInsideTriangle(p.x(), p.y(), a1, b1, c1)) {
                return true;
            }
        }
        final double gx1 = (a1.x() + b1.x() + c1.x()) / 3.0;
        final double gy1 = (a1.y() + b1.y() + c1.y()) / 3.0;
        if (strictlyInsideTriangle(gx1, gy1, a2, b2, c2)) {
            return true;
        }
        final double gx2 = (a2.x() + b2.x() + c2.x()) / 3.0;
        final double gy2 = (a2.y() + b2.y() + c2.y()) / 3.0;
        return strictlyInsideTriangle(gx2, gy2, a1, b1, c1);
    }

    private static boolean strictlyInsideTriangle(
            final double px, final double py, final Point2 a, final Point2 b, final Point2 c) {
        final double area = ContourTracer.cross(a, b, c);
        if (Math.abs(area) <= MIN_ABSOLUTE_AREA) {
            return false;
        }
        final double e0 = edgeCross(a, b, px, py) / area;
        final double e1 = edgeCross(b, c, px, py) / area;
        final double e2 = edgeCross(c, a, px, py) / area;
        return e0 > STRICT_EPS && e1 > STRICT_EPS && e2 > STRICT_EPS;
    }

    private static double edgeCross(final Point2 a, final Point2 b, final double px, final double py) {
        return (double) (b.x() - a.x()) * (py - a.y()) - (double) (b.y() - a.y()) * (px - a.x());
    }

    private static double[] triangleAnglesDeg(final Point2 a, final Point2 b, final Point2 c) {
        final double ab = ContourTracer.distance(a, b);
        final double bc = ContourTracer.distance(b, c);
        final double ca = ContourTracer.distance(c, a);
        if (ab <= STRICT_EPS || bc <= STRICT_EPS || ca <= STRICT_EPS) {
            return null;
        }
        final double angleA = lawOfCosinesDeg(ab, ca, bc);
        final double angleB = lawOfCosinesDeg(ab, bc, ca);
        final double angleC = Math.max(0.0, FULL_ANGLE_DEG - angleA - angleB);
        return new double[] {angleA, angleB, angleC};
    }

    private static double lawOfCosinesDeg(final double side1, final double side2, final double opposite) {
        final double cos = (side1 * side1 + side2 * side2 - opposite * opposite) / (2.0 * side1 * side2);
        return Math.acos(Math.max(-COS_CLAMP, Math.min(COS_CLAMP, cos))) * FULL_ANGLE_DEG / FULL_RAD;
    }

    private static double diagonalSquared(final List<Point2> points) {
        if (points.isEmpty()) {
            return 0.0;
        }
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (final Point2 p : points) {
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minY = Math.min(minY, p.y());
            maxY = Math.max(maxY, p.y());
        }
        final double dx = maxX - minX;
        final double dy = maxY - minY;
        return dx * dx + dy * dy;
    }

    private static void recordEdge(final Map<Long, EdgeStats> edges, final int u, final int v) {
        final int lo = Math.min(u, v);
        final int hi = Math.max(u, v);
        final long key = ((long) lo << EDGE_SHIFT) | (hi & EDGE_MASK);
        final EdgeStats stats = edges.computeIfAbsent(key, ignored -> new EdgeStats());
        stats.count++;
        stats.balance += (u < v) ? 1 : -1;
    }

    private record TriKey(int a, int b, int c) {}

    private static final class EdgeStats {
        int count;
        int balance;
    }
}
