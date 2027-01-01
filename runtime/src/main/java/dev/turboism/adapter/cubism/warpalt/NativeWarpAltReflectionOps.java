package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Cached {@link MethodHandle} host-member access for the {@code warpalt} hot paths.
 *
 * <p>All per-class metadata is stored in {@link ReflectCaches#perClass} ({@link ClassValue}) and
 * all per-loader metadata is stored in {@link ReflectCaches#perClassLoader} (weak loader keys with
 * soft values), ensuring unloaded host classes and class loaders are never retained. Every host
 * symbol is read from the reviewed {@code host-symbols.json} table and invoked via
 * {@link MethodHandle#invokeExact} without varargs array allocations or primitive boxing.</p>
 */
final class NativeWarpAltReflectionOps {
    private static final String HOST_MOVE_INDEX = hostSymbol("move.index");
    private static final String HOST_MOVE_POSITIONS = hostSymbol("move.positions");
    private static final String HOST_MOVE_SOURCE = hostSymbol("move.source");
    private static final String HOST_MIRROR_POINT_MOVE_INDEX = hostSymbol("mirrorPointMove.index");
    private static final String HOST_GRID_ARRAY = hostSymbol("gridArray");
    private static final String HOST_MIRROR_WEIGHT_WRITE_SOURCE = hostSymbol("mirrorWeightWrite.source");
    private static final String HOST_MIRROR_WEIGHT_WRITE_KEY_FORM = hostSymbol("mirrorWeightWriteKeyForm");
    private static final String HOST_WARP_BINDER_BINDER = hostSymbol("warpBinder.binder");
    private static final String HOST_GVECTOR2_GET_X = hostSymbol("gVector2.getX");
    private static final String HOST_GVECTOR2_GET_Y = hostSymbol("gVector2.getY");
    private static final String HOST_GVECTOR2_SET_X = hostSymbol("gVector2.setX");
    private static final String HOST_GVECTOR2_SET_Y = hostSymbol("gVector2.setY");

    static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT_ARRAY = MethodType.methodType(float[].class, Object.class);
    private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    private static final MethodType OBJ_FLOAT_TO_VOID = MethodType.methodType(void.class, Object.class, float.class);
    private static final MethodType OBJ_INT_TO_OBJ = MethodType.methodType(Object.class, Object.class, int.class);
    private static final MethodType OBJ_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    static final MethodType OBJ_OBJ_FLOAT_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class);
    private static final MethodType OBJ_OBJ_FLOAT_BOOL_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class, boolean.class);
    private static final MethodType FLOAT_FLOAT_TO_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    private static final MethodType BASE_REF_CTOR_TYPE =
            MethodType.methodType(Object.class, Object.class, int.class, Object.class);

    private static final MethodHandle NUMBER_TO_FLOAT = resolveHelper("numberToFloat", OBJ_TO_FLOAT);
    private static final MethodHandle NUMBER_TO_INT = resolveHelper("numberToInt", OBJ_TO_INT);
    private static final MethodHandle NUMBER_TO_INT_OR_NEG_ONE = resolveHelper("numberToIntOrNegOne", OBJ_TO_INT);
    private static final MethodHandle NUMBER_TO_FLOAT_OR_NAN = resolveHelper("numberToFloatOrNaN", OBJ_TO_FLOAT);

    /** Sentinel returned when a green event delta method fails type validation (e.g. returns primitive). */
    static final Object INVALID_DELTA = new Object();

    private static final ReflectCaches.PerClassCache<VectorOps> VECTOR_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveVectorOps);

    private static final ReflectCaches.PerClassCache<WarpRefOps> WARP_REF_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWarpRefOps);

    private static final ReflectCaches.PerClassCache<WarpSourceOps> WARP_SOURCE_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWarpSourceOps);

    private static final ReflectCaches.PerClassCache<ViewOps> VIEW_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveViewOps);

    private static final ReflectCaches.PerClassCache<EditModeOps> EDIT_MODE_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveEditModeOps);

    private static final ReflectCaches.PerClassCache<SelectorOps> SELECTOR_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveSelectorOps);

    private static final ReflectCaches.PerClassCache<List<BaseRefCtor>> BASE_REF_CTORS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveBaseRefCtors);

    private static final ReflectCaches.PerClassCache<List<WrapRefEntry>> WRAP_REF_ENTRIES =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWrapRefEntries);

    private static final ReflectCaches.PerClassCache<DragHandlerOps> DRAG_HANDLER_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveDragHandlerOps);

    private static final ReflectCaches.PerClassCache<WarpBinderOps> WARP_BINDER_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWarpBinderOps);

    private static final ReflectCaches.PerClassCache<PairOps> PAIR_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolvePairOps);

    private static final ReflectCaches.PerClassLoaderCache<WarpRefClassBinding> WARP_REF_CLASSES =
            ReflectCaches.perClassLoader();

    private record VectorOps(
            MethodHandle getX,
            MethodHandle getY,
            MethodHandle getXOrNaN,
            MethodHandle getYOrNaN,
            MethodHandle setX,
            MethodHandle setY,
            MethodHandle newFloatFloat) {}

    private record WarpRefOps(
            MethodHandle movePositions,
            MethodHandle moveIndex,
            MethodHandle moveSource,
            MethodHandle pointMoveIndex,
            MethodHandle gridArray,
            MethodHandle weightSource,
            MethodHandle weightKeyForm,
            MethodHandle posOnCanvas) {}

    private record WarpSourceOps(
            MethodHandle getCol, MethodHandle getRow, MethodHandle getColOrNegOne, MethodHandle getRowOrNegOne) {}

    private record ViewOps(MethodHandle currentEditMode) {}

    private record EditModeOps(MethodHandle currentModel) {}

    private record SelectorOps(MethodHandle getCompatible, MethodHandle setWeight, MethodHandle add) {}

    private record BaseRefCtor(Class<?> sourceType, Class<?> formType, MethodHandle ctor) {}

    private record WrapRefEntry(Class<?> innerType, MethodHandle ctor, MethodHandle transformGetter) {}

    private record DragHandlerOps(MethodHandle binder) {}

    private record WarpBinderOps(
            MethodHandle selectedPointIndex,
            MethodHandle rowPointSize,
            MethodHandle columnPointSize,
            MethodHandle toGridIndex,
            MethodHandle gridPoints) {}

    private record PairOps(MethodHandle first, MethodHandle second) {}

    private record WarpRefClassBinding(String className, Class<?> type) {}

    private NativeWarpAltReflectionOps() {}

    private static MethodHandle resolveHelper(final String name, final MethodType type) {
        try {
            return LOOKUP.findStatic(NativeWarpAltReflectionOps.class, name, type);
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static float numberToFloat(final Object value) {
        return ((Number) value).floatValue();
    }

    static int numberToInt(final Object value) {
        return ((Number) value).intValue();
    }

    static int numberToIntOrNegOne(final Object value) {
        return value instanceof Number number ? number.intValue() : -1;
    }

    static float numberToFloatOrNaN(final Object value) {
        return value instanceof Number number ? number.floatValue() : Float.NaN;
    }

    static ReflectiveOperationException handleFailure(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new InvocationTargetException(failure);
    }

    static MethodHandle unreflectPublicZeroArgObject(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            HostHandleBinder.open(method);
            return LOOKUP.unreflect(method).asType(OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectPublicFloatSetter(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name, float.class);
            HostHandleBinder.open(method);
            return LOOKUP.unreflect(method).asType(OBJ_FLOAT_TO_VOID);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectPublicIntArgObject(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name, int.class);
            HostHandleBinder.open(method);
            return LOOKUP.unreflect(method).asType(OBJ_INT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectPublicZeroArgFloatArray(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            if (method.getReturnType() != float[].class
                    && !method.getReturnType().isAssignableFrom(float[].class)) {
                return null;
            }
            HostHandleBinder.open(method);
            return LOOKUP.unreflect(method).asType(OBJ_TO_FLOAT_ARRAY);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle adaptToInt(final MethodHandle handle, final boolean negOneOnNonNumber) {
        final Class<?> ret = handle.type().returnType();
        if (ret == int.class) {
            return handle.asType(OBJ_TO_INT);
        }
        if (ret == short.class || ret == byte.class || ret == long.class || ret == float.class || ret == double.class) {
            return MethodHandles.explicitCastArguments(handle, OBJ_TO_INT);
        }
        return MethodHandles.filterReturnValue(
                handle.asType(OBJ_TO_OBJ), negOneOnNonNumber ? NUMBER_TO_INT_OR_NEG_ONE : NUMBER_TO_INT);
    }

    private static MethodHandle adaptToFloat(final MethodHandle handle, final boolean nanOnNonNumber) {
        final Class<?> ret = handle.type().returnType();
        if (ret == float.class) {
            return handle.asType(OBJ_TO_FLOAT);
        }
        if (ret == int.class || ret == short.class || ret == byte.class || ret == long.class || ret == double.class) {
            return MethodHandles.explicitCastArguments(handle, OBJ_TO_FLOAT);
        }
        return MethodHandles.filterReturnValue(
                handle.asType(OBJ_TO_OBJ), nanOnNonNumber ? NUMBER_TO_FLOAT_OR_NAN : NUMBER_TO_FLOAT);
    }

    static MethodHandle unreflectPublicZeroArgInt(
            final Class<?> owner, final String name, final boolean negOneOnNonNumber) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            HostHandleBinder.open(method);
            return adaptToInt(LOOKUP.unreflect(method), negOneOnNonNumber);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    static MethodHandle unreflectPublicZeroArgFloat(
            final Class<?> owner, final String name, final boolean nanOnNonNumber) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            HostHandleBinder.open(method);
            return adaptToFloat(LOOKUP.unreflect(method), nanOnNonNumber);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Resolvers
    // ------------------------------------------------------------------

    private static VectorOps resolveVectorOps(final Class<?> type) {
        final MethodHandle getX = unreflectPublicZeroArgFloat(type, HOST_GVECTOR2_GET_X, false);
        final MethodHandle getY = unreflectPublicZeroArgFloat(type, HOST_GVECTOR2_GET_Y, false);
        final MethodHandle getXOrNaN = unreflectPublicZeroArgFloat(type, HOST_GVECTOR2_GET_X, true);
        final MethodHandle getYOrNaN = unreflectPublicZeroArgFloat(type, HOST_GVECTOR2_GET_Y, true);
        final MethodHandle setX = unreflectPublicFloatSetter(type, HOST_GVECTOR2_SET_X);
        final MethodHandle setY = unreflectPublicFloatSetter(type, HOST_GVECTOR2_SET_Y);
        MethodHandle newFloatFloat = null;
        try {
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(type, float.class, float.class);
            HostHandleBinder.open(ctor);
            newFloatFloat = LOOKUP.unreflectConstructor(ctor).asType(FLOAT_FLOAT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newFloatFloat = null;
        }
        return new VectorOps(getX, getY, getXOrNaN, getYOrNaN, setX, setY, newFloatFloat);
    }

    private static WarpRefOps resolveWarpRefOps(final Class<?> type) {
        MethodHandle posOnCanvas = null;
        try {
            final Method method = MethodHandleCache.declaredByArity(type, "getPosOnCanvas", 1);
            HostHandleBinder.open(method);
            posOnCanvas = LOOKUP.unreflect(method).asType(OBJ_OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            posOnCanvas = null;
        }
        return new WarpRefOps(
                unreflectPublicZeroArgFloatArray(type, HOST_MOVE_POSITIONS),
                unreflectPublicZeroArgInt(type, HOST_MOVE_INDEX, false),
                unreflectPublicZeroArgObject(type, HOST_MOVE_SOURCE),
                unreflectPublicZeroArgInt(type, HOST_MIRROR_POINT_MOVE_INDEX, true),
                unreflectPublicZeroArgObject(type, HOST_GRID_ARRAY),
                unreflectPublicZeroArgObject(type, HOST_MIRROR_WEIGHT_WRITE_SOURCE),
                unreflectPublicZeroArgObject(type, HOST_MIRROR_WEIGHT_WRITE_KEY_FORM),
                posOnCanvas);
    }

    private static WarpSourceOps resolveWarpSourceOps(final Class<?> type) {
        return new WarpSourceOps(
                unreflectPublicZeroArgInt(type, "getCol", false),
                unreflectPublicZeroArgInt(type, "getRow", false),
                unreflectPublicZeroArgInt(type, "getCol", true),
                unreflectPublicZeroArgInt(type, "getRow", true));
    }

    private static ViewOps resolveViewOps(final Class<?> type) {
        return new ViewOps(unreflectPublicZeroArgObject(type, "getCurrentEditMode"));
    }

    private static EditModeOps resolveEditModeOps(final Class<?> type) {
        return new EditModeOps(unreflectPublicZeroArgObject(type, "getCurrentModel"));
    }

    private static SelectorOps resolveSelectorOps(final Class<?> selectorType) {
        MethodHandle getCompatible = null;
        MethodHandle setWeight = null;
        MethodHandle add = null;
        try {
            final Method compatMethod = MethodHandleCache.declaredByArity(selectorType, "getCompatible", 1);
            HostHandleBinder.open(compatMethod);
            final Class<?> pointRefType = compatMethod.getParameterTypes()[0];
            getCompatible = LOOKUP.unreflect(compatMethod).asType(OBJ_OBJ_TO_OBJ);

            try {
                final Method setMethod =
                        HostHandleBinder.publicMethod(selectorType, "setWeight", pointRefType, float.class);
                HostHandleBinder.open(setMethod);
                setWeight = LOOKUP.unreflect(setMethod).asType(OBJ_OBJ_FLOAT_TO_VOID);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                setWeight = null;
            }

            try {
                final Method addMethod =
                        HostHandleBinder.publicMethod(selectorType, "add", pointRefType, float.class, boolean.class);
                HostHandleBinder.open(addMethod);
                add = LOOKUP.unreflect(addMethod).asType(OBJ_OBJ_FLOAT_BOOL_TO_VOID);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                add = null;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            getCompatible = null;
        }
        return new SelectorOps(getCompatible, setWeight, add);
    }

    private static List<BaseRefCtor> resolveBaseRefCtors(final Class<?> warpRefType) {
        final List<BaseRefCtor> entries = new ArrayList<>();
        for (final Constructor<?> ctor : HostHandleBinder.publicConstructors(warpRefType)) {
            final Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 3 && params[1] == int.class && !params[0].isPrimitive() && !params[2].isPrimitive()) {
                try {
                    HostHandleBinder.open(ctor);
                    entries.add(new BaseRefCtor(
                            params[0],
                            params[2],
                            LOOKUP.unreflectConstructor(ctor).asType(BASE_REF_CTOR_TYPE)));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable constructor.
                }
            }
        }
        return List.copyOf(entries);
    }

    private static List<WrapRefEntry> resolveWrapRefEntries(final Class<?> refClass) {
        final List<WrapRefEntry> entries = new ArrayList<>();
        for (final Constructor<?> ctor : refClass.getDeclaredConstructors()) {
            final Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 2 && !params[0].isPrimitive() && !params[1].isPrimitive()) {
                final MethodHandle transformGetter = findFieldGetterOfType(refClass, params[1]);
                if (transformGetter == null) continue;
                try {
                    HostHandleBinder.open(ctor);
                    entries.add(new WrapRefEntry(
                            params[0], LOOKUP.unreflectConstructor(ctor).asType(OBJ_OBJ_TO_OBJ), transformGetter));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable constructor.
                }
            }
        }
        return List.copyOf(entries);
    }

    private static MethodHandle findFieldGetterOfType(final Class<?> refClass, final Class<?> fieldType) {
        for (final Field field : HostHandleBinder.declaredFieldsUp(refClass)) {
            if (fieldType.isAssignableFrom(field.getType()) && field.trySetAccessible()) {
                try {
                    return LOOKUP.unreflectGetter(field).asType(OBJ_TO_OBJ);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Try next matching field.
                }
            }
        }
        return null;
    }

    private static DragHandlerOps resolveDragHandlerOps(final Class<?> handlerType) {
        return new DragHandlerOps(unreflectPublicZeroArgObject(handlerType, HOST_WARP_BINDER_BINDER));
    }

    private static WarpBinderOps resolveWarpBinderOps(final Class<?> binderType) {
        return new WarpBinderOps(
                unreflectPublicZeroArgObject(binderType, "getSelectedPointIndex"),
                unreflectPublicZeroArgInt(binderType, "rowPointSize", true),
                unreflectPublicZeroArgInt(binderType, "columnPointSize", true),
                unreflectPublicIntArgObject(binderType, "toGridIndex"),
                unreflectPublicZeroArgObject(binderType, "getGridPoints"));
    }

    private static PairOps resolvePairOps(final Class<?> pairType) {
        return new PairOps(
                unreflectPublicZeroArgInt(pairType, "getFirst", true),
                unreflectPublicZeroArgInt(pairType, "getSecond", true));
    }

    // ------------------------------------------------------------------
    // Hot-path MethodHandle.invokeExact entry points
    // ------------------------------------------------------------------

    static float vectorX(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getX(), HOST_GVECTOR2_GET_X);
    }

    static float vectorY(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getY(), HOST_GVECTOR2_GET_Y);
    }

    static float vectorXOrNaN(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getXOrNaN(), HOST_GVECTOR2_GET_X);
    }

    static float vectorYOrNaN(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getYOrNaN(), HOST_GVECTOR2_GET_Y);
    }

    static void vectorSetX(final Object vector, final float value) throws ReflectiveOperationException {
        invokeVoidFloat(vector, VECTOR_OPS.get(vector.getClass()).setX(), HOST_GVECTOR2_SET_X, value);
    }

    static void vectorSetY(final Object vector, final float value) throws ReflectiveOperationException {
        invokeVoidFloat(vector, VECTOR_OPS.get(vector.getClass()).setY(), HOST_GVECTOR2_SET_Y, value);
    }

    static Object dragHandlerBinder(final Object handler) throws ReflectiveOperationException {
        return invokeObject(handler, DRAG_HANDLER_OPS.get(handler.getClass()).binder(), HOST_WARP_BINDER_BINDER);
    }

    static Integer warpBinderSelectedPointIndex(final Object binder) throws ReflectiveOperationException {
        final Object value = invokeObject(
                binder, WARP_BINDER_OPS.get(binder.getClass()).selectedPointIndex(), "getSelectedPointIndex");
        return value instanceof Integer number ? number : null;
    }

    static int warpBinderRowPointSize(final Object binder) throws ReflectiveOperationException {
        return invokeInt(binder, WARP_BINDER_OPS.get(binder.getClass()).rowPointSize(), "rowPointSize");
    }

    static int warpBinderColumnPointSize(final Object binder) throws ReflectiveOperationException {
        return invokeInt(binder, WARP_BINDER_OPS.get(binder.getClass()).columnPointSize(), "columnPointSize");
    }

    static Object warpBinderToGridIndex(final Object binder, final int index) throws ReflectiveOperationException {
        final MethodHandle handle = WARP_BINDER_OPS.get(binder.getClass()).toGridIndex();
        if (handle == null) throw new NoSuchMethodException(binder.getClass().getName() + "#toGridIndex");
        try {
            return handle.invokeExact(binder, index);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object warpBinderGridPoints(final Object binder) throws ReflectiveOperationException {
        return invokeObject(binder, WARP_BINDER_OPS.get(binder.getClass()).gridPoints(), "getGridPoints");
    }

    static int pairFirst(final Object pair) throws ReflectiveOperationException {
        return invokeInt(pair, PAIR_OPS.get(pair.getClass()).first(), "getFirst");
    }

    static int pairSecond(final Object pair) throws ReflectiveOperationException {
        return invokeInt(pair, PAIR_OPS.get(pair.getClass()).second(), "getSecond");
    }

    static Object newVector(final Class<?> vectorType, final float x, final float y)
            throws ReflectiveOperationException {
        final MethodHandle ctor = VECTOR_OPS.get(vectorType).newFloatFloat();
        if (ctor == null) throw new NoSuchMethodException(vectorType.getName() + ".<init>(float, float)");
        try {
            return ctor.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static float[] warpMovePositions(final Object ref) throws ReflectiveOperationException {
        final MethodHandle handle = WARP_REF_OPS.get(ref.getClass()).movePositions();
        if (handle == null) throw new NoSuchMethodException(ref.getClass().getName() + "#" + HOST_MOVE_POSITIONS);
        try {
            return (float[]) handle.invokeExact(ref);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static int warpMoveIndex(final Object ref) throws ReflectiveOperationException {
        return invokeInt(ref, WARP_REF_OPS.get(ref.getClass()).moveIndex(), HOST_MOVE_INDEX);
    }

    static Object warpMoveSource(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, WARP_REF_OPS.get(ref.getClass()).moveSource(), HOST_MOVE_SOURCE);
    }

    static int warpPointMoveIndex(final Object ref) throws ReflectiveOperationException {
        return invokeInt(ref, WARP_REF_OPS.get(ref.getClass()).pointMoveIndex(), HOST_MIRROR_POINT_MOVE_INDEX);
    }

    static Object warpGridArray(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, WARP_REF_OPS.get(ref.getClass()).gridArray(), HOST_GRID_ARRAY);
    }

    static Object warpWeightSource(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, WARP_REF_OPS.get(ref.getClass()).weightSource(), HOST_MIRROR_WEIGHT_WRITE_SOURCE);
    }

    static Object warpWeightKeyForm(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, WARP_REF_OPS.get(ref.getClass()).weightKeyForm(), HOST_MIRROR_WEIGHT_WRITE_KEY_FORM);
    }

    static Object warpPosOnCanvas(final Object ref, final Object model) throws ReflectiveOperationException {
        final MethodHandle handle = WARP_REF_OPS.get(ref.getClass()).posOnCanvas();
        if (handle == null) throw new NoSuchMethodException(ref.getClass().getName() + "#getPosOnCanvas");
        try {
            return handle.invokeExact(ref, model);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static int warpSourceCol(final Object source) throws ReflectiveOperationException {
        return invokeInt(source, WARP_SOURCE_OPS.get(source.getClass()).getCol(), "getCol");
    }

    static int warpSourceRow(final Object source) throws ReflectiveOperationException {
        return invokeInt(source, WARP_SOURCE_OPS.get(source.getClass()).getRow(), "getRow");
    }

    static int warpSourceColOrNegOne(final Object source) throws ReflectiveOperationException {
        return invokeInt(source, WARP_SOURCE_OPS.get(source.getClass()).getColOrNegOne(), "getCol");
    }

    static int warpSourceRowOrNegOne(final Object source) throws ReflectiveOperationException {
        return invokeInt(source, WARP_SOURCE_OPS.get(source.getClass()).getRowOrNegOne(), "getRow");
    }

    static Object viewCurrentEditMode(final Object view) throws ReflectiveOperationException {
        return invokeObject(view, VIEW_OPS.get(view.getClass()).currentEditMode(), "getCurrentEditMode");
    }

    static Object editModeCurrentModel(final Object editMode) throws ReflectiveOperationException {
        return invokeObject(editMode, EDIT_MODE_OPS.get(editMode.getClass()).currentModel(), "getCurrentModel");
    }

    static Class<?> resolveWarpRefClass(final ClassLoader loader, final String expectedName)
            throws ClassNotFoundException {
        final WarpRefClassBinding cached = WARP_REF_CLASSES.getOrNull(loader);
        if (cached != null && expectedName.equals(cached.className())) {
            return cached.type();
        }
        if (cached != null) {
            WARP_REF_CLASSES.invalidate(loader);
        }
        final Class<?> resolved = HostClassCache.load(loader, expectedName, false);
        WARP_REF_CLASSES.putIfAbsent(loader, new WarpRefClassBinding(expectedName, resolved));
        return resolved;
    }

    static Object newCounterpartRef(
            final Object ref,
            final Class<?> warpRefType,
            final Object source,
            final int counterpartIndex,
            final Object keyForm)
            throws ReflectiveOperationException {
        final List<BaseRefCtor> baseCtors = BASE_REF_CTORS.get(warpRefType);
        Object inner = null;
        for (int i = 0, size = baseCtors.size(); i < size; i++) {
            final BaseRefCtor entry = baseCtors.get(i);
            if (entry.sourceType().isInstance(source) && entry.formType().isInstance(keyForm)) {
                try {
                    inner = entry.ctor().invokeExact(source, counterpartIndex, keyForm);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw handleFailure(failure);
                }
                break;
            }
        }
        if (inner == null) {
            return null;
        }
        final Class<?> refClass = ref.getClass();
        if (refClass == warpRefType) {
            return inner;
        }
        final List<WrapRefEntry> wrapEntries = WRAP_REF_ENTRIES.get(refClass);
        for (int i = 0, size = wrapEntries.size(); i < size; i++) {
            final WrapRefEntry entry = wrapEntries.get(i);
            if (entry.innerType().isAssignableFrom(warpRefType)) {
                try {
                    final Object transform = entry.transformGetter().invokeExact(ref);
                    return entry.ctor().invokeExact(inner, transform);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw handleFailure(failure);
                }
            }
        }
        return null;
    }

    static Object selectorGetCompatible(final Object selector, final Object ref) throws ReflectiveOperationException {
        final MethodHandle handle = SELECTOR_OPS.get(selector.getClass()).getCompatible();
        if (handle == null) throw new NoSuchMethodException(selector.getClass().getName() + "#getCompatible");
        try {
            return handle.invokeExact(selector, ref);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static void selectorSetWeight(final Object selector, final Object ref, final float weight)
            throws ReflectiveOperationException {
        final MethodHandle handle = SELECTOR_OPS.get(selector.getClass()).setWeight();
        if (handle == null) throw new NoSuchMethodException(selector.getClass().getName() + "#setWeight");
        try {
            handle.invokeExact(selector, ref, weight);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static void selectorAdd(final Object selector, final Object ref, final float weight, final boolean reorder)
            throws ReflectiveOperationException {
        final MethodHandle handle = SELECTOR_OPS.get(selector.getClass()).add();
        if (handle == null) throw new NoSuchMethodException(selector.getClass().getName() + "#add");
        try {
            handle.invokeExact(selector, ref, weight, reorder);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object greenActionSelection(final Object action) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenActionSelection(action);
    }

    static float greenActionWeight(final Object action) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenActionWeight(action);
    }

    static Object greenSelectionRef(final Object selection) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenSelectionRef(selection);
    }

    static Object greenRefPoint(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefPoint(ref);
    }

    static int greenRefColumn(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefColumn(ref);
    }

    static int greenRefRow(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefRow(ref);
    }

    static Object greenRefType(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefType(ref);
    }

    static Object greenRefGrid(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefGrid(ref);
    }

    static Object greenRefPos(final Object ref) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenRefPos(ref);
    }

    static Object newBezierCounterpartRef(
            final Object ref,
            final Object grid,
            final Object counterpartPt,
            final int counterpartCol,
            final int counterpartRow,
            final Object kindConstant,
            final Class<?> kindType)
            throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.newBezierCounterpartRef(
                ref, grid, counterpartPt, counterpartCol, counterpartRow, kindConstant, kindType);
    }

    static void greenRefMoveToOnLocal(final Object compat, final Object target, final float weight)
            throws ReflectiveOperationException {
        NativeWarpAltGreenReflectionOps.greenRefMoveToOnLocal(compat, target, weight);
    }

    static int greenGridCol(final Object grid) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenGridCol(grid);
    }

    static int greenGridRow(final Object grid) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenGridRow(grid);
    }

    static Object greenGridPtRef(final Object grid) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenGridPtRef(grid);
    }

    static Object greenGridCompatiblePointRef(final Object grid, final Object counterRef, final Object space)
            throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenGridCompatiblePointRef(grid, counterRef, space);
    }

    static Object greenEventDelta(final Object event, final String deltaMethodName)
            throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.greenEventDelta(event, deltaMethodName);
    }

    static Object bezierPointAnchor(final Object point) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.bezierPointAnchor(point);
    }

    static int warpEditTypeSmoothLevel(final Object editType) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.warpEditTypeSmoothLevel(editType);
    }

    static Object bezierLocalSpace(final ClassLoader loader) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.bezierLocalSpace(loader);
    }

    static Object localCanvasTransform(final ClassLoader loader) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.localCanvasTransform(loader);
    }

    static Object warpSettings(final ClassLoader loader) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.warpSettings(loader);
    }

    static Object currentWarpEditType(final ClassLoader loader) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.currentWarpEditType(loader);
    }

    static Object warpEngine(final ClassLoader loader) throws ReflectiveOperationException {
        return NativeWarpAltGreenReflectionOps.warpEngine(loader);
    }

    static void warpAnchorMove(
            final Object engine,
            final boolean keepRelation,
            final Object[][] points,
            final Object pt,
            final int col,
            final int row,
            final float fx,
            final float fy)
            throws ReflectiveOperationException {
        NativeWarpAltGreenReflectionOps.warpAnchorMove(engine, keepRelation, points, pt, col, row, fx, fy);
    }

    static void warpAnchorSmooth(
            final Object engine,
            final boolean columnPass,
            final Object[][] points,
            final int col,
            final int row,
            final Object transform,
            final int dimension,
            final int smoothLevel)
            throws ReflectiveOperationException {
        NativeWarpAltGreenReflectionOps.warpAnchorSmooth(
                engine, columnPass, points, col, row, transform, dimension, smoothLevel);
    }

    static Object invokeObject(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static int invokeInt(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return (int) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static float invokeFloat(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return (float) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static void invokeVoidFloat(
            final Object target, final MethodHandle handle, final String name, final float value)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            handle.invokeExact(target, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }
}
