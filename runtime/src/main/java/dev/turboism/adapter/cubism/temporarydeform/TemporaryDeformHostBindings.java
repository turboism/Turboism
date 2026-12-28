package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostBindingTable;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Declarative {@link HostHandleBinder} facade for the {@code temporary-deform} host binding table.
 *
 * <p>On real Cubism Editor host classes, every class, method, constructor, and field lookup resolves
 * strictly through {@link HostHandleBinder} against {@code host-bindings/temporary-deform.json}
 * (fail-closed). Non-Cubism synthetic test doubles used by offline unit tests may fall back to
 * matching the table's declared member name on the stub class.</p>
 */
final class TemporaryDeformHostBindings {

    static final String TABLE_NAME = "temporary-deform";

    static final MethodType MT_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
    static final MethodType MT_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class);
    static final MethodType MT_OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
    static final MethodType MT_OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
    static final MethodType MT_OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    static final MethodType MT_OBJ_OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class, Object.class);
    static final MethodType MT_OBJ_INT_TO_OBJ = MethodType.methodType(Object.class, Object.class, int.class);
    static final MethodType MT_OBJ_INT_TO_VOID = MethodType.methodType(void.class, Object.class, int.class);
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
    static final MethodType MT_VOID_TO_OBJ = MethodType.methodType(Object.class);
    static final MethodType MT_FLOAT2_TO_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    static final MethodType MT_FLOAT4_TO_OBJ =
            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class);
    static final MethodType MT_INT6_TO_OBJ =
            MethodType.methodType(Object.class, int.class, int.class, int.class, int.class, int.class, int.class);

    private static final HostBindingTable.Table TABLE = HostBindingTable.load(TABLE_NAME);

    private final HostHandleBinder binder;
    private final String cubismVersion;
    private final Map<HandleKey, Optional<MethodHandle>> handleCache = new ConcurrentHashMap<>();

    private TemporaryDeformHostBindings(final HostHandleBinder binder, final String cubismVersion) {
        this.binder = Objects.requireNonNull(binder, "binder");
        this.cubismVersion = cubismVersion;
    }

    static TemporaryDeformHostBindings forVersion(final String cubismVersion, final ClassLoader loader) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return new TemporaryDeformHostBindings(
                HostHandleBinder.forVersion(TABLE_NAME, cubismVersion, loader), cubismVersion);
    }

    static TemporaryDeformHostBindings forLoader(final ClassLoader loader) {
        return new TemporaryDeformHostBindings(HostHandleBinder.forLoader(TABLE_NAME, loader), null);
    }

    static TemporaryDeformHostBindings forProfile(final TemporaryDeformHostProfile profile, final ClassLoader loader) {
        return profile != null ? forVersion(profile.editorVersion(), loader) : forLoader(loader);
    }

    Class<?> loadClass(final String alias) throws HostHandles.HostMemberRefused {
        return binder.loadClass(alias);
    }

    Class<?> optionalClass(final String alias) {
        return binder.optionalClass(alias);
    }

    MethodHandle virtual(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return resolveVirtual(owner, bindingId, shape, false);
    }

    MethodHandle optionalVirtual(final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return resolveVirtual(owner, bindingId, shape, true);
        } catch (HostHandles.HostMemberRefused ignored) {
            return null;
        }
    }

    MethodHandle staticCall(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(null, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.staticCall(bindingId, shape);
        handleCache.put(key, Optional.of(resolved));
        return resolved;
    }

    MethodHandle staticCall(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(owner, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        try {
            final MethodHandle resolved = binder.staticCall(owner, bindingId, shape);
            handleCache.put(key, Optional.of(resolved));
            return resolved;
        } catch (HostHandles.HostMemberRefused refused) {
            if (!isCubismHostClass(owner)) {
                final MethodHandle stub = resolveStubMethod(owner, bindingId, shape, true);
                if (stub != null) {
                    handleCache.put(key, Optional.of(stub));
                    return stub;
                }
            }
            throw refused;
        }
    }

    MethodHandle optionalStaticCall(final String bindingId, final MethodType shape) {
        final HandleKey key = new HandleKey(null, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }
        try {
            final MethodHandle resolved = binder.optionalStaticCall(bindingId, shape);
            handleCache.put(key, Optional.ofNullable(resolved));
            return resolved;
        } catch (HostHandles.HostMemberRefused ignored) {
            handleCache.put(key, Optional.empty());
            return null;
        }
    }

    MethodHandle construct(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(null, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.construct(bindingId, shape);
        handleCache.put(key, Optional.of(resolved));
        return resolved;
    }

    MethodHandle construct(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(owner, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        try {
            final MethodHandle resolved = binder.construct(owner, bindingId, shape);
            handleCache.put(key, Optional.of(resolved));
            return resolved;
        } catch (HostHandles.HostMemberRefused refused) {
            if (!isCubismHostClass(owner)) {
                final MethodHandle stub = resolveStubConstructor(owner, shape);
                if (stub != null) {
                    handleCache.put(key, Optional.of(stub));
                    return stub;
                }
            }
            throw refused;
        }
    }

    MethodHandle getter(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(null, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final MethodHandle resolved = binder.getter(bindingId, shape);
        handleCache.put(key, Optional.of(resolved));
        return resolved;
    }

    MethodHandle getter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return resolveGetter(owner, bindingId, shape, false);
    }

    MethodHandle optionalGetter(final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return resolveGetter(owner, bindingId, shape, true);
        } catch (HostHandles.HostMemberRefused ignored) {
            return null;
        }
    }

    MethodHandle setter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return resolveSetter(owner, bindingId, shape, false);
    }

    MethodHandle optionalSetter(final Class<?> owner, final String bindingId, final MethodType shape) {
        try {
            return resolveSetter(owner, bindingId, shape, true);
        } catch (HostHandles.HostMemberRefused ignored) {
            return null;
        }
    }

    /**
     * Resolves an optional method present only on non-Cubism synthetic unit-test doubles (never on
     * real Cubism host classes).
     */
    MethodHandle optionalStubMethod(final Class<?> owner, final String methodName, final MethodType shape) {
        if (owner == null || isCubismHostClass(owner)) {
            return null;
        }
        final HandleKey key = new HandleKey(owner, "stub:" + methodName, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }
        final MethodHandle resolved = findStubMethodByName(owner, methodName, shape, false);
        handleCache.put(key, Optional.ofNullable(resolved));
        return resolved;
    }

    private MethodHandle resolveVirtual(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean optional)
            throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(owner, bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && (cached.isPresent() || optional)) {
            return cached.orElse(null);
        }
        try {
            final MethodHandle resolved = optional
                    ? binder.optionalVirtual(owner, bindingId, shape)
                    : binder.virtual(owner, bindingId, shape);
            if (resolved != null) {
                handleCache.put(key, Optional.of(resolved));
                return resolved;
            }
        } catch (HostHandles.HostMemberRefused refused) {
            if (isCubismHostClass(owner)) {
                if (optional && refused.reason() == HostHandles.Refusal.MEMBER_ABSENT) {
                    handleCache.put(key, Optional.empty());
                    return null;
                }
                throw refused;
            }
            final MethodHandle stub = resolveStubMethod(owner, bindingId, shape, false);
            if (stub != null) {
                handleCache.put(key, Optional.of(stub));
                return stub;
            }
            if (optional) {
                handleCache.put(key, Optional.empty());
                return null;
            }
            throw refused;
        }
        if (!isCubismHostClass(owner)) {
            final MethodHandle stub = resolveStubMethod(owner, bindingId, shape, false);
            if (stub != null) {
                handleCache.put(key, Optional.of(stub));
                return stub;
            }
        }
        handleCache.put(key, Optional.empty());
        return null;
    }

    private MethodHandle resolveGetter(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean optional)
            throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(owner, "get:" + bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && (cached.isPresent() || optional)) {
            return cached.orElse(null);
        }
        try {
            final MethodHandle resolved =
                    optional ? binder.optionalGetter(owner, bindingId, shape) : binder.getter(owner, bindingId, shape);
            if (resolved != null) {
                handleCache.put(key, Optional.of(resolved));
                return resolved;
            }
        } catch (HostHandles.HostMemberRefused refused) {
            if (isCubismHostClass(owner)) {
                if (optional && refused.reason() == HostHandles.Refusal.MEMBER_ABSENT) {
                    handleCache.put(key, Optional.empty());
                    return null;
                }
                throw refused;
            }
            final MethodHandle stub = resolveStubField(owner, bindingId, shape, false);
            if (stub != null) {
                handleCache.put(key, Optional.of(stub));
                return stub;
            }
            if (optional) {
                handleCache.put(key, Optional.empty());
                return null;
            }
            throw refused;
        }
        if (!isCubismHostClass(owner)) {
            final MethodHandle stub = resolveStubField(owner, bindingId, shape, false);
            if (stub != null) {
                handleCache.put(key, Optional.of(stub));
                return stub;
            }
        }
        handleCache.put(key, Optional.empty());
        return null;
    }

    private MethodHandle resolveSetter(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean optional)
            throws HostHandles.HostMemberRefused {
        final HandleKey key = new HandleKey(owner, "set:" + bindingId, shape);
        final Optional<MethodHandle> cached = handleCache.get(key);
        if (cached != null && (cached.isPresent() || optional)) {
            return cached.orElse(null);
        }
        try {
            final MethodHandle resolved = binder.setter(owner, bindingId, shape);
            handleCache.put(key, Optional.of(resolved));
            return resolved;
        } catch (HostHandles.HostMemberRefused refused) {
            if (isCubismHostClass(owner)) {
                if (optional && refused.reason() == HostHandles.Refusal.MEMBER_ABSENT) {
                    handleCache.put(key, Optional.empty());
                    return null;
                }
                throw refused;
            }
            final MethodHandle stub = resolveStubField(owner, bindingId, shape, true);
            if (stub != null) {
                handleCache.put(key, Optional.of(stub));
                return stub;
            }
            if (optional) {
                handleCache.put(key, Optional.empty());
                return null;
            }
            throw refused;
        }
    }

    private MethodHandle resolveStubMethod(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean isStatic) {
        final List<HostBindingTable.BindingSpec> specs = candidateSpecs(bindingId);
        for (final HostBindingTable.BindingSpec spec : specs) {
            final MethodHandle handle = findStubMethodByName(owner, spec.member(), shape, isStatic);
            if (handle != null) {
                return handle;
            }
        }
        return null;
    }

    private MethodHandle resolveStubField(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean setter) {
        final List<HostBindingTable.BindingSpec> specs = candidateSpecs(bindingId);
        for (final HostBindingTable.BindingSpec spec : specs) {
            final Field field = ReflectAccess.findField(owner, spec.member());
            if (field == null) {
                continue;
            }
            try {
                return setter ? HostHandles.setter(field, shape) : HostHandles.getter(field, shape);
            } catch (HostHandles.HostMemberRefused ignored) {
                // Try next candidate.
            }
        }
        return null;
    }

    private static MethodHandle resolveStubConstructor(final Class<?> owner, final MethodType shape) {
        final int expectedParams = shape.parameterCount();
        for (final Constructor<?> ctor : ReflectAccess.declaredConstructors(owner)) {
            if (ctor.getParameterCount() != expectedParams) {
                continue;
            }
            try {
                return HostHandles.construct(ctor, shape);
            } catch (HostHandles.HostMemberRefused ignored) {
                // Try next constructor.
            }
        }
        return null;
    }

    private static MethodHandle findStubMethodByName(
            final Class<?> owner, final String memberName, final MethodType shape, final boolean isStatic) {
        final int expectedArgs = isStatic ? shape.parameterCount() : shape.parameterCount() - 1;
        for (final Method method : ReflectAccess.declaredMethodsUp(owner)) {
            if (!method.getName().equals(memberName) || method.getParameterCount() != expectedArgs) {
                continue;
            }
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers()) != isStatic) {
                continue;
            }
            try {
                return HostHandles.virtual(method, shape);
            } catch (HostHandles.HostMemberRefused ignored) {
                // Try next overload.
            }
        }
        return null;
    }

    private List<HostBindingTable.BindingSpec> candidateSpecs(final String bindingId) {
        if (cubismVersion != null) {
            return TABLE.optionalBinding(cubismVersion, bindingId).map(List::of).orElse(List.of());
        }
        return TABLE.bindingCandidates(bindingId);
    }

    static boolean isCubismHostClass(final Class<?> type) {
        final java.security.ProtectionDomain domain = type.getProtectionDomain();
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

    // ---- Typed invoke helpers ----

    static Object invoke0(final MethodHandle handle) throws ReflectiveOperationException {
        try {
            return handle.invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invoke1(final MethodHandle handle, final Object receiver) throws ReflectiveOperationException {
        try {
            return handle.invokeExact(receiver);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeVoid1(final MethodHandle handle, final Object receiver) throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static int invokeInt1(final MethodHandle handle, final Object receiver) throws ReflectiveOperationException {
        try {
            return (int) handle.invokeExact(receiver);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static float invokeFloat1(final MethodHandle handle, final Object receiver) throws ReflectiveOperationException {
        try {
            return (float) handle.invokeExact(receiver);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static boolean invokeBool1(final MethodHandle handle, final Object receiver) throws ReflectiveOperationException {
        try {
            return (boolean) handle.invokeExact(receiver);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invoke2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        try {
            return handle.invokeExact(arg0, arg1);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeVoid2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(arg0, arg1);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static boolean invokeBool2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        try {
            return (boolean) handle.invokeExact(arg0, arg1);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeObjFloat(final MethodHandle handle, final Object receiver, final float value)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeObjInt(final MethodHandle handle, final Object receiver, final int value)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invokeObjIntRet(final MethodHandle handle, final Object receiver, final int value)
            throws ReflectiveOperationException {
        try {
            return handle.invokeExact(receiver, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeObjBool(final MethodHandle handle, final Object receiver, final boolean value)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver, value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invokeObjObjBool(
            final MethodHandle handle, final Object receiver, final Object arg1, final boolean arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invokeExact(receiver, arg1, arg2);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeObjObjBoolVoid(
            final MethodHandle handle, final Object receiver, final Object arg1, final boolean arg2)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver, arg1, arg2);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static void invokeObjObjFloat(final MethodHandle handle, final Object receiver, final Object arg1, final float arg2)
            throws ReflectiveOperationException {
        try {
            handle.invokeExact(receiver, arg1, arg2);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invokeFloat2(final MethodHandle handle, final float x, final float y)
            throws ReflectiveOperationException {
        try {
            return handle.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invokeFloat4(final MethodHandle handle, final float r, final float g, final float b, final float a)
            throws ReflectiveOperationException {
        try {
            return handle.invokeExact(r, g, b, a);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    static Object invoke(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw unwrapInvokeFailure(failure);
        }
    }

    private static ReflectiveOperationException unwrapInvokeFailure(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof ReflectiveOperationException reflective) {
            return reflective;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new ReflectiveOperationException("host handle invocation failed", failure);
    }

    private record HandleKey(Class<?> owner, String bindingId, MethodType shape) {}
}
