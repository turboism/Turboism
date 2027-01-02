package dev.turboism.adapter.cubism.mesh.mirror;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.Map;

/** Cached per-ClassLoader host value constructors and per-enum constant lookup tables for mesh mirror ops. */
public final class NativeMeshMirrorHostValues {
    private static final String HOST_SORTING_LAYER = hostSymbol("sortingLayer");
    private static final String HOST_SORTING_LAYER2 = hostSymbol("sortingLayer2");
    private static final MethodType FLOAT_FLOAT_TO_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    private static final MethodType INT_INT_TO_OBJ = MethodType.methodType(Object.class, int.class, int.class);

    private static final ReflectCaches.PerClassLoaderCache<HostValueOps> HOST_VALUE_OPS =
            ReflectCaches.perClassLoader(NativeMeshMirrorHostValues::resolveHostValueOps);

    private static final ReflectCaches.PerClassCache<Map<String, Object>> ENUM_CONSTANTS =
            ReflectCaches.perClass(type -> {
                if (!type.isEnum()) return null;
                final Object[] constants = type.getEnumConstants();
                if (constants == null) return null;
                final Map<String, Object> byName = new HashMap<>(constants.length * 2);
                for (Object value : constants) {
                    if (value instanceof Enum<?> item) {
                        byName.put(item.name(), value);
                    }
                }
                return Map.copyOf(byName);
            });

    private record HostValueOps(MethodHandle newGVector2, MethodHandle newCPoint, Object sortingLayer2) {}

    private NativeMeshMirrorHostValues() {}

    private static HostValueOps resolveHostValueOps(final ClassLoader loader) {
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader("mesh-edit-runtime", loader);
        MethodHandle newGVector2 = null;
        try {
            newGVector2 = binder.optionalConstruct("gVector2CtorFloatFloat", FLOAT_FLOAT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newGVector2 = null;
        }
        if (newGVector2 == null) {
            try {
                final Class<?> vectorClass = HostClassCache.load(loader, "com.live2d.graphics3d.type.GVector2", false);
                newGVector2 = HostHandles.publicDeclaredConstructor(
                        vectorClass, FLOAT_FLOAT_TO_OBJ, float.class, float.class);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                newGVector2 = null;
            }
        }
        MethodHandle newCPoint = null;
        try {
            newCPoint = binder.optionalConstruct("cPointCtorIntInt", INT_INT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newCPoint = null;
        }
        if (newCPoint == null) {
            try {
                final Class<?> pointClass = HostClassCache.load(loader, "com.live2d.type.CPoint", false);
                newCPoint = HostHandles.publicDeclaredConstructor(pointClass, INT_INT_TO_OBJ, int.class, int.class);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                newCPoint = null;
            }
        }
        Object sortingLayer2 = null;
        try {
            final Field field = HostMemberReflector.declaredFieldUp(
                    HostClassCache.load(loader, HOST_SORTING_LAYER, false), HOST_SORTING_LAYER2);
            sortingLayer2 = HostHandles.field(field).get(null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            sortingLayer2 = null;
        }
        return new HostValueOps(newGVector2, newCPoint, sortingLayer2);
    }

    /**
     * Returns the cached host sortingLayer2 constant for {@code loader}, or {@code null} when unavailable.
     *
     * @param loader host Cubism class loader
     * @return cached host sortingLayer2 constant, or {@code null} when unavailable
     */
    public static Object sortingLayer2(final ClassLoader loader) {
        return HOST_VALUE_OPS.get(loader).sortingLayer2();
    }

    /**
     * Allocates a host {@code GVector2(x, y)} using the cached per-ClassLoader constructor handle.
     *
     * @param host host object whose class loader defines {@code GVector2}
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @return newly allocated host {@code GVector2} instance
     * @throws ReflectiveOperationException if the constructor is unavailable or invocation fails
     */
    public static Object vector(final Object host, final float x, final float y) throws ReflectiveOperationException {
        if (host == null) throw new NoSuchMethodException("com.live2d.graphics3d.type.GVector2");
        final MethodHandle handle =
                HOST_VALUE_OPS.get(host.getClass().getClassLoader()).newGVector2();
        if (handle == null) throw new NoSuchMethodException("com.live2d.graphics3d.type.GVector2");
        try {
            return handle.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    /**
     * Allocates a host {@code CPoint(x, y)} using the cached per-ClassLoader constructor handle.
     *
     * @param loader host Cubism class loader
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @return newly allocated host {@code CPoint} instance
     * @throws ReflectiveOperationException if the constructor is unavailable or invocation fails
     */
    public static Object point(final ClassLoader loader, final int x, final int y) throws ReflectiveOperationException {
        final MethodHandle handle = HOST_VALUE_OPS.get(loader).newCPoint();
        if (handle == null) throw new NoSuchMethodException("com.live2d.type.CPoint");
        try {
            return handle.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    /**
     * Looks up a cached enum constant by name without allocating or scanning {@code getEnumConstants()}.
     *
     * @param type host enum class
     * @param name enum constant name
     * @return matching enum constant, or {@code null} when absent or {@code type} is not an enum
     */
    public static Object enumConstant(final Class<?> type, final String name) {
        if (type == null || name == null || !type.isEnum()) return null;
        final Map<String, Object> constants = ENUM_CONSTANTS.get(type);
        return constants == null ? null : constants.get(name);
    }

    private static ReflectiveOperationException handleFailure(final Throwable failure) {
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new InvocationTargetException(failure);
    }
}
