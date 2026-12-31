package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Replaces quadratic edge, duplicate-point, intersection, and triangle-enumeration loops across
 * editable meshes with indexed lookups, incremental edge maintenance, and spatial grids.
 */
public final class EditableMeshTopologyOptimizer {

    /** Returned to bytecode bridges when a lookup finds no matching entry under parity. */
    public static final Object NO_MATCH_SENTINEL = new Object();

    static final int EMPTY_SLOT = -1;
    static final long EMPTY_LONG_KEY = Long.MIN_VALUE;
    static final long LOW_INT_MASK = 0xFFFFFFFFL;
    static final int PACK_SHIFT = 32;
    private static final int COORD_BITS_PER_VAL = 32;
    private static final int HASH_INITIAL_CAP = 16;
    static final int LOAD_FACTOR_NUM = 3;
    static final int LOAD_FACTOR_DEN = 4;
    private static final int BITS_PER_VERTEX_KEY = 21;
    private static final int MAX_PACKABLE_VERTEX = (1 << BITS_PER_VERTEX_KEY) - 1;

    static final float UTIL_EPSILON = 1.0e-6f;
    private static final float UTIL_DEG_TO_RAD = 0.017453292f;
    static final float UTIL_RAD_TO_DEG = 57.29578f;
    private static final float UTIL_TWO_PI = 3.1415927f * 2.0f;
    private static final float STRAIGHT_ANGLE_DEG = 180.0f;
    private static final float ZERO_NEG_CANONICAL = 0.0f;

    static final AtomicInteger FULL_BUILD_COUNT = new AtomicInteger();
    private static final AtomicInteger POINT_DIGEST_SCAN_COUNT = new AtomicInteger();
    static final AtomicInteger COORD_LOAD_COUNT = new AtomicInteger();

    private static final WeakIdentityMap<Object, EditableMeshTopologyIndex> MESH_INDICES = new WeakIdentityMap<>();

    private static final ThreadLocal<EditableMeshTopologySupport.CrossQueryScratch> CROSS_SCRATCH =
            ThreadLocal.withInitial(EditableMeshTopologySupport.CrossQueryScratch::new);
    private static final ThreadLocal<EditableMeshTopologySupport.AddEdgeScope> ADD_EDGE_SCOPE =
            ThreadLocal.withInitial(EditableMeshTopologySupport.AddEdgeScope::new);

    private static final ReflectCaches.PerClassCache<EditableMeshTopologySupport.MeshHandles> MESH_HANDLES =
            ReflectCaches.perClass(type -> {
                return EditableMeshTopologySupport.MeshHandles.resolve(type);
            });
    static final ReflectCaches.PerClassCache<EditableMeshTopologySupport.EdgeHandles> EDGE_HANDLES =
            ReflectCaches.perClass(type -> {
                return EditableMeshTopologySupport.EdgeHandles.resolve(type);
            });
    static final ReflectCaches.PerClassCache<EditableMeshTopologySupport.PointHandles> POINT_HANDLES =
            ReflectCaches.perClass(type -> {
                return EditableMeshTopologySupport.PointHandles.resolve(type);
            });
    private static final ReflectCaches.PerClassCache<EditableMeshTopologySupport.VectorHandles> VECTOR_HANDLES =
            ReflectCaches.perClass(type -> {
                return EditableMeshTopologySupport.VectorHandles.resolve(type);
            });
    private static final ReflectCaches.PerClassCache<EditableMeshTopologySupport.TriangleHandles> TRIANGLE_HANDLES =
            ReflectCaches.perClass(type -> {
                return EditableMeshTopologySupport.TriangleHandles.resolve(type.getClassLoader());
            });

    private EditableMeshTopologyOptimizer() {}

    static void resetBuildCountForTest() {
        FULL_BUILD_COUNT.set(0);
    }

    static int fullBuildCountForTest() {
        return FULL_BUILD_COUNT.get();
    }

    static void resetPointDigestScanCountForTest() {
        POINT_DIGEST_SCAN_COUNT.set(0);
        COORD_LOAD_COUNT.set(0);
    }

    static int pointDigestScanCountForTest() {
        return POINT_DIGEST_SCAN_COUNT.get();
    }

    static int coordLoadCountForTest() {
        return COORD_LOAD_COUNT.get();
    }

    /**
     * Builds the per-vertex incident edge index matrix in {@code O(P + E)} time preserving exact
     * input edge ordering.
     *
     * @param points vertex list defining matrix row count
     * @param edges edge list defining incidence entries
     * @return jagged {@code int[pointCount][]} matrix mapping each vertex index to incident edge
     *     indices
     */
    public static int[][] buildIncidentEdgeMatrix(final List<?> points, final List<?> edges) {
        if (points == null || edges == null) {
            return null;
        }
        final int pointCount = points.size();
        final int edgeCount = edges.size();
        if (edgeCount == 0 || pointCount == 0) {
            return new int[pointCount][0];
        }
        try {
            final int[] edgeU = new int[edgeCount];
            final int[] edgeV = new int[edgeCount];
            final int[] degrees = new int[pointCount];
            EditableMeshTopologySupport.EdgeHandles eh = null;
            for (int e = 0; e < edgeCount; e++) {
                final Object edge = edges.get(e);
                if (eh == null) {
                    eh = EDGE_HANDLES.get(edge.getClass());
                }
                final int u = (int) eh.index1.invokeExact(edge);
                final int v = (int) eh.index2.invokeExact(edge);
                edgeU[e] = u;
                edgeV[e] = v;
                if (u >= 0 && u < pointCount) {
                    degrees[u]++;
                }
                if (v >= 0 && v < pointCount && v != u) {
                    degrees[v]++;
                }
            }
            final int[][] matrix = new int[pointCount][];
            final int[] cursor = new int[pointCount];
            for (int p = 0; p < pointCount; p++) {
                matrix[p] = new int[degrees[p]];
            }
            for (int e = 0; e < edgeCount; e++) {
                final int u = edgeU[e];
                final int v = edgeV[e];
                if (u >= 0 && u < pointCount) {
                    matrix[u][cursor[u]++] = e;
                }
                if (v >= 0 && v < pointCount && v != u) {
                    matrix[v][cursor[v]++] = e;
                }
            }
            return matrix;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Builds an open-addressed undirected edge membership table for {@code O(1)} polygon closing
     * edge checks.
     *
     * @param edges edge list whose endpoints form undirected pairs
     * @return packed open-addressed table or {@code null} on reflection failure
     */
    public static long[] buildUndirectedEdgeTable(final List<?> edges) {
        if (edges == null) {
            return null;
        }
        try {
            final int count = edges.size();
            final int cap = tableCapacity(count);
            final long[] table = new long[cap];
            Arrays.fill(table, EMPTY_LONG_KEY);
            if (count == 0) {
                return table;
            }
            final int mask = cap - 1;
            EditableMeshTopologySupport.EdgeHandles eh = null;
            for (int e = 0; e < count; e++) {
                final Object edge = edges.get(e);
                if (eh == null) {
                    eh = EDGE_HANDLES.get(edge.getClass());
                }
                final int u = (int) eh.index1.invokeExact(edge);
                final int v = (int) eh.index2.invokeExact(edge);
                insertUndirectedKey(table, mask, packUndirected(u, v));
            }
            return table;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Checks undirected edge presence against a table constructed by {@link #buildUndirectedEdgeTable}.
     *
     * @param table packed hash table
     * @param a first vertex index
     * @param b second vertex index
     * @return {@code true} if edge {@code (a, b)} or {@code (b, a)} exists
     */
    public static boolean containsUndirectedEdge(final long[] table, final int a, final int b) {
        if (table == null || table.length == 0) {
            return false;
        }
        final int mask = table.length - 1;
        final long key = packUndirected(a, b);
        int slot = ((int) MeshArrayFingerprint.mix(key)) & mask;
        while (true) {
            final long entry = table[slot];
            if (entry == key) {
                return true;
            }
            if (entry == EMPTY_LONG_KEY) {
                return false;
            }
            slot = (slot + 1) & mask;
        }
    }

    /**
     * Finds duplicate-coordinate vertex index groups in {@code O(P)} time while preserving first-seen
     * point order and IEEE {@code NaN} non-equality.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @return list of index groups with size {@code >= 2}, or {@code null} to run host fallback
     */
    public static List<List<Integer>> findDuplicatePointGroups(final Object mesh) {
        if (mesh == null) {
            return null;
        }
        try {
            final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
            final List<?> points = (List<?>) mh.getPoints.invokeExact(mesh);
            final int count = points.size();
            final List<List<Integer>> groups = new ArrayList<>();
            if (count <= 1) {
                return groups;
            }
            EditableMeshTopologySupport.PointHandles ph = null;
            final HashMap<Long, List<Integer>> byCoord = new HashMap<>(count * 2);
            for (int i = 0; i < count; i++) {
                final Object pt = points.get(i);
                if (ph == null) {
                    ph = POINT_HANDLES.get(pt.getClass());
                }
                final float x = (float) ph.getX.invokeExact(pt);
                final float y = (float) ph.getY.invokeExact(pt);
                if (Float.isNaN(x) || Float.isNaN(y)) {
                    continue;
                }
                final float cx = x == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : x;
                final float cy = y == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : y;
                final long key = (Float.floatToRawIntBits(cx) & LOW_INT_MASK)
                        | ((Float.floatToRawIntBits(cy) & LOW_INT_MASK) << COORD_BITS_PER_VAL);
                final int pointIdx = (int) ph.getIndex.invokeExact(pt);
                byCoord.computeIfAbsent(key, ignored -> new ArrayList<>(2)).add(pointIdx);
            }
            final boolean[] emitted = new boolean[count];
            for (int i = 0; i < count; i++) {
                final Object pt = points.get(i);
                final float x = (float) ph.getX.invokeExact(pt);
                final float y = (float) ph.getY.invokeExact(pt);
                if (Float.isNaN(x) || Float.isNaN(y)) {
                    continue;
                }
                final int pointIdx = (int) ph.getIndex.invokeExact(pt);
                if (pointIdx >= 0 && pointIdx < count && emitted[pointIdx]) {
                    continue;
                }
                final float cx = x == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : x;
                final float cy = y == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : y;
                final long key = (Float.floatToRawIntBits(cx) & LOW_INT_MASK)
                        | ((Float.floatToRawIntBits(cy) & LOW_INT_MASK) << COORD_BITS_PER_VAL);
                final List<Integer> group = byCoord.remove(key);
                if (group != null && group.size() > 1) {
                    groups.add(group);
                    for (final int memberIdx : group) {
                        if (memberIdx >= 0 && memberIdx < count) {
                            emitted[memberIdx] = true;
                        }
                    }
                }
            }
            return groups;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Enumerates unique mesh triangles in {@code O(E * deg)} time while matching Cubism's
     * coordinate-based {@code TriPoint.equals} deduplication semantics.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @return list of {@code triangulation.l} triangles or {@code null} to run host fallback
     */
    public static List<Object> findMeshTriangles(final Object mesh) {
        if (mesh == null) {
            return null;
        }
        try {
            final EditableMeshTopologySupport.TriangleHandles th = TRIANGLE_HANDLES.get(mesh.getClass());
            if (!th.available) {
                return null;
            }
            final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
            final List<?> points = (List<?>) mh.getPoints.invokeExact(mesh);
            final List<?> edges = (List<?>) mh.getEdges.invokeExact(mesh);
            final int pointCount = points.size();
            final int edgeCount = edges.size();
            final List<Object> triangles = new ArrayList<>();
            if (edgeCount < 3 || pointCount < 3) {
                return triangles;
            }
            if (pointCount > MAX_PACKABLE_VERTEX) {
                return null;
            }

            final int[] eU = new int[edgeCount];
            final int[] eV = new int[edgeCount];
            final int[] deg = new int[pointCount];
            final int tableCap = tableCapacity(edgeCount);
            final long[] edgeTable = new long[tableCap];
            Arrays.fill(edgeTable, EMPTY_LONG_KEY);
            final int mask = tableCap - 1;
            EditableMeshTopologySupport.EdgeHandles eh = null;
            for (int e = 0; e < edgeCount; e++) {
                final Object edge = edges.get(e);
                if (eh == null) {
                    eh = EDGE_HANDLES.get(edge.getClass());
                }
                final int u = (int) eh.index1.invokeExact(edge);
                final int v = (int) eh.index2.invokeExact(edge);
                if (u < 0 || u >= pointCount || v < 0 || v >= pointCount) {
                    return null;
                }
                eU[e] = u;
                eV[e] = v;
                deg[u]++;
                if (v != u) {
                    deg[v]++;
                }
                insertUndirectedKey(edgeTable, mask, packUndirected(u, v));
            }

            final int[][] inc = new int[pointCount][];
            final int[] fill = new int[pointCount];
            for (int p = 0; p < pointCount; p++) {
                inc[p] = new int[deg[p]];
            }
            for (int e = 0; e < edgeCount; e++) {
                final int u = eU[e];
                final int v = eV[e];
                inc[u][fill[u]++] = e;
                if (v != u) {
                    inc[v][fill[v]++] = e;
                }
            }

            final float[] xs = new float[pointCount];
            final float[] ys = new float[pointCount];
            final long[] coordKeys = new long[pointCount];
            EditableMeshTopologySupport.PointHandles ph = null;
            for (int p = 0; p < pointCount; p++) {
                final Object pt = points.get(p);
                if (ph == null) {
                    ph = POINT_HANDLES.get(pt.getClass());
                }
                final float x = (float) ph.getX.invokeExact(pt);
                final float y = (float) ph.getY.invokeExact(pt);
                if (Float.isNaN(x) || Float.isNaN(y)) {
                    return null;
                }
                xs[p] = x;
                ys[p] = y;
                final float cx = x == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : x;
                final float cy = y == ZERO_NEG_CANONICAL ? ZERO_NEG_CANONICAL : y;
                coordKeys[p] = (Float.floatToRawIntBits(cx) & LOW_INT_MASK)
                        | ((Float.floatToRawIntBits(cy) & LOW_INT_MASK) << COORD_BITS_PER_VAL);
            }

            final Object[] triPoints = new Object[pointCount];
            final java.util.HashSet<EditableMeshTopologySupport.CoordTriangleKey> seenTriangles =
                    new java.util.HashSet<>(edgeCount);

            for (int e1 = 0; e1 < edgeCount; e1++) {
                final int u = eU[e1];
                final int v = eV[e1];
                final int[] incidentU = inc[u];
                for (final int e2 : incidentU) {
                    if (e2 == e1) {
                        continue;
                    }
                    final int w = eU[e2] == u ? eV[e2] : eU[e2];
                    if (w == u || w == v || !containsUndirectedIn(edgeTable, mask, w, v)) {
                        continue;
                    }
                    final EditableMeshTopologySupport.CoordTriangleKey key =
                            EditableMeshTopologySupport.CoordTriangleKey.of(coordKeys[u], coordKeys[v], coordKeys[w]);
                    if (!seenTriangles.add(key)) {
                        continue;
                    }
                    final Object tpU = getOrCreateTriPoint(th, triPoints, points, u);
                    final Object tpV = getOrCreateTriPoint(th, triPoints, points, v);
                    final Object tpW = getOrCreateTriPoint(th, triPoints, points, w);
                    triangles.add(th.triCtor.invokeExact(tpU, tpV, tpW));
                }
            }
            return triangles;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Finds the index of an existing ordered edge {@code (i1, i2)} with {@code i1 < i2} in
     * {@code O(1)} amortized time.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param i1 lower vertex index
     * @param i2 higher vertex index
     * @param excludeTriangulation when {@code true}, ignores {@code AUTO_TRIANGULATION} and
     *     {@code USER_TRIANGULATION}
     * @return matched {@link Integer}, {@link #NO_MATCH_SENTINEL}, or {@code null} to run fallback
     */
    public static Object findExistingEdgeIndex(
            final Object mesh, final int i1, final int i2, final boolean excludeTriangulation) {
        if (mesh == null || i1 < 0 || i1 >= i2) {
            return null;
        }
        try {
            final EditableMeshTopologyIndex index = ensureIndex(mesh, false, false);
            if (index == null) {
                return null;
            }
            final int edgeIdx = index.lookupFirstOrderedEdge(i1, i2, excludeTriangulation);
            return edgeIdx >= 0 ? Integer.valueOf(edgeIdx) : NO_MATCH_SENTINEL;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Looks up the first matching edge index matching Cubism's {@code getEdgeIndex} semantics.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param i1 first vertex index
     * @param i2 second vertex index
     * @return edge index, {@code -1} if absent, or {@link Integer#MIN_VALUE} to run fallback
     */
    public static int getEdgeIndexFast(final Object mesh, final int i1, final int i2) {
        if (mesh == null) {
            return Integer.MIN_VALUE;
        }
        final int min = Math.min(i1, i2);
        final int max = Math.max(i1, i2);
        if (min == max) {
            return EMPTY_SLOT;
        }
        try {
            final EditableMeshTopologyIndex index = ensureIndex(mesh, false, false);
            return index == null ? Integer.MIN_VALUE : index.lookupFirstOrderedEdge(min, max, false);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Integer.MIN_VALUE;
        }
    }

    /**
     * Looks up the first matching edge matching Cubism's {@code getEdge} semantics.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param i1 first vertex index
     * @param i2 second vertex index
     * @return matched {@code MEdge}, {@link #NO_MATCH_SENTINEL} for {@code null}, or {@code null} for
     *     fallback
     */
    public static Object getEdgeFast(final Object mesh, final int i1, final int i2) {
        if (mesh == null) {
            return null;
        }
        final int min = Math.min(i1, i2);
        final int max = Math.max(i1, i2);
        if (min == max) {
            return NO_MATCH_SENTINEL;
        }
        try {
            final EditableMeshTopologyIndex index = ensureIndex(mesh, false, false);
            if (index == null) {
                return null;
            }
            final int edgeIdx = index.lookupFirstOrderedEdge(min, max, false);
            if (edgeIdx < 0) {
                return NO_MATCH_SENTINEL;
            }
            return index.edgeObjects[edgeIdx];
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Looks up a vertex index by permanent UID in {@code O(1)} amortized time.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param uid point unique identifier
     * @return vertex index, {@code -1} if absent, or {@link Integer#MIN_VALUE} to run fallback
     */
    public static int getPointIndexByUidFast(final Object mesh, final long uid) {
        if (mesh == null) {
            return Integer.MIN_VALUE;
        }
        try {
            final EditableMeshTopologyIndex index = ensureIndex(mesh, false, false);
            return index == null ? Integer.MIN_VALUE : index.lookupPointByUid(uid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Integer.MIN_VALUE;
        }
    }

    /**
     * Finds an incident non-auto edge nearly collinear with {@code (i1, i2)} in {@code O(deg)} time.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param i1 lower vertex index
     * @param i2 higher vertex index
     * @param minRequiredDeg {@code GEditableMesh2.MIN_REQUIRED_DEG} threshold
     * @return matched third vertex {@link Integer}, {@link #NO_MATCH_SENTINEL} for none, or
     *     {@code null} to run fallback
     */
    public static Object findSimilarEdgeFast(
            final Object mesh, final int i1, final int i2, final float minRequiredDeg) {
        if (mesh == null || i1 < 0 || i1 >= i2) {
            return null;
        }
        try {
            final EditableMeshTopologyIndex index = ensureIndex(mesh, true, false);
            if (index == null || i2 >= index.pointCount) {
                return null;
            }
            final int match = index.findSimilarEdge(i1, i2, minRequiredDeg);
            return match >= 0 ? Integer.valueOf(match) : NO_MATCH_SENTINEL;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Tests edge crossing against non-auto edges using a spatial grid when edge density justifies
     * indexing.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param p1 start point {@code GVector2}
     * @param i1 start vertex index
     * @param i2 end vertex index
     * @param ignoreUserTri ignores {@code USER_TRIANGULATION} intersections when true
     * @param removeUserTri removes intersecting {@code USER_TRIANGULATION} edges when true
     * @param ignoreEdge nullable edge excluded from intersection tests
     * @param checkCollinear includes angle-overlap crossing check introduced in newer hosts
     * @param minRequiredDeg {@code GEditableMesh2.MIN_REQUIRED_DEG} threshold
     * @return {@code 1} if crossed, {@code 0} if clear, or {@code -1} to run host fallback
     */
    public static int checkCrossFast(
            final Object mesh,
            final Object p1,
            final int i1,
            final int i2,
            final boolean ignoreUserTri,
            final boolean removeUserTri,
            final Object ignoreEdge,
            final boolean checkCollinear,
            final float minRequiredDeg) {
        if (mesh == null || p1 == null || i1 < 0 || i2 < 0) {
            return EMPTY_SLOT;
        }
        try {
            final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
            final EditableMeshTopologyIndex index = ensureIndex(mesh, true, true);
            if (index == null
                    || i2 >= index.pointCount
                    || index.nonAutoCount < EditableMeshTopologyIndex.MIN_EDGES_FOR_CROSS_GRID) {
                return EMPTY_SLOT;
            }
            final EditableMeshTopologySupport.VectorHandles vh = VECTOR_HANDLES.get(p1.getClass());
            final float p1x = (float) vh.getX.invokeExact(p1);
            final float p1y = (float) vh.getY.invokeExact(p1);
            final float p2x = index.pointX[i2];
            final float p2y = index.pointY[i2];
            final int[] candidates =
                    index.queryCrossCandidates(p1x, p1y, p2x, p2y, checkCollinear, CROSS_SCRATCH.get());
            if (candidates == null) {
                return EMPTY_SLOT;
            }
            final int candidateCount = CROSS_SCRATCH.get().lastCount;
            final boolean[] toRemove = removeUserTri ? new boolean[candidateCount] : null;
            boolean anyCross = false;
            for (int k = candidateCount - 1; k >= 0; k--) {
                final int nonAutoIdx = candidates[k];
                final int eIdx = index.nonAutoOriginalIndices[nonAutoIdx];
                final Object edgeObj = index.edgeObjects[eIdx];
                if (edgeObj == ignoreEdge || (ignoreEdge != null && edgeObj.equals(ignoreEdge))) {
                    continue;
                }
                final int eu = index.edgeU[eIdx];
                final int ev = index.edgeV[eIdx];
                if (eu == i1 || ev == i1 || eu == i2 || ev == i2) {
                    continue;
                }
                final float e1x = index.pointX[eu];
                final float e1y = index.pointY[eu];
                final float e2x = index.pointX[ev];
                final float e2y = index.pointY[ev];
                boolean hit = false;
                if (checkCollinear) {
                    hit = isCollinearOverlap(p1x, p1y, p2x, p2y, e1x, e1y, e2x, e2y, minRequiredDeg);
                }
                if (!hit) {
                    hit = segmentsIntersect(p1x, p1y, p2x, p2y, e1x, e1y, e2x, e2y);
                }
                if (!hit) {
                    continue;
                }
                final boolean isUserTri = index.edgeIsUserTri[eIdx];
                if (ignoreUserTri && isUserTri) {
                    continue;
                }
                if (removeUserTri && isUserTri) {
                    toRemove[k] = true;
                    continue;
                }
                anyCross = true;
                break;
            }
            if (removeUserTri && toRemove != null) {
                boolean removedAny = false;
                for (int k = candidateCount - 1; k >= 0; k--) {
                    if (toRemove[k]) {
                        final int eIdx = index.nonAutoOriginalIndices[candidates[k]];
                        mh.removeEdge.invokeExact(mesh, index.edgeObjects[eIdx]);
                        removedAny = true;
                    }
                }
                if (removedAny) {
                    invalidateMesh(mesh);
                }
            }
            return anyCross ? 1 : 0;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return EMPTY_SLOT;
        }
    }

    /**
     * Incrementally inserts a newly added edge when an existing index matches prior edge count.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param returnedIndex boxed return value from {@code addEdge}
     */
    public static void onEdgeAdded(final Object mesh, final Integer returnedIndex) {
        if (mesh == null || returnedIndex == null || returnedIndex < 0) {
            return;
        }
        final long prevEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        EditableMeshRenderOptimizer.onMeshMutated(mesh);
        final long nextEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        final EditableMeshTopologyIndex index = MESH_INDICES.get(mesh);
        if (index == null) {
            return;
        }
        try {
            final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
            final List<?> edges = (List<?>) mh.getEdges.invokeExact(mesh);
            final int edgeVer = (int) mh.edgeVersion.invokeExact(mesh);
            if (!index.tryAppendOrRefreshEdge(edges, edgeVer, returnedIndex)) {
                MESH_INDICES.remove(mesh);
            } else {
                index.advanceCoordEpochIfUnchanged(prevEpoch, nextEpoch);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            MESH_INDICES.remove(mesh);
        }
    }

    /**
     * Refreshes cached edge metadata when {@code checkExitingTypedEdge} returns an existing edge
     * whose type may have been promoted, ignoring {@code null} misses.
     *
     * @param mesh {@code GEditableMesh2} instance
     * @param returnedIndex boxed index returned by {@code checkExitingTypedEdge}
     */
    public static void onTypedEdgeChecked(final Object mesh, final Integer returnedIndex) {
        if (mesh == null || returnedIndex == null || returnedIndex < 0) {
            return;
        }
        final long prevEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        EditableMeshRenderOptimizer.onMeshMutated(mesh);
        final long nextEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        final EditableMeshTopologyIndex index = MESH_INDICES.get(mesh);
        if (index == null) {
            return;
        }
        try {
            final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
            final List<?> edges = (List<?>) mh.getEdges.invokeExact(mesh);
            final int edgeVer = (int) mh.edgeVersion.invokeExact(mesh);
            if (!index.tryRefreshEdge(edges, edgeVer, returnedIndex)) {
                MESH_INDICES.remove(mesh);
            } else {
                index.advanceCoordEpochIfUnchanged(prevEpoch, nextEpoch);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            MESH_INDICES.remove(mesh);
        }
    }

    /**
     * Enters a thread-local {@code addEdge} scope for {@code mesh} so version bumps emitted by
     * {@code setEdgeUpdated} inside {@code addEdge} do not invalidate the unchanged topology cache.
     *
     * @param mesh {@code GEditableMesh2} instance
     */
    public static void onAddEdgeEnter(final Object mesh) {
        if (mesh != null) {
            ADD_EDGE_SCOPE.get().enter(mesh);
        }
    }

    /**
     * Exits the thread-local {@code addEdge} scope for {@code mesh} on both normal returns and
     * thrown exceptions.
     *
     * @param mesh {@code GEditableMesh2} instance
     */
    public static void onAddEdgeExit(final Object mesh) {
        if (mesh != null) {
            ADD_EDGE_SCOPE.get().exit(mesh);
        }
    }

    /**
     * Handles {@code GEditableMesh2.setEdgeUpdated}: records an expected version bump when invoked
     * inside an active {@code addEdge} scope on the current thread, or invalidates the cached
     * topology index otherwise.
     *
     * @param mesh {@code GEditableMesh2} instance
     */
    public static void onEdgeUpdated(final Object mesh) {
        if (mesh == null) {
            return;
        }
        final long prevEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        EditableMeshRenderOptimizer.onMeshMutated(mesh);
        if (!ADD_EDGE_SCOPE.get().recordEdgeUpdatedIfActive(mesh)) {
            invalidateMesh(mesh);
            return;
        }
        final EditableMeshTopologyIndex index = MESH_INDICES.get(mesh);
        if (index != null) {
            index.advanceCoordEpochIfUnchanged(prevEpoch, EditableMeshRenderOptimizer.currentMutationEpoch(mesh));
        }
    }

    /**
     * Drops cached topology metadata for a mesh after structural edits.
     *
     * @param mesh {@code GEditableMesh2} instance
     */
    public static void invalidateMesh(final Object mesh) {
        if (mesh != null) {
            MESH_INDICES.remove(mesh);
            EditableMeshRenderOptimizer.onMeshMutated(mesh);
        }
    }

    private static EditableMeshTopologyIndex ensureIndex(
            final Object mesh, final boolean needCoordinates, final boolean needSpatialGrid) throws Throwable {
        final long mutationEpoch = EditableMeshRenderOptimizer.currentMutationEpoch(mesh);
        final EditableMeshTopologySupport.MeshHandles mh = MESH_HANDLES.get(mesh.getClass());
        final List<?> points = (List<?>) mh.getPoints.invokeExact(mesh);
        final List<?> edges = (List<?>) mh.getEdges.invokeExact(mesh);
        final int edgeVer = (int) mh.edgeVersion.invokeExact(mesh);
        final int posVer = (int) mh.posVersion.invokeExact(mesh);

        final EditableMeshTopologyIndex existing = MESH_INDICES.get(mesh);
        final int allowedEdgeVerDelta = ADD_EDGE_SCOPE.get().allowedEdgeVersionDelta(mesh);
        if (existing != null && existing.matchesTopology(edgeVer, allowedEdgeVerDelta, edges, points)) {
            if (needCoordinates || needSpatialGrid) {
                existing.ensureCoordinatesAndGrid(points, posVer, mutationEpoch, needSpatialGrid);
            }
            return existing;
        }

        final EditableMeshTopologyIndex built = EditableMeshTopologyIndex.build(
                points, edges, edgeVer, posVer, mutationEpoch, needCoordinates, needSpatialGrid);
        MESH_INDICES.remove(mesh);
        MESH_INDICES.computeIfAbsent(mesh, ignored -> built);
        return built;
    }

    private static boolean isCollinearOverlap(
            final float p1x,
            final float p1y,
            final float p2x,
            final float p2y,
            final float e1x,
            final float e1y,
            final float e2x,
            final float e2y,
            final float minRequiredDeg) {
        final float angleDeg = angleBetween(p2x - p1x, p2y - p1y, e2x - e1x, e2y - e1y) * UTIL_RAD_TO_DEG;
        final boolean smallAngle =
                angleDeg < minRequiredDeg || Math.abs(angleDeg - STRAIGHT_ANGLE_DEG) < minRequiredDeg;
        if (!smallAngle) {
            return false;
        }
        final float cosThresh = (float) (-Math.cos(minRequiredDeg * UTIL_DEG_TO_RAD));
        return isPointObtuseBetween(e1x, e1y, p1x, p1y, p2x, p2y, cosThresh)
                || isPointObtuseBetween(e2x, e2y, p1x, p1y, p2x, p2y, cosThresh);
    }

    private static boolean isPointObtuseBetween(
            final float qx,
            final float qy,
            final float p1x,
            final float p1y,
            final float p2x,
            final float p2y,
            final float cosThresh) {
        final float dx1 = qx - p1x;
        final float dy1 = qy - p1y;
        final float len1 = (float) Math.hypot(dx1, dy1);
        if (len1 <= UTIL_EPSILON) {
            return false;
        }
        final float dx2 = qx - p2x;
        final float dy2 = qy - p2y;
        final float len2 = (float) Math.hypot(dx2, dy2);
        if (len2 <= UTIL_EPSILON) {
            return false;
        }
        final float dot = dx1 * dx2 + dy1 * dy2;
        return ((dot / len1) / len2) < cosThresh;
    }

    private static boolean segmentsIntersect(
            final float p1x,
            final float p1y,
            final float p2x,
            final float p2y,
            final float e1x,
            final float e1y,
            final float e2x,
            final float e2y) {
        final float abx = e2x - e1x;
        final float aby = e2y - e1y;
        final float cdx = p2x - p1x;
        final float cdy = p2y - p1y;
        final float det = aby * cdx - abx * cdy;
        if (Math.abs(det) < UTIL_EPSILON) {
            return false;
        }
        final float inv = 1.0f / det;
        final float t = ((-p1x * cdy + e1x * cdy) + (p1y - e1y) * cdx) * inv;
        final float s = ((-p1x * aby + e1x * aby) + (p1y - e1y) * abx) * inv;
        return -UTIL_EPSILON < t && t < 1.0f + UTIL_EPSILON && -UTIL_EPSILON < s && s < 1.0f + UTIL_EPSILON;
    }

    static float angleBetween(final float x1, final float y1, final float x2, final float y2) {
        final float a1 = (float) Math.atan2(y1, x1);
        final float a2 = (float) Math.atan2(y2, x2);
        float diff = a1 - a2;
        while ((double) diff < -Math.PI) {
            diff += UTIL_TWO_PI;
        }
        while ((double) diff > Math.PI) {
            diff -= UTIL_TWO_PI;
        }
        return diff < 0.0f ? -diff : diff;
    }

    // Hashes every point so in-place coordinate edits without posVersion bumps invalidate cached coordinates and grids.
    static long computePointDigest(final List<?> points) throws Throwable {
        POINT_DIGEST_SCAN_COUNT.incrementAndGet();
        final int size = points.size();
        if (size == 0) {
            return 0L;
        }
        final EditableMeshTopologySupport.PointHandles ph =
                POINT_HANDLES.get(points.get(0).getClass());
        long h = MeshArrayFingerprint.mix(size);
        for (int i = 0; i < size; i++) {
            final Object pt = points.get(i);
            final float x = (float) ph.getX.invokeExact(pt);
            final float y = (float) ph.getY.invokeExact(pt);
            h = MeshArrayFingerprint.mixPoint(h, x, y, (long) ph.getUid.invokeExact(pt));
        }
        return h;
    }

    private static Object getOrCreateTriPoint(
            final EditableMeshTopologySupport.TriangleHandles th,
            final Object[] cache,
            final List<?> points,
            final int index)
            throws Throwable {
        Object existing = cache[index];
        if (existing == null) {
            existing = th.triPointCtor.invokeExact(points.get(index), index);
            cache[index] = existing;
        }
        return existing;
    }

    static int tableCapacity(final int expectedItems) {
        int cap = HASH_INITIAL_CAP;
        final int target = Math.max(1, expectedItems) * LOAD_FACTOR_DEN / LOAD_FACTOR_NUM + 2;
        while (cap < target) {
            cap <<= 1;
        }
        return cap;
    }

    private static long packUndirected(final int a, final int b) {
        final int lo = Math.min(a, b);
        final int hi = Math.max(a, b);
        return (((long) lo) << PACK_SHIFT) | (hi & LOW_INT_MASK);
    }

    private static void insertUndirectedKey(final long[] table, final int mask, final long key) {
        int slot = ((int) MeshArrayFingerprint.mix(key)) & mask;
        while (true) {
            final long cur = table[slot];
            if (cur == key || cur == EMPTY_LONG_KEY) {
                table[slot] = key;
                return;
            }
            slot = (slot + 1) & mask;
        }
    }

    private static boolean containsUndirectedIn(final long[] table, final int mask, final int a, final int b) {
        final long key = packUndirected(a, b);
        int slot = ((int) MeshArrayFingerprint.mix(key)) & mask;
        while (true) {
            final long cur = table[slot];
            if (cur == key) {
                return true;
            }
            if (cur == EMPTY_LONG_KEY) {
                return false;
            }
            slot = (slot + 1) & mask;
        }
    }
}
