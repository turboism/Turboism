package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure vertex-edge topological bijection validator ensuring two Cubism objects share an exact 1:1
 * point-line correspondence before creating a Mirror Relation.
 */
public final class MirrorTopologyValidator {

    private static final int POINT_STRIDE = 2;
    private static final int TRIANGLE_STRIDE = 3;
    private static final int EDGE_SHIFT_BITS = 32;
    private static final long EDGE_LOW_MASK = 0xFFFFFFFFL;
    private static final float COINCIDENT_EPSILON_SQ = 1.0E-4f;
    private static final long MAX_PAIRWISE_CANDIDATES = 2048L * 64L;

    private MirrorTopologyValidator() {}

    /**
     * Validates strict 1:1 vertex, edge, and triangle face isomorphism between two ArtMeshes.
     *
     * @param leftPositions flattened {@code x,y} source positions of ArtMesh A
     * @param leftIndices triangle vertex index triples of ArtMesh A
     * @param rightPositions flattened {@code x,y} source positions of ArtMesh B
     * @param rightIndices triangle vertex index triples of ArtMesh B
     * @param axis mirror axis specification
     * @return topology verification result carrying diagnostics and proven bijection map
     */
    public static TopologyCheckResult validateArtMesh(
            final float[] leftPositions,
            final int[] leftIndices,
            final float[] rightPositions,
            final int[] rightIndices,
            final MirrorAxisSpec axis) {
        return validateArtMesh(leftPositions, leftIndices, rightPositions, rightIndices, axis, 0.0f, 0.0f);
    }

    /**
     * Validates strict 1:1 vertex, edge, and triangle face isomorphism between two ArtMeshes in canvas space.
     *
     * @param leftPositions flattened {@code x,y} canvas positions of ArtMesh A
     * @param leftIndices triangle vertex index triples of ArtMesh A
     * @param rightPositions flattened {@code x,y} canvas positions of ArtMesh B
     * @param rightIndices triangle vertex index triples of ArtMesh B
     * @param axis mirror axis specification
     * @param canvasCenterX horizontal canvas center in pixels
     * @param canvasCenterY vertical canvas center in pixels
     * @return topology verification result carrying diagnostics and proven bijection map
     */
    public static TopologyCheckResult validateArtMesh(
            final float[] leftPositions,
            final int[] leftIndices,
            final float[] rightPositions,
            final int[] rightIndices,
            final MirrorAxisSpec axis,
            final float canvasCenterX,
            final float canvasCenterY) {
        Objects.requireNonNull(axis, "axis");
        if (leftPositions == null
                || rightPositions == null
                || leftIndices == null
                || rightIndices == null
                || leftPositions.length < POINT_STRIDE
                || rightPositions.length < POINT_STRIDE
                || leftPositions.length % POINT_STRIDE != 0
                || rightPositions.length % POINT_STRIDE != 0
                || leftIndices.length % TRIANGLE_STRIDE != 0
                || rightIndices.length % TRIANGLE_STRIDE != 0) {
            return TopologyCheckResult.incompatible(
                    "Invalid mesh geometry data.",
                    "ArtMesh vertex or triangle buffers are missing or malformed.",
                    leftPositions == null ? 0 : leftPositions.length / POINT_STRIDE,
                    rightPositions == null ? 0 : rightPositions.length / POINT_STRIDE,
                    0,
                    0,
                    leftIndices == null ? 0 : leftIndices.length / TRIANGLE_STRIDE,
                    rightIndices == null ? 0 : rightIndices.length / TRIANGLE_STRIDE,
                    0,
                    0);
        }

        final int leftV = leftPositions.length / POINT_STRIDE;
        final int rightV = rightPositions.length / POINT_STRIDE;
        final int leftT = leftIndices.length / TRIANGLE_STRIDE;
        final int rightT = rightIndices.length / TRIANGLE_STRIDE;

        if (!allFinite(leftPositions) || !allFinite(rightPositions)) {
            return TopologyCheckResult.incompatible(
                    "Mesh contains non-finite coordinates.",
                    "Every vertex coordinate must be finite before creating a mirror relation.",
                    leftV,
                    rightV,
                    0,
                    0,
                    leftT,
                    rightT,
                    leftV,
                    0);
        }

        final MeshGraph graphA = buildGraph(leftV, leftIndices);
        final MeshGraph graphB = buildGraph(rightV, rightIndices);
        if (graphA == null || graphB == null) {
            return TopologyCheckResult.incompatible(
                    "Mesh triangle indices are out of bounds.",
                    "One or more triangle indices reference a non-existent vertex.",
                    leftV,
                    rightV,
                    graphA == null ? 0 : graphA.edges.size(),
                    graphB == null ? 0 : graphB.edges.size(),
                    leftT,
                    rightT,
                    0,
                    0);
        }

        final int leftE = graphA.edges.size();
        final int rightE = graphB.edges.size();
        if (leftV != rightV) {
            return TopologyCheckResult.incompatible(
                    "Vertex counts do not match (" + leftV + " vs " + rightV + ").",
                    "Point-line topology bijection requires identical vertex counts on both ArtMeshes.",
                    leftV,
                    rightV,
                    leftE,
                    rightE,
                    leftT,
                    rightT,
                    Math.abs(leftV - rightV),
                    Math.abs(leftE - rightE));
        }
        if (leftE != rightE || leftT != rightT) {
            return TopologyCheckResult.incompatible(
                    "Edge or triangle counts do not match (edges "
                            + leftE
                            + " vs "
                            + rightE
                            + ", triangles "
                            + leftT
                            + " vs "
                            + rightT
                            + ").",
                    "Point-line topology bijection requires identical edge and face counts on both ArtMeshes.",
                    leftV,
                    rightV,
                    leftE,
                    rightE,
                    leftT,
                    rightT,
                    0,
                    Math.abs(leftE - rightE));
        }

        final MeshMirrorGeometry.Line line =
                MirrorGeometryMath.resolveAxisLine(axis, canvasCenterX, canvasCenterY, leftPositions, rightPositions);
        final float[] referenceA =
                axis.mirrorPosition() ? MirrorGeometryMath.reflectPoints(line, leftPositions) : leftPositions;
        final float[] alignedReflectedA = alignCentroid(referenceA, rightPositions);

        // Overlapping copies retain vertex order even when reflection would exchange their diagonals.
        final int[] identity = identityMap(leftV);
        if (matchesGraphIsomorphism(graphA, graphB, identity)
                && (Arrays.equals(leftPositions, rightPositions)
                        || isSpatiallyConsistent(alignedReflectedA, rightPositions, identity))) {
            return compatibleResult(leftV, leftE, leftT, identity);
        }

        final int[] spatialBijection = solveSpatialBijection(alignedReflectedA, rightPositions, graphA, graphB);
        if (spatialBijection == null) {
            final int unmatched = countDegreeHistogramDelta(graphA.degrees, graphB.degrees);
            return TopologyCheckResult.incompatible(
                    "Could not establish 1:1 vertex correspondence.",
                    "Mirrored spatial layout prevented a bijective vertex pairing.",
                    leftV,
                    rightV,
                    leftE,
                    rightE,
                    leftT,
                    rightT,
                    Math.max(1, unmatched),
                    0);
        }

        final int unmatchedEdges = countUnmatchedEdges(graphA, graphB, spatialBijection);
        if (unmatchedEdges > 0) {
            // Attempt graph-guided local swap refinement for coincident/ambiguous vertices before failing.
            final int[] refined =
                    refineCoincidentSwaps(alignedReflectedA, rightPositions, graphA, graphB, spatialBijection);
            final int refinedUnmatched = countUnmatchedEdges(graphA, graphB, refined);
            if (refinedUnmatched == 0 && matchesTriangles(graphA, graphB, refined)) {
                return compatibleResult(leftV, leftE, leftT, refined);
            }
            return TopologyCheckResult.incompatible(
                    "Edge topology mismatch (" + refinedUnmatched + " of " + leftE + " edges do not correspond).",
                    "Vertices were paired across the mirror axis, but mesh triangulation edges are not 1:1 isomorphic.",
                    leftV,
                    rightV,
                    leftE,
                    rightE,
                    leftT,
                    rightT,
                    0,
                    refinedUnmatched);
        }

        if (!matchesTriangles(graphA, graphB, spatialBijection)) {
            return TopologyCheckResult.incompatible(
                    "Triangle face topology mismatch.",
                    "Mesh edges matched, but triangle face definitions do not map bijectively between both ArtMeshes.",
                    leftV,
                    rightV,
                    leftE,
                    rightE,
                    leftT,
                    rightT,
                    0,
                    0);
        }

        return compatibleResult(leftV, leftE, leftT, spatialBijection);
    }

    /**
     * Validates strict grid topology isomorphism between two Warp Deformers.
     *
     * @param leftRows division rows of Warp A
     * @param leftCols division columns of Warp A
     * @param leftQuad quad-transform flag of Warp A
     * @param leftPointCount control point count of Warp A
     * @param rightRows division rows of Warp B
     * @param rightCols division columns of Warp B
     * @param rightQuad quad-transform flag of Warp B
     * @param rightPointCount control point count of Warp B
     * @param axis mirror axis specification
     * @return topology verification result carrying proven symmetric grid map
     */
    public static TopologyCheckResult validateWarpDeformer(
            final int leftRows,
            final int leftCols,
            final boolean leftQuad,
            final int leftPointCount,
            final int rightRows,
            final int rightCols,
            final boolean rightQuad,
            final int rightPointCount,
            final MirrorAxisSpec axis) {
        return validateWarpDeformer(
                leftRows,
                leftCols,
                leftQuad,
                leftPointCount,
                null,
                rightRows,
                rightCols,
                rightQuad,
                rightPointCount,
                null,
                axis,
                0.0f,
                0.0f);
    }

    /**
     * Validates strict grid topology isomorphism between two Warp Deformers and resolves exact spatial lattice symmetry.
     *
     * @param leftRows division rows of Warp A
     * @param leftCols division columns of Warp A
     * @param leftQuad quad-transform flag of Warp A
     * @param leftPointCount control point count of Warp A
     * @param leftCanvasPositions optional flattened canvas positions of Warp A
     * @param rightRows division rows of Warp B
     * @param rightCols division columns of Warp B
     * @param rightQuad quad-transform flag of Warp B
     * @param rightPointCount control point count of Warp B
     * @param rightCanvasPositions optional flattened canvas positions of Warp B
     * @param axis mirror axis specification
     * @param canvasCenterX horizontal canvas center in pixels
     * @param canvasCenterY vertical canvas center in pixels
     * @return topology verification result carrying proven symmetric grid map
     */
    public static TopologyCheckResult validateWarpDeformer(
            final int leftRows,
            final int leftCols,
            final boolean leftQuad,
            final int leftPointCount,
            final float[] leftCanvasPositions,
            final int rightRows,
            final int rightCols,
            final boolean rightQuad,
            final int rightPointCount,
            final float[] rightCanvasPositions,
            final MirrorAxisSpec axis,
            final float canvasCenterX,
            final float canvasCenterY) {
        Objects.requireNonNull(axis, "axis");
        final int leftEdges = leftRows > 0 && leftCols > 0 ? (leftRows + 1) * leftCols + leftRows * (leftCols + 1) : 0;
        final int rightEdges =
                rightRows > 0 && rightCols > 0 ? (rightRows + 1) * rightCols + rightRows * (rightCols + 1) : 0;
        final int expectedLeft = leftRows > 0 && leftCols > 0 ? (leftRows + 1) * (leftCols + 1) : 0;
        final int expectedRight = rightRows > 0 && rightCols > 0 ? (rightRows + 1) * (rightCols + 1) : 0;

        if (leftRows < 1
                || leftCols < 1
                || rightRows < 1
                || rightCols < 1
                || leftPointCount != expectedLeft
                || rightPointCount != expectedRight) {
            return TopologyCheckResult.incompatible(
                    "Invalid Warp Deformer grid dimensions.",
                    "Warp Deformer control-point buffers do not match declared row/column divisions.",
                    leftPointCount,
                    rightPointCount,
                    leftEdges,
                    rightEdges,
                    0,
                    0,
                    Math.abs(leftPointCount - rightPointCount),
                    Math.abs(leftEdges - rightEdges));
        }

        if (leftRows != rightRows || leftCols != rightCols) {
            return TopologyCheckResult.incompatible(
                    "Warp grid divisions do not match ("
                            + leftCols
                            + "x"
                            + leftRows
                            + " vs "
                            + rightCols
                            + "x"
                            + rightRows
                            + ").",
                    "Both Warp Deformers must share identical column and row divisions.",
                    leftPointCount,
                    rightPointCount,
                    leftEdges,
                    rightEdges,
                    0,
                    0,
                    Math.abs(leftPointCount - rightPointCount),
                    Math.abs(leftEdges - rightEdges));
        }

        if (leftQuad != rightQuad) {
            return TopologyCheckResult.incompatible(
                    "Warp transform modes differ.",
                    "Both Warp Deformers must use the same quad/Bezier transform setting.",
                    leftPointCount,
                    rightPointCount,
                    leftEdges,
                    rightEdges,
                    0,
                    0,
                    0,
                    0);
        }

        final MeshMirrorGeometry.Line axisLine = MirrorGeometryMath.resolveAxisLine(
                axis, canvasCenterX, canvasCenterY, leftCanvasPositions, rightCanvasPositions);
        final int[] gridMap = MirrorGeometryMath.solveWarpGridMap(
                leftRows,
                leftCols,
                axisLine,
                leftCanvasPositions,
                rightCanvasPositions,
                axis.isPrimarilyVertical(),
                axis.mirrorPosition());
        return new TopologyCheckResult(
                true,
                "Warp grid 1:1 topology verified (" + leftCols + "x" + leftRows + ", " + leftPointCount + " points, "
                        + leftEdges + " edges).",
                "",
                leftPointCount,
                rightPointCount,
                leftEdges,
                rightEdges,
                0,
                0,
                0,
                0,
                toBoxedList(gridMap));
    }

    /**
     * Validates pairing compatibility between two Rotation Deformers.
     *
     * @param leftValid whether object A is a valid Rotation Deformer
     * @param rightValid whether object B is a valid Rotation Deformer
     * @return verification outcome
     */
    public static TopologyCheckResult validateRotationDeformer(final boolean leftValid, final boolean rightValid) {
        if (!leftValid || !rightValid) {
            return TopologyCheckResult.incompatible(
                    "Both objects must be valid Rotation Deformers.",
                    "One or both selected targets are missing or not Rotation Deformers.",
                    leftValid ? 1 : 0,
                    rightValid ? 1 : 0,
                    0,
                    0,
                    0,
                    0,
                    (!leftValid ? 1 : 0) + (!rightValid ? 1 : 0),
                    0);
        }
        return new TopologyCheckResult(
                true,
                "Rotation Deformer pair verified (1:1 pivot and angle mapping).",
                "",
                1,
                1,
                0,
                0,
                0,
                0,
                0,
                0,
                List.of());
    }

    private static TopologyCheckResult compatibleResult(
            final int vertices, final int edges, final int triangles, final int[] map) {
        return new TopologyCheckResult(
                true,
                "Point-line topology 1:1 verified (" + vertices + " vertices, " + edges + " edges, " + triangles
                        + " triangles).",
                "",
                vertices,
                vertices,
                edges,
                edges,
                triangles,
                triangles,
                0,
                0,
                toBoxedList(map));
    }

    private static float[] alignCentroid(final float[] reflectedA, final float[] rightPositions) {
        final int n = reflectedA.length / POINT_STRIDE;
        double sumAx = 0.0;
        double sumAy = 0.0;
        double sumBx = 0.0;
        double sumBy = 0.0;
        for (int i = 0; i < reflectedA.length; i += POINT_STRIDE) {
            sumAx += reflectedA[i];
            sumAy += reflectedA[i + 1];
            sumBx += rightPositions[i];
            sumBy += rightPositions[i + 1];
        }
        final float shiftX = (float) ((sumBx - sumAx) / n);
        final float shiftY = (float) ((sumBy - sumAy) / n);
        final float[] aligned = new float[reflectedA.length];
        for (int i = 0; i < reflectedA.length; i += POINT_STRIDE) {
            aligned[i] = reflectedA[i] + shiftX;
            aligned[i + 1] = reflectedA[i + 1] + shiftY;
        }
        return aligned;
    }

    private static int[] solveSpatialBijection(
            final float[] alignedReflectedA,
            final float[] rightPositions,
            final MeshGraph graphA,
            final MeshGraph graphB) {
        final int n = graphA.vertexCount;
        final int[] map = new int[n];
        Arrays.fill(map, -1);
        final boolean[] usedB = new boolean[n];

        if ((long) n * n <= MAX_PAIRWISE_CANDIDATES) {
            final List<PairCandidate> pairs = new ArrayList<>(n * n);
            for (int a = 0; a < n; a++) {
                final float ax = alignedReflectedA[a * POINT_STRIDE];
                final float ay = alignedReflectedA[a * POINT_STRIDE + 1];
                final int degA = graphA.degrees[a];
                for (int b = 0; b < n; b++) {
                    final float dx = ax - rightPositions[b * POINT_STRIDE];
                    final float dy = ay - rightPositions[b * POINT_STRIDE + 1];
                    final int degreeDelta = Math.abs(degA - graphB.degrees[b]);
                    pairs.add(new PairCandidate(a, b, dx * dx + dy * dy, degreeDelta));
                }
            }
            // Prefer exact spatial proximity first, using vertex degree only to break ties on coincident points.
            pairs.sort(Comparator.comparingDouble(PairCandidate::distSq)
                    .thenComparingInt(PairCandidate::degreeDelta)
                    .thenComparingInt(PairCandidate::a)
                    .thenComparingInt(PairCandidate::b));
            int matched = 0;
            for (final PairCandidate candidate : pairs) {
                if (map[candidate.a] < 0 && !usedB[candidate.b]) {
                    map[candidate.a] = candidate.b;
                    usedB[candidate.b] = true;
                    matched++;
                    if (matched == n) {
                        break;
                    }
                }
            }
        } else {
            for (int a = 0; a < n; a++) {
                final float ax = alignedReflectedA[a * POINT_STRIDE];
                final float ay = alignedReflectedA[a * POINT_STRIDE + 1];
                final int degA = graphA.degrees[a];
                int bestB = -1;
                float bestDistSq = Float.POSITIVE_INFINITY;
                int bestDegreeDelta = Integer.MAX_VALUE;
                for (int b = 0; b < n; b++) {
                    if (usedB[b]) {
                        continue;
                    }
                    final float dx = ax - rightPositions[b * POINT_STRIDE];
                    final float dy = ay - rightPositions[b * POINT_STRIDE + 1];
                    final float d2 = dx * dx + dy * dy;
                    final int degreeDelta = Math.abs(degA - graphB.degrees[b]);
                    if (d2 < bestDistSq || (d2 == bestDistSq && degreeDelta < bestDegreeDelta)) {
                        bestDistSq = d2;
                        bestDegreeDelta = degreeDelta;
                        bestB = b;
                    }
                }
                if (bestB < 0) {
                    return null;
                }
                map[a] = bestB;
                usedB[bestB] = true;
            }
        }

        for (final int target : map) {
            if (target < 0) {
                return null;
            }
        }
        return map;
    }

    /** Resolves ambiguous coincident vertices by swapping equal-degree pairs that eliminate edge mismatches. */
    private static int[] refineCoincidentSwaps(
            final float[] reflectedA,
            final float[] rightPositions,
            final MeshGraph graphA,
            final MeshGraph graphB,
            final int[] initialMap) {
        final int[] map = initialMap.clone();
        final int n = map.length;
        boolean improved = true;
        int iterations = 0;
        while (improved && iterations < n) {
            improved = false;
            iterations++;
            for (int u = 0; u < n; u++) {
                if (vertexEdgeMismatches(u, graphA, graphB, map) == 0) {
                    continue;
                }
                for (int v = u + 1; v < n; v++) {
                    if (graphA.degrees[u] != graphA.degrees[v]) {
                        continue;
                    }
                    final float dx = reflectedA[u * POINT_STRIDE] - reflectedA[v * POINT_STRIDE];
                    final float dy = reflectedA[u * POINT_STRIDE + 1] - reflectedA[v * POINT_STRIDE + 1];
                    if (dx * dx + dy * dy > COINCIDENT_EPSILON_SQ) {
                        continue;
                    }
                    final int before =
                            vertexEdgeMismatches(u, graphA, graphB, map) + vertexEdgeMismatches(v, graphA, graphB, map);
                    final int tmp = map[u];
                    map[u] = map[v];
                    map[v] = tmp;
                    final int after =
                            vertexEdgeMismatches(u, graphA, graphB, map) + vertexEdgeMismatches(v, graphA, graphB, map);
                    if (after < before) {
                        improved = true;
                    } else {
                        map[v] = map[u];
                        map[u] = tmp;
                    }
                }
            }
        }
        return map;
    }

    private static int vertexEdgeMismatches(
            final int u, final MeshGraph graphA, final MeshGraph graphB, final int[] map) {
        int mismatches = 0;
        final int mappedU = map[u];
        for (final int neighbor : graphA.adjacency.get(u)) {
            if (!graphB.edges.contains(edgeKey(mappedU, map[neighbor]))) {
                mismatches++;
            }
        }
        return mismatches;
    }

    private static boolean isSpatiallyConsistent(
            final float[] reflectedA, final float[] rightPositions, final int[] map) {
        final int n = map.length;
        // Identity mapping is accepted only when every mapped pair is at least as close as any
        // alternate vertex, within a small numerical tolerance.
        final float diagSq = boundingDiagonalSq(rightPositions);
        final float epsSq = Math.max(COINCIDENT_EPSILON_SQ, diagSq * 1.0E-4f);
        for (int a = 0; a < n; a++) {
            final float ax = reflectedA[a * POINT_STRIDE];
            final float ay = reflectedA[a * POINT_STRIDE + 1];
            final int mappedB = map[a];
            final float mdx = ax - rightPositions[mappedB * POINT_STRIDE];
            final float mdy = ay - rightPositions[mappedB * POINT_STRIDE + 1];
            final float mappedDistSq = mdx * mdx + mdy * mdy;
            for (int b = 0; b < n; b++) {
                if (b == mappedB) {
                    continue;
                }
                final float dx = ax - rightPositions[b * POINT_STRIDE];
                final float dy = ay - rightPositions[b * POINT_STRIDE + 1];
                if (dx * dx + dy * dy + epsSq < mappedDistSq) {
                    return false;
                }
            }
        }
        return true;
    }

    private static float boundingDiagonalSq(final float[] xy) {
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i + 1 < xy.length; i += POINT_STRIDE) {
            final float x = xy[i];
            final float y = xy[i + 1];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        final float w = maxX - minX;
        final float h = maxY - minY;
        return w * w + h * h;
    }

    private static boolean matchesGraphIsomorphism(final MeshGraph graphA, final MeshGraph graphB, final int[] map) {
        return countUnmatchedEdges(graphA, graphB, map) == 0 && matchesTriangles(graphA, graphB, map);
    }

    private static int countUnmatchedEdges(final MeshGraph graphA, final MeshGraph graphB, final int[] map) {
        int unmatched = 0;
        for (final long edge : graphA.edges) {
            final int u = (int) (edge >>> EDGE_SHIFT_BITS);
            final int v = (int) (edge & EDGE_LOW_MASK);
            if (!graphB.edges.contains(edgeKey(map[u], map[v]))) {
                unmatched++;
            }
        }
        return unmatched;
    }

    private static boolean matchesTriangles(final MeshGraph graphA, final MeshGraph graphB, final int[] map) {
        for (final TriangleKey tri : graphA.triangles) {
            if (!graphB.triangles.contains(TriangleKey.of(map[tri.a], map[tri.b], map[tri.c]))) {
                return false;
            }
        }
        return true;
    }

    private static int countDegreeHistogramDelta(final int[] degA, final int[] degB) {
        final Map<Integer, Integer> counts = new HashMap<>();
        for (final int d : degA) {
            counts.merge(d, 1, Integer::sum);
        }
        for (final int d : degB) {
            counts.merge(d, -1, Integer::sum);
        }
        int mismatch = 0;
        for (final int delta : counts.values()) {
            mismatch += Math.abs(delta);
        }
        return mismatch / 2;
    }

    private static MeshGraph buildGraph(final int vertexCount, final int[] indices) {
        final Set<Long> edges = new HashSet<>();
        final Set<TriangleKey> triangles = new HashSet<>();
        final List<Set<Integer>> adjacency = new ArrayList<>(vertexCount);
        for (int i = 0; i < vertexCount; i++) {
            adjacency.add(new HashSet<>());
        }
        for (int i = 0; i + 2 < indices.length; i += TRIANGLE_STRIDE) {
            final int i0 = indices[i];
            final int i1 = indices[i + 1];
            final int i2 = indices[i + 2];
            if (i0 < 0 || i0 >= vertexCount || i1 < 0 || i1 >= vertexCount || i2 < 0 || i2 >= vertexCount) {
                return null;
            }
            addEdge(edges, adjacency, i0, i1);
            addEdge(edges, adjacency, i1, i2);
            addEdge(edges, adjacency, i2, i0);
            triangles.add(TriangleKey.of(i0, i1, i2));
        }
        final int[] degrees = new int[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            degrees[i] = adjacency.get(i).size();
        }
        return new MeshGraph(vertexCount, edges, triangles, adjacency, degrees);
    }

    private static void addEdge(final Set<Long> edges, final List<Set<Integer>> adjacency, final int u, final int v) {
        if (u == v) {
            return;
        }
        edges.add(edgeKey(u, v));
        adjacency.get(u).add(v);
        adjacency.get(v).add(u);
    }

    private static long edgeKey(final int u, final int v) {
        final int lo = Math.min(u, v);
        final int hi = Math.max(u, v);
        return (((long) lo) << EDGE_SHIFT_BITS) | (hi & EDGE_LOW_MASK);
    }

    private static boolean allFinite(final float[] values) {
        for (final float v : values) {
            if (!Float.isFinite(v)) {
                return false;
            }
        }
        return true;
    }

    private static int[] identityMap(final int n) {
        final int[] map = new int[n];
        for (int i = 0; i < n; i++) {
            map[i] = i;
        }
        return map;
    }

    private static List<Integer> toBoxedList(final int[] values) {
        final List<Integer> result = new ArrayList<>(values.length);
        for (final int v : values) {
            result.add(v);
        }
        return List.copyOf(result);
    }

    private record MeshGraph(
            int vertexCount,
            Set<Long> edges,
            Set<TriangleKey> triangles,
            List<Set<Integer>> adjacency,
            int[] degrees) {}

    private record PairCandidate(int a, int b, double distSq, int degreeDelta) {}

    private record TriangleKey(int a, int b, int c) {
        static TriangleKey of(final int i0, final int i1, final int i2) {
            int x = i0;
            int y = i1;
            int z = i2;
            if (x > y) {
                final int t = x;
                x = y;
                y = t;
            }
            if (y > z) {
                final int t = y;
                y = z;
                z = t;
            }
            if (x > y) {
                final int t = x;
                x = y;
                y = t;
            }
            return new TriangleKey(x, y, z);
        }
    }
}
