package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Invocation-scoped incremental topology index for {@link LocalMeshTopologyKernel#connect}.
 *
 * <p>Maintains edge owner counts, the boundary edge set, and vertex-to-incident-triangle adjacency
 * across all steps of a collinear {@code connect()} chain, updating only removed corridor triangles
 * and newly retriangulated triangles per step.</p>
 */
final class ConnectTopologyIndex {

    private static final double EPS = 1.0e-6;
    private static final double SNAP_EPS = 1.0e-4;
    private static final int INITIAL_BAG_CAPACITY = 8;

    private int[] triA;
    private int[] triB;
    private int[] triC;
    private boolean[] triAlive;
    private int triCount;
    private int aliveTriCount;

    private final Map<Long, Integer> edgeOwnerCounts;
    private final Set<Long> boundaryEdges;
    private final IntBag[] vertexToTris;

    private int[] triStamp;
    private int currentStamp;
    private int[] bfsQueue;

    private static final class IntBag {
        int[] data = new int[INITIAL_BAG_CAPACITY];
        int size;

        void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = value;
        }

        void removeValue(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    data[i] = data[--size];
                    return;
                }
            }
        }
    }

    ConnectTopologyIndex(final int vertexCount, final List<Integer> triangleIndices) {
        final int initialTris = triangleIndices.size() / LocalMeshTopologyKernel.TRIANGLE_STRIDE;
        final int capacity = Math.max(initialTris + 64, 64);
        this.triA = new int[capacity];
        this.triB = new int[capacity];
        this.triC = new int[capacity];
        this.triAlive = new boolean[capacity];
        this.triStamp = new int[capacity];
        this.bfsQueue = new int[Math.max(initialTris, 64)];

        this.edgeOwnerCounts = new HashMap<>(Math.max(initialTris * 2, 16));
        this.boundaryEdges = new HashSet<>();
        this.vertexToTris = new IntBag[vertexCount];
        for (int v = 0; v < vertexCount; v++) {
            this.vertexToTris[v] = new IntBag();
        }

        for (int t = 0; t < initialTris; t++) {
            final int base = t * LocalMeshTopologyKernel.TRIANGLE_STRIDE;
            addTriangle(triangleIndices.get(base), triangleIndices.get(base + 1), triangleIndices.get(base + 2));
        }
    }

    boolean edgeExists(final int u, final int v) {
        return edgeOwnerCounts.containsKey(LocalMeshTopologyKernel.edgeKey(u, v));
    }

    /**
     * Finds all alive triangles crossed by the open chord {@code (startVertex, endVertex)} in
     * deterministic ascending triangle-slot order.
     */
    int[] findCrossedTriangles(
            final List<Point2> positions,
            final int startVertex,
            final int endVertex,
            final Point2 p0,
            final Point2 p1) {
        final int stamp = nextStamp();
        int qHead = 0;
        int qTail = 0;

        // Seed BFS with triangles incident to startVertex and endVertex
        final IntBag startTris = vertexToTris[startVertex];
        for (int i = 0; i < startTris.size; i++) {
            final int t = startTris.data[i];
            if (triAlive[t] && triStamp[t] != stamp) {
                triStamp[t] = stamp;
                qTail = enqueue(qTail, t);
            }
        }
        final IntBag endTris = vertexToTris[endVertex];
        for (int i = 0; i < endTris.size; i++) {
            final int t = endTris.data[i];
            if (triAlive[t] && triStamp[t] != stamp) {
                triStamp[t] = stamp;
                qTail = enqueue(qTail, t);
            }
        }

        int[] crossed = new int[16];
        int crossedCount = 0;

        while (qHead < qTail) {
            final int t = bfsQueue[qHead++];
            final int a = triA[t];
            final int b = triB[t];
            final int c = triC[t];
            if (!LocalMeshTopologyKernel.triangleCrossedByChord(positions, a, b, c, startVertex, endVertex, p0, p1)) {
                continue;
            }
            if (crossedCount == crossed.length) {
                crossed = Arrays.copyOf(crossed, crossed.length * 2);
            }
            crossed[crossedCount++] = t;

            // Expand to all edge-adjacent alive triangles sharing any edge with t
            qTail = enqueueEdgeNeighbors(a, b, stamp, qTail);
            qTail = enqueueEdgeNeighbors(b, c, stamp, qTail);
            qTail = enqueueEdgeNeighbors(c, a, stamp, qTail);
        }

        if (crossedCount == 0) {
            // Fallback full scan on the rare error/disconnected path to preserve exact exception semantics
            for (int t = 0; t < triCount; t++) {
                if (!triAlive[t] || triStamp[t] == stamp) {
                    continue;
                }
                if (LocalMeshTopologyKernel.triangleCrossedByChord(
                        positions, triA[t], triB[t], triC[t], startVertex, endVertex, p0, p1)) {
                    if (crossedCount == crossed.length) {
                        crossed = Arrays.copyOf(crossed, crossed.length * 2);
                    }
                    crossed[crossedCount++] = t;
                }
            }
        }

        final int[] result = Arrays.copyOf(crossed, crossedCount);
        if (result.length > 1) {
            Arrays.sort(result);
        }
        return result;
    }

    /**
     * Throws {@link IllegalArgumentException} if the open chord properly intersects any current
     * mesh boundary edge.
     */
    void validateNoBoundaryCrossing(
            final List<Point2> positions,
            final int startVertex,
            final int endVertex,
            final Point2 p0,
            final Point2 p1) {
        final double segMinX = Math.min(p0.x(), p1.x()) - EPS;
        final double segMaxX = Math.max(p0.x(), p1.x()) + EPS;
        final double segMinY = Math.min(p0.y(), p1.y()) - EPS;
        final double segMaxY = Math.max(p0.y(), p1.y()) + EPS;

        for (final long ek : boundaryEdges) {
            final int u = LocalMeshTopologyKernel.edgeLo(ek);
            final int v = LocalMeshTopologyKernel.edgeHi(ek);
            if (u == startVertex || u == endVertex || v == startVertex || v == endVertex) {
                continue;
            }
            final Point2 pu = positions.get(u);
            final Point2 pv = positions.get(v);
            if (Math.max(pu.x(), pv.x()) < segMinX
                    || Math.min(pu.x(), pv.x()) > segMaxX
                    || Math.max(pu.y(), pv.y()) < segMinY
                    || Math.min(pu.y(), pv.y()) > segMaxY) {
                continue;
            }
            final double[] st = LocalMeshTopologyKernel.segmentIntersection(p0, p1, pu, pv);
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

    List<int[]> extractSubregionDirectedBoundary(final int[] subregionTris) {
        final Map<Long, Integer> counts = new LinkedHashMap<>();
        final Map<Long, int[]> firstDir = new LinkedHashMap<>();
        for (final int t : subregionTris) {
            final int a = triA[t];
            final int b = triB[t];
            final int c = triC[t];
            recordDirectedEdge(counts, firstDir, a, b);
            recordDirectedEdge(counts, firstDir, b, c);
            recordDirectedEdge(counts, firstDir, c, a);
        }
        final List<int[]> boundary = new ArrayList<>();
        for (final Map.Entry<Long, Integer> entry : counts.entrySet()) {
            if (entry.getValue() == 1) {
                boundary.add(firstDir.get(entry.getKey()));
            }
        }
        return boundary;
    }

    List<Integer> collectUniqueVertices(final int[] subregionTris) {
        final List<Integer> localGlobalIds = new ArrayList<>(subregionTris.length + 2);
        final Set<Integer> localSet = new LinkedHashSet<>();
        for (final int t : subregionTris) {
            if (localSet.add(triA[t])) localGlobalIds.add(triA[t]);
            if (localSet.add(triB[t])) localGlobalIds.add(triB[t]);
            if (localSet.add(triC[t])) localGlobalIds.add(triC[t]);
        }
        return localGlobalIds;
    }

    void replaceTriangles(final int[] removedTris, final List<Integer> rebuiltFlatIndices) {
        for (final int t : removedTris) {
            removeTriangle(t);
        }
        for (int i = 0;
                i + LocalMeshTopologyKernel.TRIANGLE_STRIDE <= rebuiltFlatIndices.size();
                i += LocalMeshTopologyKernel.TRIANGLE_STRIDE) {
            addTriangle(rebuiltFlatIndices.get(i), rebuiltFlatIndices.get(i + 1), rebuiltFlatIndices.get(i + 2));
        }
    }

    List<Integer> toTriangleIndices() {
        final List<Integer> out = new ArrayList<>(aliveTriCount * LocalMeshTopologyKernel.TRIANGLE_STRIDE);
        for (int t = 0; t < triCount; t++) {
            if (triAlive[t]) {
                out.add(triA[t]);
                out.add(triB[t]);
                out.add(triC[t]);
            }
        }
        return out;
    }

    private void addTriangle(final int a, final int b, final int c) {
        if (triCount == triA.length) {
            final int nextCap = triA.length * 2;
            triA = Arrays.copyOf(triA, nextCap);
            triB = Arrays.copyOf(triB, nextCap);
            triC = Arrays.copyOf(triC, nextCap);
            triAlive = Arrays.copyOf(triAlive, nextCap);
            triStamp = Arrays.copyOf(triStamp, nextCap);
        }
        final int t = triCount++;
        triA[t] = a;
        triB[t] = b;
        triC[t] = c;
        triAlive[t] = true;
        aliveTriCount++;

        vertexToTris[a].add(t);
        vertexToTris[b].add(t);
        vertexToTris[c].add(t);

        incrementEdge(a, b);
        incrementEdge(b, c);
        incrementEdge(c, a);
    }

    private void removeTriangle(final int t) {
        if (!triAlive[t]) {
            return;
        }
        triAlive[t] = false;
        aliveTriCount--;

        final int a = triA[t];
        final int b = triB[t];
        final int c = triC[t];

        vertexToTris[a].removeValue(t);
        vertexToTris[b].removeValue(t);
        vertexToTris[c].removeValue(t);

        decrementEdge(a, b);
        decrementEdge(b, c);
        decrementEdge(c, a);
    }

    private void incrementEdge(final int u, final int v) {
        final long ek = LocalMeshTopologyKernel.edgeKey(u, v);
        final int prev = edgeOwnerCounts.getOrDefault(ek, 0);
        final int next = prev + 1;
        edgeOwnerCounts.put(ek, next);
        if (next == 1) {
            boundaryEdges.add(ek);
        } else if (prev == 1) {
            boundaryEdges.remove(ek);
        }
    }

    private void decrementEdge(final int u, final int v) {
        final long ek = LocalMeshTopologyKernel.edgeKey(u, v);
        final int prev = edgeOwnerCounts.getOrDefault(ek, 0);
        final int next = prev - 1;
        if (next <= 0) {
            edgeOwnerCounts.remove(ek);
            boundaryEdges.remove(ek);
        } else {
            edgeOwnerCounts.put(ek, next);
            if (next == 1) {
                boundaryEdges.add(ek);
            }
        }
    }

    private int enqueueEdgeNeighbors(final int u, final int v, final int stamp, int qTail) {
        final IntBag bagU = vertexToTris[u];
        final IntBag bagV = vertexToTris[v];
        final IntBag smaller = bagU.size <= bagV.size ? bagU : bagV;
        final int other = bagU.size <= bagV.size ? v : u;
        for (int i = 0; i < smaller.size; i++) {
            final int nt = smaller.data[i];
            if (!triAlive[nt] || triStamp[nt] == stamp) {
                continue;
            }
            if (triA[nt] == other || triB[nt] == other || triC[nt] == other) {
                triStamp[nt] = stamp;
                qTail = enqueue(qTail, nt);
            }
        }
        return qTail;
    }

    private int enqueue(final int qTail, final int triId) {
        if (qTail == bfsQueue.length) {
            bfsQueue = Arrays.copyOf(bfsQueue, bfsQueue.length * 2);
        }
        bfsQueue[qTail] = triId;
        return qTail + 1;
    }

    private int nextStamp() {
        currentStamp++;
        if (currentStamp == Integer.MAX_VALUE) {
            Arrays.fill(triStamp, 0);
            currentStamp = 1;
        }
        return currentStamp;
    }

    private static void recordDirectedEdge(
            final Map<Long, Integer> counts, final Map<Long, int[]> firstDir, final int u, final int v) {
        final long key = LocalMeshTopologyKernel.edgeKey(u, v);
        counts.merge(key, 1, Integer::sum);
        firstDir.putIfAbsent(key, new int[] {u, v});
    }
}
