package dev.turboism.sdk.geometry;

import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.EDGE_ENDPOINTS;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.EPS;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.HALF;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.SNAP_EPS;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.addAnchorIfInterior;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.appendOrderedSplits;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.clamp01;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.connectDirectIndexed;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.distSq;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.distToSegment;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.emitOriented;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.enforceVertexBudget;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.extractSubregionDirectedBoundary;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.extractUniqueEdges;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.findCollinearChain;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.getOrCreateEdgeSplit;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.initialProvenances;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.inverseDistanceWeights;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.projectOntoSegment;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.recordEdgeCount;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.requireFinitePoint;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.requireTriangleInBounds;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.requireVertexInBounds;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.retriangulateLocalRegion;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.reversed;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.signedLoopArea;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.traceClosedLoops;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.unchangedResult;
import static dev.turboism.sdk.geometry.LocalMeshTopologySupport.validateInputMesh;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.geometry.LocalMeshTopologySupport.ConnectStep;
import dev.turboism.sdk.geometry.LocalMeshTopologySupport.EdgeSplit;
import dev.turboism.sdk.geometry.LocalMeshTopologySupport.SegmentHit;
import java.util.ArrayList;
import java.util.Comparator;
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
        final boolean useSpatial = positions != null
                && polyline != null
                && MeshSpatialGrid.shouldUse(positions.size(), polyline.size() - 1);
        return knife(positions, uvs, triangleIndices, polyline, useSpatial);
    }

    static Result knife(
            final List<Point2> positions,
            final List<Point2> uvs,
            final List<Integer> triangleIndices,
            final List<Point2> polyline,
            final boolean useSpatialIndex) {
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

        // Collect all unique mesh edges in deterministic insertion order
        final long[] edgeKeys = MeshSpatialGrid.toEdgeKeys(extractUniqueEdges(triangleIndices));
        final MeshSpatialGrid spatialGrid =
                useSpatialIndex ? new MeshSpatialGrid(positions, triangleIndices, edgeKeys) : null;

        // Process each polyline segment
        for (int segIdx = 0; segIdx + 1 < polyline.size(); segIdx++) {
            final Point2 p0 = polyline.get(segIdx);
            final Point2 p1 = polyline.get(segIdx + 1);
            if (distSq(p0, p1) <= EPS * EPS) {
                continue;
            }
            final List<SegmentHit> hits = new ArrayList<>();

            // 1. Check existing vertices lying on the segment
            final int vertCount = spatialGrid != null
                    ? spatialGrid.queryOriginalVerticesAlongSegment(p0, p1, origVerts, SNAP_EPS + EPS)
                    : origVerts;
            for (int i = 0; i < vertCount; i++) {
                final int v = spatialGrid != null ? spatialGrid.candidate(i) : i;
                final double s = projectOntoSegment(outPos.get(v), p0, p1);
                if (s >= -SNAP_EPS && s <= 1.0 + SNAP_EPS && distToSegment(outPos.get(v), p0, p1) <= SNAP_EPS) {
                    hits.add(new SegmentHit(clamp01(s), v));
                }
            }

            // 2. Check intersections with existing mesh edges
            final int edgeCount = spatialGrid != null ? spatialGrid.queryEdgesAlongSegment(p0, p1) : edgeKeys.length;
            for (int i = 0; i < edgeCount; i++) {
                final long ek = edgeKeys[spatialGrid != null ? spatialGrid.candidate(i) : i];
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
                    vertexId = getOrCreateEdgeSplit(
                            ek, lo, hi, t, positions, uvs, outPos, outUvs, outProv, edgeSplits, spatialGrid);
                }
                hits.add(new SegmentHit(clamp01(s), vertexId));
            }

            // 3. Check polyline endpoints falling strictly inside a triangle
            addAnchorIfInterior(
                    p0,
                    0.0,
                    positions,
                    uvs,
                    triangleIndices,
                    outPos,
                    outUvs,
                    outProv,
                    interiorPoints,
                    spatialGrid,
                    hits);
            addAnchorIfInterior(
                    p1,
                    1.0,
                    positions,
                    uvs,
                    triangleIndices,
                    outPos,
                    outUvs,
                    outProv,
                    interiorPoints,
                    spatialGrid,
                    hits);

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
        final ConnectTopologyIndex topology = new ConnectTopologyIndex(origVerts, triangleIndices);
        int totalAddedTris = 0;
        int totalRemovedTris = 0;
        for (int i = 0; i + 1 < chain.size(); i++) {
            final ConnectStep step = connectDirectIndexed(positions, topology, chain.get(i), chain.get(i + 1));
            totalAddedTris += step.addedTriangles();
            totalRemovedTris += step.removedTriangles();
        }
        final List<Integer> currentIndices = topology.toTriangleIndices();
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

    // ---- Package-private delegates to LocalMeshTopologySupport ----

    static boolean triangleCrossedByChord(
            final List<Point2> positions,
            final int a,
            final int b,
            final int c,
            final int startVertex,
            final int endVertex,
            final Point2 p0,
            final Point2 p1) {
        return LocalMeshTopologySupport.triangleCrossedByChord(positions, a, b, c, startVertex, endVertex, p0, p1);
    }

    static double[] segmentIntersection(final Point2 p0, final Point2 p1, final Point2 q0, final Point2 q1) {
        return LocalMeshTopologySupport.segmentIntersection(p0, p1, q0, q1);
    }

    static long edgeKey(final int u, final int v) {
        return LocalMeshTopologySupport.edgeKey(u, v);
    }

    static int edgeLo(final long key) {
        return LocalMeshTopologySupport.edgeLo(key);
    }

    static int edgeHi(final long key) {
        return LocalMeshTopologySupport.edgeHi(key);
    }
}
