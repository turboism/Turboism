package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Declarative host-binding facade for the {@code temporarydeform} adapter package.
 *
 * <p>Resolves real Cubism Editor classes, methods, constructors, and fields strictly through
 * {@link HostTableHandleBinder} backed by {@code host-bindings/temporary-deform.json} (statically
 * verified across all reviewed Cubism Editor JARs). On real Cubism host classes
 * ({@link #isCubismHostClass(Class)}), binding failures fail closed by propagating
 * {@link HostHandles.HostMemberRefused} rather than falling back to {@link ReflectAccess}.
 * Non-Cubism synthetic test stubs used by offline unit tests may fall back cleanly to
 * {@link ReflectAccess}.</p>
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

    private static final ReflectCaches.PerClassCache<Boolean> CUBISM_HOST_CLASS_CACHE =
            ReflectCaches.perClass(TemporaryDeformHostBindings::computeCubismHostClass);

    private static boolean computeCubismHostClass(final Class<?> type) {
        final ProtectionDomain domain = type.getProtectionDomain();
        if (domain == null
                || domain.getCodeSource() == null
                || domain.getCodeSource().getLocation() == null) {
            return false;
        }
        final String name = type.getName();
        return name.startsWith("com.live2d.")
                || name.startsWith("jp.live2d.")
                || name.startsWith("jp.noids.")
                || name.startsWith("kotlin.")
                || name.indexOf('.') < 0;
    }

    private final HostTableHandleBinder binder;
    private final Map<String, Optional<Class<?>>> classCache = new ConcurrentHashMap<>();
    private final Map<String, Optional<MethodHandle>> handleCache = new ConcurrentHashMap<>();
    private final Map<String, Optional<HostHandles.HostField>> fieldCache = new ConcurrentHashMap<>();

    private TemporaryDeformHostBindings(final HostTableHandleBinder binder) {
        this.binder = Objects.requireNonNull(binder, "binder");
    }

    static TemporaryDeformHostBindings forVersion(final String cubismVersion, final ClassLoader loader) {
        return new TemporaryDeformHostBindings(HostTableHandleBinder.forVersion(TABLE, cubismVersion, loader));
    }

    static TemporaryDeformHostBindings forLoader(final ClassLoader loader) {
        return new TemporaryDeformHostBindings(HostTableHandleBinder.forLoader(TABLE, loader));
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

    static boolean isCubismHostClass(final Class<?> type) {
        return type != null && CUBISM_HOST_CLASS_CACHE.get(type);
    }

    MethodHandle requireVirtual(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        final String cacheKey = "v:" + bindingId + ":" + shape;
        final Optional<MethodHandle> cached = handleCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.virtual(bindingId, shape);
        handleCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    MethodHandle requireVirtual(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        final String cacheKey = "v:" + owner.getName() + ":" + bindingId + ":" + shape;
        final Optional<MethodHandle> cached = handleCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.virtual(owner, bindingId, shape);
        handleCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    MethodHandle requireStaticCall(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        final String cacheKey = "s:" + bindingId + ":" + shape;
        final Optional<MethodHandle> cached = handleCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.staticCall(bindingId, shape);
        handleCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    MethodHandle requireStaticCall(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        final String cacheKey = "s:" + owner.getName() + ":" + bindingId + ":" + shape;
        final Optional<MethodHandle> cached = handleCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.staticCall(owner, bindingId, shape);
        handleCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    MethodHandle requireConstruct(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        final String cacheKey = "c:" + bindingId + ":" + shape;
        final Optional<MethodHandle> cached = handleCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.construct(bindingId, shape);
        handleCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    HostHandles.HostField requireField(final String bindingId) throws HostHandles.HostMemberRefused {
        final Optional<HostHandles.HostField> cached = fieldCache.get(bindingId);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final HostHandles.HostField resolved = binder.field(bindingId);
        fieldCache.put(bindingId, Optional.of(resolved));
        return resolved;
    }

    HostHandles.HostField requireField(final Class<?> owner, final String bindingId)
            throws HostHandles.HostMemberRefused {
        final String cacheKey = owner.getName() + ":" + bindingId;
        final Optional<HostHandles.HostField> cached = fieldCache.get(cacheKey);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final HostHandles.HostField resolved = binder.field(owner, bindingId);
        fieldCache.put(cacheKey, Optional.of(resolved));
        return resolved;
    }

    MethodHandle resolveVirtualFor(
            final Object target, final String ownerAlias, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        if (target != null && isCubismHostClass(target.getClass())) {
            return isHostInstance(ownerAlias, target)
                    ? requireVirtual(bindingId, shape)
                    : requireVirtual(target.getClass(), bindingId, shape);
        }
        if (isHostInstance(ownerAlias, target)) {
            return optionalVirtual(bindingId, shape);
        }
        return null;
    }

    MethodHandle resolveStaticCallFor(final Class<?> targetType, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        if (isCubismHostClass(targetType)) {
            return requireStaticCall(bindingId, shape);
        }
        return optionalStaticCall(bindingId, shape);
    }

    MethodHandle resolveConstructFor(final Class<?> targetType, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        if (isCubismHostClass(targetType)) {
            return requireConstruct(bindingId, shape);
        }
        return optionalConstruct(bindingId, shape);
    }

    HostHandles.HostField resolveFieldFor(final Object target, final String ownerAlias, final String bindingId)
            throws HostHandles.HostMemberRefused {
        if (target != null && isCubismHostClass(target.getClass())) {
            return isHostInstance(ownerAlias, target)
                    ? requireField(bindingId)
                    : requireField(target.getClass(), bindingId);
        }
        if (isHostInstance(ownerAlias, target)) {
            return optionalField(bindingId);
        }
        return null;
    }

    HostHandles.HostField resolveStaticFieldFor(final Class<?> targetType, final String bindingId)
            throws HostHandles.HostMemberRefused {
        if (isCubismHostClass(targetType)) {
            return requireField(bindingId);
        }
        return optionalField(bindingId);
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

    // ---- Bound-first invocation helpers (real Cubism -> fail-closed HostTableHandleBinder; test stubs ->
    // ReflectAccess)
    // ----

    Object invoke0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_OBJ);
        if (mh != null) {
            return invokeHandle(mh, target);
        }
        return invokePublic(target, fallbackMethod, NO_PARAMS);
    }

    Optional<Object> invokeOptional0(
            final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_OBJ);
        if (mh != null) {
            return Optional.ofNullable(invokeHandle(mh, target));
        }
        final Method fallback = optionalPublicMethod(target.getClass(), fallbackMethod);
        return fallback != null ? Optional.ofNullable(invokeMethod(fallback, target)) : Optional.empty();
    }

    void invokeVoid0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_VOID);
        if (mh != null) {
            invokeHandle(mh, target);
            return;
        }
        invokePublic(target, fallbackMethod, NO_PARAMS);
    }

    int invokeInt0(final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_INT);
        if (mh != null) {
            try {
                return (int) mh.invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
        return ((Number) invokePublic(target, fallbackMethod, NO_PARAMS)).intValue();
    }

    float invokeFloat0(
            final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_FLOAT);
        if (mh != null) {
            try {
                return (float) mh.invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
        return ((Number) invokePublic(target, fallbackMethod, NO_PARAMS)).floatValue();
    }

    boolean invokeBool0(
            final String ownerAlias, final String bindingId, final Object target, final String fallbackMethod)
            throws ReflectiveOperationException {
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_TO_BOOL);
        if (mh != null) {
            try {
                return (boolean) mh.invokeExact(target);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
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
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_FLOAT_TO_VOID);
        if (mh != null) {
            try {
                mh.invokeExact(target, value);
                return;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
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
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_INT_TO_VOID);
        if (mh != null) {
            try {
                mh.invokeExact(target, value);
                return;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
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
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_BOOL_TO_VOID);
        if (mh != null) {
            try {
                mh.invokeExact(target, value);
                return;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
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
        final MethodHandle mh = resolveVirtualFor(target, ownerAlias, bindingId, MT_OBJ_OBJ_TO_VOID);
        if (mh != null) {
            try {
                mh.invokeExact(target, arg);
                return;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
        invokePublic(target, fallbackMethod, new Class<?>[] {fallbackParamType}, arg);
    }

    Vec2Factory resolveVec2Factory(final Class<?> fallbackVecClass) throws ReflectiveOperationException {
        final MethodHandle ctor = resolveConstructFor(fallbackVecClass, "vec2Ctor", MT_CTOR_2_FLOAT);
        if (ctor != null) {
            return new Vec2Factory(ctor);
        }
        return new Vec2Factory(
                HostHandles.publicDeclaredConstructor(fallbackVecClass, MT_CTOR_2_FLOAT, float.class, float.class));
    }

    Object newVec2(final Class<?> fallbackVecClass, final float x, final float y) throws ReflectiveOperationException {
        final MethodHandle ctor = resolveConstructFor(fallbackVecClass, "vec2Ctor", MT_CTOR_2_FLOAT);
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

    record Vec2Factory(MethodHandle ctor) {
        Object create(final float x, final float y) throws ReflectiveOperationException {
            try {
                return ctor.invokeExact(x, y);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw wrapThrowable(failure);
            }
        }
    }

    float readVecX(final Object vec) throws ReflectiveOperationException {
        return invokeFloat0("vec2", "vec2GetX", vec, "getX");
    }

    float readVecY(final Object vec) throws ReflectiveOperationException {
        return invokeFloat0("vec2", "vec2GetY", vec, "getY");
    }

    Object readHostStaticField(final String bindingId, final Class<?> fallbackType, final String fallbackField)
            throws ReflectiveOperationException {
        final HostHandles.HostField field = resolveStaticFieldFor(fallbackType, bindingId);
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

    static Method publicMethod(final Class<?> type, final String methodName, final Class<?>... paramTypes)
            throws NoSuchMethodException {
        final Method method = optionalPublicMethod(type, methodName, paramTypes);
        if (method == null) {
            throw new NoSuchMethodException(type.getName() + "#" + methodName);
        }
        return method;
    }

    static Method optionalPublicMethod(final Class<?> type, final String methodName, final Class<?>... paramTypes) {
        for (final Method method : HostMemberReflector.overloads(type, methodName, paramTypes.length)) {
            if (Arrays.equals(method.getParameterTypes(), paramTypes)) {
                return method;
            }
        }
        return null;
    }

    static HostHandles.HostField optionalHostField(final Class<?> type, final String fieldName) {
        try {
            return HostHandles.field(HostMemberReflector.declaredFieldUp(type, fieldName));
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    static Object invokePublic(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = publicMethod(target.getClass(), methodName, paramTypes);
        return invokeMethod(method, target, args);
    }

    static Object invokePublicStatic(
            final Class<?> type, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = publicMethod(type, methodName, paramTypes);
        return invokeMethod(method, null, args);
    }

    static Object invokeDeclared(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = HostMemberReflector.declaredMethodUpMember(target.getClass(), methodName, paramTypes);
        return invokeMethod(method, target, args);
    }

    static Object invokeDeclaredStatic(
            final Class<?> type, final String methodName, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final Method method = HostMemberReflector.declaredMethodUpMember(type, methodName, paramTypes);
        return invokeMethod(method, null, args);
    }

    static Object invokeMethod(final Method method, final Object target, final Object... args)
            throws ReflectiveOperationException {
        final MethodHandle handle = HostMemberReflector.unreflectMethod(method);
        if (target == null) {
            return invokeHandle(handle, args);
        }
        final Object[] full = new Object[args.length + 1];
        full[0] = target;
        System.arraycopy(args, 0, full, 1, args.length);
        return invokeHandle(handle, full);
    }

    static Object constructPublic(final Class<?> type, final Class<?>[] paramTypes, final Object... args)
            throws ReflectiveOperationException {
        final MethodHandle handle = HostHandles.publicDeclaredConstructor(
                type, MethodType.genericMethodType(paramTypes.length), paramTypes);
        return invokeHandle(handle, args);
    }

    static Object readFieldUp(final Object target, final String fieldName) throws ReflectiveOperationException {
        final HostHandles.HostField field =
                HostHandles.field(HostMemberReflector.declaredFieldUp(target.getClass(), fieldName));
        try {
            return field.get(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapThrowable(failure);
        }
    }

    static void writeDeclaredField(final Object target, final String fieldName, final Object value)
            throws ReflectiveOperationException {
        final HostHandles.HostField field =
                HostHandles.field(HostMemberReflector.declaredFieldUp(target.getClass(), fieldName));
        try {
            field.set(target, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapThrowable(failure);
        }
    }

    static Object readStaticFieldReflect(final Class<?> type, final String fieldName)
            throws ReflectiveOperationException {
        final HostHandles.HostField field = HostHandles.field(HostMemberReflector.declaredFieldUp(type, fieldName));
        try {
            return field.get(null);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw wrapThrowable(failure);
        }
    }

    static MethodHandle findDeclaredZeroArgByReturnType(final Class<?> type, final Class<?> returnType)
            throws ReflectiveOperationException {
        return HostHandles.optionalSingleNoArgVirtualByReturn(type, returnType, MT_OBJ_TO_OBJ);
    }

    static Method findPublicMethodByNameAndArity(final Class<?> type, final String name, final int arity) {
        final var overloads = HostMemberReflector.overloads(type, name, arity);
        return overloads.isEmpty() ? null : overloads.get(0);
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
