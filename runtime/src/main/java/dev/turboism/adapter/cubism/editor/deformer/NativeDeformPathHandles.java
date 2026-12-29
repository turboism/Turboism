package dev.turboism.adapter.cubism.editor.deformer;

import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.ADD_CURVE_POINT_AT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.ADD_EDIT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.ADD_EXTENSION;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.ADD_UNDO_REDO_LISTENER;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.APP;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.BIND;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.BIND_METHOD;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.COMPANION;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CONTROLLABLE_SOURCE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CONTROLLER_CURVE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CONTROLLER_EFFECT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CONTROLLER_EXT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CONTROLLER_POINT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.COPYABLE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.CREATE_UNDO_KEYFORM;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.DELETE_CURVE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.EXTENSION_BASE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.FORM_GUID;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.GET_COMPATIBLE_POINT_REF_EX;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.GET_DST_TARGET_PT_POS;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.GET_POINT_REF_EX;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.GET_WEIGHT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.HOST_FAILURE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.KEYFORM_CURVE_UNSUPPORTED;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.KEYFORM_GRID_ACCESS_KEY;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.MAIN_MODE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.MODEL;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.POINT_CURVE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.POINT_CURVE_PT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.POINT_REF;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.POINT_REF_EX;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.REMOVE_EXTENSION;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.REPAINT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.RESET_TARGET_POINTS;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_ASSIGNED_CURVE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_BIND_METHOD;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_EDIT_LEVEL;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_LINE_HARDNESS;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_LINE_WIDTH;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_OPEN;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_POS_DEFAULT;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SET_UPDATED;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SIMPLE_UNDO;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.SIMPLE_UNDO_ARITY;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.UNDOABLE_BASE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.VECTOR2;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.WARP_DEFORMER_SOURCE;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.optionalType;
import static dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge.type;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Cached reflective handles and lookup structures for {@link NativeDeformPathBridge}. */
final class NativeDeformPathHandles {
    private NativeDeformPathHandles() {}

    record ContextHandles(Field appCompanionField, Class<?> mainModeType, Class<?> controllerExtType) {}

    record CreateHandles(
            Class<?> extensionBaseType,
            Map<String, Object> bindConstantsByName,
            Method setEditLevel,
            Method setBindMethod,
            Method addPointAt,
            Method setPosDefault,
            Method setAssignedCurve,
            Method setOpen,
            Method setLineWidth,
            Method setLineHardness,
            Constructor<?> extCtor,
            Constructor<?> curveCtor,
            Constructor<?> pointCtor,
            Constructor<?> vecCtor) {}

    record RebindHandles(Method resetTargetPoints, Method bind) {}

    record SimpleUndoHandles(Class<?> copyableType, Constructor<?> simpleUndoCtor) {}

    record UndoListenerBinding(Method addListenerMethod, Class<?> listenerType, Constructor<?> proxyConstructor) {}

    record ZeroArgReturnKey(Class<?> owner, Class<?> returnType) {}

    record ParamListKey(Class<?> owner, List<Class<?>> paramTypes) {}

    record CurveDeformationKey(Class<?> targetSourceType, Class<?> targetFormType, Class<?> handlerType) {}

    record Context(
            ClassLoader loader,
            LoaderHandles handles,
            Object app,
            Object mode,
            Object model,
            Object source,
            Class<?> extType) {}

    record ResolvedTarget(DeformPathService.Target target, Object source) {}

    record ResolvedKeyform(Object form, boolean isDefault) {}

    record CurveDeformationHandles(
            Constructor<?> vecCtor,
            Constructor<?> curveCtor,
            Constructor<?> curvePtCtor,
            Method getDstPos,
            Method getWeight,
            Method getCompatibleRefEx,
            Method readPointRefPos,
            Method movePointRef,
            Method setPosDefault,
            Method createUndoForKeyformEdit,
            Method setUpdated,
            Method getPointRefEx) {}

    static Method scanUniqueZeroArgMethodReturning(final Class<?> owner, final Class<?> returnType) {
        Method matched = null;
        for (final Method method : owner.getMethods()) {
            if (method.getParameterCount() == 0 && returnType.isAssignableFrom(method.getReturnType())) {
                if (matched != null) {
                    return null;
                }
                matched = method;
            }
        }
        return matched;
    }

    static Method scanUniqueMethodWithParams(final Class<?> owner, final Class<?>... paramTypes) {
        Method matched = null;
        for (final Method method : owner.getMethods()) {
            if (method.getParameterCount() != paramTypes.length) {
                continue;
            }
            final Class<?>[] actual = method.getParameterTypes();
            boolean matches = true;
            for (int i = 0; i < paramTypes.length; i++) {
                if (!actual[i].equals(paramTypes[i])) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                if (matched != null) {
                    return null;
                }
                matched = method;
            }
        }
        return matched;
    }

    static final class LoaderHandles {
        private final ClassLoader loader;
        private volatile ContextHandles contextHandles;
        private volatile CreateHandles createHandles;
        private volatile RebindHandles rebindHandles;
        private volatile SimpleUndoHandles simpleUndoHandles;
        private volatile Class<?> extensionBaseType;
        private volatile Class<?> undoableBaseType;
        private volatile Optional<Class<?>> warpDeformerSourceType;
        private volatile Optional<Class<?>> formGuidType;
        private volatile Optional<Class<?>> keyformGridAccessKeyType;
        private volatile Optional<Class<?>> vector2OptionalType;
        private final ConcurrentMap<Class<?>, Method> addExtensionMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> removeExtensionMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> deleteCurveMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> addEditMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> repaintMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<ZeroArgReturnKey, Optional<Method>> uniqueZeroArgMethods =
                new ConcurrentHashMap<>();
        private final ConcurrentMap<ParamListKey, Optional<Method>> uniqueParamMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Optional<UndoListenerBinding>> undoListenerBindings =
                new ConcurrentHashMap<>();
        private final ConcurrentMap<CurveDeformationKey, CurveDeformationHandles> curveDeformationHandles =
                new ConcurrentHashMap<>();

        LoaderHandles(final ClassLoader loader) {
            this.loader = loader;
        }

        ContextHandles contextHandles() throws ReflectiveOperationException {
            ContextHandles resolved = this.contextHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> appType = type(loader, APP);
            final Field companionField = HostHandleBinder.publicField(appType, COMPANION);
            final Class<?> mainModeType = type(loader, MAIN_MODE);
            final Class<?> controllerExtType = type(loader, CONTROLLER_EXT);
            resolved = new ContextHandles(companionField, mainModeType, controllerExtType);
            this.contextHandles = resolved;
            return resolved;
        }

        Class<?> extensionBaseType() throws ClassNotFoundException {
            Class<?> resolved = this.extensionBaseType;
            if (resolved != null) {
                return resolved;
            }
            resolved = type(loader, EXTENSION_BASE);
            this.extensionBaseType = resolved;
            return resolved;
        }

        CreateHandles createHandles() throws ReflectiveOperationException {
            CreateHandles resolved = this.createHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> extType = contextHandles().controllerExtType();
            final Class<?> bindEnumType = type(loader, BIND_METHOD);
            final Object[] constants = bindEnumType.getEnumConstants();
            if (constants == null) {
                throw new IllegalStateException(HOST_FAILURE);
            }
            final Map<String, Object> bindConstants = new LinkedHashMap<>();
            for (final Object constant : constants) {
                bindConstants.put(constant.toString(), constant);
            }
            final Class<?> extBaseType = extensionBaseType();
            final Class<?> controllableType = type(loader, CONTROLLABLE_SOURCE);
            final Class<?> curveType = type(loader, CONTROLLER_CURVE);
            final Class<?> pointType = type(loader, CONTROLLER_POINT);
            final Class<?> vecType = type(loader, VECTOR2);
            final Method setEditLevel = HostHandleBinder.publicMethod(extType, SET_EDIT_LEVEL, int.class);
            final Method setBindMethod = HostHandleBinder.publicMethod(extType, SET_BIND_METHOD, bindEnumType);
            final Method addPointAt =
                    HostHandleBinder.publicMethod(curveType, ADD_CURVE_POINT_AT, pointType, int.class);
            final Method setPosDefault = HostHandleBinder.publicMethod(pointType, SET_POS_DEFAULT, vecType);
            final Method setAssignedCurve = HostHandleBinder.publicMethod(pointType, SET_ASSIGNED_CURVE, curveType);
            final Method setOpen = HostHandleBinder.publicMethod(curveType, SET_OPEN, boolean.class);
            final Method setLineWidth = HostHandleBinder.publicMethod(curveType, SET_LINE_WIDTH, float.class);
            final Method setLineHardness = HostHandleBinder.publicMethod(curveType, SET_LINE_HARDNESS, float.class);
            final Constructor<?> extCtor = HostHandleBinder.publicConstructor(extType, controllableType);
            final Constructor<?> curveCtor = HostHandleBinder.publicConstructor(curveType);
            final Constructor<?> pointCtor = HostHandleBinder.publicConstructor(pointType, extType);
            final Constructor<?> vecCtor = HostHandleBinder.publicConstructor(vecType, float.class, float.class);
            resolved = new CreateHandles(
                    extBaseType,
                    Map.copyOf(bindConstants),
                    setEditLevel,
                    setBindMethod,
                    addPointAt,
                    setPosDefault,
                    setAssignedCurve,
                    setOpen,
                    setLineWidth,
                    setLineHardness,
                    extCtor,
                    curveCtor,
                    pointCtor,
                    vecCtor);
            this.createHandles = resolved;
            return resolved;
        }

        RebindHandles rebindHandles() throws ReflectiveOperationException {
            RebindHandles resolved = this.rebindHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> extType = contextHandles().controllerExtType();
            final Class<?> modelType = type(loader, MODEL);
            resolved = new RebindHandles(
                    HostHandleBinder.publicMethod(extType, RESET_TARGET_POINTS, modelType),
                    HostHandleBinder.publicMethod(extType, BIND, modelType));
            this.rebindHandles = resolved;
            return resolved;
        }

        SimpleUndoHandles simpleUndoHandles() throws ReflectiveOperationException {
            SimpleUndoHandles resolved = this.simpleUndoHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> simpleUndoType = type(loader, SIMPLE_UNDO);
            final Class<?> copyableType = type(loader, COPYABLE);
            Constructor<?> matched = null;
            for (final Constructor<?> ctor : simpleUndoType.getConstructors()) {
                final Class<?>[] params = ctor.getParameterTypes();
                if (params.length == SIMPLE_UNDO_ARITY
                        && params[0] == String.class
                        && params[1].isAssignableFrom(copyableType)) {
                    matched = ctor;
                    break;
                }
            }
            if (matched == null) {
                throw new NoSuchMethodException(SIMPLE_UNDO);
            }
            resolved = new SimpleUndoHandles(copyableType, matched);
            this.simpleUndoHandles = resolved;
            return resolved;
        }

        Method addExtensionMethod(final Class<?> handlerType, final Class<?> extBaseType) throws NoSuchMethodException {
            final Method cached = addExtensionMethods.get(handlerType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(handlerType, ADD_EXTENSION, extBaseType, int.class);
            final Method existing = addExtensionMethods.putIfAbsent(handlerType, resolved);
            return existing == null ? resolved : existing;
        }

        Method removeExtensionMethod(final Class<?> handlerType, final Class<?> extBaseType)
                throws NoSuchMethodException {
            final Method cached = removeExtensionMethods.get(handlerType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(handlerType, REMOVE_EXTENSION, extBaseType);
            final Method existing = removeExtensionMethods.putIfAbsent(handlerType, resolved);
            return existing == null ? resolved : existing;
        }

        Method deleteCurveMethod(final Class<?> extType, final Class<?> curveType) throws NoSuchMethodException {
            final Method cached = deleteCurveMethods.get(curveType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(extType, DELETE_CURVE, curveType);
            final Method existing = deleteCurveMethods.putIfAbsent(curveType, resolved);
            return existing == null ? resolved : existing;
        }

        Method addEditMethod(final Class<?> groupUndoType) throws ReflectiveOperationException {
            final Method cached = addEditMethods.get(groupUndoType);
            if (cached != null) {
                return cached;
            }
            Class<?> undoBase = this.undoableBaseType;
            if (undoBase == null) {
                undoBase = type(loader, UNDOABLE_BASE);
                this.undoableBaseType = undoBase;
            }
            final Method resolved = HostHandleBinder.publicMethod(groupUndoType, ADD_EDIT, undoBase, boolean.class);
            final Method existing = addEditMethods.putIfAbsent(groupUndoType, resolved);
            return existing == null ? resolved : existing;
        }

        Method repaintMethod(final Class<?> packType) throws NoSuchMethodException {
            final Method cached = repaintMethods.get(packType);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(packType, REPAINT, boolean.class);
            final Method existing = repaintMethods.putIfAbsent(packType, resolved);
            return existing == null ? resolved : existing;
        }

        Class<?> optionalWarpDeformerSourceType() {
            Optional<Class<?>> cached = this.warpDeformerSourceType;
            if (cached == null) {
                cached = Optional.ofNullable(optionalType(loader, WARP_DEFORMER_SOURCE));
                this.warpDeformerSourceType = cached;
            }
            return cached.orElse(null);
        }

        Class<?> optionalFormGuidType() {
            Optional<Class<?>> cached = this.formGuidType;
            if (cached == null) {
                cached = Optional.ofNullable(optionalType(loader, FORM_GUID));
                this.formGuidType = cached;
            }
            return cached.orElse(null);
        }

        Class<?> optionalKeyformGridAccessKeyType() {
            Optional<Class<?>> cached = this.keyformGridAccessKeyType;
            if (cached == null) {
                cached = Optional.ofNullable(optionalType(loader, KEYFORM_GRID_ACCESS_KEY));
                this.keyformGridAccessKeyType = cached;
            }
            return cached.orElse(null);
        }

        Class<?> optionalVector2Type() {
            Optional<Class<?>> cached = this.vector2OptionalType;
            if (cached == null) {
                cached = Optional.ofNullable(optionalType(loader, VECTOR2));
                this.vector2OptionalType = cached;
            }
            return cached.orElse(null);
        }

        Method uniqueZeroArgMethodReturning(final Class<?> owner, final Class<?> returnType) {
            final ZeroArgReturnKey key = new ZeroArgReturnKey(owner, returnType);
            final Optional<Method> cached = uniqueZeroArgMethods.get(key);
            if (cached != null) {
                return cached.orElse(null);
            }
            final Optional<Method> resolved = Optional.ofNullable(scanUniqueZeroArgMethodReturning(owner, returnType));
            final Optional<Method> existing = uniqueZeroArgMethods.putIfAbsent(key, resolved);
            return (existing == null ? resolved : existing).orElse(null);
        }

        Method uniqueMethodWithParams(final Class<?> owner, final Class<?>... paramTypes) {
            final ParamListKey key = new ParamListKey(owner, List.of(paramTypes));
            final Optional<Method> cached = uniqueParamMethods.get(key);
            if (cached != null) {
                return cached.orElse(null);
            }
            final Optional<Method> resolved = Optional.ofNullable(scanUniqueMethodWithParams(owner, paramTypes));
            final Optional<Method> existing = uniqueParamMethods.putIfAbsent(key, resolved);
            return (existing == null ? resolved : existing).orElse(null);
        }

        UndoListenerBinding undoListenerBinding(final Class<?> undoableType) {
            final Optional<UndoListenerBinding> cached = undoListenerBindings.get(undoableType);
            if (cached != null) {
                return cached.orElse(null);
            }
            UndoListenerBinding found = null;
            for (final Method method : undoableType.getMethods()) {
                if (!ADD_UNDO_REDO_LISTENER.equals(method.getName()) || method.getParameterCount() != 1) {
                    continue;
                }
                final Class<?> listenerType = method.getParameterTypes()[0];
                if (!listenerType.isInterface()) {
                    continue;
                }
                final Constructor<?> proxyCtor = resolveProxyConstructor(listenerType);
                found = new UndoListenerBinding(method, listenerType, proxyCtor);
                break;
            }
            final Optional<UndoListenerBinding> entry = Optional.ofNullable(found);
            final Optional<UndoListenerBinding> existing = undoListenerBindings.putIfAbsent(undoableType, entry);
            return (existing == null ? entry : existing).orElse(null);
        }

        private static Constructor<?> resolveProxyConstructor(final Class<?> listenerType) {
            try {
                final Class<?> proxyClass = Proxy.newProxyInstance(
                                listenerType.getClassLoader(),
                                new Class<?>[] {listenerType},
                                (ignoredProxy, ignoredMethod, ignoredArgs) -> null)
                        .getClass();
                final Constructor<?> ctor = HostHandleBinder.publicConstructor(proxyClass, InvocationHandler.class);
                if (!ctor.canAccess(null) && !ctor.trySetAccessible()) {
                    return null;
                }
                return ctor;
            } catch (NoSuchMethodException | SecurityException | IllegalArgumentException unavailable) {
                return null;
            }
        }

        CurveDeformationHandles curveDeformationHandles(
                final Class<?> targetSourceType, final Class<?> targetFormType, final Class<?> handlerType)
                throws ReflectiveOperationException {
            final CurveDeformationKey key = new CurveDeformationKey(targetSourceType, targetFormType, handlerType);
            final CurveDeformationHandles cached = curveDeformationHandles.get(key);
            if (cached != null) {
                return cached;
            }
            final Class<?> modelType = type(loader, MODEL);
            final Class<?> vecType = type(loader, VECTOR2);
            final Class<?> pointType = type(loader, CONTROLLER_POINT);
            final Class<?> effectType = type(loader, CONTROLLER_EFFECT);
            final Class<?> pointCurveType = type(loader, POINT_CURVE);
            final Class<?> curvePtType = type(loader, POINT_CURVE_PT);
            final Class<?> pointRefType = type(loader, POINT_REF);
            final Class<?> pointRefExType = type(loader, POINT_REF_EX);

            final Constructor<?> vecCtor = HostHandleBinder.publicConstructor(vecType, float.class, float.class);
            final Constructor<?> curveCtor =
                    HostHandleBinder.publicConstructor(pointCurveType, List.class, boolean.class);
            final Constructor<?> curvePtCtor =
                    HostHandleBinder.publicConstructor(curvePtType, float.class, float.class, boolean.class);
            final Method getDstPos = HostHandleBinder.publicMethod(
                    effectType,
                    GET_DST_TARGET_PT_POS,
                    modelType,
                    vecType,
                    List.class,
                    List.class,
                    List.class,
                    List.class);
            final Method getWeight = HostHandleBinder.publicMethod(effectType, GET_WEIGHT);
            final Method getCompatibleRefEx =
                    HostHandleBinder.publicMethod(targetFormType, GET_COMPATIBLE_POINT_REF_EX, pointRefType, modelType);
            final Method readPointRefPos = uniqueZeroArgMethodReturning(pointRefExType, vecType);
            final Method movePointRef = uniqueMethodWithParams(pointRefExType, vecType, float.class);
            final Method setPosDefault = HostHandleBinder.publicMethod(pointType, SET_POS_DEFAULT, vecType);
            final Method createUndoForKeyformEdit =
                    HostHandleBinder.publicMethod(handlerType, CREATE_UNDO_KEYFORM, String.class);
            final Method setUpdated = HostHandleBinder.findMethod(targetFormType, SET_UPDATED);
            final Method getPointRefEx = HostHandleBinder.findMethod(pointType, GET_POINT_REF_EX, modelType);

            if (readPointRefPos == null || movePointRef == null) {
                throw new UnsupportedOperationException(KEYFORM_CURVE_UNSUPPORTED);
            }
            final CurveDeformationHandles resolved = new CurveDeformationHandles(
                    vecCtor,
                    curveCtor,
                    curvePtCtor,
                    getDstPos,
                    getWeight,
                    getCompatibleRefEx,
                    readPointRefPos,
                    movePointRef,
                    setPosDefault,
                    createUndoForKeyformEdit,
                    setUpdated,
                    getPointRefEx);
            final CurveDeformationHandles existing = curveDeformationHandles.putIfAbsent(key, resolved);
            return existing == null ? resolved : existing;
        }
    }
}
