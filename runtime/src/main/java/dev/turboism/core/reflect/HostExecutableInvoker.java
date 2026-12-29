package dev.turboism.core.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Package-private collaborator for {@link HostHandleBinder} providing {@link ClassValue}-cached
 * {@link MethodHandle} unreflection and invocation for discovered {@link Method} and
 * {@link Constructor} instances.
 */
final class HostExecutableInvoker {

    private static final Object[] EMPTY_ARGS = new Object[0];

    private static final ClassValue<ConcurrentHashMap<Executable, HostHandleBinder.BoundMember>> EXECUTABLE_HANDLES =
            new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<Executable, HostHandleBinder.BoundMember> computeValue(
                        final Class<?> declaringClass) {
                    return new ConcurrentHashMap<>();
                }
            };

    private HostExecutableInvoker() {}

    static Object invokeMethod(final Method method, final Object receiver, final Object... args)
            throws InvocationTargetException, IllegalAccessException {
        Objects.requireNonNull(method, "method");
        final HostHandleBinder.BoundMember bound = cachedMethodHandle(method);
        final Object[] effectiveArgs = adaptVarargsIfNeeded(method, args);
        return bound.invoke(Modifier.isStatic(method.getModifiers()) ? null : receiver, effectiveArgs);
    }

    static <T> T newInstance(final Constructor<T> constructor, final Object... args)
            throws InvocationTargetException, IllegalAccessException, InstantiationException {
        Objects.requireNonNull(constructor, "constructor");
        if (Modifier.isAbstract(constructor.getDeclaringClass().getModifiers())) {
            throw new InstantiationException(constructor.getDeclaringClass().getName());
        }
        final HostHandleBinder.BoundMember bound = cachedConstructorHandle(constructor);
        final Object[] effectiveArgs = adaptVarargsIfNeeded(constructor, args);
        return constructor.getDeclaringClass().cast(bound.invoke(null, effectiveArgs));
    }

    static Object[] adaptVarargsIfNeeded(final Executable executable, final Object[] args) {
        final Object[] raw = args == null ? EMPTY_ARGS : args;
        final int paramCount = executable.getParameterCount();
        if (!executable.isVarArgs() || raw.length == paramCount) {
            return raw;
        }
        // When a varargs executable is invoked with expanded arguments (or omitted trailing varargs),
        // pack the trailing arguments into the expected component array so spreadInvoker matches arity.
        final Class<?>[] paramTypes = executable.getParameterTypes();
        final Class<?> varargArrayType = paramTypes[paramCount - 1];
        if (raw.length == paramCount
                && (raw[paramCount - 1] == null || varargArrayType.isInstance(raw[paramCount - 1]))) {
            return raw;
        }
        if (raw.length < paramCount - 1) {
            return raw;
        }
        final int varargCount = raw.length - (paramCount - 1);
        final Object packed = Array.newInstance(varargArrayType.getComponentType(), varargCount);
        for (int i = 0; i < varargCount; i++) {
            Array.set(packed, i, raw[paramCount - 1 + i]);
        }
        final Object[] adapted = new Object[paramCount];
        System.arraycopy(raw, 0, adapted, 0, paramCount - 1);
        adapted[paramCount - 1] = packed;
        return adapted;
    }

    private static HostHandleBinder.BoundMember cachedMethodHandle(final Method method) throws IllegalAccessException {
        final ConcurrentHashMap<Executable, HostHandleBinder.BoundMember> map =
                EXECUTABLE_HANDLES.get(method.getDeclaringClass());
        final HostHandleBinder.BoundMember existing = map.get(method);
        if (existing != null) {
            return existing;
        }
        final MethodHandle raw = unreflectExecutableMethod(method);
        final HostHandleBinder.BoundMember created = HostHandleBinder.BoundMember.of(raw, method.getParameterCount());
        final HostHandleBinder.BoundMember raced = map.putIfAbsent(method, created);
        return raced != null ? raced : created;
    }

    private static HostHandleBinder.BoundMember cachedConstructorHandle(final Constructor<?> constructor)
            throws IllegalAccessException {
        final ConcurrentHashMap<Executable, HostHandleBinder.BoundMember> map =
                EXECUTABLE_HANDLES.get(constructor.getDeclaringClass());
        final HostHandleBinder.BoundMember existing = map.get(constructor);
        if (existing != null) {
            return existing;
        }
        final MethodHandle raw = unreflectExecutableConstructor(constructor);
        final HostHandleBinder.BoundMember created =
                HostHandleBinder.BoundMember.of(raw, constructor.getParameterCount());
        final HostHandleBinder.BoundMember raced = map.putIfAbsent(constructor, created);
        return raced != null ? raced : created;
    }

    private static MethodHandle unreflectExecutableMethod(final Method method) throws IllegalAccessException {
        try {
            return MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup())
                    .unreflect(method)
                    .asFixedArity();
        } catch (IllegalAccessException privateDenied) {
            try {
                if (Modifier.isPublic(method.getModifiers())
                        && Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
                    return MethodHandles.publicLookup().unreflect(method).asFixedArity();
                }
            } catch (IllegalAccessException ignored) {
                // Fall through to opened reflective unreflect.
            }
            if (!method.trySetAccessible()) {
                throw privateDenied;
            }
            return MethodHandles.lookup().unreflect(method).asFixedArity();
        }
    }

    private static MethodHandle unreflectExecutableConstructor(final Constructor<?> constructor)
            throws IllegalAccessException {
        try {
            return MethodHandles.privateLookupIn(constructor.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectConstructor(constructor)
                    .asFixedArity();
        } catch (IllegalAccessException privateDenied) {
            try {
                if (Modifier.isPublic(constructor.getModifiers())
                        && Modifier.isPublic(constructor.getDeclaringClass().getModifiers())) {
                    return MethodHandles.publicLookup()
                            .unreflectConstructor(constructor)
                            .asFixedArity();
                }
            } catch (IllegalAccessException ignored) {
                // Fall through to opened reflective unreflect.
            }
            if (!constructor.trySetAccessible()) {
                throw privateDenied;
            }
            return MethodHandles.lookup().unreflectConstructor(constructor).asFixedArity();
        }
    }
}
