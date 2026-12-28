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
import java.util.concurrent.ConcurrentHashMap;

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
    private static final String HOST_SELECTION_FIELD = hostSymbol("selectionField");
    private static final String HOST_MIRROR_GREEN_TICK_REF = hostSymbol("mirrorGreenTick.ref");
    private static final String HOST_MIRROR_GREEN_TICK_POINT = hostSymbol("mirrorGreenTick.point");
    private static final String HOST_MIRROR_GREEN_TICK_COLUMN = hostSymbol("mirrorGreenTick.column");
    private static final String HOST_MIRROR_GREEN_TICK_ROW = hostSymbol("mirrorGreenTick.row");
    private static final String HOST_MIRROR_GREEN_TICK_TYPE = hostSymbol("mirrorGreenTick.type");
    private static final String HOST_MIRROR_GREEN_TICK_GRID = hostSymbol("mirrorGreenTick.grid");
    private static final String HOST_MIRROR_GREEN_TICK_WEIGHT = hostSymbol("mirrorGreenTick.weight");
    private static final String HOST_FLAG_FIELD = hostSymbol("flagField");
    private static final String HOST_SPACE_TYPE = hostSymbol("spaceType");
    private static final String HOST_COMPANION_FIELD = hostSymbol("companionField");
    private static final String HOST_COMPANION_INSTANCE_GETTER = hostSymbol("companionInstanceGetter");
    private static final String HOST_ENGINE_TYPE = hostSymbol("engineType");
    private static final String HOST_ENGINE_FIELD = hostSymbol("engineField");
    private static final String HOST_WARP_ANCHOR_MOVE_ROW_METHOD = hostSymbol("warpAnchorMoveRowMethod");
    private static final String HOST_WARP_ANCHOR_MOVE_COLUMN_METHOD = hostSymbol("warpAnchorMoveColumnMethod");
    private static final String HOST_WARP_ANCHOR_SMOOTH_ROW_METHOD = hostSymbol("warpAnchorSmoothRowMethod");
    private static final String HOST_WARP_ANCHOR_SMOOTH_COLUMN_METHOD = hostSymbol("warpAnchorSmoothColumnMethod");

    private static final String APP_SETTING_CLASS = "com.live2d.cubism.setting.AppSetting";
    private static final String LOCAL_CANVAS_TRANSFORM_CLASS =
            "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas";

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    private static final MethodType STATIC_TO_OBJ = MethodType.methodType(Object.class);
    private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT_ARRAY = MethodType.methodType(float[].class, Object.class);
    private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    private static final MethodType OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType OBJ_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType OBJ_OBJ_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class);
    private static final MethodType OBJ_OBJ_FLOAT_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class);
    private static final MethodType OBJ_OBJ_FLOAT_BOOL_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class, boolean.class);
    private static final MethodType FLOAT_FLOAT_TO_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    private static final MethodType BASE_REF_CTOR_TYPE =
            MethodType.methodType(Object.class, Object.class, int.class, Object.class);
    private static final MethodType BEZIER_REF_CTOR_TYPE = MethodType.methodType(
            Object.class, Object.class, Object.class, Object.class, int.class, int.class, Object.class, boolean.class);
    private static final MethodType ANCHOR_MOVE_TYPE = MethodType.methodType(
            void.class,
            Object.class,
            float.class,
            float.class,
            boolean.class,
            Object.class,
            Object.class,
            int.class,
            int.class);
    private static final MethodType ANCHOR_SMOOTH_TYPE = MethodType.methodType(
            void.class, Object.class, Object.class, int.class, int.class, Object.class, int.class, int.class);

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

    private static final ReflectCaches.PerClassCache<GreenActionOps> GREEN_ACTION_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveGreenActionOps);

    private static final ReflectCaches.PerClassCache<GreenSelectionOps> GREEN_SELECTION_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveGreenSelectionOps);

    private static final ReflectCaches.PerClassCache<GreenRefOps> GREEN_REF_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveGreenRefOps);

    private static final ReflectCaches.PerClassCache<GreenGridOps> GREEN_GRID_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveGreenGridOps);

    private static final ReflectCaches.PerClassCache<ConcurrentHashMap<String, GreenDeltaOps>> GREEN_DELTA_OPS =
            ReflectCaches.perClass(ignored -> new ConcurrentHashMap<>());

    private static final ReflectCaches.PerClassCache<BezierPointOps> BEZIER_POINT_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveBezierPointOps);

    private static final ReflectCaches.PerClassCache<WarpEditTypeOps> WARP_EDIT_TYPE_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWarpEditTypeOps);

    private static final ReflectCaches.PerClassCache<CompanionOps> COMPANION_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveCompanionOps);

    private static final ReflectCaches.PerClassCache<EngineOps> ENGINE_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveEngineOps);

    private static final ReflectCaches.PerClassCache<AppSettingOps> APP_SETTING_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveAppSettingOps);

    private static final ReflectCaches.PerClassCache<DeformerSettingOps> DEFORMER_SETTING_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveDeformerSettingOps);

    private static final ReflectCaches.PerClassCache<WarpDeformerSettingOps> WARP_DEFORMER_SETTING_OPS =
            ReflectCaches.perClass(NativeWarpAltReflectionOps::resolveWarpDeformerSettingOps);

    private static final ReflectCaches.PerClassLoaderCache<WarpRefClassBinding> WARP_REF_CLASSES =
            ReflectCaches.perClassLoader();

    private static final ReflectCaches.PerClassLoaderCache<GreenLoaderOps> GREEN_LOADER_OPS =
            ReflectCaches.perClassLoader(NativeWarpAltReflectionOps::resolveGreenLoaderOps);

    private record VectorOps(
            MethodHandle getX,
            MethodHandle getY,
            MethodHandle getXOrNaN,
            MethodHandle getYOrNaN,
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

    private record GreenActionOps(MethodHandle selectionGetter, MethodHandle weightGetter) {}

    private record GreenSelectionOps(MethodHandle refGetter) {}

    private record BezierRefCtor(Class<?> gridType, Class<?> pointType, Class<?> kindType, MethodHandle ctor) {}

    private record MoveToOnLocalEntry(Class<?> vectorType, MethodHandle handle) {}

    private record GreenRefOps(
            MethodHandle point,
            MethodHandle column,
            MethodHandle row,
            MethodHandle type,
            MethodHandle grid,
            MethodHandle flagGetter,
            MethodHandle pos,
            List<BezierRefCtor> ctors,
            List<MoveToOnLocalEntry> moveToOnLocal) {}

    private record GreenGridOps(
            MethodHandle bezierCol,
            MethodHandle bezierRow,
            MethodHandle bezierPtRef,
            MethodHandle getCompatiblePointRef) {}

    private record GreenDeltaOps(MethodHandle getter, boolean invalidType, boolean missing) {
        static final GreenDeltaOps INVALID_TYPE = new GreenDeltaOps(null, true, false);
        static final GreenDeltaOps MISSING = new GreenDeltaOps(null, false, true);
    }

    private record BezierPointOps(MethodHandle anchor) {}

    private record WarpEditTypeOps(MethodHandle smoothLevel) {}

    private record CompanionOps(MethodHandle instanceGetter) {}

    private record EngineOps(
            MethodHandle moveRow, MethodHandle moveCol, MethodHandle smoothRow, MethodHandle smoothCol) {}

    private record AppSettingOps(MethodHandle getDeformer) {}

    private record DeformerSettingOps(MethodHandle getWarpDeformer) {}

    private record WarpDeformerSettingOps(MethodHandle getCurrentWarpEditType) {}

    private record WarpRefClassBinding(String className, Class<?> type) {}

    private record GreenLoaderOps(
            MethodHandle spaceCompanionGetter,
            MethodHandle engineGetter,
            MethodHandle appSettingInstanceGetter,
            MethodHandle localCanvasCompanionGetter) {}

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

    private static ReflectiveOperationException handleFailure(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new InvocationTargetException(failure);
    }

    private static MethodHandle unreflectPublicZeroArgObject(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            HostHandleBinder.open(method);
            return LOOKUP.unreflect(method).asType(OBJ_TO_OBJ);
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

    private static MethodHandle unreflectPublicZeroArgInt(
            final Class<?> owner, final String name, final boolean negOneOnNonNumber) {
        try {
            final Method method = HostHandleBinder.publicMethod(owner, name);
            HostHandleBinder.open(method);
            return adaptToInt(LOOKUP.unreflect(method), negOneOnNonNumber);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectPublicZeroArgFloat(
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
        final MethodHandle getX = unreflectPublicZeroArgFloat(type, "getX", false);
        final MethodHandle getY = unreflectPublicZeroArgFloat(type, "getY", false);
        final MethodHandle getXOrNaN = unreflectPublicZeroArgFloat(type, "getX", true);
        final MethodHandle getYOrNaN = unreflectPublicZeroArgFloat(type, "getY", true);
        MethodHandle newFloatFloat = null;
        try {
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(type, float.class, float.class);
            HostHandleBinder.open(ctor);
            newFloatFloat = LOOKUP.unreflectConstructor(ctor).asType(FLOAT_FLOAT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newFloatFloat = null;
        }
        return new VectorOps(getX, getY, getXOrNaN, getYOrNaN, newFloatFloat);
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
        for (final Constructor<?> ctor : warpRefType.getConstructors()) {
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

    private static GreenActionOps resolveGreenActionOps(final Class<?> actionType) {
        MethodHandle selectionGetter = null;
        try {
            final Field selectionField = HostHandleBinder.declaredField(actionType, HOST_SELECTION_FIELD);
            HostHandleBinder.open(selectionField);
            selectionGetter = LOOKUP.unreflectGetter(selectionField).asType(OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            selectionGetter = null;
        }
        final MethodHandle weightGetter = unreflectPublicZeroArgFloat(actionType, HOST_MIRROR_GREEN_TICK_WEIGHT, true);
        return new GreenActionOps(selectionGetter, weightGetter);
    }

    private static GreenSelectionOps resolveGreenSelectionOps(final Class<?> selectionType) {
        return new GreenSelectionOps(unreflectPublicZeroArgObject(selectionType, HOST_MIRROR_GREEN_TICK_REF));
    }

    private static GreenRefOps resolveGreenRefOps(final Class<?> refType) {
        MethodHandle flagGetter = null;
        try {
            final Field flagField = HostHandleBinder.declaredField(refType, HOST_FLAG_FIELD);
            HostHandleBinder.open(flagField);
            if (flagField.getType() == boolean.class) {
                flagGetter = LOOKUP.unreflectGetter(flagField).asType(OBJ_TO_BOOL);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            flagGetter = null;
        }
        final List<BezierRefCtor> ctors = new ArrayList<>();
        for (final Constructor<?> ctor : refType.getConstructors()) {
            final Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 7
                    && !params[0].isPrimitive()
                    && !params[1].isPrimitive()
                    && !params[2].isPrimitive()
                    && params[3] == int.class
                    && params[4] == int.class
                    && !params[5].isPrimitive()
                    && params[6] == boolean.class) {
                try {
                    HostHandleBinder.open(ctor);
                    ctors.add(new BezierRefCtor(
                            params[0],
                            params[2],
                            params[5],
                            LOOKUP.unreflectConstructor(ctor).asType(BEZIER_REF_CTOR_TYPE)));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable constructor.
                }
            }
        }
        final List<MoveToOnLocalEntry> moves = new ArrayList<>();
        for (final Method method : MethodHandleCache.overloads(refType, "moveToOnLocal", 2)) {
            final Class<?>[] params = method.getParameterTypes();
            if (!params[0].isPrimitive() && params[1] == float.class) {
                try {
                    HostHandleBinder.open(method);
                    moves.add(new MoveToOnLocalEntry(
                            params[0], LOOKUP.unreflect(method).asType(OBJ_OBJ_FLOAT_TO_VOID)));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable overload.
                }
            }
        }
        return new GreenRefOps(
                unreflectPublicZeroArgObject(refType, HOST_MIRROR_GREEN_TICK_POINT),
                unreflectPublicZeroArgInt(refType, HOST_MIRROR_GREEN_TICK_COLUMN, true),
                unreflectPublicZeroArgInt(refType, HOST_MIRROR_GREEN_TICK_ROW, true),
                unreflectPublicZeroArgObject(refType, HOST_MIRROR_GREEN_TICK_TYPE),
                unreflectPublicZeroArgObject(refType, HOST_MIRROR_GREEN_TICK_GRID),
                flagGetter,
                unreflectPublicZeroArgObject(refType, "getPos"),
                List.copyOf(ctors),
                List.copyOf(moves));
    }

    private static GreenGridOps resolveGreenGridOps(final Class<?> gridType) {
        MethodHandle compat = null;
        try {
            final Method method = MethodHandleCache.declaredByArity(gridType, "getCompatiblePointRef", 2);
            HostHandleBinder.open(method);
            compat = LOOKUP.unreflect(method).asType(OBJ_OBJ_OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            compat = null;
        }
        return new GreenGridOps(
                unreflectPublicZeroArgInt(gridType, "getBezierCol", true),
                unreflectPublicZeroArgInt(gridType, "getBezierRow", true),
                unreflectPublicZeroArgObject(gridType, "getBezierPtRef"),
                compat);
    }

    private static GreenDeltaOps resolveGreenDeltaOps(final Class<?> eventType, final String methodName) {
        try {
            final Method deltaGetter = HostHandleBinder.publicMethod(eventType, methodName);
            final Class<?> deltaType = deltaGetter.getReturnType();
            if (deltaType.isPrimitive()
                    || HostHandleBinder.publicMethod(deltaType, hostSymbol("gVector2.getX"))
                                    .getReturnType()
                            != float.class
                    || HostHandleBinder.publicMethod(deltaType, hostSymbol("gVector2.getY"))
                                    .getReturnType()
                            != float.class) {
                return GreenDeltaOps.INVALID_TYPE;
            }
            HostHandleBinder.open(deltaGetter);
            return new GreenDeltaOps(LOOKUP.unreflect(deltaGetter).asType(OBJ_TO_OBJ), false, false);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return GreenDeltaOps.MISSING;
        }
    }

    private static BezierPointOps resolveBezierPointOps(final Class<?> pointType) {
        return new BezierPointOps(unreflectPublicZeroArgObject(pointType, "getAnchor"));
    }

    private static WarpEditTypeOps resolveWarpEditTypeOps(final Class<?> editTypeClass) {
        return new WarpEditTypeOps(unreflectPublicZeroArgInt(editTypeClass, "getSmoothLevel", true));
    }

    private static CompanionOps resolveCompanionOps(final Class<?> companionType) {
        return new CompanionOps(unreflectPublicZeroArgObject(companionType, HOST_COMPANION_INSTANCE_GETTER));
    }

    private static EngineOps resolveEngineOps(final Class<?> engineType) {
        MethodHandle moveRow = null;
        MethodHandle moveCol = null;
        MethodHandle smoothRow = null;
        MethodHandle smoothCol = null;
        for (final Method method : engineType.getDeclaredMethods()) {
            final String name = method.getName();
            final Class<?>[] params = method.getParameterTypes();
            if (params.length == 7
                    && params[0] == float.class
                    && params[1] == float.class
                    && params[2] == boolean.class
                    && params[3].isArray()
                    && !params[4].isPrimitive()
                    && params[5] == int.class
                    && params[6] == int.class) {
                try {
                    if (moveRow == null && HOST_WARP_ANCHOR_MOVE_ROW_METHOD.equals(name)) {
                        HostHandleBinder.open(method);
                        moveRow = LOOKUP.unreflect(method).asType(ANCHOR_MOVE_TYPE);
                    } else if (moveCol == null && HOST_WARP_ANCHOR_MOVE_COLUMN_METHOD.equals(name)) {
                        HostHandleBinder.open(method);
                        moveCol = LOOKUP.unreflect(method).asType(ANCHOR_MOVE_TYPE);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable method.
                }
            } else if (params.length == 6
                    && params[0].isArray()
                    && params[1] == int.class
                    && params[2] == int.class
                    && !params[3].isPrimitive()
                    && params[4] == int.class
                    && params[5] == int.class) {
                try {
                    if (smoothRow == null && HOST_WARP_ANCHOR_SMOOTH_ROW_METHOD.equals(name)) {
                        HostHandleBinder.open(method);
                        smoothRow = LOOKUP.unreflect(method).asType(ANCHOR_SMOOTH_TYPE);
                    } else if (smoothCol == null && HOST_WARP_ANCHOR_SMOOTH_COLUMN_METHOD.equals(name)) {
                        HostHandleBinder.open(method);
                        smoothCol = LOOKUP.unreflect(method).asType(ANCHOR_SMOOTH_TYPE);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Skip unopenable method.
                }
            }
        }
        return new EngineOps(moveRow, moveCol, smoothRow, smoothCol);
    }

    private static AppSettingOps resolveAppSettingOps(final Class<?> type) {
        return new AppSettingOps(unreflectPublicZeroArgObject(type, "getDeformer"));
    }

    private static DeformerSettingOps resolveDeformerSettingOps(final Class<?> type) {
        return new DeformerSettingOps(unreflectPublicZeroArgObject(type, "getWarpDeformer"));
    }

    private static WarpDeformerSettingOps resolveWarpDeformerSettingOps(final Class<?> type) {
        return new WarpDeformerSettingOps(unreflectPublicZeroArgObject(type, "getCurrentWarpEditType"));
    }

    private static MethodHandle unreflectStaticField(
            final ClassLoader loader, final String className, final String fieldName) {
        try {
            final Class<?> type = HostClassCache.load(loader, className, false);
            final Field field = HostHandleBinder.declaredField(type, fieldName);
            HostHandleBinder.open(field);
            return LOOKUP.unreflectGetter(field).asType(STATIC_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static GreenLoaderOps resolveGreenLoaderOps(final ClassLoader loader) {
        return new GreenLoaderOps(
                unreflectStaticField(loader, HOST_SPACE_TYPE, HOST_COMPANION_FIELD),
                unreflectStaticField(loader, HOST_ENGINE_TYPE, HOST_ENGINE_FIELD),
                unreflectStaticField(loader, APP_SETTING_CLASS, "INSTANCE"),
                unreflectStaticField(loader, LOCAL_CANVAS_TRANSFORM_CLASS, "Companion"));
    }

    // ------------------------------------------------------------------
    // Hot-path MethodHandle.invokeExact entry points
    // ------------------------------------------------------------------

    static float vectorX(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getX(), "getX");
    }

    static float vectorY(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getY(), "getY");
    }

    static float vectorXOrNaN(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getXOrNaN(), "getX");
    }

    static float vectorYOrNaN(final Object vector) throws ReflectiveOperationException {
        return invokeFloat(vector, VECTOR_OPS.get(vector.getClass()).getYOrNaN(), "getY");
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
        final MethodHandle getter = GREEN_ACTION_OPS.get(action.getClass()).selectionGetter();
        if (getter == null) throw new NoSuchFieldException(action.getClass().getName() + "#" + HOST_SELECTION_FIELD);
        try {
            return getter.invokeExact(action);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static float greenActionWeight(final Object action) throws ReflectiveOperationException {
        return invokeFloat(
                action, GREEN_ACTION_OPS.get(action.getClass()).weightGetter(), HOST_MIRROR_GREEN_TICK_WEIGHT);
    }

    static Object greenSelectionRef(final Object selection) throws ReflectiveOperationException {
        return invokeObject(
                selection, GREEN_SELECTION_OPS.get(selection.getClass()).refGetter(), HOST_MIRROR_GREEN_TICK_REF);
    }

    static Object greenRefPoint(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, GREEN_REF_OPS.get(ref.getClass()).point(), HOST_MIRROR_GREEN_TICK_POINT);
    }

    static int greenRefColumn(final Object ref) throws ReflectiveOperationException {
        return invokeInt(ref, GREEN_REF_OPS.get(ref.getClass()).column(), HOST_MIRROR_GREEN_TICK_COLUMN);
    }

    static int greenRefRow(final Object ref) throws ReflectiveOperationException {
        return invokeInt(ref, GREEN_REF_OPS.get(ref.getClass()).row(), HOST_MIRROR_GREEN_TICK_ROW);
    }

    static Object greenRefType(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, GREEN_REF_OPS.get(ref.getClass()).type(), HOST_MIRROR_GREEN_TICK_TYPE);
    }

    static Object greenRefGrid(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, GREEN_REF_OPS.get(ref.getClass()).grid(), HOST_MIRROR_GREEN_TICK_GRID);
    }

    static Object greenRefPos(final Object ref) throws ReflectiveOperationException {
        return invokeObject(ref, GREEN_REF_OPS.get(ref.getClass()).pos(), "getPos");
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
        final GreenRefOps ops = GREEN_REF_OPS.get(ref.getClass());
        if (ops.flagGetter() == null) {
            throw new NoSuchFieldException(ref.getClass().getName() + "#" + HOST_FLAG_FIELD);
        }
        final boolean flag;
        try {
            flag = (boolean) ops.flagGetter().invokeExact(ref);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        final List<BezierRefCtor> ctors = ops.ctors();
        for (int i = 0, size = ctors.size(); i < size; i++) {
            final BezierRefCtor entry = ctors.get(i);
            if (entry.gridType().isInstance(grid)
                    && entry.pointType().isInstance(counterpartPt)
                    && entry.kindType().isAssignableFrom(kindType)) {
                final Object pos = invokeObject(ref, ops.pos(), "getPos");
                try {
                    return entry.ctor()
                            .invokeExact(grid, pos, counterpartPt, counterpartCol, counterpartRow, kindConstant, flag);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw handleFailure(failure);
                }
            }
        }
        return null;
    }

    static void greenRefMoveToOnLocal(final Object compat, final Object target, final float weight)
            throws ReflectiveOperationException {
        final List<MoveToOnLocalEntry> overloads =
                GREEN_REF_OPS.get(compat.getClass()).moveToOnLocal();
        final Class<?> targetType = target.getClass();
        for (int i = 0, size = overloads.size(); i < size; i++) {
            final MoveToOnLocalEntry entry = overloads.get(i);
            if (entry.vectorType().isAssignableFrom(targetType)) {
                try {
                    entry.handle().invokeExact(compat, target, weight);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw handleFailure(failure);
                }
            }
        }
        throw new NoSuchMethodException(compat.getClass().getName() + "#moveToOnLocal");
    }

    static int greenGridCol(final Object grid) throws ReflectiveOperationException {
        return invokeInt(grid, GREEN_GRID_OPS.get(grid.getClass()).bezierCol(), "getBezierCol");
    }

    static int greenGridRow(final Object grid) throws ReflectiveOperationException {
        return invokeInt(grid, GREEN_GRID_OPS.get(grid.getClass()).bezierRow(), "getBezierRow");
    }

    static Object greenGridPtRef(final Object grid) throws ReflectiveOperationException {
        return invokeObject(grid, GREEN_GRID_OPS.get(grid.getClass()).bezierPtRef(), "getBezierPtRef");
    }

    static Object greenGridCompatiblePointRef(final Object grid, final Object counterRef, final Object space)
            throws ReflectiveOperationException {
        final MethodHandle handle = GREEN_GRID_OPS.get(grid.getClass()).getCompatiblePointRef();
        if (handle == null) throw new NoSuchMethodException(grid.getClass().getName() + "#getCompatiblePointRef");
        try {
            return handle.invokeExact(grid, counterRef, space);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object greenEventDelta(final Object event, final String deltaMethodName)
            throws ReflectiveOperationException {
        final Class<?> eventType = event.getClass();
        final ConcurrentHashMap<String, GreenDeltaOps> byName = GREEN_DELTA_OPS.get(eventType);
        final GreenDeltaOps ops =
                byName.computeIfAbsent(deltaMethodName, name -> resolveGreenDeltaOps(eventType, name));
        if (ops.invalidType()) {
            return INVALID_DELTA;
        }
        if (ops.missing() || ops.getter() == null) {
            throw new NoSuchMethodException(eventType.getName() + "#" + deltaMethodName);
        }
        try {
            return ops.getter().invokeExact(event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object bezierPointAnchor(final Object point) throws ReflectiveOperationException {
        return invokeObject(point, BEZIER_POINT_OPS.get(point.getClass()).anchor(), "getAnchor");
    }

    static int warpEditTypeSmoothLevel(final Object editType) throws ReflectiveOperationException {
        return invokeInt(editType, WARP_EDIT_TYPE_OPS.get(editType.getClass()).smoothLevel(), "getSmoothLevel");
    }

    static Object bezierLocalSpace(final ClassLoader loader) throws ReflectiveOperationException {
        final MethodHandle companionGetter = GREEN_LOADER_OPS.get(loader).spaceCompanionGetter();
        if (companionGetter == null) {
            throw new ClassNotFoundException(HOST_SPACE_TYPE);
        }
        final Object companion;
        try {
            companion = companionGetter.invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (companion == null) {
            return null;
        }
        return invokeObject(
                companion, COMPANION_OPS.get(companion.getClass()).instanceGetter(), HOST_COMPANION_INSTANCE_GETTER);
    }

    static Object localCanvasTransform(final ClassLoader loader) throws ReflectiveOperationException {
        final MethodHandle companionGetter = GREEN_LOADER_OPS.get(loader).localCanvasCompanionGetter();
        if (companionGetter == null) {
            throw new ClassNotFoundException(LOCAL_CANVAS_TRANSFORM_CLASS);
        }
        final Object companion;
        try {
            companion = companionGetter.invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (companion == null) {
            return null;
        }
        return invokeObject(
                companion, COMPANION_OPS.get(companion.getClass()).instanceGetter(), HOST_COMPANION_INSTANCE_GETTER);
    }

    static Object warpSettings(final ClassLoader loader) throws ReflectiveOperationException {
        final MethodHandle instanceGetter = GREEN_LOADER_OPS.get(loader).appSettingInstanceGetter();
        if (instanceGetter == null) {
            throw new ClassNotFoundException(APP_SETTING_CLASS);
        }
        final Object settings;
        try {
            settings = instanceGetter.invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
        if (settings == null) {
            return null;
        }
        final Object deformer =
                invokeObject(settings, APP_SETTING_OPS.get(settings.getClass()).getDeformer(), "getDeformer");
        if (deformer == null) {
            return null;
        }
        return invokeObject(
                deformer, DEFORMER_SETTING_OPS.get(deformer.getClass()).getWarpDeformer(), "getWarpDeformer");
    }

    static Object currentWarpEditType(final ClassLoader loader) throws ReflectiveOperationException {
        final Object warp = warpSettings(loader);
        if (warp == null) {
            return null;
        }
        return invokeObject(
                warp,
                WARP_DEFORMER_SETTING_OPS.get(warp.getClass()).getCurrentWarpEditType(),
                "getCurrentWarpEditType");
    }

    static Object warpEngine(final ClassLoader loader) throws ReflectiveOperationException {
        final MethodHandle engineGetter = GREEN_LOADER_OPS.get(loader).engineGetter();
        if (engineGetter == null) {
            throw new ClassNotFoundException(HOST_ENGINE_TYPE);
        }
        try {
            return engineGetter.invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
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
        final EngineOps ops = ENGINE_OPS.get(engine.getClass());
        final MethodHandle handle = keepRelation ? ops.moveCol() : ops.moveRow();
        if (handle == null) {
            return;
        }
        try {
            handle.invokeExact(engine, fx, fy, true, (Object) points, pt, col, row);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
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
        final EngineOps ops = ENGINE_OPS.get(engine.getClass());
        final MethodHandle handle = columnPass ? ops.smoothCol() : ops.smoothRow();
        if (handle == null) {
            return;
        }
        try {
            handle.invokeExact(engine, (Object) points, col, row, transform, dimension, smoothLevel);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static Object invokeObject(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static int invokeInt(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return (int) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static float invokeFloat(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return (float) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }
}
