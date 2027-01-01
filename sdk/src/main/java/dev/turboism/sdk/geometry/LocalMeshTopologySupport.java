package dev.turboism.sdk.geometry;

import static dev.turboism.sdk.geometry.LocalMeshTopologyKernel.MAX_VERTICES;
import static dev.turboism.sdk.geometry.LocalMeshTopologyKernel.MIN_VERTICES;
import static dev.turboism.sdk.geometry.LocalMeshTopologyKernel.TRIANGLE_STRIDE;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Package-private geometric, topological, and validation helpers for {@link LocalMeshTopologyKernel}. */
final class LocalMeshTopologySupport {

    static final double EPS = 1.0e-6;
    static final double SNAP_EPS = 1.0e-4;
    static final double MIN_SIGNED_AREA = 1.0e-9;
    static final double HALF = 0.5;
    static final int EDGE_ENDPOINTS = 2;

    private LocalMeshTopologySupport() {}

    record EdgeSplit(double t, int vertexId) {}

    record SegmentHit(double s, int vertexId) {}

    record ConnectStep(int addedTriangles, int removedTriangles) {}

    static ConnectStep connectDirectIndexed(
            final List<Point2> positions,
            final ConnectTopologyIndex topology,
            final int startVertex,
            final int endVertex) {
        if (topology.edgeExists(startVertex, endVertex)) {
            return new ConnectStep(0, 0);
        }
        final Point2 p0 = positions.get(startVertex);
        final Point2 p1 = positions.get(endVertex);

        final int[] crossedTris = topology.findCrossedTriangles(positions, startVertex, endVertex, p0, p1);
        if (crossedTris.length == 0) {
            throw new IllegalArgumentException(
                    "Segment (" + startVertex + ", " + endVertex + ") does not pass through mesh interior");
        }
        topology.validateNoBoundaryCrossing(positions, startVertex, endVertex, p0, p1);

        final List<int[]> boundaryEdges = topology.extractSubregionDirectedBoundary(crossedTris);
        final List<List<Integer>> rings = traceClosedLoops(boundaryEdges);
        if (rings.isEmpty()) {
            throw new IllegalArgumentException("Crossed corridor has no closed boundary ring");
        }

        final List<Integer> localGlobalIds = topology.collectUniqueVertices(crossedTris);
        final List<Integer> rebuilt =
                retriangulateLocalRegion(positions, localGlobalIds, rings, Set.of(edgeKey(startVertex, endVertex)));
        if (rebuilt.isEmpty()) {
            throw new IllegalArgumentException("connect failed to retriangulate corridor");
        }

        topology.replaceTriangles(crossedTris, rebuilt);
        return new ConnectStep(rebuilt.size() / TRIANGLE_STRIDE, crossedTris.length);
    }

    static boolean triangleCrossedByChord(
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
        return baryMid != null && baryMid[0] > -SNAP_EPS && baryMid[1] > -SNAP_EPS && baryMid[2] > -SNAP_EPS;
    }

    static List<Integer> findCollinearChain(final List<Point2> positions, final int start, final int end) {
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

    static List<Integer> retriangulateLocalRegion(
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

    static List<int[]> extractSubregionDirectedBoundary(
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

    static List<List<Integer>> traceClosedLoops(final List<int[]> directedEdges) {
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

    static int getOrCreateEdgeSplit(
            final long edgeKey,
            final int lo,
            final int hi,
            final double t,
            final List<Point2> sourcePositions,
            final List<Point2> sourceUvs,
            final List<Point2> outPos,
            final List<Point2> outUvs,
            final List<VertexProvenance> outProv,
            final Map<Long, List<EdgeSplit>> edgeSplits,
            final MeshSpatialGrid spatialGrid) {
        final List<EdgeSplit> splits = edgeSplits.computeIfAbsent(edgeKey, ignored -> new ArrayList<>());
        for (final EdgeSplit existing : splits) {
            if (Math.abs(existing.t() - t) <= SNAP_EPS) {
                return existing.vertexId();
            }
        }
        final VertexProvenance prov = new VertexProvenance.EdgeLerp(lo, hi, t);
        final int newId = outPos.size();
        final Point2 newPos = prov.interpolate(sourcePositions);
        outPos.add(newPos);
        outUvs.add(prov.interpolate(sourceUvs));
        outProv.add(prov);
        if (spatialGrid != null) {
            spatialGrid.addVertex(newId, newPos);
        }
        splits.add(new EdgeSplit(t, newId));
        return newId;
    }

    static void addAnchorIfInterior(
            final Point2 anchor,
            final double s,
            final List<Point2> sourcePositions,
            final List<Point2> sourceUvs,
            final List<Integer> triangleIndices,
            final List<Point2> outPos,
            final List<Point2> outUvs,
            final List<VertexProvenance> outProv,
            final Map<Integer, List<Integer>> interiorPoints,
            final MeshSpatialGrid spatialGrid,
            final List<SegmentHit> hits) {
        // Skip if anchor snaps to any already-created vertex
        final int vertCount =
                spatialGrid != null ? spatialGrid.queryVerticesNearPoint(anchor, SNAP_EPS) : outPos.size();
        for (int k = 0; k < vertCount; k++) {
            final int i = spatialGrid != null ? spatialGrid.candidate(k) : k;
            if (distSq(anchor, outPos.get(i)) <= SNAP_EPS * SNAP_EPS) {
                hits.add(new SegmentHit(s, i));
                return;
            }
        }
        final int triCount = spatialGrid != null
                ? spatialGrid.queryTrianglesAtPoint(anchor)
                : triangleIndices.size() / TRIANGLE_STRIDE;
        for (int k = 0; k < triCount; k++) {
            final int t = spatialGrid != null ? spatialGrid.candidate(k) : k;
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
                if (spatialGrid != null) {
                    spatialGrid.addVertex(newId, anchor);
                }
                interiorPoints.computeIfAbsent(t, ignored -> new ArrayList<>()).add(newId);
                hits.add(new SegmentHit(s, newId));
                return;
            }
        }
    }

    static void appendOrderedSplits(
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

    static double[] inverseDistanceWeights(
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

    static void emitOriented(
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

    static double signedArea(final Point2 a, final Point2 b, final Point2 c) {
        return HALF
                * (((double) b.x() - a.x()) * ((double) c.y() - a.y())
                        - ((double) b.y() - a.y()) * ((double) c.x() - a.x()));
    }

    static double signedLoopArea(final List<Point2> positions, final List<Integer> loop) {
        double sum = 0.0;
        for (int i = 0; i < loop.size(); i++) {
            final Point2 p0 = positions.get(loop.get(i));
            final Point2 p1 = positions.get(loop.get((i + 1) % loop.size()));
            sum += (double) p0.x() * p1.y() - (double) p1.x() * p0.y();
        }
        return HALF * sum;
    }

    static List<Integer> reversed(final List<Integer> list) {
        final List<Integer> out = new ArrayList<>(list.size());
        for (int i = list.size() - 1; i >= 0; i--) {
            out.add(list.get(i));
        }
        return out;
    }

    static double[] barycentric(final Point2 a, final Point2 b, final Point2 c, final double px, final double py) {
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

    static double[] segmentIntersection(final Point2 p0, final Point2 p1, final Point2 q0, final Point2 q1) {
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

    static double projectOntoSegment(final Point2 p, final Point2 a, final Point2 b) {
        final double dx = (double) b.x() - a.x();
        final double dy = (double) b.y() - a.y();
        final double lenSq = dx * dx + dy * dy;
        if (lenSq <= 1.0e-12) {
            return -1.0;
        }
        return (((double) p.x() - a.x()) * dx + ((double) p.y() - a.y()) * dy) / lenSq;
    }

    static double distToSegment(final Point2 p, final Point2 a, final Point2 b) {
        final double s = clamp01(projectOntoSegment(p, a, b));
        final double projX = a.x() + s * ((double) b.x() - a.x());
        final double projY = a.y() + s * ((double) b.y() - a.y());
        return Math.hypot(p.x() - projX, p.y() - projY);
    }

    static double clamp01(final double value) {
        if (value < 0.0) {
            return 0.0;
        }
        if (value > 1.0) {
            return 1.0;
        }
        return value;
    }

    static double distSq(final Point2 a, final Point2 b) {
        final double dx = (double) a.x() - b.x();
        final double dy = (double) a.y() - b.y();
        return dx * dx + dy * dy;
    }

    static LocalMeshTopologyKernel.Result unchangedResult(
            final List<Point2> positions, final List<Point2> uvs, final List<Integer> triangleIndices) {
        final int v = positions.size();
        final int t = triangleIndices.size() / TRIANGLE_STRIDE;
        return new LocalMeshTopologyKernel.Result(
                positions,
                uvs,
                triangleIndices,
                initialProvenances(v),
                new LocalMeshTopologyKernel.TopologySummary(v, v, 0, 0, t, t, 0, 0));
    }

    static List<VertexProvenance> initialProvenances(final int count) {
        final List<VertexProvenance> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new VertexProvenance.Original(i));
        }
        return list;
    }

    static void validateInputMesh(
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

    static void enforceVertexBudget(final int vertexCount) {
        if (vertexCount > MAX_VERTICES) {
            throw new IllegalArgumentException(
                    "topology edit vertex count " + vertexCount + " exceeds maximum " + MAX_VERTICES);
        }
    }

    static void requireVertexInBounds(final int id, final int size) {
        if (id < 0 || id >= size) {
            throw new IllegalArgumentException("vertex index out of bounds: " + id);
        }
    }

    static void requireTriangleInBounds(final int id, final int triCount) {
        if (id < 0 || id >= triCount) {
            throw new IllegalArgumentException("triangle index out of bounds: " + id);
        }
    }

    static void requireFinitePoint(final Point2 p, final String label) {
        if (p == null || !Float.isFinite(p.x()) || !Float.isFinite(p.y())) {
            throw new IllegalArgumentException(label + " must be a finite point");
        }
    }

    static void recordEdgeCount(
            final Map<Long, Integer> counts, final Map<Long, int[]> directed, final int u, final int v) {
        final long key = edgeKey(u, v);
        counts.merge(key, 1, Integer::sum);
        directed.putIfAbsent(key, new int[] {u, v});
    }

    static Set<Long> extractUniqueEdges(final List<Integer> indices) {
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

    static LocalMeshTopologyKernel.Result localRetriangulate(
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
            final Set<Integer> vSet = new java.util.HashSet<>();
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

        final List<Integer> outIndices = new ArrayList<>(triangleIndices.size());
        for (int t = 0; t < origTris; t++) {
            if (!selected.contains(t)) {
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE));
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE + 1));
                outIndices.add(triangleIndices.get(t * TRIANGLE_STRIDE + 2));
            }
        }
        outIndices.addAll(rebuilt);

        return new LocalMeshTopologyKernel.Result(
                positions,
                uvs,
                outIndices,
                initialProvenances(origVerts),
                new LocalMeshTopologyKernel.TopologySummary(
                        origVerts,
                        origVerts,
                        0,
                        0,
                        origTris,
                        outIndices.size() / TRIANGLE_STRIDE,
                        rebuilt.size() / TRIANGLE_STRIDE,
                        selected.size()));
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
