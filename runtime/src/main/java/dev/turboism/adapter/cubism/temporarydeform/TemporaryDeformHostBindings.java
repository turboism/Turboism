package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Declarative host-binding facade for the {@code temporarydeform} adapter package.
 *
 * <p>Resolves real Cubism Editor classes, methods, constructors, and fields through
 * {@link HostHandleBinder} backed by {@code host-bindings/temporary-deform.json} (statically
 * verified across all reviewed Cubism Editor JARs). When operating against synthetic test stubs
 * that do not load the real Cubism classes, falls back cleanly to {@link ReflectAccess}.</p>
 */
final class TemporaryDeformHostBindings {

    static final String TABLE = "temporary-deform";

    static final MethodType MT_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    static final MethodType MT_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class);
    static final MethodType MT_OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    static final MethodType MT_OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    static final MethodType MT_OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class, Object.class);
    static final MethodType MT_OBJ_INT_TO_VOID = MethodType.methodType(void.class, Object.class, int.class);
    static final MethodType MT_OBJ_INT_TO_OBJ = MethodType.methodType(Object.class, Object.class, int.class);
    static final MethodType MT_OBJ_FLOAT_TO_VOID = MethodType.methodType(void.class, Object.class, float.class);
    static final MethodType MT_OBJ_BOOL_TO_VOID = MethodType.methodType(void.class, Object.class, boolean.class);
    static final MethodType MT_OBJ_INT_FLOAT_TO_VOID =
            MethodType.methodType(void.class, Object.class, int.class, float.class);
    static final MethodType MT_OBJ_INT_INT_TO_OBJ =
            MethodType.methodType(Object.class, Object.class, int.class, int.class);
    static final MethodType MT_OBJ_INT_OBJ_TO_VOID =
            MethodType.methodType(void.class, Object.class, int.class, Object.class);
    static final MethodType MT_OBJ_OBJ_FLOAT_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, float.class);
    static final MethodType MT_OBJ_OBJ_BOOL_TO_OBJ =
            MethodType.methodType(Object.class, Object.class, Object.class, boolean.class);
    static final MethodType MT_OBJ_OBJ_BOOL_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, boolean.class);
    static final MethodType MT_OBJ_OBJ_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_OBJ_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_OBJ_OBJ_TO_OBJ =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_OBJ_OBJ_TO_VOID =
            MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class);
    static final MethodType MT_CTOR_0 = MethodType.methodType(Object.class);
    static final MethodType MT_CTOR_2_FLOAT = MethodType.methodType(Object.class, float.class, float.class);
    static final MethodType MT_CTOR_4_FLOAT =
            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class);
    static final MethodType MT_CTOR_2_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    static final MethodType MT_CTOR_6_INT =
            MethodType.methodType(Object.class, int.class, int.class, int.class, int.class, int.class, int.class);

    private static final Class<?>[] NO_PARAMS = new Class<?>[0];

    private final HostHandleBinder binder;
    private final Map<String, Optional<Class<?>>> classCache = new ConcurrentHashMap<>();
    private final Map<String, Optional<MethodHandle>> handleCache = new ConcurrentHashMap<>();
    private final Map<String, Optional<HostHandles.HostField>> fieldCache = new ConcurrentHashMap<>();

    private TemporaryDeformHostBindings(final HostHandleBinder binder) {
        this.binder = Objects.requireNonNull(binder, "binder");
    }

    static TemporaryDeformHostBindings forVersion(final String cubismVersion, final ClassLoader loader) {
        return new TemporaryDeformHostBindings(HostHandleBinder.forVersion(TABLE, cubismVersion, loader));
    }

    static TemporaryDeformHostBindings forLoader(final ClassLoader loader) {
        return new TemporaryDeformHostBindings(HostHandleBinder.forLoader(TABLE, loader));
    }

    Class<?> optionalClass(final String alias) {
        return classCache
                .computeIfAbsent(alias, key -> Optional.ofNullable(binder.optionalClass(key)))
                .orElse(null);
    }

    boolean isHostInstance(final String alias, final Object target) {
        if (target == null) {
            return false;
        }
        final Class<?> type = optionalClass(alias);
        return type != null && type.isInstance(target);
    }

    MethodHandle optionalVirtual(final String bindingId, final MethodType shape) {
        return handleCache
                .computeIfAbsent("v:" + bindingId + ":" + shape, ignored -> {
                    try {
                        return Optional.ofNullable(binder.optionalVirtual(bindingId, shape));
                    } catch (HostHandles.HostMemberRefused refused) {
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    MethodHandle optionalStaticCall(final String bindingId, final MethodType shape) {
        return handleCache
                .computeIfAbsent("s:" + bindingId + ":" + shape, ignored -> {
                    try {
                        return Optional.ofNullable(binder.optionalStaticCall(bindingId, shape));
                    } catch (HostHandles.HostMemberRefused refused) {
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    MethodHandle optionalConstruct(final String bindingId, final MethodType shape) {
        return handleCache
                .computeIfAbsent("c:" + bindingId + ":" + shape, ignored -> {
                    try {
                        return Optional.ofNullable(binder.optionalConstruct(bindingId, shape));
                    } catch (HostHandles.HostMemberRefused refused) {
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    HostHandles.HostField optionalField(final String bindingId) {
        return fieldCache
                .computeIfAbsent(bindingId, key -> {
                    try {
                        return Optional.ofNullable(binder.optionalField(key));
                    } catch (HostHandles.HostMemberRefused refused) {
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    // ---- Bound-first invocation helpers (real Cubism -> HostHandleBinder; test stubs -> ReflectAccess) ----

    Object invoke0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_TO_OBJ);
            if (mh != null) {
                return invokeHandle(mh, target);
            }
        }
        return invokePublic(target, fallbackMethod, NO_PARAMS);
    }

    void invokeVoid0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_TO_VOID);
            if (mh != null) {
                invokeHandle(mh, target);
                return;
            }
        }
        invokePublic(target, fallbackMethod, NO_PARAMS);
    }

    int invokeInt0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_TO_INT);
            if (mh != null) {
                try {
                    return (int) mh.invokeExact(target);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        return ((Number) invokePublic(target, fallbackMethod, NO_PARAMS)).intValue();
    }

    float invokeFloat0(
            final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_TO_FLOAT);
            if (mh != null) {
                try {
                    return (float) mh.invokeExact(target);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        return ((Number) invokePublic(target, fallbackMethod, NO_PARAMS)).floatValue();
    }

    boolean invokeBool0(
            final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_TO_BOOL);
            if (mh != null) {
                try {
                    return (boolean) mh.invokeExact(target);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        return Boolean.TRUE.equals(invokePublic(target, fallbackMethod, NO_PARAMS));
    }

    void invokeVoidFloat(
            final String ownerAlias,
            final String bindingId,
            final Object target,
            final String fallbackMethod,
            final float value)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_FLOAT_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(target, value);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        invokePublic(target, fallbackMethod, new Class<?>[] {float.class}, value);
    }

    void invokeVoidInt(
            final String ownerAlias,
            final String bindingId,
            final Object target,
            final String fallbackMethod,
            final int value)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_INT_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(target, value);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        invokePublic(target, fallbackMethod, new Class<?>[] {int.class}, value);
    }

    void invokeVoidBool(
            final String ownerAlias,
            final String bindingId,
            final Object target,
            final String fallbackMethod,
            final boolean value)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_BOOL_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(target, value);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        invokePublic(target, fallbackMethod, new Class<?>[] {boolean.class}, value);
    }

    void invokeVoidObj(
            final String ownerAlias,
            final String bindingId,
            final Object target,
            final String fallbackMethod,
            final Class<?> fallbackParamType,
            final Object arg)
            throws ReflectiveOperationException {
        if (isHostInstance(ownerAlias, target)) {
            final MethodHandle mh = optionalVirtual(bindingId, MT_OBJ_OBJ_TO_VOID);
            if (mh != null) {
                try {
                    mh.invokeExact(target, arg);
                    return;
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    throw wrapThrowable(failure);
                }
            }
        }
        invokePublic(target, fallbackMethod, new Class<?>[] {fallbackParamType}, arg);
    }

    Object newVec2(final Class<?> fallbackVecClass, final float x, final float y) throws ReflectiveOperationException {
        final MethodHandle ctor = optionalConstruct("vec2Ctor", MT_CTOR_2_FLOAT);
        if (ctor != null) {
            try {
                return ctor.invokeExact(x, y);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
        return constructPublic(fallbackVecClass, new Class<?>[] {float.class, float.class}, x, y);
    }

    float readVecX(final Object vec) throws ReflectiveOperationException {
        return invokeFloat0("vec2", "vec2GetX", vec, "getX");
    }

    float readVecY(final Object vec) throws ReflectiveOperationException {
        return invokeFloat0("vec2", "vec2GetY", vec, "getY");
    }

    Object readHostStaticField(final String bindingId, final Class<?> fallbackType, final String fallbackField)
            throws ReflectiveOperationException {
        final HostHandles.HostField field = optionalField(bindingId);
        if (field != null) {
            try {
                return field.get(null);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
        return readStaticFieldReflect(fallbackType, fallbackField);
    }

    // ---- General ReflectAccess helpers (safe for Track 1 & Track 2, used for stubs/dynamic fallbacks) ----

    static Object invokeHandle(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapThrowable(failure);
        }
    }

    static Object invokePublic(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = ReflectAccess.publicMethod(target.getClass(), methodName, paramTypes);
        return invokeMethod(method, target, args);
    }

    static Object invokePublicStatic(
            final Class<?> type, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = ReflectAccess.publicMethod(type, methodName, paramTypes);
        return invokeMethod(method, null, args);
    }

    static Object invokeDeclared(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = ReflectAccess.declaredMethod(target.getClass(), methodName, paramTypes);
        return invokeMethod(method, target, args);
    }

    static Object invokeDeclaredStatic(
            final Class<?> type, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = ReflectAccess.declaredMethod(type, methodName, paramTypes);
        return invokeMethod(method, null, args);
    }

    static Object invokeMethod(final Method method, final Object target, final Object... args)
            throws ReflectiveOperationException {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException wrapped) {
            throw wrapThrowable(wrapped.getCause() != null ? wrapped.getCause() : wrapped);
        }
    }

    static Object constructPublic(final Class<?> type, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Constructor<?> ctor = ReflectAccess.publicConstructor(type, paramTypes);
        try {
            return ctor.newInstance(args);
        } catch (InvocationTargetException wrapped) {
            throw wrapThrowable(wrapped.getCause() != null ? wrapped.getCause() : wrapped);
        }
    }

    static Object readFieldUp(final Object target, final String fieldName) throws ReflectiveOperationException {
        final Field field = ReflectAccess.findField(target.getClass(), fieldName);
        if (field == null) {
            throw new NoSuchFieldException(target.getClass().getName() + "." + fieldName);
        }
        return field.get(target);
    }

    static void writeDeclaredField(final Object target, final String fieldName, final Object value)
            throws ReflectiveOperationException {
        final Field field = ReflectAccess.declaredField(target.getClass(), fieldName);
        field.set(target, value);
    }

    static Object readStaticFieldReflect(final Class<?> type, final String fieldName)
            throws ReflectiveOperationException {
        final Field field = ReflectAccess.findField(type, fieldName);
        if (field == null) {
            throw new NoSuchFieldException(type.getName() + "." + fieldName);
        }
        return field.get(null);
    }

    static Method findDeclaredZeroArgByReturnTypeName(final Class<?> type, final String returnTypeName) {
        for (final Method method : ReflectAccess.declaredMethods(type)) {
            if (method.getParameterCount() == 0
                    && returnTypeName.equals(method.getReturnType().getName())) {
                return ReflectAccess.open(method);
            }
        }
        return null;
    }

    static Method findPublicMethodByNameAndArity(final Class<?> type, final String name, final int arity) {
        for (final Method method : ReflectAccess.publicMethods(type)) {
            if (method.getName().equals(name) && method.getParameterCount() == arity) {
                return method;
            }
        }
        return null;
    }

    static ReflectiveOperationException wrapThrowable(final Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        return new InvocationTargetException(failure);
    }
}
