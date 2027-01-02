package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.adapter.cubism.mesh.NativeMeshMirrorReflectionOps.*;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Resolves the mirror counterpart of a host mesh point or edge, and owns the host mirror
 * singleton the resolution runs against.
 *
 * <p>The rule is the one the newer reviewed generation implements natively: take the source
 * position into the context's mirror space, mirror it with the host's own axis, bring it back,
 * then accept the nearest existing element only inside the host's own tolerance. Anything that
 * cannot be resolved exactly returns {@code null} so the caller leaves native behaviour intact.
 */
final class NativeMeshMirrorCounterpartOps {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_COUNTERPART_POINT_SCALE = hostSymbol("counterpartPoint.scale");

    private static final String HOST_HOST_MIRROR_ENABLED_EDIT_MODE = hostSymbol("hostMirrorEnabled.editMode");
    private static final String HOST_MIRROR_ENABLED_OVERLOAD_METHOD = hostSymbol("mirrorEnabledOverloadMethod");
    private static final String HOST_MIRROR_NO_ARG_METHOD = hostSymbol("mirrorNoArgMethod");
    private static final String HOST_MIRROR_POINT_CONTEXT = hostSymbol("mirrorPoint.context");
    private static final String HOST_MIRROR_POINT_LOCAL = hostSymbol("mirrorPoint.local");
    private static final String HOST_MIRROR_POINT_MIRRORED = hostSymbol("mirrorPoint.mirrored");
    private static final String HOST_MIRROR_SINGLETON_FIELD = hostSymbol("mirrorSingletonField");
    private static final String HOST_POINT_ID_VALUE = hostSymbol("pointId.value");
    private static final String MIRROR_OWNER = hostSymbol("mirrorOwner");

    private static final MethodType INT_INT_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, int.class, int.class, Object.class);

    private static final ReflectCaches.PerClassCache<PointOps> POINT_OPS =
            ReflectCaches.perClass(NativeMeshMirrorCounterpartOps::resolvePointOps);

    private static final ReflectCaches.PerClassCache<EdgeOps> EDGE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorCounterpartOps::resolveEdgeOps);

    private record PointOps(MethodHandle getPos, MethodHandle pointIdInt, MethodHandle pointIdObj) {}

    private record EdgeOps(
            MethodHandle getIndex1Int,
            MethodHandle getIndex1Obj,
            MethodHandle getIndex2Int,
            MethodHandle getIndex2Obj,
            MethodHandle getType,
            MethodHandle threeArgCtor) {}

    private static final AtomicReference<Object> MIRROR_OVERRIDE = new AtomicReference<>();

    /** Clears the test override; called when the bridge is revoked. */
    static void resetMirrorOverride() {
        MIRROR_OVERRIDE.set(null);
    }

    /**
     * The host's mirror singleton. Note this is the same object whose {@code a(GVector2)}
     * the mirror transformer already rewrites, so the counterpart positions we compute here
     * automatically follow the rotated axis rather than the host's unrotated one.
     */
    static Object hostMirror(final Object pack) {
        final Object override = MIRROR_OVERRIDE.get();
        if (override != null) return override;
        try {
            return HostHandleBinder.publicField(
                            HostClassCache.load(pack.getClass().getClassLoader(), MIRROR_OWNER, false),
                            HOST_MIRROR_SINGLETON_FIELD)
                    .get(null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    /** Test seam: the exact host mirror class cannot exist on an offline classpath. */
    static void mirrorForTesting(final Object mirror) {
        MIRROR_OVERRIDE.set(mirror);
    }

    /** Uses the host's own enable predicate; we never invent one. */
    static boolean hostMirrorEnabled(final Object mirror, final Object pack) {
        try {
            final Object editMode = call(pack, HOST_HOST_MIRROR_ENABLED_EDIT_MODE, NO_PARAMS);
            if (editMode != null) {
                for (Method method :
                        MethodHandleCache.overloads(mirror.getClass(), HOST_MIRROR_ENABLED_OVERLOAD_METHOD, 1)) {
                    if (method.getReturnType() != boolean.class) continue;
                    if (!method.getParameterTypes()[0].isInstance(editMode)) continue;
                    return Boolean.TRUE.equals(HostHandleBinder.invokeMethod(method, mirror, editMode));
                }
            }
            final Method noArg = declaredMethod(mirror.getClass(), HOST_MIRROR_NO_ARG_METHOD);
            return noArg != null
                    && noArg.getReturnType() == boolean.class
                    && Boolean.TRUE.equals(HostHandleBinder.invokeMethod(noArg, mirror));
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    static Object compatiblePoint(final Object mesh, final Object reference, final MeshFrameIndex index)
            throws ReflectiveOperationException {
        if (reference == null) return null;
        for (Method method :
                MethodHandleCache.overloads(mesh.getClass(), hostSymbol("gEditableMesh2.getCompatiblePointRef"), 1)) {
            if (!method.getParameterTypes()[0].isInstance(reference)) continue;
            return HostHandleBinder.invokeMethod(method, mesh, reference);
        }
        return index.pointIdentity().contains(reference) ? reference : null;
    }

    static float selectionWeight(final Object selector, final Object reference) throws ReflectiveOperationException {
        for (Method method :
                MethodHandleCache.overloads(selector.getClass(), hostSymbol("pointSelector.getWeight"), 2)) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (!parameters[0].isInstance(reference) || parameters[1] != float.class) continue;
            final Object value = HostHandleBinder.invokeMethod(method, selector, reference, 0.0f);
            return value instanceof Number number ? number.floatValue() : 0.0f;
        }
        throw new NoSuchMethodException("mesh point selection weight");
    }

    static Object mirrorPoint(final Object context, final Object mirror, final Object point)
            throws ReflectiveOperationException {
        if (point == null) return null;
        final Class<?> vector = point.getClass();
        final Object local = call(context, HOST_MIRROR_POINT_LOCAL, new Class<?>[] {vector}, point);
        final Object mirrored =
                local == null ? null : call(mirror, HOST_MIRROR_POINT_MIRRORED, new Class<?>[] {vector}, local);
        return mirrored == null ? null : call(context, HOST_MIRROR_POINT_CONTEXT, new Class<?>[] {vector}, mirrored);
    }

    static Float counterpartTolerance(final Object pack) throws ReflectiveOperationException {
        final Object scale = call(pack, HOST_COUNTERPART_POINT_SCALE, NO_PARAMS);
        return scale instanceof Number number ? number.floatValue() : null;
    }

    /**
     * The counterpart rule copied from 5.3.02: take the source position into the
     * context's mirror space, mirror it with the host's own axis, bring it back,
     * then accept the nearest existing point only inside the host's tolerance.
     */
    static Object counterpartPoint(
            final Object mirror, final Object source, final Object mesh, final Object pack, final Object context)
            throws ReflectiveOperationException {
        final Float tolerance = counterpartTolerance(pack);
        if (tolerance == null) return null;
        return counterpartPoint(mirror, source, mesh, pack, context, tolerance, new MeshFrameIndex(mesh));
    }

    static Object counterpartPoint(
            final Object mirror,
            final Object source,
            final Object mesh,
            final Object pack,
            final Object context,
            final float tolerance,
            final MeshFrameIndex index)
            throws ReflectiveOperationException {
        if (Float.isNaN(tolerance) || tolerance <= 0.0f) return null;
        final Object position = pointPos(source);
        final Object target = mirrorPoint(context, mirror, position);
        if (target == null) return null;
        final Class<?> vector = target.getClass();
        if (hasVectorCoordinates(vector) && index.supportsSpatialIndex()) {
            return index.nearestPoint(vectorX(target), vectorY(target), tolerance);
        }

        return MeshMirrorVertexResolver.nearest(index.points(), tolerance, candidate -> {
            final Object candidatePosition = pointPos(candidate);
            if (candidatePosition == null) return Double.NaN;
            final Object distance = call(candidatePosition, "distance", new Class<?>[] {vector}, target);
            return distance instanceof Number number ? number.doubleValue() : Double.NaN;
        });
    }

    /** Edge counterpart: mirror both endpoints, rebuild the edge id-ordered, keep it only if it exists. */
    static Object counterpartEdge(
            final Object mirror, final Object edge, final Object mesh, final Object pack, final Object context)
            throws ReflectiveOperationException {
        final Float tolerance = counterpartTolerance(pack);
        if (tolerance == null) return null;
        return counterpartEdge(mirror, edge, mesh, pack, context, tolerance, new MeshFrameIndex(mesh));
    }

    static Object counterpartEdge(
            final Object mirror,
            final Object edge,
            final Object mesh,
            final Object pack,
            final Object context,
            final float tolerance,
            final MeshFrameIndex index)
            throws ReflectiveOperationException {
        final Integer firstIndex = edgeIndex1(edge);
        final Integer secondIndex = edgeIndex2(edge);
        if (firstIndex == null || secondIndex == null) return null;
        final Object start = index.pointsById().get(firstIndex);
        final Object end = index.pointsById().get(secondIndex);
        if (start == null || end == null) return null;
        final Object mirroredStart = counterpartPoint(mirror, start, mesh, pack, context, tolerance, index);
        final Object mirroredEnd = counterpartPoint(mirror, end, mesh, pack, context, tolerance, index);
        if (mirroredStart == null || mirroredEnd == null) return null;
        final int startId = pointId(mirroredStart);
        final int endId = pointId(mirroredEnd);
        if (startId == endId) return null;

        final Object type = edgeType(edge);
        final int orderedStart = Math.min(startId, endId);
        final int orderedEnd = Math.max(startId, endId);
        final Object rebuilt = newEdge(edge.getClass(), type, orderedStart, orderedEnd);
        if (rebuilt == null) return null;
        return index.findMatchingEdge(orderedStart, orderedEnd, rebuilt);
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
            return MeshFrameIndex.unorderedEdgeKey(start, end);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object pointById(final Object mesh, final int id) throws ReflectiveOperationException {
        for (Object candidate : points(mesh)) {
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
            throw handleFailure(failure);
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
            throw handleFailure(failure);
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
            throw handleFailure(failure);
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
            throw handleFailure(failure);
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
            throw handleFailure(failure);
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
            throw handleFailure(failure);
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
            final Method method = declaredMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            HostHandleBinder.open(method);
            return HostMemberReflector.unreflectMethod(method).asType(OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle[] unreflectDeclaredIntOrObject(final Class<?> owner, final String name) {
        try {
            final Method method = declaredMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return new MethodHandle[] {null, null};
            HostHandleBinder.open(method);
            final MethodHandle handle = HostMemberReflector.unreflectMethod(method);
            if (isPrimitiveNumber(method.getReturnType())) {
                return new MethodHandle[] {adaptToInt(handle), null};
            }
            return new MethodHandle[] {null, handle.asType(OBJ_TO_OBJ)};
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
        for (Constructor<?> candidate : HostHandleBinder.declaredConstructors(type)) {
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
}
