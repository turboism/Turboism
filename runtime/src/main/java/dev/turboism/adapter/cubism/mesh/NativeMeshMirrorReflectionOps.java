package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Reflective host access shared by the mesh-mirror bridge and its extracted helpers.
 *
 * <p>Every lookup fails closed: an unresolved member surfaces as a {@link NoSuchMethodException} or
 * {@link NoSuchFieldException} at the call site instead of a silent default. Hot-path members are bound once per
 * {@link Class} via {@link ClassValue} ({@link ReflectCaches#perClass}) or per {@link ClassLoader} via
 * {@link ReflectCaches#perClassLoader} and invoked through {@link MethodHandle#invokeExact}, avoiding repeated
 * reflection lookups, varargs array allocations, primitive boxing, and strong retention of unloaded class loaders.
 */
final class NativeMeshMirrorReflectionOps {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_CONTEXTS_VALUE = hostSymbol("contexts.value");

    private static final String HOST_DRAWER_SORT_ORDER_METHOD = hostSymbol("drawerSortOrderMethod");
    private static final String HOST_DRAW_AXES_LINE_METHOD = hostSymbol("drawAxesLineMethod");
    private static final String HOST_LEGACY_AXIS_DRAW_METHOD = hostSymbol("legacyAxisDrawMethod");
    private static final String HOST_MOVE_TO_ON_LOCAL = hostSymbol("nativeMeshMirrorReflectionOps.moveToOnLocal");
    private static final String HOST_PLUS_ASSIGN = hostSymbol("nativeMeshMirrorReflectionOps.plusAssign");
    private static final String HOST_NATIVE_SEGMENT_COMPLETE_PACK = hostSymbol("nativeSegment.completePack");
    private static final String HOST_NATIVE_SEGMENT_DRAWER = hostSymbol("nativeSegment.drawer");
    private static final String HOST_NATIVE_SEGMENT_VIEW_CONTEXT = hostSymbol("nativeSegment.viewContext");
    private static final String HOST_POINT_ID_VALUE = hostSymbol("pointId.value");
    private static final String HOST_POINT_MESH_MESH = hostSymbol("pointMesh.mesh");
    private static final String HOST_SORTING_LAYER = hostSymbol("sortingLayer");
    private static final String HOST_SORTING_LAYER2 = hostSymbol("sortingLayer2");
    static final Class<?>[] NO_PARAMS = new Class<?>[0];

    private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    private static final MethodType OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType OBJ_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType OBJ_INT_TO_VOID = MethodType.methodType(void.class, Object.class, int.class);
    private static final MethodType FLOAT_FLOAT_TO_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    private static final MethodType INT_INT_TO_OBJ = MethodType.methodType(Object.class, int.class, int.class);
    private static final MethodType INT_INT_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, int.class, int.class, Object.class);
    private static final MethodType DRAW_LINE_TYPE = MethodType.methodType(
            void.class, Object.class, Object.class, Object.class, Object.class, float.class, float.class);
    private static final MethodType LEGACY_DRAW_TYPE = MethodType.methodType(
            void.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            float.class,
            float.class,
            int.class,
            Object.class);

    private static final MethodHandle NUMBER_TO_FLOAT = resolveHelper("numberToFloat", OBJ_TO_FLOAT);
    private static final MethodHandle NUMBER_TO_INT = resolveHelper("numberToInt", OBJ_TO_INT);
    private static final MethodHandle OBJECT_TO_BOOLEAN = resolveHelper("objectToBoolean", OBJ_TO_BOOL);

    private static final ReflectCaches.PerClassCache<VectorOps> VECTOR_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveVectorOps);

    private static final ReflectCaches.PerClassCache<PointOps> POINT_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolvePointOps);

    private static final ReflectCaches.PerClassCache<EdgeOps> EDGE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveEdgeOps);

    private static final ReflectCaches.PerClassCache<LegacyDrawOps> LEGACY_DRAW_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveLegacyDrawOps);

    private static final ReflectCaches.PerClassCache<DrawImplOps> DRAW_IMPL_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveDrawImplOps);

    private static final ReflectCaches.PerClassCache<ViewContextOps> VIEW_CONTEXT_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveViewContextOps);

    private static final ReflectCaches.PerClassCache<RenderSystemOps> RENDER_SYSTEM_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveRenderSystemOps);

    private static final ReflectCaches.PerClassCache<SceneGraphOps> SCENE_GRAPH_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveSceneGraphOps);

    private static final ReflectCaches.PerClassCache<DrawerOps> DRAWER_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveDrawerOps);

    private static final ReflectCaches.PerClassCache<ViewAreaOps> VIEW_AREA_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveViewAreaOps);

    private static final ReflectCaches.PerClassCache<CompletePackOps> COMPLETE_PACK_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveCompletePackOps);

    private static final ReflectCaches.PerClassCache<MainViewPanelOps> MAIN_VIEW_PANEL_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveMainViewPanelOps);

    private static final ReflectCaches.PerClassCache<RectOps> RECT_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveRectOps);

    private static final ReflectCaches.PerClassCache<EditModeOps> EDIT_MODE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveEditModeOps);

    private static final ReflectCaches.PerClassCache<CameraOps> CAMERA_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveCameraOps);

    private static final ReflectCaches.PerClassCache<ToolModeOps> TOOL_MODE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveToolModeOps);

    private static final ReflectCaches.PerClassCache<CanvasSizeOps> CANVAS_SIZE_OPS =
            ReflectCaches.perClass(NativeMeshMirrorReflectionOps::resolveCanvasSizeOps);

    private static final ReflectCaches.PerClassCache<ConcurrentHashMap<String, PropertyReader>> PROPERTY_READERS =
            ReflectCaches.perClass(ignored -> new ConcurrentHashMap<>());

    private static final ReflectCaches.PerClassLoaderCache<HostValueOps> HOST_VALUE_OPS =
            ReflectCaches.perClassLoader(NativeMeshMirrorReflectionOps::resolveHostValueOps);

    private static final ReflectCaches.PerClassCache<Object[]> ENUM_CONSTANTS =
            ReflectCaches.perClass(type -> type.isEnum() ? type.getEnumConstants() : null);

    private static final ConcurrentHashMap<FieldKey, Optional<Field>> STATIC_FIELDS = new ConcurrentHashMap<>();

    private record FieldKey(ClassLoader loader, String className, String fieldName) {}

    private record VectorOps(
            MethodHandle getX, MethodHandle getY, Constructor<?> ctorFloatFloat, MethodHandle newFloatFloat) {}

    private record PointOps(MethodHandle getPos, MethodHandle pointIdInt, MethodHandle pointIdObj) {}

    private record EdgeOps(
            MethodHandle getIndex1Int,
            MethodHandle getIndex1Obj,
            MethodHandle getIndex2Int,
            MethodHandle getIndex2Obj,
            MethodHandle getType,
            MethodHandle threeArgCtor) {}

    private record LegacyDrawOps(List<MethodHandle> overloads) {}

    private record DrawImplOps(MethodHandle viewContext, MethodHandle completePack) {}

    private record ViewContextOps(
            MethodHandle renderSystem,
            MethodHandle sceneGraph,
            MethodHandle viewArea,
            MethodHandle cameraManager,
            PropertyReader currentEditMode) {}

    private record RenderSystemOps(MethodHandle drawer) {}

    private record SceneGraphOps(MethodHandle objectsOnCanvas) {}

    private record UnaryDispatch(Class<?> paramType, MethodHandle handle) {}

    private record DrawerOps(
            MethodHandle sortOrderInt, List<UnaryDispatch> sortOrderObjects, List<MethodHandle> drawLines) {}

    private record ViewAreaOps(MethodHandle viewport) {}

    private record CompletePackOps(MethodHandle mainViewPanel) {}

    private record MainViewPanelOps(MethodHandle rect) {}

    private record RectOps(MethodHandle getX, MethodHandle getY, MethodHandle getW, MethodHandle getH) {}

    private record EditModeOps(MethodHandle editDataList) {}

    private record CameraOps(
            MethodHandle isSafeEditOnPlaneXY,
            List<MethodHandle> documentToComponent,
            List<MethodHandle> componentToDocument) {}

    private record ToolModeOps(MethodHandle ctrlCubism) {}

    private record CanvasSizeOps(MethodHandle width, MethodHandle height) {}

    private record PropertyReader(MethodHandle getter, MethodHandle cubismGetter, MethodHandle fieldGetter) {
        boolean isAbsent() {
            return getter == null && cubismGetter == null && fieldGetter == null;
        }
    }

    private record HostValueOps(MethodHandle newGVector2, MethodHandle newCPoint, Object sortingLayer2) {}

    private static MethodHandle resolveHelper(final String name, final MethodType type) {
        try {
            return HostMemberReflector.unreflectMethod(HostHandleBinder.declaredMethodMember(
                    NativeMeshMirrorReflectionOps.class, name, type.parameterArray()));
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static float numberToFloat(final Object value) {
        return number(value).floatValue();
    }

    static int numberToInt(final Object value) {
        return number(value).intValue();
    }

    static boolean objectToBoolean(final Object value) {
        return Boolean.TRUE.equals(value);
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

    private static MethodHandle unreflectZeroArgObject(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.findMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            return HostMemberReflector.unreflectMethod(method).asType(OBJ_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle adaptToFloat(final MethodHandle handle) {
        final Class<?> ret = handle.type().returnType();
        if (ret == float.class) {
            return handle.asType(OBJ_TO_FLOAT);
        }
        if (ret == int.class || ret == short.class || ret == byte.class || ret == long.class || ret == double.class) {
            return MethodHandles.explicitCastArguments(handle, OBJ_TO_FLOAT);
        }
        return MethodHandles.filterReturnValue(handle.asType(OBJ_TO_OBJ), NUMBER_TO_FLOAT);
    }

    private static MethodHandle adaptToInt(final MethodHandle handle) {
        final Class<?> ret = handle.type().returnType();
        if (ret == int.class) {
            return handle.asType(OBJ_TO_INT);
        }
        if (ret == short.class || ret == byte.class || ret == long.class || ret == float.class || ret == double.class) {
            return MethodHandles.explicitCastArguments(handle, OBJ_TO_INT);
        }
        return MethodHandles.filterReturnValue(handle.asType(OBJ_TO_OBJ), NUMBER_TO_INT);
    }

    private static MethodHandle adaptToBoolean(final MethodHandle handle) {
        if (handle.type().returnType() == boolean.class) {
            return handle.asType(OBJ_TO_BOOL);
        }
        return MethodHandles.filterReturnValue(handle.asType(OBJ_TO_OBJ), OBJECT_TO_BOOLEAN);
    }

    private static MethodHandle unreflectZeroArgFloat(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.findMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            return adaptToFloat(HostMemberReflector.unreflectMethod(method));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectZeroArgInt(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.findMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            return adaptToInt(HostMemberReflector.unreflectMethod(method));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static MethodHandle unreflectZeroArgBoolean(final Class<?> owner, final String name) {
        try {
            final Method method = HostHandleBinder.findMethod(owner, name);
            if (method == null || method.getParameterCount() != 0) return null;
            return adaptToBoolean(HostMemberReflector.unreflectMethod(method));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static List<MethodHandle> unreflectUnaryObjectOverloads(final Class<?> owner, final String name) {
        final List<MethodHandle> resolved = new ArrayList<>();
        for (Method method : HostMemberReflector.overloads(owner, name, 1)) {
            if (Modifier.isStatic(method.getModifiers())) continue;
            if (method.getParameterTypes()[0].isPrimitive()) continue;
            try {
                HostHandleBinder.open(method);
                resolved.add(HostMemberReflector.unreflectMethod(method).asType(OBJ_OBJ_TO_OBJ));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Skip unopenable overload.
            }
        }
        return List.copyOf(resolved);
    }

    private static VectorOps resolveVectorOps(final Class<?> type) {
        final MethodHandle getX = unreflectZeroArgFloat(type, "getX");
        final MethodHandle getY = unreflectZeroArgFloat(type, "getY");
        Constructor<?> ctor = null;
        MethodHandle newFloatFloat = null;
        try {
            ctor = HostHandleBinder.optionalDeclaredConstructorMember(type, float.class, float.class);
            if (ctor != null) {
                newFloatFloat = HostMemberReflector.unreflectConstructor(ctor).asType(FLOAT_FLOAT_TO_OBJ);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            ctor = null;
            newFloatFloat = null;
        }
        return new VectorOps(getX, getY, ctor, newFloatFloat);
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

    private static LegacyDrawOps resolveLegacyDrawOps(final Class<?> drawerType) {
        final List<MethodHandle> overloads = new ArrayList<>();
        for (Method method : HostMemberReflector.declaredOverloads(drawerType, HOST_LEGACY_AXIS_DRAW_METHOD, 8)) {
            if (!Modifier.isStatic(method.getModifiers())) continue;
            final Class<?>[] params = method.getParameterTypes();
            if (!params[0].isAssignableFrom(drawerType)
                    || params[1].isPrimitive()
                    || params[2].isPrimitive()
                    || params[3].isPrimitive()
                    || params[4] != float.class
                    || params[5] != float.class
                    || params[6] != int.class
                    || params[7].isPrimitive()) {
                continue;
            }
            try {
                if (!method.canAccess(null)) HostHandleBinder.open(method);
                overloads.add(HostMemberReflector.unreflectMethod(method).asType(LEGACY_DRAW_TYPE));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Try the next overload.
            }
        }
        return new LegacyDrawOps(List.copyOf(overloads));
    }

    private static DrawImplOps resolveDrawImplOps(final Class<?> type) {
        return new DrawImplOps(
                unreflectZeroArgObject(type, HOST_NATIVE_SEGMENT_VIEW_CONTEXT),
                unreflectZeroArgObject(type, HOST_NATIVE_SEGMENT_COMPLETE_PACK));
    }

    private static ViewContextOps resolveViewContextOps(final Class<?> type) {
        return new ViewContextOps(
                unreflectZeroArgObject(type, "getRenderSystem"),
                unreflectZeroArgObject(type, "getSceneGraph"),
                unreflectZeroArgObject(type, "getViewArea"),
                unreflectZeroArgObject(type, "getCameraManager"),
                resolvePropertyReader(type, "currentEditMode"));
    }

    private static RenderSystemOps resolveRenderSystemOps(final Class<?> type) {
        return new RenderSystemOps(unreflectZeroArgObject(type, HOST_NATIVE_SEGMENT_DRAWER));
    }

    private static SceneGraphOps resolveSceneGraphOps(final Class<?> type) {
        return new SceneGraphOps(unreflectZeroArgObject(type, "getObjectsOnCanvas"));
    }

    private static DrawerOps resolveDrawerOps(final Class<?> type) {
        MethodHandle sortOrderInt = null;
        MethodHandle sortOrderIntFallback = null;
        final List<UnaryDispatch> sortOrderObjects = new ArrayList<>();
        for (Method method : HostMemberReflector.overloads(type, HOST_DRAWER_SORT_ORDER_METHOD, 1)) {
            if (Modifier.isStatic(method.getModifiers())) continue;
            final Class<?> param = method.getParameterTypes()[0];
            try {
                HostHandleBinder.open(method);
                final MethodHandle unreflected = HostMemberReflector.unreflectMethod(method);
                if (param == int.class || param == Integer.class) {
                    if (sortOrderInt == null) sortOrderInt = unreflected.asType(OBJ_INT_TO_VOID);
                } else if (!param.isPrimitive()) {
                    sortOrderObjects.add(new UnaryDispatch(param, unreflected.asType(OBJ_OBJ_TO_VOID)));
                    if (sortOrderIntFallback == null && (param == Object.class || param == Number.class)) {
                        sortOrderIntFallback = unreflected.asType(OBJ_INT_TO_VOID);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Skip unopenable overload.
            }
        }
        final List<MethodHandle> drawLines = new ArrayList<>();
        for (Method method : HostMemberReflector.overloads(type, HOST_DRAW_AXES_LINE_METHOD, 5)) {
            if (Modifier.isStatic(method.getModifiers())) continue;
            final Class<?>[] params = method.getParameterTypes();
            if (params[0].isPrimitive()
                    || params[1].isPrimitive()
                    || params[2].isPrimitive()
                    || params[3] != float.class
                    || params[4] != float.class) {
                continue;
            }
            try {
                HostHandleBinder.open(method);
                drawLines.add(HostMemberReflector.unreflectMethod(method).asType(DRAW_LINE_TYPE));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Skip unopenable overload.
            }
        }
        return new DrawerOps(
                sortOrderInt != null ? sortOrderInt : sortOrderIntFallback,
                List.copyOf(sortOrderObjects),
                List.copyOf(drawLines));
    }

    private static ViewAreaOps resolveViewAreaOps(final Class<?> type) {
        return new ViewAreaOps(unreflectZeroArgObject(type, "getViewAreaViewport"));
    }

    private static CompletePackOps resolveCompletePackOps(final Class<?> type) {
        return new CompletePackOps(unreflectZeroArgObject(type, "getMainViewPanel"));
    }

    private static MainViewPanelOps resolveMainViewPanelOps(final Class<?> type) {
        return new MainViewPanelOps(unreflectZeroArgObject(type, "getRect"));
    }

    private static RectOps resolveRectOps(final Class<?> type) {
        return new RectOps(
                unreflectZeroArgInt(type, "getX"),
                unreflectZeroArgInt(type, "getY"),
                unreflectZeroArgInt(type, "getW"),
                unreflectZeroArgInt(type, "getH"));
    }

    private static EditModeOps resolveEditModeOps(final Class<?> type) {
        return new EditModeOps(unreflectZeroArgObject(type, "getEditDataList"));
    }

    private static CameraOps resolveCameraOps(final Class<?> type) {
        return new CameraOps(
                unreflectZeroArgBoolean(type, "isSafeEditOnPlaneXY"),
                unreflectUnaryObjectOverloads(type, "documentToComponent"),
                unreflectUnaryObjectOverloads(type, "componentToDocument"));
    }

    private static ToolModeOps resolveToolModeOps(final Class<?> type) {
        return new ToolModeOps(unreflectZeroArgObject(type, "getCtrl$cubism"));
    }

    private static CanvasSizeOps resolveCanvasSizeOps(final Class<?> type) {
        MethodHandle width = unreflectZeroArgFloat(type, "getPixelWidth");
        if (width == null) width = unreflectZeroArgFloat(type, "getWidth");
        MethodHandle height = unreflectZeroArgFloat(type, "getPixelHeight");
        if (height == null) height = unreflectZeroArgFloat(type, "getHeight");
        return new CanvasSizeOps(width, height);
    }

    private static PropertyReader resolvePropertyReader(final Class<?> type, final String name) {
        final String getterName = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
        final MethodHandle getter = unreflectZeroArgObject(type, getterName);
        final MethodHandle cubismGetter = unreflectZeroArgObject(type, getterName + "$cubism");
        MethodHandle fieldGetter = null;
        try {
            final Field field = HostHandleBinder.findField(type, name);
            if (field != null) {
                fieldGetter = HostMemberReflector.unreflectGetter(field).asType(OBJ_TO_OBJ);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            fieldGetter = null;
        }
        return new PropertyReader(getter, cubismGetter, fieldGetter);
    }

    private static HostValueOps resolveHostValueOps(final ClassLoader loader) {
        MethodHandle newGVector2 = null;
        try {
            final Class<?> vectorClass = HostClassCache.load(loader, "com.live2d.graphics3d.type.GVector2", false);
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(vectorClass, float.class, float.class);
            newGVector2 = HostMemberReflector.unreflectConstructor(ctor).asType(FLOAT_FLOAT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newGVector2 = null;
        }
        MethodHandle newCPoint = null;
        try {
            final Class<?> pointClass = HostClassCache.load(loader, "com.live2d.type.CPoint", false);
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(pointClass, int.class, int.class);
            newCPoint = HostMemberReflector.unreflectConstructor(ctor).asType(INT_INT_TO_OBJ);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            newCPoint = null;
        }
        Object sortingLayer2 = null;
        try {
            final Field field = HostHandleBinder.declaredField(
                    HostClassCache.load(loader, HOST_SORTING_LAYER, false), HOST_SORTING_LAYER2);
            sortingLayer2 = field.get(null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            sortingLayer2 = null;
        }
        return new HostValueOps(newGVector2, newCPoint, sortingLayer2);
    }

    // ------------------------------------------------------------------
    // Hot-path MethodHandle.invokeExact entry points.
    // ------------------------------------------------------------------

    static boolean hasVectorCoordinates(final Class<?> vectorType) {
        if (vectorType == null) return false;
        final VectorOps ops = VECTOR_OPS.get(vectorType);
        return ops.getX() != null && ops.getY() != null;
    }

    static float vectorX(final Object point) throws ReflectiveOperationException {
        if (point == null) throw new NoSuchMethodException("getX");
        final MethodHandle handle = VECTOR_OPS.get(point.getClass()).getX();
        if (handle == null) throw new NoSuchMethodException(point.getClass().getName() + "#getX");
        try {
            return (float) handle.invokeExact(point);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static float vectorY(final Object point) throws ReflectiveOperationException {
        if (point == null) throw new NoSuchMethodException("getY");
        final MethodHandle handle = VECTOR_OPS.get(point.getClass()).getY();
        if (handle == null) throw new NoSuchMethodException(point.getClass().getName() + "#getY");
        try {
            return (float) handle.invokeExact(point);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object newVector(final Class<?> vectorType, final float x, final float y)
            throws ReflectiveOperationException {
        if (vectorType == null) throw new NoSuchMethodException("null.<init>");
        final MethodHandle handle = VECTOR_OPS.get(vectorType).newFloatFloat();
        if (handle == null) throw new NoSuchMethodException(vectorType.getName() + ".<init>");
        try {
            return handle.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static void invokeLegacyAxisDraw(
            final Object drawer,
            final Object start,
            final Object end,
            final Object color,
            final float first,
            final float second,
            final int flags,
            final Object defaults)
            throws ReflectiveOperationException {
        if (drawer == null) throw new NoSuchMethodException("drawer");
        final List<MethodHandle> overloads =
                LEGACY_DRAW_OPS.get(drawer.getClass()).overloads();
        for (int i = 0; i < overloads.size(); i++) {
            try {
                overloads.get(i).invokeExact(drawer, start, end, color, first, second, flags, defaults);
                return;
            } catch (ClassCastException ignored) {
                // Try the next overload.
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw handleFailure(failure);
            }
        }
        throw new NoSuchMethodException(drawer.getClass().getName() + "#" + HOST_LEGACY_AXIS_DRAW_METHOD);
    }

    static Object drawImplViewContext(final Object drawImpl) throws ReflectiveOperationException {
        return invokeHandle(
                drawImpl, DRAW_IMPL_OPS.get(drawImpl.getClass()).viewContext(), HOST_NATIVE_SEGMENT_VIEW_CONTEXT);
    }

    static Object drawImplCompletePack(final Object drawImpl) throws ReflectiveOperationException {
        return invokeHandle(
                drawImpl, DRAW_IMPL_OPS.get(drawImpl.getClass()).completePack(), HOST_NATIVE_SEGMENT_COMPLETE_PACK);
    }

    static Object viewRenderSystem(final Object viewContext) throws ReflectiveOperationException {
        return invokeHandle(
                viewContext, VIEW_CONTEXT_OPS.get(viewContext.getClass()).renderSystem(), "getRenderSystem");
    }

    static Object viewSceneGraph(final Object viewContext) throws ReflectiveOperationException {
        return invokeHandle(
                viewContext, VIEW_CONTEXT_OPS.get(viewContext.getClass()).sceneGraph(), "getSceneGraph");
    }

    static Object viewArea(final Object viewContext) throws ReflectiveOperationException {
        return invokeHandle(
                viewContext, VIEW_CONTEXT_OPS.get(viewContext.getClass()).viewArea(), "getViewArea");
    }

    static Object viewCameraManager(final Object viewContext) throws ReflectiveOperationException {
        return invokeHandle(
                viewContext, VIEW_CONTEXT_OPS.get(viewContext.getClass()).cameraManager(), "getCameraManager");
    }

    static Object viewCurrentEditMode(final Object viewContext) throws ReflectiveOperationException {
        if (viewContext == null) throw new NoSuchFieldException("currentEditMode");
        return readProperty(
                viewContext, VIEW_CONTEXT_OPS.get(viewContext.getClass()).currentEditMode(), "currentEditMode");
    }

    static Object renderSystemDrawer(final Object renderSystem) throws ReflectiveOperationException {
        return invokeHandle(
                renderSystem, RENDER_SYSTEM_OPS.get(renderSystem.getClass()).drawer(), HOST_NATIVE_SEGMENT_DRAWER);
    }

    static Object sceneGraphObjectsOnCanvas(final Object sceneGraph) throws ReflectiveOperationException {
        return invokeHandle(
                sceneGraph, SCENE_GRAPH_OPS.get(sceneGraph.getClass()).objectsOnCanvas(), "getObjectsOnCanvas");
    }

    static Object sortingLayer2(final ClassLoader loader) throws ReflectiveOperationException {
        final Object value = HOST_VALUE_OPS.get(loader).sortingLayer2();
        if (value == null) throw new NoSuchFieldException(HOST_SORTING_LAYER + "#" + HOST_SORTING_LAYER2);
        return value;
    }

    static boolean drawerSortOrder(final Object drawer, final Object arg) throws ReflectiveOperationException {
        if (drawer == null) throw new NoSuchMethodException(HOST_DRAWER_SORT_ORDER_METHOD);
        final List<UnaryDispatch> overloads = DRAWER_OPS.get(drawer.getClass()).sortOrderObjects();
        for (int i = 0; i < overloads.size(); i++) {
            final UnaryDispatch entry = overloads.get(i);
            if (arg == null || entry.paramType().isInstance(arg)) {
                try {
                    entry.handle().invokeExact(drawer, arg);
                    return true;
                } catch (ClassCastException ignored) {
                    // Try next overload.
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw handleFailure(failure);
                }
            }
        }
        throw new NoSuchMethodException(drawer.getClass().getName() + "#" + HOST_DRAWER_SORT_ORDER_METHOD);
    }

    static boolean drawerSortOrder(final Object drawer, final int order) throws ReflectiveOperationException {
        if (drawer == null) throw new NoSuchMethodException(HOST_DRAWER_SORT_ORDER_METHOD);
        final MethodHandle handle = DRAWER_OPS.get(drawer.getClass()).sortOrderInt();
        if (handle == null) {
            throw new NoSuchMethodException(drawer.getClass().getName() + "#" + HOST_DRAWER_SORT_ORDER_METHOD);
        }
        try {
            handle.invokeExact(drawer, order);
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static boolean drawAxesLine(
            final Object drawer,
            final Object start,
            final Object end,
            final Object color,
            final float width,
            final float depth)
            throws ReflectiveOperationException {
        if (drawer == null) throw new NoSuchMethodException(HOST_DRAW_AXES_LINE_METHOD);
        final List<MethodHandle> overloads = DRAWER_OPS.get(drawer.getClass()).drawLines();
        for (int i = 0; i < overloads.size(); i++) {
            try {
                overloads.get(i).invokeExact(drawer, start, end, color, width, depth);
                return true;
            } catch (ClassCastException ignored) {
                // Try the next overload.
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw handleFailure(failure);
            }
        }
        throw new NoSuchMethodException(drawer.getClass().getName() + "#" + HOST_DRAW_AXES_LINE_METHOD);
    }

    static Object viewAreaViewport(final Object viewArea) throws ReflectiveOperationException {
        return invokeHandle(viewArea, VIEW_AREA_OPS.get(viewArea.getClass()).viewport(), "getViewAreaViewport");
    }

    static Object completePackMainViewPanel(final Object completePack) throws ReflectiveOperationException {
        return invokeHandle(
                completePack, COMPLETE_PACK_OPS.get(completePack.getClass()).mainViewPanel(), "getMainViewPanel");
    }

    static Object mainViewPanelRect(final Object panel) throws ReflectiveOperationException {
        return invokeHandle(panel, MAIN_VIEW_PANEL_OPS.get(panel.getClass()).rect(), "getRect");
    }

    static int rectX(final Object rect) throws ReflectiveOperationException {
        return invokeIntHandle(rect, RECT_OPS.get(rect.getClass()).getX(), "getX");
    }

    static int rectY(final Object rect) throws ReflectiveOperationException {
        return invokeIntHandle(rect, RECT_OPS.get(rect.getClass()).getY(), "getY");
    }

    static int rectW(final Object rect) throws ReflectiveOperationException {
        return invokeIntHandle(rect, RECT_OPS.get(rect.getClass()).getW(), "getW");
    }

    static int rectH(final Object rect) throws ReflectiveOperationException {
        return invokeIntHandle(rect, RECT_OPS.get(rect.getClass()).getH(), "getH");
    }

    static Object editModeDataList(final Object editMode) throws ReflectiveOperationException {
        return invokeHandle(editMode, EDIT_MODE_OPS.get(editMode.getClass()).editDataList(), "getEditDataList");
    }

    static boolean cameraIsSafeEditOnPlaneXY(final Object camera) throws ReflectiveOperationException {
        if (camera == null) throw new NoSuchMethodException("isSafeEditOnPlaneXY");
        final MethodHandle handle = CAMERA_OPS.get(camera.getClass()).isSafeEditOnPlaneXY();
        if (handle == null) {
            throw new NoSuchMethodException(camera.getClass().getName() + "#isSafeEditOnPlaneXY");
        }
        try {
            return (boolean) handle.invokeExact(camera);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object cameraDocumentToComponent(final Object camera, final Object vector)
            throws ReflectiveOperationException {
        if (camera == null) throw new NoSuchMethodException("documentToComponent");
        final List<MethodHandle> overloads = CAMERA_OPS.get(camera.getClass()).documentToComponent();
        for (int i = 0; i < overloads.size(); i++) {
            try {
                return overloads.get(i).invokeExact(camera, vector);
            } catch (ClassCastException ignored) {
                // Try the next overload.
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw handleFailure(failure);
            }
        }
        throw new NoSuchMethodException(camera.getClass().getName() + "#documentToComponent");
    }

    static Object cameraComponentToDocument(final Object camera, final Object point)
            throws ReflectiveOperationException {
        if (camera == null) throw new NoSuchMethodException("componentToDocument");
        final List<MethodHandle> overloads = CAMERA_OPS.get(camera.getClass()).componentToDocument();
        for (int i = 0; i < overloads.size(); i++) {
            try {
                return overloads.get(i).invokeExact(camera, point);
            } catch (ClassCastException ignored) {
                // Try the next overload.
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw handleFailure(failure);
            }
        }
        throw new NoSuchMethodException(camera.getClass().getName() + "#componentToDocument");
    }

    static Object toolModeCtrl(final Object toolMode) throws ReflectiveOperationException {
        if (toolMode == null) throw new NoSuchMethodException("getCtrl$cubism");
        return invokeHandle(toolMode, TOOL_MODE_OPS.get(toolMode.getClass()).ctrlCubism(), "getCtrl$cubism");
    }

    static float canvasWidth(final Object canvas) throws ReflectiveOperationException {
        if (canvas == null) throw new NoSuchMethodException("getPixelWidth");
        final MethodHandle handle = CANVAS_SIZE_OPS.get(canvas.getClass()).width();
        if (handle == null) throw new NoSuchMethodException(canvas.getClass().getName() + "#getWidth");
        try {
            return (float) handle.invokeExact(canvas);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static float canvasHeight(final Object canvas) throws ReflectiveOperationException {
        if (canvas == null) throw new NoSuchMethodException("getPixelHeight");
        final MethodHandle handle = CANVAS_SIZE_OPS.get(canvas.getClass()).height();
        if (handle == null) throw new NoSuchMethodException(canvas.getClass().getName() + "#getHeight");
        try {
            return (float) handle.invokeExact(canvas);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static Object invokeHandle(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException(name);
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static int invokeIntHandle(final Object target, final MethodHandle handle, final String name)
            throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException(name);
        if (handle == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        try {
            return (int) handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    private static Object readProperty(final Object target, final PropertyReader reader, final String name)
            throws ReflectiveOperationException {
        if (reader.isAbsent()) throw new NoSuchFieldException(name);
        Object value = null;
        if (reader.getter() != null) {
            try {
                value = reader.getter().invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                value = null;
            }
        }
        if (value == null && reader.cubismGetter() != null) {
            try {
                value = reader.cubismGetter().invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                value = null;
            }
        }
        if (value == null) {
            if (reader.fieldGetter() == null) throw new NoSuchFieldException(name);
            try {
                value = reader.fieldGetter().invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw handleFailure(failure);
            }
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Member resolution. The host overloads single-letter names many times over
    // unrelated types, so a lookup that matched on argument count alone could
    // invoke the wrong member against user mesh data.
    // ------------------------------------------------------------------

    /**
     * Strict lookup by exact parameter types, falling back to a public assignable match.
     *
     * <p>The host mirror class overloads the name {@code a} many times over unrelated types, so
     * matching on argument count alone could invoke the wrong one against user mesh data.
     */
    static Method declaredMethod(final Class<?> owner, final String name, final Class<?>... parameters) {
        try {
            return HostMemberReflector.declaredMethodUpMember(owner, name, parameters);
        } catch (NoSuchMethodException ignored) {
            // Fall through to the public assignable-match fallback.
        }
        for (Method method : HostMemberReflector.overloads(owner, name, parameters.length)) {
            final Class<?>[] actual = method.getParameterTypes();
            boolean matches = true;
            for (int index = 0; index < actual.length; index++) {
                if (!actual[index].isAssignableFrom(parameters[index])) {
                    matches = false;
                    break;
                }
            }
            if (matches) return method;
        }
        return null;
    }

    /** Invokes the strictly resolved member, or returns {@code null} when the target is absent. */
    static Object call(final Object target, final String name, final Class<?>[] parameters, final Object... arguments)
            throws ReflectiveOperationException {
        if (target == null) return null;
        final Method method = declaredMethod(target.getClass(), name, parameters);
        return method == null ? null : HostHandleBinder.invokeMethod(method, target, arguments);
    }

    // ------------------------------------------------------------------
    // Member invocation.
    // ------------------------------------------------------------------

    /** getXxx() → getXxx$cubism() → field; a null target throws (fail-closed). */
    static Object property(final Object target, final String name) throws ReflectiveOperationException {
        if (target == null) throw new NoSuchFieldException(name);
        final Class<?> type = target.getClass();
        final PropertyReader reader = PROPERTY_READERS
                .get(type)
                .computeIfAbsent(name, propertyName -> resolvePropertyReader(type, propertyName));
        return readProperty(target, reader, name);
    }

    static Object invokeEither(final Object target, final String first, final String second)
            throws ReflectiveOperationException {
        try {
            return invoke(target, first);
        } catch (NoSuchMethodException ignored) {
            return invoke(target, second);
        }
    }

    static Number number(final Object value) {
        if (value instanceof Number number) return number;
        throw new IllegalArgumentException("expected number");
    }

    static Object invoke(final Object target, final String name, final Object... arguments)
            throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException(name);
        for (Method method : HostMemberReflector.overloads(target.getClass(), name, arguments.length)) {
            try {
                return HostHandleBinder.invokeMethod(method, target, arguments);
            } catch (IllegalArgumentException ignored) {
                // Try the next overload.
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    static boolean invokeVoid(final Object target, final String name, final Object... arguments)
            throws ReflectiveOperationException {
        invoke(target, name, arguments);
        return true;
    }

    static float coordinate(final Object point, final String getter) throws ReflectiveOperationException {
        if ("getX".equals(getter)) return vectorX(point);
        if ("getY".equals(getter)) return vectorY(point);
        return number(invoke(point, getter)).floatValue();
    }

    // ------------------------------------------------------------------
    // Host value construction.
    // ------------------------------------------------------------------

    static Object staticField(final ClassLoader loader, final String className, final String fieldName)
            throws ReflectiveOperationException {
        final Field field = STATIC_FIELDS
                .computeIfAbsent(new FieldKey(loader, className, fieldName), key -> {
                    try {
                        final Field resolved = HostHandleBinder.declaredField(
                                HostClassCache.load(key.loader(), key.className(), false), key.fieldName());
                        HostHandleBinder.open(resolved);
                        return Optional.of(resolved);
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        return Optional.empty();
                    }
                })
                .orElseThrow(() -> new NoSuchFieldException(className + "#" + fieldName));
        return field.get(null);
    }

    static Object vector(final Object host, final MeshMirrorGeometry.Point point) throws ReflectiveOperationException {
        return vector(host, point.x(), point.y());
    }

    static Object vector(final Object host, final float x, final float y) throws ReflectiveOperationException {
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

    static Object point(final ClassLoader loader, final int x, final int y) throws ReflectiveOperationException {
        final MethodHandle handle = HOST_VALUE_OPS.get(loader).newCPoint();
        if (handle == null) throw new NoSuchMethodException("com.live2d.type.CPoint");
        try {
            return handle.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw handleFailure(failure);
        }
    }

    static Object enumConstant(final Class<?> type, final String name) {
        if (!type.isEnum()) return null;
        final Object[] constants = ENUM_CONSTANTS.get(type);
        if (constants == null) return null;
        for (Object value : constants) {
            if (value instanceof Enum<?> item && item.name().equals(name)) return value;
        }
        return null;
    }

    static Constructor<?> vectorConstructor(final Class<?> vectorType) {
        return vectorType == null ? null : VECTOR_OPS.get(vectorType).ctorFloatFloat();
    }

    static Method movePointMethod(final Class<?> pointType, final Class<?> vectorType) {
        for (Method method : HostMemberReflector.declaredOverloads(pointType, HOST_MOVE_TO_ON_LOCAL, 2)) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (!parameters[0].isAssignableFrom(vectorType) || parameters[1] != float.class) continue;
            try {
                HostHandleBinder.open(method);
                return method;
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    static Method findMethod(
            final Class<?> owner,
            final String name,
            final Class<?> first,
            final Class<?> second,
            final Class<?> third) {
        for (Method method : HostMemberReflector.overloads(owner, name, 3)) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (parameters[0] != first || parameters[1] != second) continue;
            if (third != null && parameters[2] != third) continue;
            return method;
        }
        return null;
    }

    static Method findMethod(final Class<?> owner, final String name, final Class<?> first, final Class<?> second) {
        for (Method method : HostMemberReflector.overloads(owner, name, 2)) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (parameters[0] == first && (second == null || parameters[1] == second)) return method;
        }
        return null;
    }

    static boolean hasUndoAttachmentMethod(final Object groupUndo) {
        return !HostMemberReflector.overloads(groupUndo.getClass(), HOST_PLUS_ASSIGN, 1)
                        .isEmpty()
                || !HostMemberReflector.declaredOverloads(groupUndo.getClass(), HOST_PLUS_ASSIGN, 1)
                        .isEmpty();
    }

    // ------------------------------------------------------------------
    // Identity and collection helpers. Host handles have no useful equals(), so every
    // membership question here is answered by reference.
    // ------------------------------------------------------------------

    static boolean containsIdentity(final Iterable<?> collected, final Object candidate) {
        for (Object existing : collected) if (existing == candidate) return true;
        return false;
    }

    /** Identity-keyed membership set for repeated scans within one dispatch frame. */
    static Set<Object> identitySet(final Iterable<?> items) {
        final Set<Object> set = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object item : items) set.add(item);
        return set;
    }

    static boolean containsSame(final List<?> collected, final Object candidate) {
        for (Object existing : collected) if (existing == candidate) return true;
        return false;
    }

    /** Flattens the host's list-of-lists deletion argument, and tolerates a plain list. */
    static List<Object> flatten(final Object sources) {
        final List<Object> flattened = new ArrayList<>();
        if (!(sources instanceof Collection<?> outer)) return flattened;
        for (Object element : outer) {
            if (element instanceof Collection<?> inner) flattened.addAll(inner);
            else if (element != null) flattened.add(element);
        }
        return flattened;
    }

    // ------------------------------------------------------------------
    // Live mesh accessors.
    // ------------------------------------------------------------------

    static List<?> contexts(final Object pack) throws ReflectiveOperationException {
        final Object value = call(pack, HOST_CONTEXTS_VALUE, NO_PARAMS);
        return value instanceof List<?> list ? list : List.of();
    }

    static List<?> points(final Object mesh) throws ReflectiveOperationException {
        final Object value = call(mesh, "getAllPointRef", NO_PARAMS);
        return value instanceof List<?> list ? list : List.of();
    }

    static Iterable<?> edges(final Object mesh) throws ReflectiveOperationException {
        final Object value = call(mesh, "getEdges", NO_PARAMS);
        return value instanceof Iterable<?> iterable ? iterable : List.of();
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

    /** Zero-boxing unordered endpoint-pair key for a live edge, or {@code -1} when unreadable. */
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
            final long low = Math.min(start, end) & 0xffffffffL;
            final long high = Math.max(start, end) & 0xffffffffL;
            return high << 32 | low;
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

    static Object pointMesh(final Object point) throws ReflectiveOperationException {
        final Object mesh = call(point, HOST_POINT_MESH_MESH, NO_PARAMS);
        return mesh == null ? call(point, "getMesh", NO_PARAMS) : mesh;
    }
}
