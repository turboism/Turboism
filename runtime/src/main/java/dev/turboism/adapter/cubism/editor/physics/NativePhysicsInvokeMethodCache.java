package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * Per-class reflective method signature cache for {@link NativePhysicsSimulatorBridge}.
 *
 * <p>Resolves exact, boxed-to-primitive, and assignable overloads without exception-driven
 * fallback while storing foreign-classloader argument types via {@link WeakReference} so
 * dynamically unloaded classes are never pinned.</p>
 */
final class NativePhysicsInvokeMethodCache {

    @FunctionalInterface
    interface OverloadLookup {
        List<Method> overloads(Class<?> owner, String methodName, int arity);
    }

    private static final Object MISSING = new Object();
    private static final Class<?>[] EMPTY_ARG_TYPES = new Class<?>[0];
    private static final MethodType STATIC_GETTER_TYPE = MethodType.methodType(Object.class);
    private static final MethodType INSTANCE_GETTER_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType STATIC_SETTER_TYPE = MethodType.methodType(void.class, Object.class);
    private static final MethodType INSTANCE_SETTER_TYPE =
            MethodType.methodType(void.class, Object.class, Object.class);
    private static final ReflectCaches.PerClassCache<InvokeMethodCache> CACHE =
            ReflectCaches.perClass(ignored -> new InvokeMethodCache());
    private static final ReflectCaches.PerClassCache<FieldHandleCache> FIELD_CACHE =
            ReflectCaches.perClass(ignored -> new FieldHandleCache());

    private NativePhysicsInvokeMethodCache() {}

    static Object readStaticField(
            final Class<?> owner,
            final String name,
            final BiFunction<Class<?>, String, Optional<MethodHandle>> staticLookup,
            final BiFunction<Class<?>, String, Optional<MethodHandle>> declaredGetterLookup) {
        if (owner == null || name == null) {
            final String ownerName = owner == null ? "null" : owner.getSimpleName();
            throw new UnsupportedOperationException("Cubism physics field unavailable: " + ownerName + "." + name);
        }
        final Optional<MethodHandle> cached = FIELD_CACHE
                .get(owner)
                .staticGetters
                .computeIfAbsent(
                        name,
                        fieldName -> staticLookup
                                .apply(owner, fieldName)
                                .or(() -> declaredGetterLookup.apply(owner, fieldName))
                                .filter(handle -> handle.type().parameterCount() == 0)
                                .map(handle -> handle.asType(STATIC_GETTER_TYPE)));
        if (cached.isEmpty()) {
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + owner.getSimpleName() + "." + name);
        }
        try {
            return cached.get().invokeExact();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + owner.getSimpleName() + "." + name, failure);
        }
    }

    static Object readField(
            final Object target,
            final String name,
            final String unavailableMessage,
            final BiFunction<Class<?>, String, Optional<MethodHandle>> declaredGetterLookup) {
        if (target == null) {
            throw new UnsupportedOperationException(unavailableMessage);
        }
        final Class<?> owner = target.getClass();
        if (name == null) {
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + owner.getSimpleName() + ".null");
        }
        final Optional<MethodHandle> cached = FIELD_CACHE
                .get(owner)
                .getters
                .computeIfAbsent(
                        name,
                        fieldName -> declaredGetterLookup
                                .apply(owner, fieldName)
                                .map(handle -> handle.asType(
                                        handle.type().parameterCount() == 0
                                                ? STATIC_GETTER_TYPE
                                                : INSTANCE_GETTER_TYPE)));
        if (cached.isEmpty()) {
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + owner.getSimpleName() + "." + name);
        }
        final MethodHandle handle = cached.get();
        try {
            return handle.type().parameterCount() == 0 ? handle.invokeExact() : handle.invokeExact(target);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new UnsupportedOperationException("Cubism physics field is not readable: " + name, failure);
        }
    }

    static boolean writeField(
            final Object target,
            final String name,
            final Object value,
            final BiFunction<Class<?>, String, Optional<MethodHandle>> declaredSetterLookup) {
        if (target == null || name == null) {
            return false;
        }
        final Class<?> owner = target.getClass();
        final Optional<MethodHandle> cached = FIELD_CACHE
                .get(owner)
                .setters
                .computeIfAbsent(
                        name,
                        fieldName -> declaredSetterLookup
                                .apply(owner, fieldName)
                                .map(handle -> handle.asType(
                                        handle.type().parameterCount() == 1
                                                ? STATIC_SETTER_TYPE
                                                : INSTANCE_SETTER_TYPE)));
        if (cached.isEmpty()) {
            return false;
        }
        final MethodHandle handle = cached.get();
        try {
            if (handle.type().parameterCount() == 1) {
                handle.invokeExact(value);
            } else {
                handle.invokeExact(target, value);
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new UnsupportedOperationException("Cubism physics field is not writable: " + name, failure);
        }
    }

    static Method resolve(
            final Class<?> owner,
            final String methodName,
            final Object[] args,
            final OverloadLookup overloadLookup,
            final UnaryOperator<Method> methodOpener) {
        final InvokeMethodCache cache = CACHE.get(owner);
        if (args.length == 0) {
            final Object cached = cache.zeroArg.get(methodName);
            if (cached != null) {
                return cached == MISSING ? null : (Method) cached;
            }
            final Method resolved = findCompatibleMethod(owner, methodName, EMPTY_ARG_TYPES, overloadLookup);
            final Object stored = resolved != null ? methodOpener.apply(resolved) : MISSING;
            final Object existing = cache.zeroArg.putIfAbsent(methodName, stored);
            final Object canonical = existing != null ? existing : stored;
            return canonical == MISSING ? null : (Method) canonical;
        }
        final Class<?>[] argTypes = new Class<?>[args.length];
        for (int index = 0; index < args.length; index++) {
            final Object arg = args[index];
            argTypes[index] = arg == null ? null : arg.getClass();
        }
        final InvokeSignatureBucket existingBucket = cache.bySignature.get(methodName);
        if (existingBucket != null) {
            final Object cached = existingBucket.get(argTypes);
            if (cached != null) {
                return cached == MISSING ? null : (Method) cached;
            }
        }
        final Method resolved = findCompatibleMethod(owner, methodName, argTypes, overloadLookup);
        final Object stored = resolved != null ? methodOpener.apply(resolved) : MISSING;
        final InvokeSignatureBucket bucket =
                cache.bySignature.computeIfAbsent(methodName, ignored -> new InvokeSignatureBucket());
        final Object canonical = bucket.putIfAbsent(owner.getClassLoader(), argTypes, stored);
        return canonical == MISSING ? null : (Method) canonical;
    }

    static Class<?> wrapperOf(final Class<?> primitive) {
        if (primitive == float.class) return Float.class;
        if (primitive == int.class) return Integer.class;
        if (primitive == boolean.class) return Boolean.class;
        if (primitive == double.class) return Double.class;
        if (primitive == long.class) return Long.class;
        if (primitive == short.class) return Short.class;
        if (primitive == byte.class) return Byte.class;
        if (primitive == char.class) return Character.class;
        return primitive;
    }

    private static Method findCompatibleMethod(
            final Class<?> owner,
            final String methodName,
            final Class<?>[] argTypes,
            final OverloadLookup overloadLookup) {
        final List<Method> candidates = overloadLookup.overloads(owner, methodName, argTypes.length);
        if (candidates.isEmpty()) {
            return null;
        }
        Method exactMatch = null;
        Method unboxedMatch = null;
        Method assignableMatch = null;
        for (final Method candidate : candidates) {
            final Class<?>[] parameterTypes = candidate.getParameterTypes();
            if (matchesExact(parameterTypes, argTypes)) {
                if (!candidate.isBridge()) {
                    return candidate;
                }
                if (exactMatch == null) {
                    exactMatch = candidate;
                }
                continue;
            }
            if (matchesUnboxedExact(parameterTypes, argTypes)) {
                if (!candidate.isBridge()) {
                    if (unboxedMatch == null || unboxedMatch.isBridge()) {
                        unboxedMatch = candidate;
                    }
                } else if (unboxedMatch == null) {
                    unboxedMatch = candidate;
                }
                continue;
            }
            if (isAssignableTypes(parameterTypes, argTypes)) {
                if (!candidate.isBridge()) {
                    if (assignableMatch == null || assignableMatch.isBridge()) {
                        assignableMatch = candidate;
                    }
                } else if (assignableMatch == null) {
                    assignableMatch = candidate;
                }
            }
        }
        if (exactMatch != null) {
            return exactMatch;
        }
        if (unboxedMatch != null) {
            return unboxedMatch;
        }
        return assignableMatch;
    }

    private static boolean matchesExact(final Class<?>[] parameterTypes, final Class<?>[] argTypes) {
        for (int index = 0; index < parameterTypes.length; index++) {
            final Class<?> argType = argTypes[index];
            if (argType == null || parameterTypes[index] != argType) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesUnboxedExact(final Class<?>[] parameterTypes, final Class<?>[] argTypes) {
        for (int index = 0; index < parameterTypes.length; index++) {
            final Class<?> argType = argTypes[index];
            if (argType == null) {
                return false;
            }
            final Class<?> parameterType = parameterTypes[index];
            if (parameterType != argType && parameterType != primitiveOf(argType)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAssignableTypes(final Class<?>[] parameterTypes, final Class<?>[] argTypes) {
        for (int index = 0; index < parameterTypes.length; index++) {
            final Class<?> parameterType = parameterTypes[index];
            final Class<?> argType = argTypes[index];
            if (argType == null) {
                if (parameterType.isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (parameterType.isAssignableFrom(argType)) {
                continue;
            }
            if (!parameterType.isPrimitive() || wrapperOf(parameterType) != argType) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> primitiveOf(final Class<?> wrapper) {
        if (wrapper == Boolean.class) return boolean.class;
        if (wrapper == Integer.class) return int.class;
        if (wrapper == Float.class) return float.class;
        if (wrapper == Double.class) return double.class;
        if (wrapper == Long.class) return long.class;
        if (wrapper == Short.class) return short.class;
        if (wrapper == Byte.class) return byte.class;
        if (wrapper == Character.class) return char.class;
        return wrapper;
    }

    private static final class FieldHandleCache {
        private final ConcurrentHashMap<String, Optional<MethodHandle>> staticGetters = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> getters = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> setters = new ConcurrentHashMap<>();
    }

    private static final class InvokeMethodCache {
        private final ConcurrentHashMap<String, Object> zeroArg = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, InvokeSignatureBucket> bySignature = new ConcurrentHashMap<>();
    }

    private static final class InvokeSignatureBucket {
        private static final InvokeSignatureEntry[] EMPTY = new InvokeSignatureEntry[0];
        private volatile InvokeSignatureEntry[] entries = EMPTY;

        Object get(final Class<?>[] argTypes) {
            final InvokeSignatureEntry[] snapshot = entries;
            for (final InvokeSignatureEntry entry : snapshot) {
                if (entry.matches(argTypes)) {
                    return entry.result;
                }
            }
            return null;
        }

        synchronized Object putIfAbsent(final ClassLoader ownerLoader, final Class<?>[] argTypes, final Object result) {
            final InvokeSignatureEntry[] current = entries;
            int liveCount = 0;
            for (final InvokeSignatureEntry entry : current) {
                if (entry.matches(argTypes)) {
                    return entry.result;
                }
                if (!entry.isStale()) {
                    liveCount++;
                }
            }
            final InvokeSignatureEntry[] next = new InvokeSignatureEntry[liveCount + 1];
            int idx = 0;
            for (final InvokeSignatureEntry entry : current) {
                if (!entry.isStale()) {
                    next[idx++] = entry;
                }
            }
            next[idx] = InvokeSignatureEntry.create(ownerLoader, argTypes, result);
            entries = next;
            return result;
        }
    }

    private static final class InvokeSignatureEntry {
        private final Class<?>[] strongTypes;
        private final Object[] mixedTypes;
        private final Object result;

        private InvokeSignatureEntry(final Class<?>[] strongTypes, final Object[] mixedTypes, final Object result) {
            this.strongTypes = strongTypes;
            this.mixedTypes = mixedTypes;
            this.result = result;
        }

        static InvokeSignatureEntry create(
                final ClassLoader ownerLoader, final Class<?>[] argTypes, final Object result) {
            boolean hasForeignLoader = false;
            for (final Class<?> argType : argTypes) {
                if (argType != null) {
                    final ClassLoader argLoader = argType.getClassLoader();
                    if (argLoader != null && argLoader != ownerLoader) {
                        hasForeignLoader = true;
                        break;
                    }
                }
            }
            if (!hasForeignLoader) {
                return new InvokeSignatureEntry(argTypes.clone(), null, result);
            }
            final Object[] mixed = new Object[argTypes.length];
            for (int index = 0; index < argTypes.length; index++) {
                final Class<?> argType = argTypes[index];
                if (argType == null) {
                    mixed[index] = null;
                } else {
                    final ClassLoader argLoader = argType.getClassLoader();
                    mixed[index] =
                            (argLoader != null && argLoader != ownerLoader) ? new WeakReference<>(argType) : argType;
                }
            }
            return new InvokeSignatureEntry(null, mixed, result);
        }

        boolean matches(final Class<?>[] argTypes) {
            if (strongTypes != null) {
                return Arrays.equals(strongTypes, argTypes);
            }
            if (mixedTypes.length != argTypes.length) {
                return false;
            }
            for (int index = 0; index < mixedTypes.length; index++) {
                final Object expected = mixedTypes[index];
                final Class<?> actual = argTypes[index];
                if (expected instanceof WeakReference<?> ref) {
                    final Object referent = ref.get();
                    if (referent == null || referent != actual) {
                        return false;
                    }
                } else if (expected != actual) {
                    return false;
                }
            }
            return true;
        }

        boolean isStale() {
            if (mixedTypes == null) {
                return false;
            }
            for (final Object expected : mixedTypes) {
                if (expected instanceof WeakReference<?> ref && ref.get() == null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Reports whether every argument fits its parameter, treating a boxed value as its primitive.
     *
     * <p>Cubism declares numeric members with primitive parameters while bridge call sites hold
     * wrapper values, so exact descriptor lookup alone cannot resolve them.</p>
     */
    static boolean isAssignable(final Class<?>[] parameterTypes, final Object[] args) {
        for (int index = 0; index < parameterTypes.length; index++) {
            if (!isParameterAssignable(parameterTypes[index], args[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isParameterAssignable(final Class<?> parameterType, final Object argument) {
        if (argument == null) {
            return !parameterType.isPrimitive();
        }
        if (parameterType.isInstance(argument)) {
            return true;
        }
        return parameterType.isPrimitive() && wrapperOf(parameterType).isInstance(argument);
    }
}
