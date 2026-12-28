package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java stateless local mesh topology editing kernel.
 *
 * <p>Implements six rig-friendly local topology operators ({@code knife}, {@code subdivide},
 * {@code merge}, {@code connect}, {@code delete_with_fill}, and {@code local_retriangulate}) on top
 * of {@link ConstrainedDelaunay}. Every operator mutates only the affected local neighborhood,
 * preserves unaffected vertices and triangles identically, enforces {@link #MAX_VERTICES}, and
 * emits a deterministic {@link VertexProvenance} for every output vertex.</p>
 */
public final class LocalMeshTopologyKernel {

    /** Maximum number of vertices permitted in a single ArtMesh topology edit result. */
    public static final int MAX_VERTICES = 4096;
    /** Minimum number of vertices required to form a valid triangle mesh. */
    public static final int MIN_VERTICES = 3;
    /** Flat triangle index stride (three vertex indices per triangle). */
    public static final int TRIANGLE_STRIDE = 3;

    private static final double EPS = 1.0e-6;
    private static final double SNAP_EPS = 1.0e-4;
    private static final double MIN_SIGNED_AREA = 1.0e-9;
    private static final double HALF = 0.5;
    private static final int EDGE_ENDPOINTS = 2;

    private LocalMeshTopologyKernel() {}

    /** Fill strategy used by {@link #deleteWithFill}. */
    public enum DeleteFillMode {
        /** Retriangulates each closed hole boundary ring using constrained Delaunay triangulation. */
        RETRIANGULATE_HOLE,
        /** Inserts a single center vertex and connects it as a triangle fan to the hole boundary. */
        VERTEX_FAN
    }

    /**
     * Compact diff summary describing the net topology change of one edit operation.
     *
     * @param originalVertexCount vertex count before the edit
     * @param resultVertexCount vertex count after the edit
     * @param addedVertices number of newly synthesized vertices (non-{@link VertexProvenance.Original})
     * @param removedVertices number of original vertices no longer preserved individually
     * @param originalTriangleCount triangle count before the edit
     * @param resultTriangleCount triangle count after the edit
     * @param addedTriangles number of triangles created by the edit
     * @param removedTriangles number of original triangles replaced or dropped by the edit
     */
    public record TopologySummary(
            int originalVertexCount,
            int resultVertexCount,
            int addedVertices,
            int removedVertices,
            int originalTriangleCount,
            int resultTriangleCount,
            int addedTriangles,
            int removedTriangles) {}

    /**
     * Deterministic output of one local topology edit operation.
     *
     * @param positions output vertex positions in model/rest space
     * @param uvs output vertex UV coordinates paired with {@code positions}
     * @param triangleIndices flat counter-clockwise triangle vertex index triples
     * @param provenances per-vertex provenance paired 1:1 with {@code positions}
     * @param summary summary counts of vertex and triangle changes
     */
    public record Result(
            List<Point2> positions,
            List<Point2> uvs,
            List<Integer> triangleIndices,
            List<VertexProvenance> provenances,
            TopologySummary summary) {

        /**
         * Validates and defensively copies result collections.
         *
         * @param positions output vertex positions
         * @param uvs output vertex UVs
         * @param triangleIndices flat CCW triangle indices
         * @param provenances per-vertex provenances
         * @param summary topology diff summary
         */
        public Result {
            positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
            uvs = List.copyOf(Objects.requireNonNull(uvs, "uvs"));
            triangleIndices = List.copyOf(Objects.requireNonNull(triangleIndices, "triangleIndices"));
            provenances = List.copyOf(Objects.requireNonNull(provenances, "provenances"));
            Objects.requireNonNull(summary, "summary");
            if (positions.size() != uvs.size() || positions.size() != provenances.size()) {
                throw new IllegalArgumentException("positions, uvs, and provenances must have equal size");
            }
            if (triangleIndices.size() % TRIANGLE_STRIDE != 0) {
                throw new IllegalArgumentException("triangleIndices length must be a multiple of 3");
            }
        }
    }

    /**
     * Extracts all unique undirected boundary (outline) edges of a triangle mesh in deterministic
     * order. An outline edge is an edge incident to exactly one triangle.
     *
     * @param triangleIndices flat triangle vertex index triples
     * @return immutable list of {@code [startVertex, endVertex]} pairs
     */
    public static List<int[]> extractOutlineEdges(final List<Integer> triangleIndices) {
        Objects.requireNonNull(triangleIndices, "triangleIndices");
        if (triangleIndices.size() % TRIANGLE_STRIDE != 0) {
            throw new IllegalArgumentException("triangleIndices length must be a multiple of 3");
        }
        final Map<Long, Integer> counts = new LinkedHashMap<>();
        final Map<Long, int[]> directed = new LinkedHashMap<>();
        for (int i = 0; i + TRIANGLE_STRIDE <= triangleIndices.size(); i += TRIANGLE_STRIDE) {
            final int a = triangleIndices.get(i);
            final int b = triangleIndices.get(i + 1);
            final int c = triangleIndices.get(i + 2);
            recordEdgeCount(counts, directed, a, b);
            recordEdgeCount(counts, directed, b, c);
            recordEdgeCount(counts, directed, c, a);
        }
        final List<int[]> outline = new ArrayList<>();
        for (final Map.Entry<Long, Integer> entry : counts.entrySet()) {
            if (entry.getValue() == 1) {
                outline.add(directed.get(entry.getKey()));
            }
        }
        return List.copyOf(outline);
    }

    /**
     * Cuts the mesh along a 2D anchor {@code polyline}, splitting intersected edges and locally
     * retriangulating only the affected triangles while enforcing the cut segments.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param polyline ordered 2D anchor points defining the knife path (at least 2 points)
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result knife(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final List<Point2> polyline) {
        validateInputMesh(positions, uvs, triangleIndices);
        Objects.requireNonNull(polyline, "polyline");
        if (polyline.size() < EDGE_ENDPOINTS) {
            throw new IllegalArgumentException("knife polyline requires at least 2 points");
        }
        for (final Point2 p : polyline) {
            requireFinitePoint(p, "polyline point");
        }

        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;
        final List<Point2> outPos = new ArrayList<>(positions);
        final List<Point2> outUvs = new ArrayList<>(uvs);
        final List<VertexProvenance> outProv = initialProvenances(origVerts);

        // Map undirected edgeKey -> list of splits (param t in (0,1) relative to lo->hi, vertexId)
        final Map<Long, List<EdgeSplit>> edgeSplits = new HashMap<>();
        // Map triangleIndex -> list of interior vertexIds inserted strictly inside that triangle
        final Map<Integer, List<Integer>> interiorPoints = new HashMap<>();
        // Cut constraint edges between global vertex indices
        final Set<Long> cutConstraints = new LinkedHashSet<>();

        // Collect all unique mesh edges
        final Set<Long> meshEdges = extractUniqueEdges(triangleIndices);

        // Process each polyline segment
        for (int segIdx = 0; segIdx + 1 < polyline.size(); segIdx++) {
            final Point2 p0 = polyline.get(segIdx);
            final Point2 p1 = polyline.get(segIdx + 1);
            if (distSq(p0, p1) <= EPS * EPS) {
                continue;
            }
            final List<SegmentHit> hits = new ArrayList<>();

            // 1. Check existing vertices lying on the segment
            for (int v = 0; v < origVerts; v++) {
                final double s = projectOntoSegment(outPos.get(v), p0, p1);
                if (s >= -SNAP_EPS && s <= 1.0 + SNAP_EPS) {
                    final double d = distToSegment(outPos.get(v), p0, p1);
                    if (d <= SNAP_EPS) {
                        hits.add(new SegmentHit(clamp01(s), v));
                    }
                }
            }

            // 2. Check intersections with existing mesh edges
            for (final long ek : meshEdges) {
                final int lo = edgeLo(ek);
                final int hi = edgeHi(ek);
                final double[] st = segmentIntersection(p0, p1, outPos.get(lo), outPos.get(hi));
                if (st == null) {
                    continue;
                }
                final double s = st[0];
                final double t = st[1];
                if (s < -SNAP_EPS || s > 1.0 + SNAP_EPS || t < -SNAP_EPS || t > 1.0 + SNAP_EPS) {
                    continue;
                }
                final int vertexId;
                if (t <= SNAP_EPS) {
                    vertexId = lo;
                } else if (t >= 1.0 - SNAP_EPS) {
                    vertexId = hi;
                } else {
                    vertexId = getOrCreateEdgeSplit(ek, lo, hi, t, positions, uvs, outPos, outUvs, outProv, edgeSplits);
                }
                hits.add(new SegmentHit(clamp01(s), vertexId));
            }

            // 3. Check polyline endpoints falling strictly inside a triangle
            addAnchorIfInterior(
                    p0, 0.0, positions, uvs, triangleIndices, outPos, outUvs, outProv, interiorPoints, hits);
            addAnchorIfInterior(
                    p1, 1.0, positions, uvs, triangleIndices, outPos, outUvs, outProv, interiorPoints, hits);

            // Order hits along the segment and record consecutive cut constraint edges
            hits.sort(Comparator.comparingDouble(SegmentHit::s));
            int prevVert = -1;
            for (final SegmentHit hit : hits) {
                if (prevVert != -1 && prevVert != hit.vertexId()) {
                    cutConstraints.add(edgeKey(prevVert, hit.vertexId()));
                }
                prevVert = hit.vertexId();
            }
        }

        enforceVertexBudget(outPos.size());

        if (edgeSplits.isEmpty() && interiorPoints.isEmpty() && cutConstraints.isEmpty()) {
            return unchangedResult(positions, uvs, triangleIndices);
        }

        // Retriangulate only affected triangles; keep unaffected triangles verbatim
        final List<Integer> outIndices = new ArrayList<>(triangleIndices.size());
        int removedTris = 0;
        int addedTris = 0;
        for (int t = 0; t < origTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            final List<EdgeSplit> abSplits = edgeSplits.get(edgeKey(a, b));
            final List<EdgeSplit> bcSplits = edgeSplits.get(edgeKey(b, c));
            final List<EdgeSplit> caSplits = edgeSplits.get(edgeKey(c, a));
            final List<Integer> inside = interiorPoints.get(t);
            final boolean affected = (abSplits != null && !abSplits.isEmpty())
                    || (bcSplits != null && !bcSplits.isEmpty())
                    || (caSplits != null && !caSplits.isEmpty())
                    || (inside != null && !inside.isEmpty());
            if (!affected) {
                outIndices.add(a);
                outIndices.add(b);
                outIndices.add(c);
                continue;
            }
            removedTris++;
            final List<Integer> boundaryLoop = new ArrayList<>();
            boundaryLoop.add(a);
            appendOrderedSplits(boundaryLoop, a, b, abSplits);
            boundaryLoop.add(b);
            appendOrderedSplits(boundaryLoop, b, c, bcSplits);
            boundaryLoop.add(c);
            appendOrderedSplits(boundaryLoop, c, a, caSplits);

            final List<Integer> localGlobalIds = new ArrayList<>(boundaryLoop);
            if (inside != null) {
                for (final int iv : inside) {
                    if (!localGlobalIds.contains(iv)) {
                        localGlobalIds.add(iv);
                    }
                }
            }
            final List<Integer> subTris =
                    retriangulateLocalRegion(outPos, localGlobalIds, List.of(boundaryLoop), cutConstraints);
            if (subTris.isEmpty()) {
                // Fallback: retain original triangle if degenerate
                outIndices.add(a);
                outIndices.add(b);
                outIndices.add(c);
                removedTris--;
            } else {
                outIndices.addAll(subTris);
                addedTris += subTris.size() / TRIANGLE_STRIDE;
            }
        }

        final int addedVerts = outPos.size() - origVerts;
        return new Result(
                outPos,
                outUvs,
                outIndices,
                outProv,
                new TopologySummary(
                        origVerts,
                        outPos.size(),
                        addedVerts,
                        0,
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        addedTris,
                        removedTris));
    }

    /**
     * Subdivides specified edges and/or all edges of specified triangles by inserting midpoints
     * ({@link VertexProvenance.EdgeLerp} with {@code t = 0.5}) and conformally splitting adjacent
     * triangles (1-to-2, 1-to-3, or 1-to-4) with zero T-junctions.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param targetEdges optional list of {@code [u, v]} edges to subdivide
     * @param targetTriangles optional set of triangle indices whose edges should be subdivided
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result subdivide(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final List<int[]> targetEdges,
            final Set<Integer> targetTriangles) {
        validateInputMesh(positions, uvs, triangleIndices);
        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;
        final Set<Long> existingEdges = extractUniqueEdges(triangleIndices);
        final Set<Long> edgesToSplit = new LinkedHashSet<>();

        if (targetEdges != null) {
            for (final int[] pair : targetEdges) {
                if (pair == null || pair.length < EDGE_ENDPOINTS) {
                    throw new IllegalArgumentException("target edge must have 2 vertex indices");
                }
                requireVertexInBounds(pair[0], origVerts);
                requireVertexInBounds(pair[1], origVerts);
                if (pair[0] == pair[1]) {
                    throw new IllegalArgumentException("target edge endpoints must be distinct");
                }
                final long key = edgeKey(pair[0], pair[1]);
                if (!existingEdges.contains(key)) {
                    throw new IllegalArgumentException(
                            "Edge (" + pair[0] + ", " + pair[1] + ") does not exist in mesh");
                }
                edgesToSplit.add(key);
            }
        }
        if (targetTriangles != null) {
            for (final int triIdx : targetTriangles) {
                requireTriangleInBounds(triIdx, origTris);
                final int a = triangleIndices.get(triIdx * TRIANGLE_STRIDE);
                final int b = triangleIndices.get(triIdx * TRIANGLE_STRIDE + 1);
                final int c = triangleIndices.get(triIdx * TRIANGLE_STRIDE + 2);
                edgesToSplit.add(edgeKey(a, b));
                edgesToSplit.add(edgeKey(b, c));
                edgesToSplit.add(edgeKey(c, a));
            }
        }
        if (edgesToSplit.isEmpty()) {
            throw new IllegalArgumentException("subdivide requires at least one target edge or triangle");
        }

        enforceVertexBudget(origVerts + edgesToSplit.size());

        final List<Point2> outPos = new ArrayList<>(origVerts + edgesToSplit.size());
        outPos.addAll(positions);
        final List<Point2> outUvs = new ArrayList<>(origVerts + edgesToSplit.size());
        outUvs.addAll(uvs);
        final List<VertexProvenance> outProv = initialProvenances(origVerts);

        final Map<Long, Integer> edgeMidpoint = new HashMap<>(edgesToSplit.size());
        for (final long ek : edgesToSplit) {
            final int u = edgeLo(ek);
            final int v = edgeHi(ek);
            final VertexProvenance prov = new VertexProvenance.EdgeLerp(u, v, HALF);
            final int midIdx = outPos.size();
            outPos.add(prov.interpolate(positions));
            outUvs.add(prov.interpolate(uvs));
            outProv.add(prov);
            edgeMidpoint.put(ek, midIdx);
        }

        final List<Integer> outIndices = new ArrayList<>(triangleIndices.size() * 2);
        int removedTris = 0;
        int addedTris = 0;
        for (int t = 0; t < origTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            final Integer mab = edgeMidpoint.get(edgeKey(a, b));
            final Integer mbc = edgeMidpoint.get(edgeKey(b, c));
            final Integer mca = edgeMidpoint.get(edgeKey(c, a));
            final int splitCount = (mab != null ? 1 : 0) + (mbc != null ? 1 : 0) + (mca != null ? 1 : 0);
            if (splitCount == 0) {
                outIndices.add(a);
                outIndices.add(b);
                outIndices.add(c);
            } else if (splitCount == 1) {
                removedTris++;
                addedTris += 2;
                if (mab != null) {
                    emitOriented(outIndices, outPos, a, mab, c);
                    emitOriented(outIndices, outPos, mab, b, c);
                } else if (mbc != null) {
                    emitOriented(outIndices, outPos, b, mbc, a);
                    emitOriented(outIndices, outPos, mbc, c, a);
                } else {
                    emitOriented(outIndices, outPos, c, mca, b);
                    emitOriented(outIndices, outPos, mca, a, b);
                }
            } else if (splitCount == 2) {
                removedTris++;
                addedTris += 3;
                // Rotate so the unsplit edge is (v1, v2) and split edges are (v0, v1) -> m01 and (v2, v0) -> m20
                final int v0;
                final int v1;
                final int v2;
                final int m01;
                final int m20;
                if (mbc == null) {
                    v0 = a;
                    v1 = b;
                    v2 = c;
                    m01 = mab;
                    m20 = mca;
                } else if (mca == null) {
                    v0 = b;
                    v1 = c;
                    v2 = a;
                    m01 = mbc;
                    m20 = mab;
                } else {
                    v0 = c;
                    v1 = a;
                    v2 = b;
                    m01 = mca;
                    m20 = mbc;
                }
                emitOriented(outIndices, outPos, v0, m01, m20);
                // Split quad (m01, v1, v2, m20) along shorter diagonal
                if (distSq(outPos.get(m01), outPos.get(v2)) <= distSq(outPos.get(v1), outPos.get(m20))) {
                    emitOriented(outIndices, outPos, m01, v1, v2);
                    emitOriented(outIndices, outPos, m01, v2, m20);
                } else {
                    emitOriented(outIndices, outPos, m01, v1, m20);
                    emitOriented(outIndices, outPos, v1, v2, m20);
                }
            } else {
                removedTris++;
                addedTris += 4;
                emitOriented(outIndices, outPos, a, mab, mca);
                emitOriented(outIndices, outPos, mab, b, mbc);
                emitOriented(outIndices, outPos, mca, mbc, c);
                emitOriented(outIndices, outPos, mab, mbc, mca);
            }
        }

        return new Result(
                outPos,
                outUvs,
                outIndices,
                outProv,
                new TopologySummary(
                        origVerts,
                        outPos.size(),
                        edgesToSplit.size(),
                        0,
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        addedTris,
                        removedTris));
    }

    /**
     * Merges a cluster of at least two vertices into one representative vertex, removing collapsed
     * degenerate triangles and compacting vertex indices.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param vertexIndices cluster of at least two vertex indices to merge
     * @param targetPosition optional explicit target position in rest space, or {@code null} for centroid
     * @param targetVertexIndex optional member of {@code vertexIndices} whose position/weights dominate
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result merge(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final List<Integer> vertexIndices,
            final Point2 targetPosition,
            final Integer targetVertexIndex) {
        validateInputMesh(positions, uvs, triangleIndices);
        Objects.requireNonNull(vertexIndices, "vertexIndices");
        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;

        final Set<Integer> unique = new LinkedHashSet<>();
        for (final Integer idx : vertexIndices) {
            if (idx == null) {
                throw new IllegalArgumentException("vertexIndices must not contain null");
            }
            requireVertexInBounds(idx, origVerts);
            unique.add(idx);
        }
        if (unique.size() < EDGE_ENDPOINTS) {
            throw new IllegalArgumentException("merge requires at least 2 distinct vertices");
        }
        if (origVerts - unique.size() + 1 < MIN_VERTICES) {
            throw new IllegalArgumentException("merge would leave fewer than 3 vertices");
        }
        if (targetVertexIndex != null && !unique.contains(targetVertexIndex)) {
            throw new IllegalArgumentException("targetVertexIndex must belong to vertexIndices: " + targetVertexIndex);
        }
        if (targetPosition != null) {
            requireFinitePoint(targetPosition, "targetPosition");
        }

        final List<Integer> cluster = new ArrayList<>(unique);
        cluster.sort(Integer::compareTo);
        final int anchorSlot = cluster.get(0);

        final List<Double> weights = new ArrayList<>(cluster.size());
        if (targetVertexIndex != null) {
            for (final int idx : cluster) {
                weights.add(idx == targetVertexIndex ? 1.0 : 0.0);
            }
        } else if (targetPosition != null) {
            final double[] idw = inverseDistanceWeights(positions, cluster, targetPosition);
            for (final double w : idw) {
                weights.add(w);
            }
        } else {
            final double uniform = 1.0 / cluster.size();
            for (int i = 0; i < cluster.size(); i++) {
                weights.add(uniform);
            }
        }
        final VertexProvenance mergedProv = new VertexProvenance.MergedCluster(cluster, weights);
        final Point2 mergedPos = targetPosition != null ? targetPosition : mergedProv.interpolate(positions);
        final Point2 mergedUv = mergedProv.interpolate(uvs);

        final int newCount = origVerts - cluster.size() + 1;
        final List<Point2> outPos = new ArrayList<>(newCount);
        final List<Point2> outUvs = new ArrayList<>(newCount);
        final List<VertexProvenance> outProv = new ArrayList<>(newCount);
        final int[] remap = new int[origVerts];
        int mergedNewIdx = -1;

        for (int i = 0; i < origVerts; i++) {
            if (i == anchorSlot) {
                mergedNewIdx = outPos.size();
                outPos.add(mergedPos);
                outUvs.add(mergedUv);
                outProv.add(mergedProv);
                remap[i] = mergedNewIdx;
            } else if (!unique.contains(i)) {
                remap[i] = outPos.size();
                outPos.add(positions.get(i));
                outUvs.add(uvs.get(i));
                outProv.add(new VertexProvenance.Original(i));
            }
        }
        for (final int idx : cluster) {
            remap[idx] = mergedNewIdx;
        }

        final List<Integer> outIndices = new ArrayList<>(triangleIndices.size());
        int removedTris = 0;
        for (int t = 0; t < origTris; t++) {
            final int a = remap[triangleIndices.get(t * TRIANGLE_STRIDE)];
            final int b = remap[triangleIndices.get(t * TRIANGLE_STRIDE + 1)];
            final int c = remap[triangleIndices.get(t * TRIANGLE_STRIDE + 2)];
            if (a == b || b == c || c == a) {
                removedTris++;
                continue;
            }
            outIndices.add(a);
            outIndices.add(b);
            outIndices.add(c);
        }
        if (outIndices.isEmpty()) {
            throw new IllegalArgumentException("merge removed all triangles");
        }

        return new Result(
                outPos,
                outUvs,
                outIndices,
                outProv,
                new TopologySummary(
                        origVerts,
                        outPos.size(),
                        1,
                        cluster.size(),
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        0,
                        removedTris));
    }

    /**
     * Inserts a constrained edge between {@code startVertex} and {@code endVertex} by locally
     * retriangulating only the strip of triangles crossed by the segment.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param startVertex first endpoint vertex index
     * @param endVertex second endpoint vertex index
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result connect(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final int startVertex,
            final int endVertex) {
        validateInputMesh(positions, uvs, triangleIndices);
        final int origVerts = positions.size();
        requireVertexInBounds(startVertex, origVerts);
        requireVertexInBounds(endVertex, origVerts);
        if (startVertex == endVertex) {
            throw new IllegalArgumentException("connect endpoints must be distinct");
        }

        // Check for collinear intermediate vertices on the segment and chain if needed
        final List<Integer> chain = findCollinearChain(positions, startVertex, endVertex);
        List<Integer> currentIndices = triangleIndices;
        int totalAddedTris = 0;
        int totalRemovedTris = 0;
        for (int i = 0; i + 1 < chain.size(); i++) {
            final ConnectStep step = connectDirect(positions, currentIndices, chain.get(i), chain.get(i + 1));
            currentIndices = step.triangleIndices();
            totalAddedTris += step.addedTriangles();
            totalRemovedTris += step.removedTriangles();
        }
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;
        return new Result(
                positions,
                uvs,
                currentIndices,
                initialProvenances(origVerts),
                new TopologySummary(
                        origVerts,
                        origVerts,
                        0,
                        0,
                        origTris,
                        currentIndices.size() / TRIANGLE_STRIDE,
                        totalAddedTris,
                        totalRemovedTris));
    }

    /**
     * Deletes selected vertices and/or triangles and fills closed interior hole(s) using either
     * constrained hole retriangulation or a single-vertex triangle fan.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param vertexIndices optional set of vertex indices to remove
     * @param triangleSet optional set of triangle indices to remove
     * @param fillMode hole fill strategy
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result deleteWithFill(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final Set<Integer> vertexIndices,
            final Set<Integer> triangleSet,
            final DeleteFillMode fillMode) {
        validateInputMesh(positions, uvs, triangleIndices);
        Objects.requireNonNull(fillMode, "fillMode");
        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;

        final Set<Integer> dropVerts = new LinkedHashSet<>();
        if (vertexIndices != null) {
            for (final Integer v : vertexIndices) {
                if (v == null) {
                    throw new IllegalArgumentException("vertexIndices must not contain null");
                }
                requireVertexInBounds(v, origVerts);
                dropVerts.add(v);
            }
        }
        final Set<Integer> dropTris = new LinkedHashSet<>();
        if (triangleSet != null) {
            for (final Integer t : triangleSet) {
                if (t == null) {
                    throw new IllegalArgumentException("triangleSet must not contain null");
                }
                requireTriangleInBounds(t, origTris);
                dropTris.add(t);
            }
        }
        if (dropVerts.isEmpty() && dropTris.isEmpty()) {
            throw new IllegalArgumentException("delete_with_fill requires at least one vertex or triangle");
        }

        // Expand dropTris to include all triangles incident to dropVerts
        for (int t = 0; t < origTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            if (dropVerts.contains(a) || dropVerts.contains(b) || dropVerts.contains(c)) {
                dropTris.add(t);
            }
        }

        // Collect kept triangles
        final List<Integer> workingPosTris = new ArrayList<>();
        for (int t = 0; t < origTris; t++) {
            if (dropTris.contains(t)) {
                continue;
            }
            workingPosTris.add(triangleIndices.get(t * TRIANGLE_STRIDE));
            workingPosTris.add(triangleIndices.get(t * TRIANGLE_STRIDE + 1));
            workingPosTris.add(triangleIndices.get(t * TRIANGLE_STRIDE + 2));
        }

        // Directed boundary edges of the dropped region whose endpoints are not being deleted
        final List<int[]> holeDirectedEdges = extractSubregionDirectedBoundary(triangleIndices, dropTris).stream()
                .filter(edge -> !dropVerts.contains(edge[0]) && !dropVerts.contains(edge[1]))
                .toList();
        final List<List<Integer>> holeLoops = traceClosedLoops(holeDirectedEdges);

        final List<Point2> workPos = new ArrayList<>(positions);
        final List<Point2> workUvs = new ArrayList<>(uvs);
        final List<VertexProvenance> workProv = initialProvenances(origVerts);
        int addedTris = 0;
        int addedVerts = 0;

        for (final List<Integer> loop : holeLoops) {
            if (loop.size() < MIN_VERTICES) {
                continue;
            }
            if (fillMode == DeleteFillMode.RETRIANGULATE_HOLE) {
                final List<Integer> fillTris = retriangulateLocalRegion(workPos, loop, List.of(loop), Set.of());
                workingPosTris.addAll(fillTris);
                addedTris += fillTris.size() / TRIANGLE_STRIDE;
            } else {
                // VERTEX_FAN: synthesize center vertex from deleted vertices inside/adjacent or loop centroid
                final List<Integer> cluster = !dropVerts.isEmpty() ? new ArrayList<>(dropVerts) : new ArrayList<>(loop);
                cluster.sort(Integer::compareTo);
                final List<Double> weights = new ArrayList<>(cluster.size());
                final double w = 1.0 / cluster.size();
                for (int i = 0; i < cluster.size(); i++) {
                    weights.add(w);
                }
                final VertexProvenance centerProv = new VertexProvenance.MergedCluster(cluster, weights);
                final int centerIdx = workPos.size();
                enforceVertexBudget(centerIdx + 1);
                workPos.add(centerProv.interpolate(positions));
                workUvs.add(centerProv.interpolate(uvs));
                workProv.add(centerProv);
                addedVerts++;

                // Ensure loop is oriented CCW so fan triangles (center, u, v) are CCW
                final List<Integer> ccwLoop = signedLoopArea(workPos, loop) >= 0.0 ? loop : reversed(loop);
                for (int i = 0; i < ccwLoop.size(); i++) {
                    final int u = ccwLoop.get(i);
                    final int v = ccwLoop.get((i + 1) % ccwLoop.size());
                    emitOriented(workingPosTris, workPos, centerIdx, u, v);
                    addedTris++;
                }
            }
        }

        if (workingPosTris.isEmpty()) {
            throw new IllegalArgumentException("delete_with_fill left no valid triangles");
        }

        // Compact unreferenced vertices (including deleted vertices)
        final boolean[] referenced = new boolean[workPos.size()];
        for (final int idx : workingPosTris) {
            referenced[idx] = true;
        }
        final int[] remap = new int[workPos.size()];
        final List<Point2> outPos = new ArrayList<>();
        final List<Point2> outUvs = new ArrayList<>();
        final List<VertexProvenance> outProv = new ArrayList<>();
        int removedOrigVerts = 0;
        for (int i = 0; i < workPos.size(); i++) {
            if (referenced[i]) {
                remap[i] = outPos.size();
                outPos.add(workPos.get(i));
                outUvs.add(workUvs.get(i));
                outProv.add(workProv.get(i));
            } else {
                remap[i] = -1;
                if (i < origVerts) {
                    removedOrigVerts++;
                }
            }
        }
        if (outPos.size() < MIN_VERTICES) {
            throw new IllegalArgumentException("delete_with_fill left fewer than 3 vertices");
        }
        final List<Integer> outIndices = new ArrayList<>(workingPosTris.size());
        for (final int idx : workingPosTris) {
            outIndices.add(remap[idx]);
        }

        return new Result(
                outPos,
                outUvs,
                outIndices,
                outProv,
                new TopologySummary(
                        origVerts,
                        outPos.size(),
                        addedVerts,
                        removedOrigVerts,
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        addedTris,
                        dropTris.size()));
    }

    /**
     * Re-triangulates only a selected local subregion while strictly preserving the subregion's
     * boundary edges and keeping all triangles outside the subregion unchanged.
     *
     * @param positions source vertex positions
     * @param uvs source vertex UVs
     * @param triangleIndices source flat triangle indices
     * @param targetTriangles optional set of triangle indices forming the local subregion
     * @param targetVertices optional set of vertex indices whose incident triangles form the subregion
     * @param preservedConstraints optional interior constraint edges to preserve inside the subregion
     * @return updated mesh with deterministic {@link VertexProvenance}
     */
    public static Result localRetriangulate(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final Set<Integer> targetTriangles,
            final Set<Integer> targetVertices,
            final List<int[]> preservedConstraints) {
        validateInputMesh(positions, uvs, triangleIndices);
        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / TRIANGLE_STRIDE;

        final Set<Integer> selected = new LinkedHashSet<>();
        if (targetTriangles != null) {
            for (final Integer t : targetTriangles) {
                if (t == null) {
                    throw new IllegalArgumentException("targetTriangles must not contain null");
                }
                requireTriangleInBounds(t, origTris);
                selected.add(t);
            }
        }
        if (selected.isEmpty() && targetVertices != null && !targetVertices.isEmpty()) {
            final Set<Integer> vSet = new HashSet<>();
            for (final Integer v : targetVertices) {
                if (v == null) {
                    throw new IllegalArgumentException("targetVertices must not contain null");
                }
                requireVertexInBounds(v, origVerts);
                vSet.add(v);
            }
            for (int t = 0; t < origTris; t++) {
                final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
                final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
                final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
                if (vSet.contains(a) || vSet.contains(b) || vSet.contains(c)) {
                    selected.add(t);
                }
            }
        }
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("local_retriangulate requires at least one target triangle or vertex");
        }

        // Collect all vertices in selected triangles
        final List<Integer> localGlobalIds = new ArrayList<>();
        final Set<Integer> localGlobalSet = new LinkedHashSet<>();
        for (final int t : selected) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            if (localGlobalSet.add(a)) localGlobalIds.add(a);
            if (localGlobalSet.add(b)) localGlobalIds.add(b);
            if (localGlobalSet.add(c)) localGlobalIds.add(c);
        }

        // Extract directed boundary loops of selected subregion
        final List<int[]> boundaryEdges = extractSubregionDirectedBoundary(triangleIndices, selected);
        final List<List<Integer>> rings = traceClosedLoops(boundaryEdges);
        if (rings.isEmpty()) {
            throw new IllegalArgumentException("local_retriangulate subregion has no valid closed boundary");
        }

        final Set<Long> extraConstraints = new LinkedHashSet<>();
        if (preservedConstraints != null) {
            for (final int[] pair : preservedConstraints) {
                if (pair == null || pair.length < EDGE_ENDPOINTS) {
                    throw new IllegalArgumentException("constraint edge must have 2 vertex indices");
                }
                requireVertexInBounds(pair[0], origVerts);
                requireVertexInBounds(pair[1], origVerts);
                if (pair[0] != pair[1] && localGlobalSet.contains(pair[0]) && localGlobalSet.contains(pair[1])) {
                    extraConstraints.add(edgeKey(pair[0], pair[1]));
                }
            }
        }

        final List<Integer> rebuilt = retriangulateLocalRegion(positions, localGlobalIds, rings, extraConstraints);
        if (rebuilt.isEmpty()) {
            throw new IllegalArgumentException("local_retriangulate produced no valid triangles");
        }

        // Preserve all unselected triangles verbatim
        final List<Integer> outIndices = new ArrayList<>(triangleIndices.size());
        for (int t = 0; t < origTris; t++) {
            if (!selected.contains(t)) {
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE));
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE + 1));
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE + 2));
            }
        }
        outIndices.addAll(rebuilt);

        return new Result(
                positions,
                uvs,
                outIndices,
                initialProvenances(origVerts),
                new TopologySummary(
                        origVerts,
                        origVerts,
                        0,
                        0,
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        rebuilt.size() / TRIANGLE_STRIDE,
                        selected.size()));
    }

    // ---- Internal helpers ----

    private record EdgeSplit(double t, int vertexId) {}

    private record SegmentHit(double s, int vertexId) {}

    private record ConnectStep(List<Integer> triangleIndices, int addedTriangles, int removedTriangles) {}

    private static ConnectStep connectDirect(
            final List<Point2> positions,
            final List<Integer> triangleIndices,
            final int startVertex,
            final int endVertex) {
        final Set<Long> existingEdges = extractUniqueEdges(triangleIndices);
        if (existingEdges.contains(edgeKey(startVertex, endVertex))) {
            return new ConnectStep(triangleIndices, 0, 0);
        }
        final int numTris = triangleIndices.size() / TRIANGLE_STRIDE;
        final Point2 p0 = positions.get(startVertex);
        final Point2 p1 = positions.get(endVertex);

        // Identify boundary edges of the entire mesh to detect if segment leaves domain
        final Map<Long, Integer> edgeOwnerCounts = new HashMap<>();
        for (int t = 0; t < numTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            edgeOwnerCounts.merge(edgeKey(a, b), 1, Integer::sum);
            edgeOwnerCounts.merge(edgeKey(b, c), 1, Integer::sum);
            edgeOwnerCounts.merge(edgeKey(c, a), 1, Integer::sum);
        }

        // Find all triangles crossed by the open segment (startVertex, endVertex)
        final Set<Integer> crossedTris = new LinkedHashSet<>();
        for (int t = 0; t < numTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            if (triangleCrossedByChord(positions, a, b, c, startVertex, endVertex, p0, p1)) {
                crossedTris.add(t);
            }
        }
        if (crossedTris.isEmpty()) {
            throw new IllegalArgumentException(
                    "Segment (" + startVertex + ", " + endVertex + ") does not pass through mesh interior");
        }
        // Check that the chord does not cross any boundary edge
        for (final Map.Entry<Long, Integer> entry : edgeOwnerCounts.entrySet()) {
            if (entry.getValue() == 1) {
                final int u = edgeLo(entry.getKey());
                final int v = edgeHi(entry.getKey());
                if (u != startVertex && u != endVertex && v != startVertex && v != endVertex) {
                    final double[] st = segmentIntersection(p0, p1, positions.get(u), positions.get(v));
                    if (st != null
                            && st[0] > SNAP_EPS
                            && st[0] < 1.0 - SNAP_EPS
                            && st[1] > SNAP_EPS
                            && st[1] < 1.0 - SNAP_EPS) {
                        throw new IllegalArgumentException(
                                "Segment (" + startVertex + ", " + endVertex + ") crosses mesh boundary");
                    }
                }
            }
        }

        final List<int[]> boundaryEdges = extractSubregionDirectedBoundary(triangleIndices, crossedTris);
        final List<List<Integer>> rings = traceClosedLoops(boundaryEdges);
        if (rings.isEmpty()) {
            throw new IllegalArgumentException("Crossed corridor has no closed boundary ring");
        }

        final List<Integer> localGlobalIds = new ArrayList<>();
        final Set<Integer> localSet = new LinkedHashSet<>();
        for (final int t : crossedTris) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            if (localSet.add(a)) localGlobalIds.add(a);
            if (localSet.add(b)) localGlobalIds.add(b);
            if (localSet.add(c)) localGlobalIds.add(c);
        }
        final List<Integer> rebuilt =
                retriangulateLocalRegion(positions, localGlobalIds, rings, Set.of(edgeKey(startVertex, endVertex)));
        if (rebuilt.isEmpty()) {
            throw new IllegalArgumentException("connect failed to retriangulate corridor");
        }

        final List<Integer> out = new ArrayList<>(triangleIndices.size());
        for (int t = 0; t < numTris; t++) {
            if (!crossedTris.contains(t)) {
                out.add(triangleIndices.get(t * TRIANGLE_STRIDE));
                out.add(triangleIndices.get(t * TRIANGLE_STRIDE + 1));
                out.add(triangleIndices.get(t * TRIANGLE_STRIDE + 2));
            }
        }
        out.addAll(rebuilt);
        return new ConnectStep(out, rebuilt.size() / TRIANGLE_STRIDE, crossedTris.size());
    }

    private static boolean triangleCrossedByChord(
            final List<Point2> positions,
            final int a,
            final int b,
            final int c,
            final int startVertex,
            final int endVertex,
            final Point2 p0,
            final Point2 p1) {
        final int[] verts = {a, b, c};
        // Check if chord properly intersects any edge of the triangle
        for (int i = 0; i < TRIANGLE_STRIDE; i++) {
            final int u = verts[i];
            final int v = verts[(i + 1) % TRIANGLE_STRIDE];
            if (u == startVertex || u == endVertex || v == startVertex || v == endVertex) {
                continue;
            }
            final double[] st = segmentIntersection(p0, p1, positions.get(u), positions.get(v));
            if (st != null
                    && st[0] > SNAP_EPS
                    && st[0] < 1.0 - SNAP_EPS
                    && st[1] > SNAP_EPS
                    && st[1] < 1.0 - SNAP_EPS) {
                return true;
            }
        }
        // Check if chord leaves startVertex or endVertex into the interior of this triangle
        final Point2 mid = new Point2((float) ((p0.x() + p1.x()) * HALF), (float) ((p0.y() + p1.y()) * HALF));
        final double[] baryMid = barycentric(positions.get(a), positions.get(b), positions.get(c), mid.x(), mid.y());
        if (baryMid != null && baryMid[0] > -SNAP_EPS && baryMid[1] > -SNAP_EPS && baryMid[2] > -SNAP_EPS) {
            return true;
        }
        return false;
    }

    private static List<Integer> findCollinearChain(final List<Point2> positions, final int start, final int end) {
        final Point2 a = positions.get(start);
        final Point2 b = positions.get(end);
        final List<SegmentHit> mids = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) {
            if (i == start || i == end) {
                continue;
            }
            final double s = projectOntoSegment(positions.get(i), a, b);
            if (s > SNAP_EPS && s < 1.0 - SNAP_EPS && distToSegment(positions.get(i), a, b) <= SNAP_EPS) {
                mids.add(new SegmentHit(s, i));
            }
        }
        mids.sort(Comparator.comparingDouble(SegmentHit::s));
        final List<Integer> chain = new ArrayList<>(mids.size() + EDGE_ENDPOINTS);
        chain.add(start);
        for (final SegmentHit hit : mids) {
            chain.add(hit.vertexId());
        }
        chain.add(end);
        return chain;
    }

    private static List<Integer> retriangulateLocalRegion(
            final List<Point2> globalPositions,
            final List<Integer> localGlobalIds,
            final List<List<Integer>> globalRings,
            final Set<Long> extraGlobalConstraints) {
        final Map<Integer, Integer> globalToLocal = new HashMap<>(localGlobalIds.size());
        final List<Point2> localPoints = new ArrayList<>(localGlobalIds.size());
        for (int i = 0; i < localGlobalIds.size(); i++) {
            final int g = localGlobalIds.get(i);
            globalToLocal.put(g, i);
            localPoints.add(globalPositions.get(g));
        }

        final List<int[]> localRings = new ArrayList<>(globalRings.size());
        final Set<Long> localConstraintKeys = new LinkedHashSet<>();
        for (final List<Integer> ring : globalRings) {
            final int[] arr = new int[ring.size()];
            for (int i = 0; i < ring.size(); i++) {
                arr[i] = globalToLocal.get(ring.get(i));
            }
            localRings.add(arr);
            for (int i = 0; i < arr.length; i++) {
                final int u = arr[i];
                final int v = arr[(i + 1) % arr.length];
                if (u != v) {
                    localConstraintKeys.add(edgeKey(u, v));
                }
            }
        }
        for (final long gk : extraGlobalConstraints) {
            final Integer lu = globalToLocal.get(edgeLo(gk));
            final Integer lv = globalToLocal.get(edgeHi(gk));
            if (lu != null && lv != null && !lu.equals(lv)) {
                localConstraintKeys.add(edgeKey(lu, lv));
            }
        }
        final List<int[]> localConstraints = new ArrayList<>(localConstraintKeys.size());
        for (final long lk : localConstraintKeys) {
            localConstraints.add(new int[] {edgeLo(lk), edgeHi(lk)});
        }

        final ConstrainedDelaunay.Result cdt =
                ConstrainedDelaunay.triangulate(localPoints, localConstraints, null, localRings);
        final List<Integer> localIndices = cdt.triangleIndices();
        final List<Integer> globalIndices = new ArrayList<>(localIndices.size());
        for (int i = 0; i + TRIANGLE_STRIDE <= localIndices.size(); i += TRIANGLE_STRIDE) {
            final int ga = localGlobalIds.get(localIndices.get(i));
            final int gb = localGlobalIds.get(localIndices.get(i + 1));
            final int gc = localGlobalIds.get(localIndices.get(i + 2));
            emitOriented(globalIndices, globalPositions, ga, gb, gc);
        }
        return globalIndices;
    }

    private static List<int[]> extractSubregionDirectedBoundary(
            final List<Integer> triangleIndices, final Set<Integer> subregionTris) {
        // Count directed edges; an interior edge appears in both directions (u->v and v->u)
        final Map<Long, Integer> counts = new LinkedHashMap<>();
        final Map<Long, int[]> firstDir = new LinkedHashMap<>();
        for (final int t : subregionTris) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            recordEdgeCount(counts, firstDir, a, b);
            recordEdgeCount(counts, firstDir, b, c);
            recordEdgeCount(counts, firstDir, c, a);
        }
        final List<int[]> boundary = new ArrayList<>();
        for (final Map.Entry<Long, Integer> entry : counts.entrySet()) {
            if (entry.getValue() == 1) {
                boundary.add(firstDir.get(entry.getKey()));
            }
        }
        return boundary;
    }

    private static List<List<Integer>> traceClosedLoops(final List<int[]> directedEdges) {
        final Map<Integer, Deque<Integer>> outgoing = new LinkedHashMap<>();
        for (final int[] edge : directedEdges) {
            outgoing.computeIfAbsent(edge[0], ignored -> new ArrayDeque<>()).addLast(edge[1]);
        }
        final List<List<Integer>> loops = new ArrayList<>();
        for (final int[] edge : directedEdges) {
            final int start = edge[0];
            final Deque<Integer> startAdj = outgoing.get(start);
            if (startAdj == null || startAdj.isEmpty()) {
                continue;
            }
            final List<Integer> loop = new ArrayList<>();
            int curr = start;
            while (true) {
                final Deque<Integer> adj = outgoing.get(curr);
                if (adj == null || adj.isEmpty()) {
                    break;
                }
                final int next = adj.pollFirst();
                loop.add(curr);
                curr = next;
                if (curr == start) {
                    if (loop.size() >= MIN_VERTICES) {
                        loops.add(loop);
                    }
                    break;
                }
                if (loop.size() > directedEdges.size() + 1) {
                    break;
                }
            }
        }
        return loops;
    }

    private static int getOrCreateEdgeSplit(
            final long edgeKey,
            final int lo,
            final int hi,
            final double t,
            final List<Point2> sourcePositions,
            final List<Point2> sourceUvs,
            final List<Point2> outPos,
            final List<Point2> outUvs,
            final List<VertexProvenance> outProv,
            final Map<Long, List<EdgeSplit>> edgeSplits) {
        final List<EdgeSplit> splits = edgeSplits.computeIfAbsent(edgeKey, ignored -> new ArrayList<>());
        for (final EdgeSplit existing : splits) {
            if (Math.abs(existing.t() - t) <= SNAP_EPS) {
                return existing.vertexId();
            }
        }
        final VertexProvenance prov = new VertexProvenance.EdgeLerp(lo, hi, t);
        final int newId = outPos.size();
        outPos.add(prov.interpolate(sourcePositions));
        outUvs.add(prov.interpolate(sourceUvs));
        outProv.add(prov);
        splits.add(new EdgeSplit(t, newId));
        return newId;
    }

    private static void addAnchorIfInterior(
            final Point2 anchor,
            final double s,
            final List<Point2> sourcePositions,
            final List<Point2> sourceUvs,
            final List<Integer> triangleIndices,
            final List<Point2> outPos,
            final List<Point2> outUvs,
            final List<VertexProvenance> outProv,
            final Map<Integer, List<Integer>> interiorPoints,
            final List<SegmentHit> hits) {
        // Skip if anchor snaps to any already-created vertex
        for (int i = 0; i < outPos.size(); i++) {
            if (distSq(anchor, outPos.get(i)) <= SNAP_EPS * SNAP_EPS) {
                hits.add(new SegmentHit(s, i));
                return;
            }
        }
        final int numTris = triangleIndices.size() / TRIANGLE_STRIDE;
        for (int t = 0; t < numTris; t++) {
            final int a = triangleIndices.get(t * TRIANGLE_STRIDE);
            final int b = triangleIndices.get(t * TRIANGLE_STRIDE + 1);
            final int c = triangleIndices.get(t * TRIANGLE_STRIDE + 2);
            final double[] bary = barycentric(
                    sourcePositions.get(a), sourcePositions.get(b), sourcePositions.get(c), anchor.x(), anchor.y());
            if (bary != null && bary[0] > SNAP_EPS && bary[1] > SNAP_EPS && bary[2] > SNAP_EPS) {
                final VertexProvenance prov = new VertexProvenance.Barycentric(a, b, c, bary[0], bary[1], bary[2]);
                final int newId = outPos.size();
                outPos.add(anchor);
                outUvs.add(prov.interpolate(sourceUvs));
                outProv.add(prov);
                interiorPoints.computeIfAbsent(t, ignored -> new ArrayList<>()).add(newId);
                hits.add(new SegmentHit(s, newId));
                return;
            }
        }
    }

    private static void appendOrderedSplits(
            final List<Integer> target, final int from, final int to, final List<EdgeSplit> splits) {
        if (splits == null || splits.isEmpty()) {
            return;
        }
        final List<EdgeSplit> sorted = new ArrayList<>(splits);
        final boolean forward = from < to;
        sorted.sort(
                (left, right) -> forward ? Double.compare(left.t(), right.t()) : Double.compare(right.t(), left.t()));
        for (final EdgeSplit split : sorted) {
            target.add(split.vertexId());
        }
    }

    private static double[] inverseDistanceWeights(
            final List<Point2> positions, final List<Integer> cluster, final Point2 target) {
        final double[] weights = new double[cluster.size()];
        for (int i = 0; i < cluster.size(); i++) {
            final double d = Math.sqrt(distSq(positions.get(cluster.get(i)), target));
            if (d <= EPS) {
                weights[i] = 1.0;
                return weights;
            }
            weights[i] = 1.0 / d;
        }
        double sum = 0.0;
        for (final double w : weights) {
            sum += w;
        }
        for (int i = 0; i < weights.length; i++) {
            weights[i] /= sum;
        }
        return weights;
    }

    private static void emitOriented(
            final List<Integer> outIndices, final List<Point2> positions, final int a, final int b, final int c) {
        if (a == b || b == c || c == a) {
            return;
        }
        final double area = signedArea(positions.get(a), positions.get(b), positions.get(c));
        if (Math.abs(area) <= MIN_SIGNED_AREA) {
            return;
        }
        if (area > 0.0) {
            outIndices.add(a);
            outIndices.add(b);
            outIndices.add(c);
        } else {
            outIndices.add(a);
            outIndices.add(c);
            outIndices.add(b);
        }
    }

    private static double signedArea(final Point2 a, final Point2 b, final Point2 c) {
        return HALF
                * (((double) b.x() - a.x()) * ((double) c.y() - a.y())
                        - ((double) b.y() - a.y()) * ((double) c.x() - a.x()));
    }

    private static double signedLoopArea(final List<Point2> positions, final List<Integer> loop) {
        double sum = 0.0;
        for (int i = 0; i < loop.size(); i++) {
            final Point2 p0 = positions.get(loop.get(i));
            final Point2 p1 = positions.get(loop.get((i + 1) % loop.size()));
            sum += (double) p0.x() * p1.y() - (double) p1.x() * p0.y();
        }
        return HALF * sum;
    }

    private static List<Integer> reversed(final List<Integer> list) {
        final List<Integer> out = new ArrayList<>(list.size());
        for (int i = list.size() - 1; i >= 0; i--) {
            out.add(list.get(i));
        }
        return out;
    }

    private static double[] barycentric(
            final Point2 a, final Point2 b, final Point2 c, final double px, final double py) {
        final double v0x = (double) b.x() - a.x();
        final double v0y = (double) b.y() - a.y();
        final double v1x = (double) c.x() - a.x();
        final double v1y = (double) c.y() - a.y();
        final double v2x = px - a.x();
        final double v2y = py - a.y();
        final double denom = v0x * v1y - v1x * v0y;
        if (Math.abs(denom) <= MIN_SIGNED_AREA) {
            return null;
        }
        final double wb = (v2x * v1y - v1x * v2y) / denom;
        final double wc = (v0x * v2y - v2x * v0y) / denom;
        final double wa = 1.0 - wb - wc;
        return new double[] {wa, wb, wc};
    }

    private static double[] segmentIntersection(final Point2 p0, final Point2 p1, final Point2 q0, final Point2 q1) {
        final double rX = (double) p1.x() - p0.x();
        final double rY = (double) p1.y() - p0.y();
        final double sX = (double) q1.x() - q0.x();
        final double sY = (double) q1.y() - q0.y();
        final double denom = rX * sY - rY * sX;
        if (Math.abs(denom) <= 1.0e-12) {
            return null;
        }
        final double qpX = (double) q0.x() - p0.x();
        final double qpY = (double) q0.y() - p0.y();
        final double s = (qpX * sY - qpY * sX) / denom;
        final double t = (qpX * rY - qpY * rX) / denom;
        return new double[] {s, t};
    }

    private static double projectOntoSegment(final Point2 p, final Point2 a, final Point2 b) {
        final double dx = (double) b.x() - a.x();
        final double dy = (double) b.y() - a.y();
        final double lenSq = dx * dx + dy * dy;
        if (lenSq <= 1.0e-12) {
            return -1.0;
        }
        return (((double) p.x() - a.x()) * dx + ((double) p.y() - a.y()) * dy) / lenSq;
    }

    private static double distToSegment(final Point2 p, final Point2 a, final Point2 b) {
        final double s = clamp01(projectOntoSegment(p, a, b));
        final double projX = a.x() + s * ((double) b.x() - a.x());
        final double projY = a.y() + s * ((double) b.y() - a.y());
        return Math.hypot(p.x() - projX, p.y() - projY);
    }

    private static double clamp01(final double value) {
        if (value < 0.0) {
            return 0.0;
        }
        if (value > 1.0) {
            return 1.0;
        }
        return value;
    }

    private static double distSq(final Point2 a, final Point2 b) {
        final double dx = (double) a.x() - b.x();
        final double dy = (double) a.y() - b.y();
        return dx * dx + dy * dy;
    }

    private static Result unchangedResult(
            final List<Point2> positions, final List<Point2> uvs, final List<Integer> triangleIndices) {
        final int v = positions.size();
        final int t = triangleIndices.size() / TRIANGLE_STRIDE;
        return new Result(
                positions, uvs, triangleIndices, initialProvenances(v), new TopologySummary(v, v, 0, 0, t, t, 0, 0));
    }

    private static List<VertexProvenance> initialProvenances(final int count) {
        final List<VertexProvenance> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new VertexProvenance.Original(i));
        }
        return list;
    }

    private static void validateInputMesh(
            final List<Point2> positions, final List<Point2> uvs, final List<Integer> triangleIndices) {
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(uvs, "uvs");
        Objects.requireNonNull(triangleIndices, "triangleIndices");
        if (positions.size() != uvs.size()) {
            throw new IllegalArgumentException("positions and uvs must have equal size");
        }
        if (positions.size() < MIN_VERTICES) {
            throw new IllegalArgumentException("mesh must have at least 3 vertices");
        }
        if (positions.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("vertex count exceeds maximum " + MAX_VERTICES);
        }
        if (triangleIndices.isEmpty() || triangleIndices.size() % TRIANGLE_STRIDE != 0) {
            throw new IllegalArgumentException("triangleIndices must be a non-empty multiple of 3");
        }
        for (final Integer idx : triangleIndices) {
            if (idx == null || idx < 0 || idx >= positions.size()) {
                throw new IllegalArgumentException("triangle vertex index out of bounds: " + idx);
            }
        }
    }

    private static void enforceVertexBudget(final int vertexCount) {
        if (vertexCount > MAX_VERTICES) {
            throw new IllegalArgumentException(
                    "topology edit vertex count " + vertexCount + " exceeds maximum " + MAX_VERTICES);
        }
    }

    private static void requireVertexInBounds(final int id, final int size) {
        if (id < 0 || id >= size) {
            throw new IllegalArgumentException("vertex index out of bounds: " + id);
        }
    }

    private static void requireTriangleInBounds(final int id, final int triCount) {
        if (id < 0 || id >= triCount) {
            throw new IllegalArgumentException("triangle index out of bounds: " + id);
        }
    }

    private static void requireFinitePoint(final Point2 p, final String label) {
        if (p == null || !Float.isFinite(p.x()) || !Float.isFinite(p.y())) {
            throw new IllegalArgumentException(label + " must be a finite point");
        }
    }

    private static void recordEdgeCount(
            final Map<Long, Integer> counts, final Map<Long, int[]> directed, final int u, final int v) {
        final long key = edgeKey(u, v);
        counts.merge(key, 1, Integer::sum);
        directed.putIfAbsent(key, new int[] {u, v});
    }

    private static Set<Long> extractUniqueEdges(final List<Integer> indices) {
        final Set<Long> edges = new LinkedHashSet<>();
        for (int i = 0; i + TRIANGLE_STRIDE <= indices.size(); i += TRIANGLE_STRIDE) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            edges.add(edgeKey(a, b));
            edges.add(edgeKey(b, c));
            edges.add(edgeKey(c, a));
        }
        return edges;
    }

    static long edgeKey(final int u, final int v) {
        final int lo = Math.min(u, v);
        final int hi = Math.max(u, v);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }

    static int edgeLo(final long key) {
        return (int) (key >>> 32);
    }

    static int edgeHi(final long key) {
        return (int) key;
    }
}
