package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Unified {@link MethodHandle} binding and reflection facade for {@code dev.turboism.core.reflect}.
 *
 * <p>Consolidates exact-JVM-descriptor binding (via {@link HostHandles}), {@link ClassValue}-backed
 * negative-cached member handle resolution (formerly {@code ReflectHandles}), and handle-backed
 * reflective metadata/invocation helpers (replacing direct {@link ReflectAccess},
 * {@link Method#invoke}, and {@link Constructor#newInstance} calls in production code).</p>
 *
 * <p>All caches are attached to target {@link Class} instances via {@link ClassValue} so unloaded
 * host class loaders are reclaimed automatically without timers or polling loops.</p>
 */
public final class HostHandleBinder {

    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final AtomicLong COLD_RESOLUTIONS = new AtomicLong();

    private static final ClassValue<TypeCache> TYPES = new ClassValue<>() {
        @Override
        protected TypeCache computeValue(final Class<?> type) {
            return new TypeCache(type);
        }
    };

    private HostHandleBinder() {}

    private static final ClassValue<ConcurrentHashMap<Executable, BoundMember>> EXECUTABLE_HANDLES =
            new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<Executable, BoundMember> computeValue(final Class<?> declaringClass) {
                    return new ConcurrentHashMap<>();
                }
            };

    // -------------------------------------------------------------------------
    // Exact JVM descriptor handle binding (delegating to HostHandles)
    // -------------------------------------------------------------------------

    /**
     * Resolves a host class by internal JVM name through {@link HostHandles}.
     *
     * @param loader the host class loader
     * @param internalName internal JVM class name (slash-separated)
     * @return the loaded class
     * @throws HostHandles.HostMemberRefused when the class cannot be loaded
     */
    public static Class<?> load(final ClassLoader loader, final String internalName)
            throws HostHandles.HostMemberRefused {
        return HostHandles.load(loader, internalName);
    }

    /**
     * Binds an instance method by exact JVM descriptor and adapts it to {@code shape}.
     *
     * @param owner declaring or inheriting host class
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @param shape requested {@link MethodType}
     * @return the adapted {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on absence, closed module, or shape mismatch
     */
    public static MethodHandle virtual(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.virtual(owner, name, descriptor, shape);
    }

    /**
     * Unreflects an already-discovered instance method and adapts it to {@code shape}.
     *
     * @param method discovered method
     * @param shape requested {@link MethodType}
     * @return the adapted {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on closed module or shape mismatch
     */
    public static MethodHandle virtual(final Method method, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.virtual(method, shape);
    }

    /**
     * Unreflects an already-discovered method with its declared signature.
     *
     * @param method discovered method
     * @return the unreflected {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on closed module
     */
    public static MethodHandle unreflect(final Method method) throws HostHandles.HostMemberRefused {
        return HostHandles.unreflect(method);
    }

    /**
     * Binds a static method by exact JVM descriptor and adapts it to {@code shape}.
     *
     * @param owner declaring host class
     * @param name exact static method name
     * @param descriptor exact JVM method descriptor
     * @param shape requested {@link MethodType}
     * @return the adapted {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on absence, closed module, or shape mismatch
     */
    public static MethodHandle staticCall(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.staticCall(owner, name, descriptor, shape);
    }

    /**
     * Binds a constructor by exact JVM descriptor and adapts it to {@code shape}.
     *
     * @param owner declaring host class
     * @param descriptor exact JVM constructor descriptor
     * @param shape requested {@link MethodType}
     * @return the adapted {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on absence, closed module, or shape mismatch
     */
    public static MethodHandle construct(final Class<?> owner, final String descriptor, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.construct(owner, descriptor, shape);
    }

    /**
     * Binds a field getter by exact JVM descriptor and adapts it to {@code shape}.
     *
     * @param owner declaring or inheriting host class
     * @param name exact field name
     * @param descriptor exact JVM field descriptor
     * @param shape requested {@link MethodType}
     * @return the adapted getter {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on absence, closed module, or shape mismatch
     */
    public static MethodHandle getter(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.getter(owner, name, descriptor, shape);
    }

    /**
     * Binds a field setter by exact JVM descriptor and adapts it to {@code shape}.
     *
     * @param owner declaring or inheriting host class
     * @param name exact field name
     * @param descriptor exact JVM field descriptor
     * @param shape requested {@link MethodType}
     * @return the adapted setter {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on absence, closed module, or shape mismatch
     */
    public static MethodHandle setter(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.setter(owner, name, descriptor, shape);
    }

    /**
     * Binds a field handle pair (getter + optional setter) by name.
     *
     * @param owner declaring or inheriting host class
     * @param name exact field name
     * @return the bound field handle wrapper
     * @throws HostHandles.HostMemberRefused on absence
     */
    public static HostHandles.HostField field(final Class<?> owner, final String name)
            throws HostHandles.HostMemberRefused {
        return HostHandles.field(owner, name);
    }

    /**
     * Binds a field handle pair (getter + optional setter) by name and exact JVM descriptor.
     *
     * @param owner declaring or inheriting host class
     * @param name exact field name
     * @param descriptor exact JVM field descriptor
     * @return the bound field handle wrapper
     * @throws HostHandles.HostMemberRefused on absence or shape mismatch
     */
    public static HostHandles.HostField field(final Class<?> owner, final String name, final String descriptor)
            throws HostHandles.HostMemberRefused {
        return HostHandles.field(owner, name, descriptor);
    }

    // -------------------------------------------------------------------------
    // MethodHandle-backed invocation for discovered Method / Constructor objects
    // -------------------------------------------------------------------------

    /**
     * Invokes a discovered {@link Method} via a cached {@link MethodHandle} instead of
     * {@link Method#invoke(Object, Object...)}.
     *
     * @param method the method to invoke
     * @param receiver the receiver instance, or {@code null} for static methods
     * @param args invocation arguments
     * @return the invocation result
     * @throws InvocationTargetException wrapping any non-fatal exception thrown by the target method
     * @throws IllegalAccessException if the method cannot be opened or unreflected
     */
    public static Object invokeMethod(final Method method, final Object receiver, final Object... args)
            throws InvocationTargetException, IllegalAccessException {
        Objects.requireNonNull(method, "method");
        final BoundMember bound = cachedMethodHandle(method);
        final Object[] effectiveArgs = adaptVarargsIfNeeded(method, args);
        return bound.invoke(Modifier.isStatic(method.getModifiers()) ? null : receiver, effectiveArgs);
    }

    /**
     * Invokes a discovered {@link Constructor} via a cached {@link MethodHandle} instead of
     * {@link Constructor#newInstance(Object...)}.
     *
     * @param constructor the constructor to invoke
     * @param args constructor arguments
     * @param <T> constructed type
     * @return the constructed instance
     * @throws InvocationTargetException wrapping any non-fatal exception thrown by the constructor
     * @throws IllegalAccessException if the constructor cannot be opened or unreflected
     * @throws InstantiationException if the declaring class is abstract
     */
    public static <T> T newInstance(final Constructor<T> constructor, final Object... args)
            throws InvocationTargetException, IllegalAccessException, InstantiationException {
        Objects.requireNonNull(constructor, "constructor");
        if (Modifier.isAbstract(constructor.getDeclaringClass().getModifiers())) {
            throw new InstantiationException(constructor.getDeclaringClass().getName());
        }
        final BoundMember bound = cachedConstructorHandle(constructor);
        final Object[] effectiveArgs = adaptVarargsIfNeeded(constructor, args);
        return constructor.getDeclaringClass().cast(bound.invoke(null, effectiveArgs));
    }

    private static Object[] adaptVarargsIfNeeded(final Executable executable, final Object[] args) {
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
        final Object packed = java.lang.reflect.Array.newInstance(varargArrayType.getComponentType(), varargCount);
        for (int i = 0; i < varargCount; i++) {
            java.lang.reflect.Array.set(packed, i, raw[paramCount - 1 + i]);
        }
        final Object[] adapted = new Object[paramCount];
        System.arraycopy(raw, 0, adapted, 0, paramCount - 1);
        adapted[paramCount - 1] = packed;
        return adapted;
    }

    private static BoundMember cachedMethodHandle(final Method method) throws IllegalAccessException {
        final ConcurrentHashMap<Executable, BoundMember> map = EXECUTABLE_HANDLES.get(method.getDeclaringClass());
        final BoundMember existing = map.get(method);
        if (existing != null) {
            return existing;
        }
        final MethodHandle raw = unreflectExecutableMethod(method);
        final BoundMember created = BoundMember.of(raw, method.getParameterCount());
        final BoundMember raced = map.putIfAbsent(method, created);
        return raced != null ? raced : created;
    }

    private static BoundMember cachedConstructorHandle(final Constructor<?> constructor) throws IllegalAccessException {
        final ConcurrentHashMap<Executable, BoundMember> map = EXECUTABLE_HANDLES.get(constructor.getDeclaringClass());
        final BoundMember existing = map.get(constructor);
        if (existing != null) {
            return existing;
        }
        final MethodHandle raw = unreflectExecutableConstructor(constructor);
        final BoundMember created = BoundMember.of(raw, constructor.getParameterCount());
        final BoundMember raced = map.putIfAbsent(constructor, created);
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

    // -------------------------------------------------------------------------
    // Unified reflective metadata & member lookup helpers (replacing ReflectAccess)
    // -------------------------------------------------------------------------

    /**
     * Makes {@code member} accessible and returns it.
     *
     * @param member the reflective member to open
     * @param <T> accessible object subtype
     * @return the opened member
     */
    public static <T extends AccessibleObject> T open(final T member) {
        return ReflectAccess.open(member);
    }

    /**
     * Returns all fields declared directly on {@code type}.
     *
     * @param type target class
     * @return immutable list of declared fields
     */
    public static List<Field> declaredFields(final Class<?> type) {
        return ReflectAccess.declaredFields(type);
    }

    /**
     * Returns all methods declared directly on {@code type}.
     *
     * @param type target class
     * @return immutable list of declared methods
     */
    public static List<Method> declaredMethods(final Class<?> type) {
        return ReflectAccess.declaredMethods(type);
    }

    /**
     * Returns all public methods on {@code type}.
     *
     * @param type target class
     * @return immutable list of public methods
     */
    public static List<Method> publicMethods(final Class<?> type) {
        return ReflectAccess.publicMethods(type);
    }

    /**
     * Returns all constructors declared directly on {@code type}.
     *
     * @param type target class
     * @return immutable list of declared constructors
     */
    public static List<Constructor<?>> declaredConstructors(final Class<?> type) {
        return ReflectAccess.declaredConstructors(type);
    }

    /**
     * Returns all public constructors on {@code type}.
     *
     * @param type target class
     * @return immutable list of public constructors
     */
    public static List<Constructor<?>> publicConstructors(final Class<?> type) {
        return ReflectAccess.publicConstructors(type);
    }

    /**
     * Returns the immutable superclass chain starting at {@code type}.
     *
     * @param type starting class
     * @return immutable superclass hierarchy list
     */
    public static List<Class<?>> hierarchy(final Class<?> type) {
        return ReflectAccess.hierarchy(type);
    }

    /**
     * Returns all fields declared on {@code type} and its non-{@link Object} superclasses.
     *
     * @param type target class
     * @return immutable list of declared fields across the hierarchy
     */
    public static List<Field> declaredFieldsUp(final Class<?> type) {
        return ReflectAccess.declaredFieldsUp(type);
    }

    /**
     * Returns all methods declared on {@code type} and its superclasses.
     *
     * @param type target class
     * @return immutable list of declared methods across the hierarchy
     */
    public static List<Method> declaredMethodsUp(final Class<?> type) {
        return ReflectAccess.declaredMethodsUp(type);
    }

    /**
     * Finds and opens a field declared directly on {@code type}.
     *
     * @param type target class
     * @param name field name
     * @return the opened field
     * @throws NoSuchFieldException if the field does not exist
     */
    public static Field declaredField(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.declaredField(type, name);
    }

    /**
     * Finds and opens a field declared directly on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param name field name
     * @return the opened field, or {@code null} if absent
     */
    public static Field optionalDeclaredField(final Class<?> type, final String name) {
        return ReflectAccess.optionalDeclaredField(type, name);
    }

    /**
     * Finds a public field on {@code type}.
     *
     * @param type target class
     * @param name field name
     * @return the public field
     * @throws NoSuchFieldException if the field does not exist
     */
    public static Field publicField(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.publicField(type, name);
    }

    /**
     * Finds a public field on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param name field name
     * @return the public field, or {@code null} if absent
     */
    public static Field optionalPublicField(final Class<?> type, final String name) {
        return ReflectAccess.optionalPublicField(type, name);
    }

    /**
     * Finds and opens a method declared directly on {@code type}.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method
     * @throws NoSuchMethodException if the method does not exist
     */
    public static Method declaredMethodMember(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.declaredMethod(type, name, parameterTypes);
    }

    /**
     * Finds and opens a method declared directly on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method, or {@code null} if absent
     */
    public static Method optionalDeclaredMethodMember(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalDeclaredMethod(type, name, parameterTypes);
    }

    /**
     * Finds a public method on {@code type}.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the public method
     * @throws NoSuchMethodException if the method does not exist
     */
    public static Method publicMethod(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.publicMethod(type, name, parameterTypes);
    }

    /**
     * Finds a public method on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the public method, or {@code null} if absent
     */
    public static Method optionalPublicMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalPublicMethod(type, name, parameterTypes);
    }

    /**
     * Finds and opens a constructor declared directly on {@code type}.
     *
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the opened constructor
     * @throws NoSuchMethodException if the constructor does not exist
     */
    public static Constructor<?> declaredConstructorMember(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.declaredConstructor(type, parameterTypes);
    }

    /**
     * Finds and opens a constructor declared directly on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the opened constructor, or {@code null} if absent
     */
    public static Constructor<?> optionalDeclaredConstructorMember(
            final Class<?> type, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalDeclaredConstructor(type, parameterTypes);
    }

    /**
     * Finds a public constructor on {@code type}.
     *
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the public constructor
     * @throws NoSuchMethodException if the constructor does not exist
     */
    public static Constructor<?> publicConstructor(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.publicConstructor(type, parameterTypes);
    }

    /**
     * Finds a public constructor on {@code type}, or returns {@code null} if absent.
     *
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the public constructor, or {@code null} if absent
     */
    public static Constructor<?> optionalPublicConstructor(final Class<?> type, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalPublicConstructor(type, parameterTypes);
    }

    /**
     * Finds and opens a field declared by {@code type} or any of its superclasses.
     *
     * @param type target class
     * @param name field name
     * @return the opened field, or {@code null} if absent
     */
    public static Field findField(final Class<?> type, final String name) {
        return ReflectAccess.findField(type, name);
    }

    /**
     * Finds and opens a field declared on {@code type} or any of its superclasses.
     *
     * @param type target class
     * @param name field name
     * @return the opened field
     * @throws NoSuchFieldException if the field does not exist in the hierarchy
     */
    public static Field declaredFieldUp(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.open(MethodHandleCache.declaredFieldUp(type, name));
    }

    /**
     * Finds and opens a method declared on {@code type} or any of its superclasses.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method
     * @throws NoSuchMethodException if the method does not exist in the hierarchy
     */
    public static Method declaredMethodUpMember(
            final Class<?> type, final String name, final Class<?>... parameterTypes) throws NoSuchMethodException {
        return MethodHandleCache.declaredUp(type, name, parameterTypes);
    }

    /**
     * Returns all public methods on {@code type} matching {@code name} and {@code arity}.
     *
     * @param type target class
     * @param name method name
     * @param arity expected parameter count
     * @return immutable list of matching public methods
     */
    public static List<Method> overloads(final Class<?> type, final String name, final int arity) {
        return MethodHandleCache.overloads(type, name, arity);
    }

    /**
     * Returns all declared methods on {@code type} and its superclasses matching {@code name} and
     * {@code arity}.
     *
     * @param type target class
     * @param name method name
     * @param arity expected parameter count
     * @return immutable list of matching declared methods
     */
    public static List<Method> declaredOverloads(final Class<?> type, final String name, final int arity) {
        return MethodHandleCache.declaredOverloads(type, name, arity);
    }

    /**
     * Unreflects a discovered {@link Method} via {@link MethodHandles#privateLookupIn} with
     * fallback to {@link #open(AccessibleObject)} and caller lookup.
     *
     * @param method discovered method
     * @return unreflected method handle
     * @throws IllegalAccessException if the method cannot be unreflected
     */
    public static MethodHandle unreflectMethod(final Method method) throws IllegalAccessException {
        return HostHandleBinderSupport.unreflectMethod(method);
    }

    /**
     * Unreflects a getter for a discovered {@link Field} via {@link MethodHandles#privateLookupIn}
     * with fallback to {@link #open(AccessibleObject)} and caller lookup.
     *
     * @param field discovered field
     * @return unreflected getter handle
     * @throws IllegalAccessException if the field getter cannot be unreflected
     */
    public static MethodHandle unreflectGetter(final Field field) throws IllegalAccessException {
        return HostHandleBinderSupport.unreflectGetter(field);
    }

    /**
     * Unreflects a setter for a discovered {@link Field} via {@link MethodHandles#privateLookupIn}
     * with fallback to {@link #open(AccessibleObject)} and caller lookup.
     *
     * @param field discovered field
     * @return unreflected setter handle
     * @throws IllegalAccessException if the field setter cannot be unreflected
     */
    public static MethodHandle unreflectSetter(final Field field) throws IllegalAccessException {
        return HostHandleBinderSupport.unreflectSetter(field);
    }

    /**
     * Unreflects a discovered {@link Constructor} via {@link MethodHandles#privateLookupIn} with
     * fallback to public lookup or {@link #open(AccessibleObject)} and caller lookup.
     *
     * @param constructor discovered constructor
     * @return unreflected constructor handle
     * @throws IllegalAccessException if the constructor cannot be unreflected
     */
    public static MethodHandle unreflectConstructor(final Constructor<?> constructor) throws IllegalAccessException {
        return HostHandleBinderSupport.unreflectConstructor(constructor);
    }

    /**
     * Reads the value of field {@code name} on {@code target}, tolerating failures.
     *
     * @param target receiver instance
     * @param name field name
     * @return the field value, or {@code null} on failure
     */
    public static Object readField(final Object target, final String name) {
        if (target == null || name == null) {
            return null;
        }
        final Optional<MethodHandle> getter = optionalDeclaredFieldGetterUp(target.getClass(), name);
        if (getter.isPresent()) {
            try {
                return getter.get().invoke(target);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
        return ReflectAccess.readField(target, name);
    }

    /**
     * Finds and opens a method declared by {@code type}, any superclass, or any implemented interface.
     *
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method, or {@code null} if absent
     */
    public static Method findMethod(final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.findMethod(type, name, parameterTypes);
    }

    /**
     * Invokes a zero-argument method named {@code methodName} on {@code target} via a cached
     * {@link MethodHandle}, tolerating failures.
     *
     * @param target the receiver; {@code null} yields {@code null}
     * @param methodName the zero-argument method name; {@code null} yields {@code null}
     * @return the invocation result, or {@code null} on failure
     */
    public static Object tryInvokeZeroArg(final Object target, final String methodName) {
        if (target == null || methodName == null) {
            return null;
        }
        try {
            final Method method = findMethod(target.getClass(), methodName);
            if (method == null || method.getParameterCount() != 0) {
                return null;
            }
            return invokeMethod(method, target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    /** Search order used when addressing a host member by name and live argument types. */
    public enum Match {

        /** Public members in {@code getMethods()} order; a {@code null} argument matches reference parameters only. */
        PUBLIC,

        /** Declared members walking superclasses; a {@code null} argument matches reference parameters only. */
        DECLARED,

        /** Declared members walking superclasses; a {@code null} argument matches any parameter. */
        LENIENT
    }

    /**
     * Resolved host member: a receiver-first {@link MethodHandle} plus its cached array spreader.
     *
     * <p>Instance members already carry their receiver. Static members and constructors get one
     * synthetic leading slot, so every call site invokes a member uniformly and can pass
     * {@code null} when the member has no receiver.</p>
     */
    public static final class BoundMember {

        private final MethodHandle handle;
        private final MethodHandle spreader;

        private BoundMember(final MethodHandle handle) {
            this.handle = handle;
            this.spreader = MethodHandles.spreadInvoker(handle.type(), 1);
        }

        /**
         * Wraps a resolved handle, adding a synthetic receiver slot when the member has no receiver.
         *
         * @param handle resolved member handle
         * @param parameterCount declared parameter count of the member
         * @return the receiver-first bound member
         */
        public static BoundMember of(final MethodHandle handle, final int parameterCount) {
            Objects.requireNonNull(handle, "handle");
            return handle.type().parameterCount() == parameterCount
                    ? new BoundMember(MethodHandles.dropArguments(handle, 0, Object.class))
                    : new BoundMember(handle);
        }

        /**
         * Returns the underlying receiver-first {@link MethodHandle}.
         *
         * @return the bound handle
         */
        public MethodHandle handle() {
            return handle;
        }

        /**
         * Invokes the member on {@code receiver} with the supplied arguments.
         *
         * @param receiver live receiver, or {@code null} for static members and constructors
         * @param args member arguments
         * @return the invocation result
         * @throws InvocationTargetException wrapping any non-fatal throwable raised by the member
         */
        public Object invoke(final Object receiver, final Object... args) throws InvocationTargetException {
            try {
                return spreader.invoke(handle, receiver, args == null ? EMPTY_ARGS : args);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }
    }

    /**
     * Reads a static field (declared on {@code owner} or inherited public) using a cached getter
     * handle.
     *
     * @param owner the class declaring or inheriting the static field
     * @param name the field name
     * @return the field value
     * @throws ReflectiveOperationException if the field is missing or cannot be read
     */
    public static Object readStaticField(final Class<?> owner, final String name) throws ReflectiveOperationException {
        final MethodHandle getter = optionalDeclaredFieldGetter(owner, name)
                .or(() -> optionalStaticFieldGetter(owner, name))
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
        return invoke0(getter);
    }

    /**
     * Attempts to read a static field using a cached getter handle, returning
     * {@link Optional#empty()} when the field is missing, inaccessible, or {@code null}.
     *
     * @param owner the class declaring or inheriting the static field
     * @param name the field name
     * @return the non-null field value, or {@link Optional#empty()}
     */
    public static Optional<Object> optionalReadStaticField(final Class<?> owner, final String name) {
        final Optional<MethodHandle> getter =
                optionalDeclaredFieldGetter(owner, name).or(() -> optionalStaticFieldGetter(owner, name));
        if (getter.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(invoke0(getter.get()));
        } catch (ReflectiveOperationException failure) {
            return Optional.empty();
        }
    }

    /**
     * Returns the cached zero-argument public member named {@code name}.
     *
     * @param owner target class
     * @param name member name
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> zeroArgMember(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).zeroArgMember(name);
    }

    /**
     * Returns the cached member matching an exact parameter signature, preferring public members
     * and falling back to the declared superclass walk.
     *
     * @param owner target class
     * @param name member name
     * @param parameterTypes exact parameter types ({@code null} means no parameters)
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> exactMember(
            final Class<?> owner, final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).exactMember(name, parameterTypes == null ? EMPTY_TYPES : parameterTypes);
    }

    /**
     * Returns the cached single-argument member using {@link Match#LENIENT}.
     *
     * @param owner target class
     * @param name member name
     * @param argument live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> singleArgMember(
            final Class<?> owner, final String name, final Object argument) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).singleArgMember(name, argument == null ? null : argument.getClass());
    }

    /**
     * Returns the cached dual-argument member using {@link Match#LENIENT}.
     *
     * @param owner target class
     * @param name member name
     * @param first first live argument (may be {@code null})
     * @param second second live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> twoArgMember(
            final Class<?> owner, final String name, final Object first, final Object second) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner)
                .twoArgMember(name, first == null ? null : first.getClass(), second == null ? null : second.getClass());
    }

    /**
     * Returns the cached member matched against the supplied live arguments.
     *
     * @param owner target class
     * @param name member name
     * @param match search order
     * @param args live arguments
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> matchingMember(
            final Class<?> owner, final String name, final Match match, final Object[] args) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(match, "match");
        final Object[] arguments = args == null ? EMPTY_ARGS : args;
        final Class<?>[] argumentTypes = new Class<?>[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            argumentTypes[index] = arguments[index] == null ? null : arguments[index].getClass();
        }
        return TYPES.get(owner).matchingMember(name, match, argumentTypes);
    }

    /**
     * Returns the cached single-argument setter accepted for a declared argument type, preserving
     * nullable-setter semantics where a {@code null} value typed {@code Object} matches any
     * reference parameter.
     *
     * @param owner target class
     * @param name setter name
     * @param argumentType declared argument type
     * @param nullArgument whether the live argument is {@code null}
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> nullableSetter(
            final Class<?> owner, final String name, final Class<?> argumentType, final boolean nullArgument) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(argumentType, "argumentType");
        return TYPES.get(owner).nullableSetter(name, argumentType, nullArgument);
    }

    /**
     * Returns every declared member of the given arity in {@code getDeclaredMethods()} order.
     *
     * @param owner target class
     * @param name member name
     * @param parameterCount required parameter count
     * @return the cached candidate members, empty when the class declares none
     */
    public static List<BoundMember> declaredCandidates(
            final Class<?> owner, final String name, final int parameterCount) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).declaredCandidates(name, parameterCount);
    }

    /**
     * Returns the cached instance field reader walking {@code owner} and its superclasses.
     *
     * @param owner target class
     * @param name field name
     * @return the cached field reader, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> fieldReader(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).fieldReader(name);
    }

    /**
     * Returns the cached zero-argument declared constructor, including non-public constructors.
     *
     * @param owner class to instantiate
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> zeroArgConstructor(final Class<?> owner) {
        Objects.requireNonNull(owner, "owner");
        return TYPES.get(owner).zeroArgConstructor();
    }

    /**
     * Returns the cached single-argument declared constructor accepted for the supplied argument.
     *
     * @param owner class to instantiate
     * @param argument live constructor argument (may be {@code null})
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> singleArgConstructor(final Class<?> owner, final Object argument) {
        Objects.requireNonNull(owner, "owner");
        return TYPES.get(owner).singleArgConstructor(argument);
    }

    /**
     * Returns the first enum parameter type of any public method named {@code name}.
     *
     * @param owner target class
     * @param name method name
     * @return the enum parameter type, or {@link Optional#empty()} when no such method carries one
     */
    public static Optional<Class<?>> enumParameterType(final Class<?> owner, final String name) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        return TYPES.get(owner).enumParameterType(name);
    }

    /**
     * Returns how many cold overload/member resolutions ran in this JVM, for steady-state
     * regression tests.
     *
     * @return number of metadata scans performed on cache misses
     */
    public static long coldResolutionCount() {
        return COLD_RESOLUTIONS.get();
    }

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
        private final ConcurrentHashMap<HostHandleBinderSupport.MethodKey, Optional<MethodHandle>> methods =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.MethodKey, Optional<MethodHandle>> declaredMethods =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.MethodKey, Optional<MethodHandle>> declaredMethodsUp =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.ParamKey, Optional<MethodHandle>> constructors =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.ParamKey, Optional<MethodHandle>> declaredConstructors =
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
        private final ConcurrentHashMap<HostHandleBinderSupport.ArityKey, Optional<MethodHandle>> byNameAndArity =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<BoundMember>> zeroArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<BoundMember>> exactMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.SingleArgKey, Optional<BoundMember>> singleArgMembers =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.PairArgKey, Optional<BoundMember>> twoArgMembers =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<BoundMember>> matchedMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.SetterKey, Optional<BoundMember>> nullableSetters =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<HostHandleBinderSupport.ArityKey, List<BoundMember>> candidateLists =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<BoundMember>> fieldReaders = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<BoundMember>> boundConstructors = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<Class<?>>> enumParameters = new ConcurrentHashMap<>();

        private TypeCache(final Class<?> owner) {
            this.owner = owner;
        }

        private Optional<BoundMember> zeroArgMember(final String name) {
            return zeroArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return method(member, EMPTY_TYPES).map(handle -> BoundMember.of(handle, 0));
            });
        }

        private Optional<BoundMember> exactMember(final String name, final Class<?>[] parameterTypes) {
            return exactMembers.computeIfAbsent(new MemberKey(name, Match.LENIENT, parameterTypes), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return method(key.name, key.types)
                        .or(() -> declaredMethodUp(key.name, key.types))
                        .map(handle -> BoundMember.of(handle, key.types.length));
            });
        }

        private Optional<BoundMember> singleArgMember(final String name, final Class<?> argumentType) {
            return singleArgMembers.computeIfAbsent(
                    new HostHandleBinderSupport.SingleArgKey(name, argumentType), key -> {
                        COLD_RESOLUTIONS.incrementAndGet();
                        return declaredMatch(key.name(), Match.LENIENT, new Class<?>[] {key.argumentType()});
                    });
        }

        private Optional<BoundMember> twoArgMember(
                final String name, final Class<?> firstType, final Class<?> secondType) {
            return twoArgMembers.computeIfAbsent(
                    new HostHandleBinderSupport.PairArgKey(name, firstType, secondType), key -> {
                        COLD_RESOLUTIONS.incrementAndGet();
                        return declaredMatch(
                                key.name(), Match.LENIENT, new Class<?>[] {key.firstType(), key.secondType()});
                    });
        }

        private Optional<BoundMember> matchingMember(
                final String name, final Match match, final Class<?>[] argumentTypes) {
            return matchedMembers.computeIfAbsent(new MemberKey(name, match, argumentTypes), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return key.match == Match.PUBLIC
                        ? publicMatch(key.name, key.match, key.types)
                        : declaredMatch(key.name, key.match, key.types);
            });
        }

        private Optional<BoundMember> nullableSetter(
                final String name, final Class<?> argumentType, final boolean nullArgument) {
            return nullableSetters.computeIfAbsent(
                    new HostHandleBinderSupport.SetterKey(name, argumentType, nullArgument), key -> {
                        COLD_RESOLUTIONS.incrementAndGet();
                        for (final Method candidate : owner.getMethods()) {
                            if (!candidate.getName().equals(key.name()) || candidate.getParameterCount() != 1) {
                                continue;
                            }
                            final Class<?> parameter = candidate.getParameterTypes()[0];
                            if ((key.nullArgument() && key.argumentType() == Object.class && !parameter.isPrimitive())
                                    || parameter.isAssignableFrom(key.argumentType())) {
                                return resolveBound(candidate);
                            }
                        }
                        return Optional.empty();
                    });
        }

        private List<BoundMember> declaredCandidates(final String name, final int parameterCount) {
            return candidateLists.computeIfAbsent(new HostHandleBinderSupport.ArityKey(name, parameterCount), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                final List<BoundMember> members = new ArrayList<>();
                for (final Method candidate : owner.getDeclaredMethods()) {
                    if (candidate.getName().equals(key.name()) && candidate.getParameterCount() == key.arity()) {
                        resolveBound(candidate).ifPresent(members::add);
                    }
                }
                return List.copyOf(members);
            });
        }

        private Optional<BoundMember> fieldReader(final String name) {
            return fieldReaders.computeIfAbsent(name, fieldName -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return declaredFieldGetterUp(fieldName).map(handle -> BoundMember.of(handle, 0));
            });
        }

        private Optional<BoundMember> zeroArgConstructor() {
            return boundConstructors.computeIfAbsent(new MemberKey("", Match.LENIENT, EMPTY_TYPES), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return declaredConstructor(EMPTY_TYPES).map(handle -> BoundMember.of(handle, 0));
            });
        }

        private Optional<BoundMember> singleArgConstructor(final Object argument) {
            final MemberKey key =
                    new MemberKey("", Match.LENIENT, new Class<?>[] {argument == null ? null : argument.getClass()});
            return boundConstructors.computeIfAbsent(key, resolved -> {
                COLD_RESOLUTIONS.incrementAndGet();
                final Class<?> argumentType = resolved.types[0];
                for (final Constructor<?> candidate : owner.getDeclaredConstructors()) {
                    if (candidate.getParameterCount() != 1) {
                        continue;
                    }
                    if (argumentType != null && !isAssignable(candidate.getParameterTypes()[0], argumentType)) {
                        continue;
                    }
                    return declaredConstructor(candidate.getParameterTypes()).map(handle -> BoundMember.of(handle, 1));
                }
                return Optional.empty();
            });
        }

        private Optional<Class<?>> enumParameterType(final String name) {
            return enumParameters.computeIfAbsent(name, methodName -> {
                COLD_RESOLUTIONS.incrementAndGet();
                for (final Method candidate : owner.getMethods()) {
                    if (!candidate.getName().equals(methodName)) {
                        continue;
                    }
                    for (final Class<?> parameter : candidate.getParameterTypes()) {
                        if (parameter.isEnum()) {
                            return Optional.of(parameter);
                        }
                    }
                }
                return Optional.empty();
            });
        }

        private Optional<BoundMember> publicMatch(
                final String name, final Match match, final Class<?>[] argumentTypes) {
            for (final Method candidate : owner.getMethods()) {
                if (matchesCandidate(candidate, name, match, argumentTypes)) {
                    return resolveBound(candidate);
                }
            }
            return Optional.empty();
        }

        private Optional<BoundMember> declaredMatch(
                final String name, final Match match, final Class<?>[] argumentTypes) {
            for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                for (final Method candidate : current.getDeclaredMethods()) {
                    if (matchesCandidate(candidate, name, match, argumentTypes)) {
                        return resolveBound(candidate);
                    }
                }
            }
            return Optional.empty();
        }

        private Optional<BoundMember> resolveBound(final Method candidate) {
            final Class<?>[] parameterTypes = candidate.getParameterTypes();
            final Optional<MethodHandle> handle = Modifier.isPublic(candidate.getModifiers())
                    ? method(candidate.getName(), parameterTypes)
                    : declaredMethodUp(candidate.getName(), parameterTypes);
            return handle.map(found -> BoundMember.of(found, parameterTypes.length));
        }

        private static boolean matchesCandidate(
                final Method candidate, final String name, final Match match, final Class<?>[] argumentTypes) {
            if (!candidate.getName().equals(name) || candidate.getParameterCount() != argumentTypes.length) {
                return false;
            }
            final Class<?>[] parameterTypes = candidate.getParameterTypes();
            for (int index = 0; index < parameterTypes.length; index++) {
                final Class<?> argumentType = argumentTypes[index];
                if (argumentType == null) {
                    if (match != Match.LENIENT && parameterTypes[index].isPrimitive()) {
                        return false;
                    }
                } else if (!isAssignable(parameterTypes[index], argumentType)) {
                    return false;
                }
            }
            return true;
        }

        private static boolean isAssignable(final Class<?> parameterType, final Class<?> argumentType) {
            if (parameterType.isAssignableFrom(argumentType)) {
                return true;
            }
            if (parameterType == boolean.class) {
                return argumentType == Boolean.class;
            }
            if (parameterType == int.class) {
                return argumentType == Integer.class;
            }
            if (parameterType == float.class) {
                return argumentType == Float.class;
            }
            if (parameterType == long.class) {
                return argumentType == Long.class;
            }
            if (parameterType == short.class) {
                return argumentType == Short.class;
            }
            if (parameterType == byte.class) {
                return argumentType == Byte.class;
            }
            if (parameterType == char.class) {
                return argumentType == Character.class;
            }
            return parameterType == double.class && argumentType == Double.class;
        }

        private Optional<MethodHandle> method(final String name, final Class<?>[] parameterTypes) {
            final HostHandleBinderSupport.MethodKey key = new HostHandleBinderSupport.MethodKey(
                    name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return methods.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectPublicMethod(owner, k.name, k.parameterTypes));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredMethod(final String name, final Class<?>[] parameterTypes) {
            final HostHandleBinderSupport.MethodKey key = new HostHandleBinderSupport.MethodKey(
                    name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredMethods.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectTableMethod(
                            owner.getDeclaredMethod(k.name, k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredMethodUp(final String name, final Class<?>[] parameterTypes) {
            final HostHandleBinderSupport.MethodKey key = new HostHandleBinderSupport.MethodKey(
                    name, parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredMethodsUp.computeIfAbsent(key, k -> {
                for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                    try {
                        final Method candidate = current.getDeclaredMethod(k.name, k.parameterTypes);
                        return Optional.of(HostHandleBinderSupport.unreflectTableMethod(candidate));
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
            final HostHandleBinderSupport.ParamKey key = new HostHandleBinderSupport.ParamKey(
                    parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return constructors.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(
                            HostHandleBinderSupport.unreflectTableConstructor(owner.getConstructor(k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredConstructor(final Class<?>[] parameterTypes) {
            final HostHandleBinderSupport.ParamKey key = new HostHandleBinderSupport.ParamKey(
                    parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return declaredConstructors.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectTableConstructor(
                            owner.getDeclaredConstructor(k.parameterTypes)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> staticFieldGetter(final String name) {
            return staticFields.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectTableFieldGetter(owner.getField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldGetter(final String name) {
            return declaredFieldGetters.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(
                            HostHandleBinderSupport.unreflectTableFieldGetter(owner.getDeclaredField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldSetter(final String name) {
            return declaredFieldSetters.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(
                            HostHandleBinderSupport.unreflectTableFieldSetter(owner.getDeclaredField(fieldName)));
                } catch (ReflectiveOperationException | RuntimeException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldGetterUp(final String name) {
            return declaredFieldGettersUp.computeIfAbsent(name, fieldName -> {
                final Field field = HostHandleBinderSupport.findDeclaredFieldUp(owner, fieldName);
                if (field == null) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectTableFieldGetter(field));
                } catch (IllegalAccessException | RuntimeException refused) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> declaredFieldSetterUp(final String name) {
            return declaredFieldSettersUp.computeIfAbsent(name, fieldName -> {
                final Field field = HostHandleBinderSupport.findDeclaredFieldUp(owner, fieldName);
                if (field == null) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(HostHandleBinderSupport.unreflectTableFieldSetter(field));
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
                            return Optional.of(HostHandleBinderSupport.unreflectTableMethod(candidate));
                        } catch (IllegalAccessException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    }
                }
                return Optional.empty();
            });
        }

        private Optional<MethodHandle> publicMethodByNameAndArity(final String name, final int arity) {
            return byNameAndArity.computeIfAbsent(new HostHandleBinderSupport.ArityKey(name, arity), key -> {
                for (final Method candidate : owner.getMethods()) {
                    if (key.name().equals(candidate.getName()) && candidate.getParameterCount() == key.arity()) {
                        try {
                            return Optional.of(HostHandleBinderSupport.unreflectTableMethod(candidate));
                        } catch (IllegalAccessException | RuntimeException ignored) {
                            return Optional.empty();
                        }
                    }
                }
                return Optional.empty();
            });
        }
    }

    private static final class MemberKey {

        private final String name;
        private final Match match;
        private final Class<?>[] types;
        private final int hash;

        private MemberKey(final String name, final Match match, final Class<?>[] types) {
            this.name = name;
            this.match = match;
            this.types = types.length == 0 ? EMPTY_TYPES : types.clone();
            this.hash = 31 * (31 * name.hashCode() + match.hashCode()) + Arrays.hashCode(this.types);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof MemberKey that
                    && hash == that.hash
                    && match == that.match
                    && name.equals(that.name)
                    && Arrays.equals(types, that.types);
        }
    }
}
