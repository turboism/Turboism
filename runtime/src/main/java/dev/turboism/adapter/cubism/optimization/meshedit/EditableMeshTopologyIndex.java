package dev.turboism.adapter.cubism.optimization.meshedit;

import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.COORD_LOAD_COUNT;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.EDGE_HANDLES;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.EMPTY_LONG_KEY;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.EMPTY_SLOT;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.FULL_BUILD_COUNT;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.LOAD_FACTOR_DEN;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.LOAD_FACTOR_NUM;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.LOW_INT_MASK;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.PACK_SHIFT;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.POINT_HANDLES;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.UTIL_EPSILON;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.UTIL_RAD_TO_DEG;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.angleBetween;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.computePointDigest;
import static dev.turboism.adapter.cubism.optimization.meshedit.EditableMeshTopologyOptimizer.tableCapacity;

import java.util.Arrays;
import java.util.List;

/**
 * Per-mesh indexed edge, UID, adjacency, coordinate, and spatial cross-grid structure used by
 * {@link EditableMeshTopologyOptimizer}.
 */
final class EditableMeshTopologyIndex {

    private static final int INITIAL_CELL_CAP = 4;
    private static final int INITIAL_ADJ_CAP = 4;
    static final int MIN_EDGES_FOR_CROSS_GRID = 24;
    private static final int MAX_CELLS_PER_EDGE = 32;
    private static final int INITIAL_EDGE_BUF = 32;
    private static final double MIN_CELL_SPAN = 1.0e-5;
    private static final double GRID_MARGIN_RATIO = 1.0e-4;
    private static final double GRID_MIN_MARGIN = 1.0e-5;
    private static final double HALF = 0.5;

    int edgeVer;
    int edgeCount;
    final int pointCount;
    final Object firstPointObj;
    final Object lastPointObj;

    Object[] edgeObjects;
    int[] edgeU;
    int[] edgeV;
    boolean[] edgeIsAuto;
    boolean[] edgeIsTri;
    boolean[] edgeIsUserTri;

    float[] pointX;
    float[] pointY;
    int coordPosVer = Integer.MIN_VALUE;
    long coordPointDigest;
    long coordMutationEpoch;
    boolean coordEpochTrusted;
    boolean coordinatesLoaded;

    private long[] orderedEdgeKeys;
    private int[] orderedFirstIdx;
    private int[] orderedNonTriFirstIdx;
    private int orderedMask;
    private int orderedUsed;

    private long[] uidKeys;
    private int[] uidPointIdx;
    private int uidMask;

    private int[][] nonAutoIncidentEdges;
    private int[] nonAutoDegree;

    int nonAutoCount;
    int[] nonAutoOriginalIndices;
    int nonAutoGridCount;
    private int gridPosVer = Integer.MIN_VALUE;
    private long gridPointDigest;
    private double gMinX;
    private double gMaxX;
    private double gMinY;
    private double gMaxY;
    private int gridW;
    private int gridH;
    private double invCellW;
    private double invCellH;
    private int[][] gridCells;
    private int[] gridCellLens;
    private int[] gridOverflow;
    private int gridOverflowLen;

    private EditableMeshTopologyIndex(
            final int edgeVer,
            final int edgeCount,
            final int pointCount,
            final Object firstPointObj,
            final Object lastPointObj,
            final Object[] edgeObjects,
            final int[] edgeU,
            final int[] edgeV,
            final boolean[] edgeIsAuto,
            final boolean[] edgeIsTri,
            final boolean[] edgeIsUserTri) {
        this.edgeVer = edgeVer;
        this.edgeCount = edgeCount;
        this.pointCount = pointCount;
        this.firstPointObj = firstPointObj;
        this.lastPointObj = lastPointObj;
        this.edgeObjects = edgeObjects;
        this.edgeU = edgeU;
        this.edgeV = edgeV;
        this.edgeIsAuto = edgeIsAuto;
        this.edgeIsTri = edgeIsTri;
        this.edgeIsUserTri = edgeIsUserTri;
    }

    static EditableMeshTopologyIndex build(
            final List<?> points,
            final List<?> edges,
            final int edgeVer,
            final int posVer,
            final long mutationEpoch,
            final boolean loadCoordinates,
            final boolean buildGrid)
            throws Throwable {
        FULL_BUILD_COUNT.incrementAndGet();
        final int pCount = points.size();
        final int eCount = edges.size();
        final Object firstPt = pCount > 0 ? points.get(0) : null;
        final Object lastPt = pCount > 0 ? points.get(pCount - 1) : null;

        final long[] uids = new long[pCount];
        EditableMeshTopologySupport.PointHandles ph = null;
        for (int p = 0; p < pCount; p++) {
            final Object pt = points.get(p);
            if (ph == null) {
                ph = POINT_HANDLES.get(pt.getClass());
            }
            uids[p] = (long) ph.getUid.invokeExact(pt);
        }

        final int edgeCap = Math.max(INITIAL_EDGE_BUF, eCount + INITIAL_EDGE_BUF);
        final Object[] eObjs = new Object[edgeCap];
        final int[] eU = new int[edgeCap];
        final int[] eV = new int[edgeCap];
        final boolean[] eAuto = new boolean[edgeCap];
        final boolean[] eTri = new boolean[edgeCap];
        final boolean[] eUser = new boolean[edgeCap];
        EditableMeshTopologySupport.EdgeHandles eh = null;
        int nonAuto = 0;
        for (int e = 0; e < eCount; e++) {
            final Object edge = edges.get(e);
            if (eh == null) {
                eh = EDGE_HANDLES.get(edge.getClass());
            }
            eObjs[e] = edge;
            eU[e] = (int) eh.index1.invokeExact(edge);
            eV[e] = (int) eh.index2.invokeExact(edge);
            final Object typeObj = eh.type.invokeExact(edge);
            final boolean isAuto = typeObj == eh.autoEnum;
            final boolean isUser = typeObj == eh.userEnum;
            eAuto[e] = isAuto;
            eUser[e] = isUser;
            eTri[e] = isAuto || isUser;
            if (!isAuto) {
                nonAuto++;
            }
        }

        final EditableMeshTopologyIndex index = new EditableMeshTopologyIndex(
                edgeVer, eCount, pCount, firstPt, lastPt, eObjs, eU, eV, eAuto, eTri, eUser);
        index.nonAutoCount = nonAuto;
        index.buildUidTable(uids);
        index.rebuildEdgeTables();
        if (loadCoordinates || buildGrid) {
            index.ensureCoordinatesAndGrid(points, posVer, mutationEpoch, buildGrid);
        }
        return index;
    }

    boolean matchesTopology(
            final int currentEdgeVer, final int allowedEdgeVerDelta, final List<?> edges, final List<?> points) {
        final boolean edgeVerMatches = currentEdgeVer == this.edgeVer
                || (allowedEdgeVerDelta > 0 && currentEdgeVer == this.edgeVer + allowedEdgeVerDelta);
        if (!edgeVerMatches || this.edgeCount != edges.size() || this.pointCount != points.size()) {
            return false;
        }
        if (this.edgeCount > 0) {
            final int mid = this.edgeCount >>> 1;
            if (edges.get(0) != edgeObjects[0]
                    || edges.get(mid) != edgeObjects[mid]
                    || edges.get(this.edgeCount - 1) != edgeObjects[this.edgeCount - 1]) {
                return false;
            }
        }
        if (this.pointCount > 0) {
            if (points.get(0) != firstPointObj || points.get(this.pointCount - 1) != lastPointObj) {
                return false;
            }
        }
        return true;
    }

    void advanceCoordEpochIfUnchanged(final long prevEpoch, final long nextEpoch) {
        if (coordEpochTrusted && coordMutationEpoch == prevEpoch) {
            coordMutationEpoch = nextEpoch;
        }
    }

    void ensureCoordinatesAndGrid(
            final List<?> points, final int posVer, final long mutationEpoch, final boolean needSpatialGrid)
            throws Throwable {
        final boolean epochActive = MeshEditTopologyPatcher.isEditableMeshPatched();
        boolean coordsChanged = !coordinatesLoaded || coordPosVer != posVer;
        boolean digestKnown = false;
        long currentDigest = coordPointDigest;
        if (!coordsChanged) {
            if (epochActive && coordEpochTrusted) {
                if (coordMutationEpoch != mutationEpoch) {
                    coordsChanged = true;
                }
            } else {
                currentDigest = computePointDigest(points);
                digestKnown = true;
                if (currentDigest != coordPointDigest) {
                    coordsChanged = true;
                }
            }
        }
        if (coordsChanged) {
            COORD_LOAD_COUNT.incrementAndGet();
            if (pointX == null || pointX.length < pointCount) {
                pointX = new float[pointCount];
                pointY = new float[pointCount];
            }
            long hash = digestKnown ? currentDigest : (pointCount == 0 ? 0L : MeshArrayFingerprint.mix(pointCount));
            EditableMeshTopologySupport.PointHandles ph = null;
            for (int p = 0; p < pointCount; p++) {
                final Object pt = points.get(p);
                if (ph == null) {
                    ph = POINT_HANDLES.get(pt.getClass());
                }
                final float x = (float) ph.getX.invokeExact(pt);
                final float y = (float) ph.getY.invokeExact(pt);
                pointX[p] = x;
                pointY[p] = y;
                if (!digestKnown) {
                    hash = MeshArrayFingerprint.mixPoint(hash, x, y, (long) ph.getUid.invokeExact(pt));
                }
            }
            coordPosVer = posVer;
            coordPointDigest = hash;
            coordMutationEpoch = mutationEpoch;
            coordEpochTrusted = epochActive;
            coordinatesLoaded = true;
            gridCells = null;
        }
        if (needSpatialGrid && (gridCells == null || gridPosVer != posVer || gridPointDigest != coordPointDigest)) {
            buildCrossGrid(posVer, coordPointDigest);
        }
    }

    boolean tryAppendOrRefreshEdge(final List<?> edges, final int newEdgeVer, final int index) throws Throwable {
        if (index < edgeCount && edges.size() == edgeCount) {
            return tryRefreshEdge(edges, newEdgeVer, index);
        }
        if (index != edgeCount || edges.size() != edgeCount + 1) {
            return false;
        }
        final Object edge = edges.get(index);
        final EditableMeshTopologySupport.EdgeHandles eh = EDGE_HANDLES.get(edge.getClass());
        final int u = (int) eh.index1.invokeExact(edge);
        final int v = (int) eh.index2.invokeExact(edge);
        final Object typeObj = eh.type.invokeExact(edge);
        final boolean isAuto = typeObj == eh.autoEnum;
        final boolean isUser = typeObj == eh.userEnum;
        final boolean isTri = isAuto || isUser;
        if (index >= edgeObjects.length) {
            final int nextCap = Math.max(edgeObjects.length << 1, index + 1);
            edgeObjects = Arrays.copyOf(edgeObjects, nextCap);
            edgeU = Arrays.copyOf(edgeU, nextCap);
            edgeV = Arrays.copyOf(edgeV, nextCap);
            edgeIsAuto = Arrays.copyOf(edgeIsAuto, nextCap);
            edgeIsTri = Arrays.copyOf(edgeIsTri, nextCap);
            edgeIsUserTri = Arrays.copyOf(edgeIsUserTri, nextCap);
        }
        edgeObjects[index] = edge;
        edgeU[index] = u;
        edgeV[index] = v;
        edgeIsAuto[index] = isAuto;
        edgeIsTri[index] = isTri;
        edgeIsUserTri[index] = isUser;
        edgeCount++;
        edgeVer = newEdgeVer;
        insertOrderedEdgeEntry(u, v, index, isTri);
        if (!isAuto) {
            nonAutoCount++;
            if (nonAutoIncidentEdges != null) {
                appendAdjacencyVertex(u, index);
                if (v != u) {
                    appendAdjacencyVertex(v, index);
                }
            }
            if (gridCells != null && !tryInsertNonAutoIntoGrid(index, u, v)) {
                gridCells = null;
            }
        }
        return true;
    }

    boolean tryRefreshEdge(final List<?> edges, final int newEdgeVer, final int index) throws Throwable {
        if (index < 0 || index >= edgeCount || edges.size() != edgeCount) {
            return false;
        }
        final Object edge = edges.get(index);
        final EditableMeshTopologySupport.EdgeHandles eh = EDGE_HANDLES.get(edge.getClass());
        final int u = (int) eh.index1.invokeExact(edge);
        final int v = (int) eh.index2.invokeExact(edge);
        if (u != edgeU[index] || v != edgeV[index]) {
            return false;
        }
        final Object typeObj = eh.type.invokeExact(edge);
        final boolean isAuto = typeObj == eh.autoEnum;
        final boolean isUser = typeObj == eh.userEnum;
        final boolean isTri = isAuto || isUser;
        final boolean wasAuto = edgeIsAuto[index];
        final boolean wasTri = edgeIsTri[index];
        edgeObjects[index] = edge;
        edgeIsAuto[index] = isAuto;
        edgeIsUserTri[index] = isUser;
        edgeIsTri[index] = isTri;
        edgeVer = newEdgeVer;
        if (wasTri && !isTri) {
            updateOrderedNonTriIdx(u, v, index);
        } else if (!wasTri && isTri) {
            rebuildEdgeTables();
        }
        if (wasAuto != isAuto) {
            nonAutoCount += isAuto ? -1 : 1;
            nonAutoIncidentEdges = null;
            nonAutoDegree = null;
            gridCells = null;
        }
        return true;
    }

    private void appendAdjacencyVertex(final int vertex, final int edgeIdx) {
        if (vertex < 0 || vertex >= pointCount) {
            return;
        }
        final int deg = nonAutoDegree[vertex];
        int[] bucket = nonAutoIncidentEdges[vertex];
        if (bucket.length == 0) {
            bucket = new int[INITIAL_ADJ_CAP];
            nonAutoIncidentEdges[vertex] = bucket;
        } else if (deg == bucket.length) {
            bucket = Arrays.copyOf(bucket, bucket.length << 1);
            nonAutoIncidentEdges[vertex] = bucket;
        }
        bucket[deg] = edgeIdx;
        nonAutoDegree[vertex] = deg + 1;
    }

    private boolean tryInsertNonAutoIntoGrid(final int edgeIdx, final int u, final int v) {
        if (!coordinatesLoaded || u < 0 || u >= pointCount || v < 0 || v >= pointCount) {
            return false;
        }
        final float ux = pointX[u];
        final float uy = pointY[u];
        final float vx = pointX[v];
        final float vy = pointY[v];
        if (!Float.isFinite(ux) || !Float.isFinite(uy) || !Float.isFinite(vx) || !Float.isFinite(vy)) {
            return false;
        }
        final double eMinX = Math.min(ux, vx);
        final double eMaxX = Math.max(ux, vx);
        final double eMinY = Math.min(uy, vy);
        final double eMaxY = Math.max(uy, vy);
        if (eMinX < gMinX || eMaxX > gMaxX || eMinY < gMinY || eMaxY > gMaxY) {
            return false;
        }
        if (nonAutoGridCount == nonAutoOriginalIndices.length) {
            nonAutoOriginalIndices = Arrays.copyOf(
                    nonAutoOriginalIndices, Math.max(INITIAL_EDGE_BUF, nonAutoOriginalIndices.length << 1));
        }
        final int k = nonAutoGridCount++;
        nonAutoOriginalIndices[k] = edgeIdx;

        final double segMargin =
                Math.max(GRID_MIN_MARGIN, Math.hypot(vx - ux, vy - uy) * GRID_MARGIN_RATIO + UTIL_EPSILON * 2.0);
        final int c0 = clampCell((int) Math.floor((eMinX - segMargin - gMinX) * invCellW), gridW);
        final int c1 = clampCell((int) Math.floor((eMaxX + segMargin - gMinX) * invCellW), gridW);
        final int r0 = clampCell((int) Math.floor((eMinY - segMargin - gMinY) * invCellH), gridH);
        final int r1 = clampCell((int) Math.floor((eMaxY + segMargin - gMinY) * invCellH), gridH);
        if ((c1 - c0 + 1) * (r1 - r0 + 1) > MAX_CELLS_PER_EDGE) {
            if (gridOverflowLen == gridOverflow.length) {
                gridOverflow = Arrays.copyOf(gridOverflow, Math.max(INITIAL_CELL_CAP, gridOverflow.length << 1));
            }
            gridOverflow[gridOverflowLen++] = k;
            return true;
        }
        for (int r = r0; r <= r1; r++) {
            final int row = r * gridW;
            for (int c = c0; c <= c1; c++) {
                final int cellIdx = row + c;
                int[] bucket = gridCells[cellIdx];
                final int len = gridCellLens[cellIdx];
                if (bucket == null) {
                    bucket = new int[INITIAL_CELL_CAP];
                    gridCells[cellIdx] = bucket;
                } else if (len == bucket.length) {
                    bucket = Arrays.copyOf(bucket, bucket.length << 1);
                    gridCells[cellIdx] = bucket;
                }
                bucket[len] = k;
                gridCellLens[cellIdx] = len + 1;
            }
        }
        return true;
    }

    private void buildUidTable(final long[] uids) {
        final int cap = tableCapacity(pointCount);
        uidKeys = new long[cap];
        uidPointIdx = new int[cap];
        Arrays.fill(uidKeys, EMPTY_LONG_KEY);
        Arrays.fill(uidPointIdx, EMPTY_SLOT);
        uidMask = cap - 1;
        for (int p = 0; p < pointCount; p++) {
            final long uid = uids[p];
            if (uid == EMPTY_LONG_KEY) {
                continue;
            }
            int slot = ((int) MeshArrayFingerprint.mix(uid)) & uidMask;
            while (true) {
                final long existing = uidKeys[slot];
                if (existing == EMPTY_LONG_KEY) {
                    uidKeys[slot] = uid;
                    uidPointIdx[slot] = p;
                    break;
                }
                if (existing == uid) {
                    break;
                }
                slot = (slot + 1) & uidMask;
            }
        }
    }

    int lookupPointByUid(final long uid) {
        if (uid == EMPTY_LONG_KEY) {
            return EMPTY_SLOT;
        }
        int slot = ((int) MeshArrayFingerprint.mix(uid)) & uidMask;
        while (true) {
            final long cur = uidKeys[slot];
            if (cur == uid) {
                return uidPointIdx[slot];
            }
            if (cur == EMPTY_LONG_KEY) {
                return EMPTY_SLOT;
            }
            slot = (slot + 1) & uidMask;
        }
    }

    private void rebuildEdgeTables() {
        final int cap = tableCapacity(edgeCount);
        orderedEdgeKeys = new long[cap];
        orderedFirstIdx = new int[cap];
        orderedNonTriFirstIdx = new int[cap];
        Arrays.fill(orderedEdgeKeys, EMPTY_LONG_KEY);
        Arrays.fill(orderedFirstIdx, EMPTY_SLOT);
        Arrays.fill(orderedNonTriFirstIdx, EMPTY_SLOT);
        orderedMask = cap - 1;
        orderedUsed = 0;
        for (int e = 0; e < edgeCount; e++) {
            insertOrderedEdgeEntry(edgeU[e], edgeV[e], e, edgeIsTri[e]);
        }
    }

    private void insertOrderedEdgeEntry(final int u, final int v, final int edgeIdx, final boolean isTri) {
        if ((orderedUsed + 2) * LOAD_FACTOR_DEN >= orderedEdgeKeys.length * LOAD_FACTOR_NUM) {
            rehashOrderedTable();
        }
        final long key = (((long) u) << PACK_SHIFT) | (v & LOW_INT_MASK);
        int slot = ((int) MeshArrayFingerprint.mix(key)) & orderedMask;
        while (true) {
            final long cur = orderedEdgeKeys[slot];
            if (cur == EMPTY_LONG_KEY) {
                orderedEdgeKeys[slot] = key;
                orderedFirstIdx[slot] = edgeIdx;
                orderedNonTriFirstIdx[slot] = isTri ? EMPTY_SLOT : edgeIdx;
                orderedUsed++;
                return;
            }
            if (cur == key) {
                if (orderedFirstIdx[slot] < 0) {
                    orderedFirstIdx[slot] = edgeIdx;
                }
                if (!isTri && orderedNonTriFirstIdx[slot] < 0) {
                    orderedNonTriFirstIdx[slot] = edgeIdx;
                }
                return;
            }
            slot = (slot + 1) & orderedMask;
        }
    }

    private void updateOrderedNonTriIdx(final int u, final int v, final int edgeIdx) {
        final long key = (((long) u) << PACK_SHIFT) | (v & LOW_INT_MASK);
        int slot = ((int) MeshArrayFingerprint.mix(key)) & orderedMask;
        while (true) {
            final long cur = orderedEdgeKeys[slot];
            if (cur == key) {
                if (orderedNonTriFirstIdx[slot] < 0 || edgeIdx < orderedNonTriFirstIdx[slot]) {
                    orderedNonTriFirstIdx[slot] = edgeIdx;
                }
                return;
            }
            if (cur == EMPTY_LONG_KEY) {
                return;
            }
            slot = (slot + 1) & orderedMask;
        }
    }

    private void rehashOrderedTable() {
        final int newCap = orderedEdgeKeys.length << 1;
        final long[] nextKeys = new long[newCap];
        final int[] nextFirst = new int[newCap];
        final int[] nextNonTri = new int[newCap];
        Arrays.fill(nextKeys, EMPTY_LONG_KEY);
        Arrays.fill(nextFirst, EMPTY_SLOT);
        Arrays.fill(nextNonTri, EMPTY_SLOT);
        final int nextMask = newCap - 1;
        for (int i = 0; i < orderedEdgeKeys.length; i++) {
            final long key = orderedEdgeKeys[i];
            if (key == EMPTY_LONG_KEY) {
                continue;
            }
            int slot = ((int) MeshArrayFingerprint.mix(key)) & nextMask;
            while (nextKeys[slot] != EMPTY_LONG_KEY) {
                slot = (slot + 1) & nextMask;
            }
            nextKeys[slot] = key;
            nextFirst[slot] = orderedFirstIdx[i];
            nextNonTri[slot] = orderedNonTriFirstIdx[i];
        }
        orderedEdgeKeys = nextKeys;
        orderedFirstIdx = nextFirst;
        orderedNonTriFirstIdx = nextNonTri;
        orderedMask = nextMask;
    }

    int lookupFirstOrderedEdge(final int u, final int v, final boolean excludeTri) {
        final long key = (((long) u) << PACK_SHIFT) | (v & LOW_INT_MASK);
        int slot = ((int) MeshArrayFingerprint.mix(key)) & orderedMask;
        while (true) {
            final long cur = orderedEdgeKeys[slot];
            if (cur == key) {
                return excludeTri ? orderedNonTriFirstIdx[slot] : orderedFirstIdx[slot];
            }
            if (cur == EMPTY_LONG_KEY) {
                return EMPTY_SLOT;
            }
            slot = (slot + 1) & orderedMask;
        }
    }

    private void ensureNonAutoAdjacency() {
        if (nonAutoIncidentEdges != null) {
            return;
        }
        final int[] deg = new int[pointCount];
        for (int e = 0; e < edgeCount; e++) {
            if (edgeIsAuto[e]) {
                continue;
            }
            final int u = edgeU[e];
            final int v = edgeV[e];
            if (u >= 0 && u < pointCount) {
                deg[u]++;
            }
            if (v >= 0 && v < pointCount && v != u) {
                deg[v]++;
            }
        }
        final int[][] inc = new int[pointCount][];
        final int[] pos = new int[pointCount];
        for (int p = 0; p < pointCount; p++) {
            inc[p] = deg[p] == 0 ? new int[0] : new int[Math.max(INITIAL_ADJ_CAP, deg[p])];
        }
        for (int e = 0; e < edgeCount; e++) {
            if (edgeIsAuto[e]) {
                continue;
            }
            final int u = edgeU[e];
            final int v = edgeV[e];
            if (u >= 0 && u < pointCount) {
                inc[u][pos[u]++] = e;
            }
            if (v >= 0 && v < pointCount && v != u) {
                inc[v][pos[v]++] = e;
            }
        }
        nonAutoIncidentEdges = inc;
        nonAutoDegree = pos;
    }

    int findSimilarEdge(final int i1, final int i2, final float minRequiredDeg) {
        ensureNonAutoAdjacency();
        final int[] inc1 = nonAutoIncidentEdges[i1];
        final int[] inc2 = nonAutoIncidentEdges[i2];
        final int len1 = nonAutoDegree[i1];
        final int len2 = nonAutoDegree[i2];
        int p1 = 0;
        int p2 = 0;
        final float p1x = pointX[i1];
        final float p1y = pointY[i1];
        final float p2x = pointX[i2];
        final float p2y = pointY[i2];
        final float abx = p2x - p1x;
        final float aby = p2y - p1y;
        final float bax = p1x - p2x;
        final float bay = p1y - p2y;

        while (p1 < len1 || p2 < len2) {
            final int eIdx;
            if (p2 >= len2 || (p1 < len1 && inc1[p1] < inc2[p2])) {
                eIdx = inc1[p1++];
            } else if (p1 >= len1 || inc2[p2] < inc1[p1]) {
                eIdx = inc2[p2++];
            } else {
                eIdx = inc1[p1++];
                p2++;
            }
            final int u = edgeU[eIdx];
            final int v = edgeV[eIdx];
            if ((u == i1 && v == i2) || (u == i2 && v == i1)) {
                continue;
            }
            if (u != i1 && u != i2 && v != i1 && v != i2) {
                continue;
            }
            final int other = (u == i1 || u == i2) ? v : u;
            if (other == i1 || other == i2 || other < 0 || other >= pointCount) {
                continue;
            }
            final float ox = pointX[other];
            final float oy = pointY[other];
            final float angle1 = angleBetween(abx, aby, ox - p1x, oy - p1y);
            final float angle2 = angleBetween(bax, bay, ox - p2x, oy - p2y);
            final float maxDeg = Math.max(angle1, angle2) * UTIL_RAD_TO_DEG;
            if (maxDeg < minRequiredDeg) {
                return other;
            }
        }
        return EMPTY_SLOT;
    }

    private void buildCrossGrid(final int posVer, final long currentPointDigest) {
        this.gridPosVer = posVer;
        this.gridPointDigest = currentPointDigest;
        final int mapCap = Math.max(INITIAL_EDGE_BUF, nonAutoCount << 1);
        final int[] nonAutoMap = new int[mapCap];
        int naIdx = 0;
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int p = 0; p < pointCount; p++) {
            final float px = pointX[p];
            final float py = pointY[p];
            if (Float.isFinite(px) && Float.isFinite(py)) {
                minX = Math.min(minX, px);
                maxX = Math.max(maxX, px);
                minY = Math.min(minY, py);
                maxY = Math.max(maxY, py);
            }
        }
        int finiteCount = 0;
        for (int e = 0; e < edgeCount; e++) {
            if (edgeIsAuto[e]) {
                continue;
            }
            if (naIdx == nonAutoMap.length) {
                break;
            }
            nonAutoMap[naIdx++] = e;
            final int u = edgeU[e];
            final int v = edgeV[e];
            if (u < 0 || u >= pointCount || v < 0 || v >= pointCount) {
                continue;
            }
            final float ux = pointX[u];
            final float uy = pointY[u];
            final float vx = pointX[v];
            final float vy = pointY[v];
            if (!Float.isFinite(ux) || !Float.isFinite(uy) || !Float.isFinite(vx) || !Float.isFinite(vy)) {
                continue;
            }
            finiteCount++;
        }
        this.nonAutoOriginalIndices = nonAutoMap;
        this.nonAutoGridCount = naIdx;
        if (finiteCount < MIN_EDGES_FOR_CROSS_GRID || naIdx == 0) {
            this.gridW = 1;
            this.gridH = 1;
            this.gMinX = 0.0;
            this.gMaxX = Double.NEGATIVE_INFINITY;
            this.gMinY = 0.0;
            this.gMaxY = Double.NEGATIVE_INFINITY;
            this.invCellW = 1.0;
            this.invCellH = 1.0;
            this.gridCells = new int[][] {sequentialArray(naIdx)};
            this.gridCellLens = new int[] {naIdx};
            this.gridOverflow = new int[0];
            this.gridOverflowLen = 0;
            return;
        }
        final double margin = Math.max(GRID_MIN_MARGIN, Math.max(maxX - minX, maxY - minY) * GRID_MARGIN_RATIO);
        this.gMinX = minX - margin;
        this.gMaxX = maxX + margin;
        this.gMinY = minY - margin;
        this.gMaxY = maxY + margin;
        final double spanX = Math.max(gMaxX - gMinX, MIN_CELL_SPAN);
        final double spanY = Math.max(gMaxY - gMinY, MIN_CELL_SPAN);
        final int[] dims = MeshArrayFingerprint.gridDimensions(spanX, spanY, naIdx);
        this.gridW = dims[0];
        this.gridH = dims[1];
        this.invCellW = gridW / spanX;
        this.invCellH = gridH / spanY;

        final int totalCells = gridW * gridH;
        final int[] counts = new int[totalCells];
        int overflowCount = 0;

        for (int k = 0; k < naIdx; k++) {
            final int e = nonAutoMap[k];
            final int u = edgeU[e];
            final int v = edgeV[e];
            if (u < 0 || u >= pointCount || v < 0 || v >= pointCount) {
                overflowCount++;
                continue;
            }
            final float ux = pointX[u];
            final float uy = pointY[u];
            final float vx = pointX[v];
            final float vy = pointY[v];
            if (!Float.isFinite(ux) || !Float.isFinite(uy) || !Float.isFinite(vx) || !Float.isFinite(vy)) {
                overflowCount++;
                continue;
            }
            final double eMinX = Math.min(ux, vx);
            final double eMaxX = Math.max(ux, vx);
            final double eMinY = Math.min(uy, vy);
            final double eMaxY = Math.max(uy, vy);
            final double segMargin =
                    Math.max(GRID_MIN_MARGIN, Math.hypot(vx - ux, vy - uy) * GRID_MARGIN_RATIO + UTIL_EPSILON * 2.0);
            final int c0 = clampCell((int) Math.floor((eMinX - segMargin - gMinX) * invCellW), gridW);
            final int c1 = clampCell((int) Math.floor((eMaxX + segMargin - gMinX) * invCellW), gridW);
            final int r0 = clampCell((int) Math.floor((eMinY - segMargin - gMinY) * invCellH), gridH);
            final int r1 = clampCell((int) Math.floor((eMaxY + segMargin - gMinY) * invCellH), gridH);
            if ((c1 - c0 + 1) * (r1 - r0 + 1) > MAX_CELLS_PER_EDGE) {
                overflowCount++;
                continue;
            }
            for (int r = r0; r <= r1; r++) {
                final int row = r * gridW;
                for (int c = c0; c <= c1; c++) {
                    counts[row + c]++;
                }
            }
        }

        final int[][] cells = new int[totalCells][];
        final int[] writePos = new int[totalCells];
        for (int c = 0; c < totalCells; c++) {
            if (counts[c] > 0) {
                cells[c] = new int[Math.max(INITIAL_CELL_CAP, counts[c])];
            }
        }
        final int[] overflow = new int[overflowCount];
        int overPos = 0;

        for (int k = 0; k < naIdx; k++) {
            final int e = nonAutoMap[k];
            final int u = edgeU[e];
            final int v = edgeV[e];
            if (u < 0 || u >= pointCount || v < 0 || v >= pointCount) {
                overflow[overPos++] = k;
                continue;
            }
            final float ux = pointX[u];
            final float uy = pointY[u];
            final float vx = pointX[v];
            final float vy = pointY[v];
            if (!Float.isFinite(ux) || !Float.isFinite(uy) || !Float.isFinite(vx) || !Float.isFinite(vy)) {
                overflow[overPos++] = k;
                continue;
            }
            final double eMinX = Math.min(ux, vx);
            final double eMaxX = Math.max(ux, vx);
            final double eMinY = Math.min(uy, vy);
            final double eMaxY = Math.max(uy, vy);
            final double segMargin =
                    Math.max(GRID_MIN_MARGIN, Math.hypot(vx - ux, vy - uy) * GRID_MARGIN_RATIO + UTIL_EPSILON * 2.0);
            final int c0 = clampCell((int) Math.floor((eMinX - segMargin - gMinX) * invCellW), gridW);
            final int c1 = clampCell((int) Math.floor((eMaxX + segMargin - gMinX) * invCellW), gridW);
            final int r0 = clampCell((int) Math.floor((eMinY - segMargin - gMinY) * invCellH), gridH);
            final int r1 = clampCell((int) Math.floor((eMaxY + segMargin - gMinY) * invCellH), gridH);
            if ((c1 - c0 + 1) * (r1 - r0 + 1) > MAX_CELLS_PER_EDGE) {
                overflow[overPos++] = k;
                continue;
            }
            for (int r = r0; r <= r1; r++) {
                final int row = r * gridW;
                for (int c = c0; c <= c1; c++) {
                    final int cell = row + c;
                    cells[cell][writePos[cell]++] = k;
                }
            }
        }
        this.gridCells = cells;
        this.gridCellLens = writePos;
        this.gridOverflow = overflow;
        this.gridOverflowLen = overPos;
    }

    int[] queryCrossCandidates(
            final float p1x,
            final float p1y,
            final float p2x,
            final float p2y,
            final boolean checkCollinear,
            final EditableMeshTopologySupport.CrossQueryScratch scratch) {
        if (!Float.isFinite(p1x) || !Float.isFinite(p1y) || !Float.isFinite(p2x) || !Float.isFinite(p2y)) {
            return null;
        }
        final double dx = (double) p2x - (double) p1x;
        final double dy = (double) p2y - (double) p1y;
        final double segLen = Math.hypot(dx, dy);
        double qMinX = Math.min(p1x, p2x);
        double qMaxX = Math.max(p1x, p2x);
        double qMinY = Math.min(p1y, p2y);
        double qMaxY = Math.max(p1y, p2y);
        if (checkCollinear) {
            final double midX = ((double) p1x + (double) p2x) * HALF;
            final double midY = ((double) p1y + (double) p2y) * HALF;
            final double radius = segLen * HALF;
            qMinX = Math.min(qMinX, midX - radius);
            qMaxX = Math.max(qMaxX, midX + radius);
            qMinY = Math.min(qMinY, midY - radius);
            qMaxY = Math.max(qMaxY, midY + radius);
        }
        final double pad = Math.max(GRID_MIN_MARGIN, segLen * GRID_MARGIN_RATIO + UTIL_EPSILON * 2.0);
        qMinX -= pad;
        qMaxX += pad;
        qMinY -= pad;
        qMaxY += pad;

        final int c0 = clampCell((int) Math.floor((qMinX - gMinX) * invCellW), gridW);
        final int c1 = clampCell((int) Math.floor((qMaxX - gMinX) * invCellW), gridW);
        final int r0 = clampCell((int) Math.floor((qMinY - gMinY) * invCellH), gridH);
        final int r1 = clampCell((int) Math.floor((qMaxY - gMinY) * invCellH), gridH);

        scratch.reset(nonAutoGridCount);
        for (int i = 0; i < gridOverflowLen; i++) {
            scratch.addUnique(gridOverflow[i]);
        }
        for (int r = r0; r <= r1; r++) {
            final int row = r * gridW;
            for (int c = c0; c <= c1; c++) {
                final int cellIdx = row + c;
                final int[] cell = gridCells[cellIdx];
                if (cell != null) {
                    final int len = gridCellLens[cellIdx];
                    for (int i = 0; i < len; i++) {
                        scratch.addUnique(cell[i]);
                    }
                }
            }
        }
        Arrays.sort(scratch.candidates, 0, scratch.lastCount);
        return scratch.candidates;
    }

    private static int clampCell(final int cell, final int limit) {
        if (cell < 0) {
            return 0;
        }
        return cell >= limit ? limit - 1 : cell;
    }

    private static int[] sequentialArray(final int length) {
        final int[] arr = new int[length];
        for (int i = 0; i < length; i++) {
            arr[i] = i;
        }
        return arr;
    }
}
