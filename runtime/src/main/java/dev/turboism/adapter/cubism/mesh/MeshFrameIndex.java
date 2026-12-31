package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Per-context mesh index scoped to a single dispatch frame on the host thread. Each
 * index is materialized lazily on first use so a dispatch only pays for the views it
 * actually consults; every view preserves the enumeration order and first-match rules
 * of the repeated reflective scans it replaces.
 */
final class MeshFrameIndex {

    private static final String HOST_POINT_ID_VALUE = hostSymbol("pointId.value");
    private static final MethodType INT_INT_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, int.class, int.class, Object.class);

    private static final ReflectCaches.PerClassCache<PointOps> POINT_OPS =
            ReflectCaches.perClass(MeshFrameIndex::resolvePointOps);

    private static final ReflectCaches.PerClassCache<EdgeOps> EDGE_OPS =
            ReflectCaches.perClass(MeshFrameIndex::resolveEdgeOps);

    private record PointOps(MethodHandle getPos, MethodHandle pointIdInt, MethodHandle pointIdObj) {}

    private record EdgeOps(
            MethodHandle getIndex1Int,
            MethodHandle getIndex1Obj,
            MethodHandle getIndex2Int,
            MethodHandle getIndex2Obj,
            MethodHandle getType,
            MethodHandle threeArgCtor) {}

    private final Object mesh;
    private List<?> points;
    private Set<Object> pointIdentity;
    private Map<Integer, Object> pointsById;
    private float[] pointCoordinates;
    private boolean coordinatesChecked;
    private boolean coordinatesReadable;
    private MeshMirrorVertexResolver.SpatialIndex spatialIndex;
    private List<Object> edgeList;
    private Set<Object> edgeIdentity;
    private Map<Long, Object> edgesByKey;
    private Set<Long> duplicatedEdgeKeys;
    private Map<Long, List<Object>> duplicateEdgeBuckets;
    private Object edgeExclusion;

    MeshFrameIndex(final Object mesh) {
        this.mesh = mesh;
    }

    /** Excludes one edge object (the dispatch's source) from edge-key indexing. */
    MeshFrameIndex excludingEdge(final Object excluded) {
        this.edgeExclusion = excluded;
        return this;
    }

    List<?> points() throws ReflectiveOperationException {
        if (points == null) {
            points = NativeMeshMirrorBridge.points(mesh);
        }
        return points;
    }

    Set<Object> pointIdentity() throws ReflectiveOperationException {
        if (pointIdentity == null) {
            pointIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
            pointIdentity.addAll(points());
        }
        return pointIdentity;
    }

    /** First point in enumeration order for each id, matching the linear scan rule. */
    Map<Integer, Object> pointsById() throws ReflectiveOperationException {
        if (pointsById == null) {
            final Map<Integer, Object> byId = new HashMap<>();
            for (Object candidate : points()) {
                byId.putIfAbsent(NativeMeshMirrorBridge.pointId(candidate), candidate);
            }
            pointsById = byId;
        }
        return pointsById;
    }

    /**
     * Lazily extracts all candidate point coordinates once per frame into a packed {@code float[]}
     * using cached {@link java.lang.invoke.MethodHandle} accessors. Returns {@code false} only when
     * a host vector type does not expose {@code getX}/{@code getY}, signaling callers to fall back.
     */
    boolean supportsSpatialIndex() throws ReflectiveOperationException {
        return ensurePointCoordinates();
    }

    /**
     * Queries the per-frame spatial hash index for the first-in-enumeration-order point strictly
     * within {@code tolerance} of {@code (targetX, targetY)}, or {@code null} when none matches.
     */
    Object nearestPoint(final float targetX, final float targetY, final float tolerance)
            throws ReflectiveOperationException {
        if (!ensurePointCoordinates()) return null;
        if (points.isEmpty() || Float.isNaN(tolerance) || tolerance <= 0.0f) return null;
        if (!Float.isFinite(targetX) || !Float.isFinite(targetY)) return null;
        if (spatialIndex == null || Float.compare(spatialIndex.tolerance(), tolerance) != 0) {
            spatialIndex = MeshMirrorVertexResolver.spatialIndex(pointCoordinates, points.size(), tolerance);
        }
        final int match = spatialIndex.nearestIndex(targetX, targetY);
        return match >= 0 ? points.get(match) : null;
    }

    private boolean ensurePointCoordinates() throws ReflectiveOperationException {
        if (coordinatesChecked) return coordinatesReadable;
        final List<?> livePoints = points();
        final int count = livePoints.size();
        final float[] xy = new float[count * 2];
        for (int i = 0; i < count; i++) {
            final Object pos = pointPos(livePoints.get(i));
            if (pos == null) {
                xy[i * 2] = Float.NaN;
                xy[i * 2 + 1] = Float.NaN;
                continue;
            }
            if (!NativeMeshMirrorReflectionOps.hasVectorCoordinates(pos.getClass())) {
                coordinatesChecked = true;
                coordinatesReadable = false;
                pointCoordinates = null;
                return false;
            }
            xy[i * 2] = NativeMeshMirrorReflectionOps.vectorX(pos);
            xy[i * 2 + 1] = NativeMeshMirrorReflectionOps.vectorY(pos);
        }
        pointCoordinates = xy;
        coordinatesChecked = true;
        coordinatesReadable = true;
        return true;
    }

    List<Object> edgeList() throws ReflectiveOperationException {
        if (edgeList == null) {
            final List<Object> collected = new ArrayList<>();
            for (Object edge : NativeMeshMirrorBridge.edges(mesh)) {
                collected.add(edge);
            }
            edgeList = collected;
        }
        return edgeList;
    }

    Set<Object> edgeIdentity() throws ReflectiveOperationException {
        if (edgeIdentity == null) {
            edgeIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
            edgeIdentity.addAll(edgeList());
        }
        return edgeIdentity;
    }

    /**
     * First live edge per unordered endpoint pair. Keys that occur on more than one
     * edge are reported through {@link #duplicatedEdgeKeys()} so callers keep the
     * same ambiguity behaviour as a full scan.
     */
    Map<Long, Object> edgesByKey() throws ReflectiveOperationException {
        buildEdgeIndex();
        return edgesByKey;
    }

    Set<Long> duplicatedEdgeKeys() throws ReflectiveOperationException {
        buildEdgeIndex();
        return duplicatedEdgeKeys;
    }

    /**
     * Finds the first live edge equal to {@code rebuilt} for the given endpoint pair in O(1)
     * amortized time, checking all edges sharing the endpoint key when multiple edge types exist.
     */
    Object findMatchingEdge(final int startId, final int endId, final Object rebuilt)
            throws ReflectiveOperationException {
        if (rebuilt == null) return null;
        buildEdgeIndex();
        final long key = unorderedEdgeKey(startId, endId);
        if (key < 0) {
            for (Object candidate : edgeList()) {
                if (candidate == edgeExclusion) continue;
                if (rebuilt.equals(candidate)) return candidate;
            }
            return null;
        }
        final Object first = edgesByKey.get(key);
        if (first == null) return null;
        if (rebuilt.equals(first)) return first;
        if (duplicateEdgeBuckets != null) {
            final List<Object> bucket = duplicateEdgeBuckets.get(key);
            if (bucket != null) {
                for (int i = 1; i < bucket.size(); i++) {
                    final Object candidate = bucket.get(i);
                    if (rebuilt.equals(candidate)) return candidate;
                }
            }
        }
        return null;
    }

    private void buildEdgeIndex() throws ReflectiveOperationException {
        if (edgesByKey != null) return;
        final Map<Long, Object> byKey = new HashMap<>();
        final Set<Long> duplicated = new HashSet<>();
        Map<Long, List<Object>> duplicateBuckets = null;
        for (Object candidate : edgeList()) {
            if (candidate == edgeExclusion) continue;
            final long key = edgeKey(candidate);
            if (key < 0) continue;
            final Object existing = byKey.putIfAbsent(key, candidate);
            if (existing != null) {
                duplicated.add(key);
                if (duplicateBuckets == null) duplicateBuckets = new HashMap<>();
                List<Object> bucket = duplicateBuckets.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>(2);
                    bucket.add(existing);
                    duplicateBuckets.put(key, bucket);
                }
                bucket.add(candidate);
            }
        }
        edgesByKey = byKey;
        duplicatedEdgeKeys = duplicated;
        duplicateEdgeBuckets = duplicateBuckets;
    }

    /** The unordered endpoint-pair key of a live edge; {@code -1} when unreadable. */
    static long edgeKey(final Object edge) throws ReflectiveOperationException {
        if (edge == null) return -1L;
        final EdgeOps ops = EDGE_OPS.get(edge.getClass());
        try {
            final int start;
            if (ops.getIndex1Int() != null) {
                start = (int) ops.getIndex1Int().invokeExact(edge);
            } else if (ops.getIndex1Obj() != null) {
                final Object first = ops.getIndex1Obj().invokeExact(edge);
                if (!(first instanceof Number number)) return -1L;
                start = number.intValue();
            } else {
                return -1L;
            }
            final int end;
            if (ops.getIndex2Int() != null) {
                end = (int) ops.getIndex2Int().invokeExact(edge);
            } else if (ops.getIndex2Obj() != null) {
                final Object second = ops.getIndex2Obj().invokeExact(edge);
                if (!(second instanceof Number number)) return -1L;
                end = number.intValue();
            } else {
                return -1L;
            }
            return unorderedEdgeKey(start, end);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static Object pointById(final Object mesh, final int id) throws ReflectiveOperationException {
        for (Object candidate : NativeMeshMirrorReflectionOps.points(mesh)) {
            if (pointId(candidate) == id) return candidate;
        }
        return null;
    }

    static Object pointPos(final Object point) throws ReflectiveOperationException {
        if (point == null) return null;
        final MethodHandle handle = POINT_OPS.get(point.getClass()).getPos();
        if (handle == null) return null;
        try {
            return handle.invokeExact(point);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static int pointId(final Object point) throws ReflectiveOperationException {
        if (point == null) return Integer.MIN_VALUE;
        final PointOps ops = POINT_OPS.get(point.getClass());
        try {
            if (ops.pointIdInt() != null) {
                return (int) ops.pointIdInt().invokeExact(point);
            }
            if (ops.pointIdObj() != null) {
                final Object value = ops.pointIdObj().invokeExact(point);
                return value instanceof Number number ? number.intValue() : Integer.MIN_VALUE;
            }
            return Integer.MIN_VALUE;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static Integer edgeIndex1(final Object edge) throws ReflectiveOperationException {
        if (edge == null) return null;
        final EdgeOps ops = EDGE_OPS.get(edge.getClass());
        try {
            if (ops.getIndex1Int() != null) {
                return (int) ops.getIndex1Int().invokeExact(edge);
            }
            if (ops.getIndex1Obj() != null) {
                final Object value = ops.getIndex1Obj().invokeExact(edge);
                return value instanceof Number number ? number.intValue() : null;
            }
            return null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static Integer edgeIndex2(final Object edge) throws ReflectiveOperationException {
        if (edge == null) return null;
        final EdgeOps ops = EDGE_OPS.get(edge.getClass());
        try {
            if (ops.getIndex2Int() != null) {
                return (int) ops.getIndex2Int().invokeExact(edge);
            }
            if (ops.getIndex2Obj() != null) {
                final Object value = ops.getIndex2Obj().invokeExact(edge);
                return value instanceof Number number ? number.intValue() : null;
            }
            return null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static Object edgeType(final Object edge) throws ReflectiveOperationException {
        if (edge == null) return null;
        final MethodHandle handle = EDGE_OPS.get(edge.getClass()).getType();
        if (handle == null) return null;
        try {
            return handle.invokeExact(edge);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    static Object newEdge(final Class<?> sourceType, final Object edgeType, final int firstId, final int secondId)
            throws ReflectiveOperationException {
        final MethodHandle handle = edgeConstructorHandle(sourceType, edgeType);
        if (handle == null) return null;
        try {
            return handle.invokeExact(firstId, secondId, edgeType);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw NativeMeshMirrorReflectionOps.handleFailure(failure);
        }
    }

    private static MethodHandle edgeConstructorHandle(final Class<?> sourceType, final Object edgeType) {
        final Class<?> edgeClass = edgeType == null ? null : edgeType.getClass().getEnclosingClass();
        for (final Class<?> current : HostHandleBinder.hierarchy(sourceType)) {
            if (edgeClass != null && current == edgeClass) break;
            final MethodHandle handle = EDGE_OPS.get(current).threeArgCtor();
            if (handle != null) return handle;
        }
        return edgeClass == null ? null : EDGE_OPS.get(edgeClass).threeArgCtor();
    }

    private static boolean isPrimitiveNumber(final Class<?> type) {
        return type == int.class
                || type == short.class
                || type == byte.class
                || type == long.class
                || type == float.class
                || type == double.class;
    }

    private static MethodHandle unreflectDeclaredZeroArgObject(final Class<?> owner, final String name) {
        try {
            final Method method = NativeMeshMirrorReflectionOps.declaredMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            HostHandleBinder.open(method);
            return HostMemberReflector.unreflectMethod(method).asType(NativeMeshMirrorReflectionOps.OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle[] unreflectDeclaredIntOrObject(final Class<?> owner, final String name) {
        try {
            final Method method = NativeMeshMirrorReflectionOps.declaredMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return new MethodHandle[] {null, null};
            HostHandleBinder.open(method);
            final MethodHandle handle = HostMemberReflector.unreflectMethod(method);
            if (isPrimitiveNumber(method.getReturnType())) {
                return new MethodHandle[] {NativeMeshMirrorReflectionOps.adaptToInt(handle), null};
            }
            return new MethodHandle[] {null, handle.asType(NativeMeshMirrorReflectionOps.OBJ_TO_OBJ)};
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return new MethodHandle[] {null, null};
        }
    }

    private static PointOps resolvePointOps(final Class<?> type) {
        final MethodHandle getPos = unreflectDeclaredZeroArgObject(type, "getPos");
        final MethodHandle[] idHandles = unreflectDeclaredIntOrObject(type, HOST_POINT_ID_VALUE);
        return new PointOps(getPos, idHandles[0], idHandles[1]);
    }

    private static EdgeOps resolveEdgeOps(final Class<?> type) {
        final MethodHandle[] idx1 = unreflectDeclaredIntOrObject(type, "getIndex1");
        final MethodHandle[] idx2 = unreflectDeclaredIntOrObject(type, "getIndex2");
        final MethodHandle getType = unreflectDeclaredZeroArgObject(type, "getType");
        MethodHandle threeArgCtor = null;
        for (Constructor<?> candidate : type.getDeclaredConstructors()) {
            final Class<?>[] parameters = candidate.getParameterTypes();
            if (parameters.length != 3 || parameters[0] != int.class || parameters[1] != int.class) {
                continue;
            }
            try {
                HostHandleBinder.open(candidate);
                threeArgCtor =
                        HostMemberReflector.unreflectConstructor(candidate).asType(INT_INT_OBJ_TO_OBJ);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                threeArgCtor = null;
            }
            break;
        }
        return new EdgeOps(idx1[0], idx1[1], idx2[0], idx2[1], getType, threeArgCtor);
    }

    static long unorderedEdgeKey(final int first, final int second) {
        final long low = Math.min(first, second) & 0xffffffffL;
        final long high = Math.max(first, second) & 0xffffffffL;
        return high << 32 | low;
    }

    /** The ordered endpoint-pair key of a reference; matches only already-normalized refs. */
    static long refEdgeKey(final MeshEdgeRef ref) {
        return (ref.endPointId() & 0xffffffffL) << 32 | (ref.startPointId() & 0xffffffffL);
    }
}
