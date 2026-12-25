package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unified, {@link ClassValue}-backed {@link MethodHandle} cache with negative caching for host
 * adapters and hot reflective paths.
 *
 * <p>Member handles are stored per host {@link Class} via {@link ClassValue} so unloaded host
 * class loaders are collected automatically without polling threads or manual eviction. Optional
 * member lookups cache {@link Optional#empty()} on misses so fallback probes never repeat
 * reflective scans or throw steady-state {@link NoSuchMethodException}/{@link NoSuchFieldException}s.</p>
 *
 * <p>Responsibility boundary within {@code dev.turboism.core.reflect}:</p>
 * <ul>
 *   <li>{@link HostHandles} provides exact-JVM-descriptor handles and explicit
 *       {@link HostHandles.Refusal} diagnostics for optimization bridges;</li>
 *   <li>{@link ReflectAccess} provides reflective {@link Method}/{@link Field} lookups and
 *       hierarchy inspection;</li>
 *   <li>{@code ReflectHandles} (together with {@link HostClassCache}) provides name/signature
 *       {@link MethodHandle} caching and low-overhead invocation helpers for adapters and
 *       interactive hot paths.</li>
 * </ul>
 */
public final class ReflectHandles {

    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];

    private static final ClassValue<TypeCache> TYPES = new ClassValue<>() {
        @Override
        protected TypeCache computeValue(final Class<?> type) {
            return new TypeCache(type);
        }
    };

    private ReflectHandles() {}

    /**
     * Resolves and caches a public method handle on {@code owner}.
     *
     * @param owner the target class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle
     * @throws NoSuchMethodException if no matching public method exists or it cannot be unreflected
     */
    public static MethodHandle method(final Class<?> owner, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalMethod(owner, name, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional public method handle on {@code owner}, caching misses as
     * {@link Optional#empty()}.
     *
     * @param owner the target class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).method(name, parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Resolves and caches a declared method handle on the exact {@code owner} class.
     *
     * @param owner the declaring class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle
     * @throws NoSuchMethodException if no matching declared method exists or it cannot be unreflected
     */
    public static MethodHandle declaredMethod(final Class<?> owner, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalDeclaredMethod(owner, name, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional declared method handle on the exact {@code owner} class.
     *
     * @param owner the declaring class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredMethod(name, parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Resolves and caches a declared method handle walking {@code owner} and its superclasses.
     *
     * @param owner the starting class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle
     * @throws NoSuchMethodException if no matching declared method exists in the hierarchy
     */
    public static MethodHandle declaredMethodUp(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) throws NoSuchMethodException {
        return optionalDeclaredMethodUp(owner, name, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional declared method handle walking {@code owner} and its
     * superclasses.
     *
     * @param owner the starting class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredMethodUp(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredMethodUp(name, parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Resolves and caches a public constructor handle on {@code owner}.
     *
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle
     * @throws NoSuchMethodException if no matching public constructor exists
     */
    public static MethodHandle constructor(final Class<?> owner, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalConstructor(owner, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + ".<init>"));
    }

    /**
     * Resolves and caches an optional public constructor handle on {@code owner}.
     *
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalConstructor(final Class<?> owner, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        return TYPES.get(owner).constructor(parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Resolves and caches a constructor handle declared on {@code owner}, including non-public
     * constructors.
     *
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle
     * @throws NoSuchMethodException if no matching declared constructor exists or it cannot be
     *     unreflected
     */
    public static MethodHandle declaredConstructor(final Class<?> owner, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalDeclaredConstructor(owner, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + ".<init>"));
    }

    /**
     * Resolves and caches an optional constructor handle declared on {@code owner}, caching misses
     * as {@link Optional#empty()}.
     *
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredConstructor(
            final Class<?> owner, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        return TYPES.get(owner).declaredConstructor(parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Resolves and caches a getter handle for a public static field on {@code owner}.
     *
     * @param owner the declaring or inheriting class
     * @param name the field name
     * @return the cached static field getter handle
     * @throws NoSuchFieldException if no matching public field exists
     */
    public static MethodHandle staticFieldGetter(final Class<?> owner, final String name) throws NoSuchFieldException {
        return optionalStaticFieldGetter(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional getter handle for a public static field on {@code owner}.
     *
     * @param owner the declaring or inheriting class
     * @param name the field name
     * @return the cached static field getter handle, or {@link Optional#empty()} when absent
     */
    public static Optional<MethodHandle> optionalStaticFieldGetter(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).staticFieldGetter(name);
    }

    /**
     * Resolves and caches a getter handle for a declared field on the exact {@code owner} class.
     *
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field getter handle
     * @throws NoSuchFieldException if no matching declared field exists
     */
    public static MethodHandle declaredFieldGetter(final Class<?> owner, final String name)
            throws NoSuchFieldException {
        return optionalDeclaredFieldGetter(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional getter handle for a declared field on the exact {@code owner}
     * class.
     *
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field getter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldGetter(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredFieldGetter(name);
    }

    /**
     * Resolves and caches a setter handle for a declared field on the exact {@code owner} class.
     *
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field setter handle
     * @throws NoSuchFieldException if no matching declared field exists or it cannot be written
     */
    public static MethodHandle declaredFieldSetter(final Class<?> owner, final String name)
            throws NoSuchFieldException {
        return optionalDeclaredFieldSetter(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional setter handle for a declared field on the exact {@code owner}
     * class.
     *
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field setter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldSetter(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredFieldSetter(name);
    }

    /**
     * Resolves and caches a getter handle for a declared field walking {@code owner} and its
     * superclasses.
     *
     * @param owner the starting class
     * @param name the field name
     * @return the cached field getter handle
     * @throws NoSuchFieldException if no matching declared field exists in the hierarchy
     */
    public static MethodHandle declaredFieldGetterUp(final Class<?> owner, final String name)
            throws NoSuchFieldException {
        return optionalDeclaredFieldGetterUp(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional getter handle for a declared field walking {@code owner} and
     * its superclasses.
     *
     * @param owner the starting class
     * @param name the field name
     * @return the cached field getter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldGetterUp(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredFieldGetterUp(name);
    }

    /**
     * Resolves and caches a setter handle for a declared field walking {@code owner} and its
     * superclasses.
     *
     * @param owner the starting class
     * @param name the field name
     * @return the cached field setter handle
     * @throws NoSuchFieldException if no matching declared field exists in the hierarchy
     */
    public static MethodHandle declaredFieldSetterUp(final Class<?> owner, final String name)
            throws NoSuchFieldException {
        return optionalDeclaredFieldSetterUp(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /**
     * Resolves and caches an optional setter handle for a declared field walking {@code owner} and
     * its superclasses.
     *
     * @param owner the starting class
     * @param name the field name
     * @return the cached field setter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldSetterUp(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredFieldSetterUp(name);
    }

    /**
     * Resolves and caches a zero-argument declared method on {@code owner} whose return type binary
     * name equals {@code returnTypeName}.
     *
     * @param owner the declaring class
     * @param returnTypeName the expected binary return type name
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> declaredZeroArgByReturnTypeName(
            final Class<?> owner, final String returnTypeName) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(returnTypeName, "returnTypeName");
        return TYPES.get(owner).declaredZeroArgByReturnTypeName(returnTypeName);
    }

    /**
     * Resolves and caches the first public method on {@code owner} matching {@code name} and
     * {@code arity}.
     *
     * @param owner the target class
     * @param name the method name
     * @param arity the parameter count
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> publicMethodByNameAndArity(
            final Class<?> owner, final String name, final int arity) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).publicMethodByNameAndArity(name, arity);
    }

    /**
     * Invokes a zero-argument handle.
     *
     * @param handle the method handle to invoke
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke0(final MethodHandle handle) throws ReflectiveOperationException {
        try {
            return handle.invoke();
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a one-argument handle.
     *
     * @param handle the method handle to invoke
     * @param arg0 the first argument (receiver for instance members)
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke1(final MethodHandle handle, final Object arg0) throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a two-argument handle.
     *
     * @param handle the method handle to invoke
     * @param arg0 the first argument
     * @param arg1 the second argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a three-argument handle.
     *
     * @param handle the method handle to invoke
     * @param arg0 the first argument
     * @param arg1 the second argument
     * @param arg2 the third argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke3(final MethodHandle handle, final Object arg0, final Object arg1, final Object arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes an {@code (Object, float)} handle without boxing the primitive {@code float}.
     *
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param value the primitive float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjFloat(final MethodHandle handle, final Object receiver, final float value)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, value);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes an {@code (Object, boolean)} handle without boxing the primitive {@code boolean}.
     *
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param value the primitive boolean argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjBool(final MethodHandle handle, final Object receiver, final boolean value)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, value);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes an {@code (Object, Object, float)} handle without boxing the primitive {@code float}.
     *
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param arg1 the second reference argument
     * @param arg2 the primitive float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjObjFloat(
            final MethodHandle handle, final Object receiver, final Object arg1, final float arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes an {@code (Object, Object, boolean)} handle without boxing the primitive
     * {@code boolean}.
     *
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param arg1 the second reference argument
     * @param arg2 the primitive boolean argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjObjBool(
            final MethodHandle handle, final Object receiver, final Object arg1, final boolean arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a {@code (float, float)} handle without boxing either argument.
     *
     * @param handle the method handle to invoke
     * @param arg0 the first float argument
     * @param arg1 the second float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeFloat2(final MethodHandle handle, final float arg0, final float arg1)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a {@code (float, float, float, float)} handle without boxing any argument.
     *
     * @param handle the method handle to invoke
     * @param arg0 the first float argument
     * @param arg1 the second float argument
     * @param arg2 the third float argument
     * @param arg3 the fourth float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeFloat4(
            final MethodHandle handle, final float arg0, final float arg1, final float arg2, final float arg3)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1, arg2, arg3);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /**
     * Invokes a handle with an arbitrary argument array.
     *
     * @param handle the method handle to invoke
     * @param args the invocation arguments
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    private static final class TypeCache {
        private final Class<?> owner;
        private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> methods = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> declaredMethods = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> declaredMethodsUp =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<ParamKey, Optional<MethodHandle>> constructors = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<ParamKey, Optional<MethodHandle>> declaredConstructors =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> staticFields = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldGetters =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldSetters =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldGettersUp =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldSettersUp =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> zeroArgByReturn = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<ArityKey, Optional<MethodHandle>> byNameAndArity = new ConcurrentHashMap<>();

        private TypeCache(final Class<?> owner) {
            this.owner = owner;
        }

        private Optional<MethodHandle> method(final String name, final Class<?>[] parameterTypes) {
            final MethodKey key =
                    new MethodKey(name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return methods.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(unreflectPublicMethod(owner, k.name, k.parameterTypes));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredMethod(final String name, final Class<?>[] parameterTypes) {
            final MethodKey key =
                    new MethodKey(name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredMethods.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(unreflectMethod(owner.getDeclaredMethod(k.name, k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredMethodUp(final String name, final Class<?>[] parameterTypes) {
            final MethodKey key =
                    new MethodKey(name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredMethodsUp.computeIfAbsent(key, k -> {
                for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                    try {
                        final Method candidate = current.getDeclaredMethod(k.name, k.parameterTypes);
                        return Optional.of(unreflectMethod(candidate));
                    } catch (NoSuchMethodException absent) {
                        // Continue walking superclasses.
                    } catch (IllegalAccessException | RuntimeException refused) {
                        return Optional.empty();
                    }
                }
                return Optional.empty();
            });
        }

        private Optional<MethodHandle> constructor(final Class<?>[] parameterTypes) {
            final ParamKey key = new ParamKey(parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return constructors.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(unreflectConstructor(owner.getConstructor(k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredConstructor(final Class<?>[] parameterTypes) {
            final ParamKey key = new ParamKey(parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredConstructors.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(unreflectConstructor(owner.getDeclaredConstructor(k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> staticFieldGetter(final String name) {
            return staticFields.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(unreflectFieldGetter(owner.getField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldGetter(final String name) {
            return declaredFieldGetters.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(unreflectFieldGetter(owner.getDeclaredField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldSetter(final String name) {
            return declaredFieldSetters.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(unreflectFieldSetter(owner.getDeclaredField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldGetterUp(final String name) {
            return declaredFieldGettersUp.computeIfAbsent(name, fieldName -> {
                final Field field = findDeclaredFieldUp(owner, fieldName);
                if (field == null) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(unreflectFieldGetter(field));
                } catch (IllegalAccessException | RuntimeException refused) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldSetterUp(final String name) {
            return declaredFieldSettersUp.computeIfAbsent(name, fieldName -> {
                final Field field = findDeclaredFieldUp(owner, fieldName);
                if (field == null) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(unreflectFieldSetter(field));
                } catch (IllegalAccessException | RuntimeException refused) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredZeroArgByReturnTypeName(final String returnTypeName) {
            return zeroArgByReturn.computeIfAbsent(returnTypeName, targetReturn -> {
                for (final Method candidate : owner.getDeclaredMethods()) {
                    if (candidate.getParameterCount() == 0
                            && targetReturn.equals(candidate.getReturnType().getName())) {
                        try {
                            return Optional.of(unreflectMethod(candidate));
                        } catch (IllegalAccessException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    }
                }
                return Optional.empty();
            });
        }

        private Optional<MethodHandle> publicMethodByNameAndArity(final String name, final int arity) {
            return byNameAndArity.computeIfAbsent(new ArityKey(name, arity), key -> {
                for (final Method candidate : owner.getMethods()) {
                    if (key.name.equals(candidate.getName()) && candidate.getParameterCount() == key.arity) {
                        try {
                            return Optional.of(unreflectMethod(candidate));
                        } catch (IllegalAccessException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    }
                }
                return Optional.empty();
            });
        }

        private static Field findDeclaredFieldUp(final Class<?> owner, final String name) {
            for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                try {
                    return current.getDeclaredField(name);
                } catch (NoSuchFieldException absent) {
                    // Continue walking superclasses.
                }
            }
            return null;
        }

        private static MethodHandle unreflectPublicMethod(
                final Class<?> owner, final String name, final Class<?>[] parameterTypes)
                throws ReflectiveOperationException {
            final Method publicTarget = findPubliclyAccessibleMethod(owner, name, parameterTypes);
            if (publicTarget != null) {
                return MethodHandles.publicLookup().unreflect(publicTarget);
            }
            return unreflectMethod(owner.getMethod(name, parameterTypes));
        }

        private static Method findPubliclyAccessibleMethod(
                final Class<?> type, final String name, final Class<?>[] parameterTypes) {
            if (type == null) {
                return null;
            }
            if (Modifier.isPublic(type.getModifiers())) {
                try {
                    final Method method = type.getMethod(name, parameterTypes);
                    if (Modifier.isPublic(method.getDeclaringClass().getModifiers())) {
                        return method;
                    }
                } catch (NoSuchMethodException ignored) {
                    return null;
                }
            }
            for (final Class<?> iface : type.getInterfaces()) {
                final Method candidate = findPubliclyAccessibleMethod(iface, name, parameterTypes);
                if (candidate != null) {
                    return candidate;
                }
            }
            return findPubliclyAccessibleMethod(type.getSuperclass(), name, parameterTypes);
        }

        private static MethodHandle unreflectMethod(final Method method) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflect(method);
            } catch (IllegalAccessException nonPublicOwner) {
                if (!method.trySetAccessible()) {
                    throw nonPublicOwner;
                }
                return MethodHandles.lookup().unreflect(method);
            }
        }

        private static MethodHandle unreflectConstructor(final Constructor<?> ctor) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflectConstructor(ctor);
            } catch (IllegalAccessException nonPublicOwner) {
                if (!ctor.trySetAccessible()) {
                    throw nonPublicOwner;
                }
                return MethodHandles.lookup().unreflectConstructor(ctor);
            }
        }

        private static MethodHandle unreflectFieldGetter(final Field field) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflectGetter(field);
            } catch (IllegalAccessException nonPublicOwner) {
                if (!field.trySetAccessible()) {
                    throw nonPublicOwner;
                }
                return MethodHandles.lookup().unreflectGetter(field);
            }
        }

        private static MethodHandle unreflectFieldSetter(final Field field) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflectSetter(field);
            } catch (IllegalAccessException nonPublicOwner) {
                if (!field.trySetAccessible()) {
                    throw nonPublicOwner;
                }
                return MethodHandles.lookup().unreflectSetter(field);
            }
        }
    }

    private static final class MethodKey {
        final String name;
        final Class<?>[] parameterTypes;
        final int hash;

        MethodKey(final String name, final Class<?>[] parameterTypes) {
            this.name = name;
            this.parameterTypes = parameterTypes;
            this.hash = 31 * name.hashCode() + Arrays.hashCode(parameterTypes);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof MethodKey that
                    && hash == that.hash
                    && name.equals(that.name)
                    && Arrays.equals(parameterTypes, that.parameterTypes);
        }
    }

    private static final class ParamKey {
        final Class<?>[] parameterTypes;
        final int hash;

        ParamKey(final Class<?>[] parameterTypes) {
            this.parameterTypes = parameterTypes;
            this.hash = Arrays.hashCode(parameterTypes);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof ParamKey that
                    && hash == that.hash
                    && Arrays.equals(parameterTypes, that.parameterTypes);
        }
    }

    private record ArityKey(String name, int arity) {}
}
