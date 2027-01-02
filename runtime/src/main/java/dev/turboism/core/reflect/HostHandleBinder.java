package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Unified {@link MethodHandle} binding and reflection facade for {@code dev.turboism.core.reflect}.
 *
 * <p>Consolidates exact-JVM-descriptor binding (via {@link HostHandles}), {@link ClassValue}-backed
 * negative-cached member handle resolution, and handle-backed reflective metadata/invocation
 * helpers. All caches are attached to target {@link Class} instances via {@link ClassValue} so
 * unloaded host class loaders are reclaimed automatically without timers or polling loops.</p>
 */
public final class HostHandleBinder {

    private static final Object[] EMPTY_ARGS = new Object[0];

    private HostHandleBinder() {}

    // Exact JVM descriptor handle binding (delegating to HostHandles)

    /** Resolves a host class by internal JVM name through {@link HostHandles}.
     * @param loader the host class loader
     * @param internalName internal JVM class name (slash-separated)
     * @return the loaded class
     * @throws HostHandles.HostMemberRefused when the class cannot be loaded
     */
    public static Class<?> load(final ClassLoader loader, final String internalName)
            throws HostHandles.HostMemberRefused {
        return HostHandles.load(loader, internalName);
    }

    /** Binds an instance method by exact JVM descriptor and adapts it to {@code shape}.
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

    /** Unreflects an already-discovered instance method and adapts it to {@code shape}.
     * @param method discovered method
     * @param shape requested {@link MethodType}
     * @return the adapted {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on closed module or shape mismatch
     */
    public static MethodHandle virtual(final Method method, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return HostHandles.virtual(method, shape);
    }

    /** Unreflects an already-discovered method with its declared signature.
     * @param method discovered method
     * @return the unreflected {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused on closed module
     */
    public static MethodHandle unreflect(final Method method) throws HostHandles.HostMemberRefused {
        return HostHandles.unreflect(method);
    }

    /** Binds a static method by exact JVM descriptor and adapts it to {@code shape}.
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

    /** Binds a constructor by exact JVM descriptor and adapts it to {@code shape}.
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

    /** Binds a field getter by exact JVM descriptor and adapts it to {@code shape}.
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

    /** Binds a field setter by exact JVM descriptor and adapts it to {@code shape}.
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

    /** Binds a field handle pair (getter + optional setter) by name.
     * @param owner declaring or inheriting host class
     * @param name exact field name
     * @return the bound field handle wrapper
     * @throws HostHandles.HostMemberRefused on absence
     */
    public static HostHandles.HostField field(final Class<?> owner, final String name)
            throws HostHandles.HostMemberRefused {
        return HostHandles.field(owner, name);
    }

    /** Binds a field handle pair (getter + optional setter) by name and exact JVM descriptor.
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

    // MethodHandle-backed invocation for discovered Method / Constructor objects

    /** Invokes a discovered {@link Method} via a cached {@link MethodHandle}.
     * @param method the method to invoke
     * @param receiver the receiver instance, or {@code null} for static methods
     * @param args invocation arguments
     * @return the invocation result
     * @throws InvocationTargetException wrapping any non-fatal exception thrown by the target method
     * @throws IllegalAccessException if the method cannot be opened or unreflected
     */
    public static Object invokeMethod(final Method method, final Object receiver, final Object... args)
            throws InvocationTargetException, IllegalAccessException {
        return HostExecutableInvoker.invokeMethod(method, receiver, args);
    }

    /** Invokes a discovered {@link Constructor} via a cached {@link MethodHandle}.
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
        return HostExecutableInvoker.newInstance(constructor, args);
    }

    // Unified reflective metadata & member lookup helpers

    /** Makes {@code member} accessible and returns it.
     * @param member the reflective member to open
     * @param <T> accessible object subtype
     * @return the opened member
     */
    public static <T extends AccessibleObject> T open(final T member) {
        return ReflectAccess.open(member);
    }

    /** Returns all fields declared directly on {@code type}.
     * @param type target class
     * @return immutable list of declared fields
     */
    public static List<Field> declaredFields(final Class<?> type) {
        return ReflectAccess.declaredFields(type);
    }

    /** Returns all methods declared directly on {@code type}.
     * @param type target class
     * @return immutable list of declared methods
     */
    public static List<Method> declaredMethods(final Class<?> type) {
        return ReflectAccess.declaredMethods(type);
    }

    /**
     * Returns a fresh, uncached {@link Method} copy for {@code resolved} directly from its
     * declaring class so callers opening accessibility do not mutate cached reflection objects.
     *
     * @param resolved previously resolved method
     * @return fresh matching {@link Method} copy, or {@code null} if not found
     */
    public static Method freshDeclaredMethodCopy(final Method resolved) {
        return ReflectAccess.freshDeclaredMethodCopy(resolved);
    }

    /** Returns all public methods on {@code type}.
     * @param type target class
     * @return immutable list of public methods
     */
    public static List<Method> publicMethods(final Class<?> type) {
        return ReflectAccess.publicMethods(type);
    }

    /** Returns all constructors declared directly on {@code type}.
     * @param type target class
     * @return immutable list of declared constructors
     */
    public static List<Constructor<?>> declaredConstructors(final Class<?> type) {
        return ReflectAccess.declaredConstructors(type);
    }

    /** Returns all public constructors on {@code type}.
     * @param type target class
     * @return immutable list of public constructors
     */
    public static List<Constructor<?>> publicConstructors(final Class<?> type) {
        return ReflectAccess.publicConstructors(type);
    }

    /** Returns the immutable superclass chain starting at {@code type}.
     * @param type starting class
     * @return immutable superclass hierarchy list
     */
    public static List<Class<?>> hierarchy(final Class<?> type) {
        return ReflectAccess.hierarchy(type);
    }

    /** Returns all fields declared on {@code type} and its non-{@link Object} superclasses.
     * @param type target class
     * @return immutable list of declared fields across the hierarchy
     */
    public static List<Field> declaredFieldsUp(final Class<?> type) {
        return ReflectAccess.declaredFieldsUp(type);
    }

    /** Returns all methods declared on {@code type} and its superclasses.
     * @param type target class
     * @return immutable list of declared methods across the hierarchy
     */
    public static List<Method> declaredMethodsUp(final Class<?> type) {
        return ReflectAccess.declaredMethodsUp(type);
    }

    /** Finds and opens a field declared directly on {@code type}.
     * @param type target class
     * @param name field name
     * @return the opened field
     * @throws NoSuchFieldException if the field does not exist
     */
    public static Field declaredField(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.declaredField(type, name);
    }

    /** Finds and opens a field declared directly on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param name field name
     * @return the opened field, or {@code null} if absent
     */
    public static Field optionalDeclaredField(final Class<?> type, final String name) {
        return ReflectAccess.optionalDeclaredField(type, name);
    }

    /** Finds a public field on {@code type}.
     * @param type target class
     * @param name field name
     * @return the public field
     * @throws NoSuchFieldException if the field does not exist
     */
    public static Field publicField(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.publicField(type, name);
    }

    /** Finds a public field on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param name field name
     * @return the public field, or {@code null} if absent
     */
    public static Field optionalPublicField(final Class<?> type, final String name) {
        return ReflectAccess.optionalPublicField(type, name);
    }

    /** Finds and opens a method declared directly on {@code type}.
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

    /** Finds and opens a method declared directly on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method, or {@code null} if absent
     */
    public static Method optionalDeclaredMethodMember(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalDeclaredMethod(type, name, parameterTypes);
    }

    /** Finds a public method on {@code type}.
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

    /** Finds a public method on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the public method, or {@code null} if absent
     */
    public static Method optionalPublicMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalPublicMethod(type, name, parameterTypes);
    }

    /** Finds and opens a constructor declared directly on {@code type}.
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the opened constructor
     * @throws NoSuchMethodException if the constructor does not exist
     */
    public static Constructor<?> declaredConstructorMember(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.declaredConstructor(type, parameterTypes);
    }

    /** Finds and opens a constructor declared directly on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the opened constructor, or {@code null} if absent
     */
    public static Constructor<?> optionalDeclaredConstructorMember(
            final Class<?> type, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalDeclaredConstructor(type, parameterTypes);
    }

    /** Finds a public constructor on {@code type}.
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the public constructor
     * @throws NoSuchMethodException if the constructor does not exist
     */
    public static Constructor<?> publicConstructor(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return ReflectAccess.publicConstructor(type, parameterTypes);
    }

    /** Finds a public constructor on {@code type}, or returns {@code null} if absent.
     * @param type target class
     * @param parameterTypes exact parameter types
     * @return the public constructor, or {@code null} if absent
     */
    public static Constructor<?> optionalPublicConstructor(final Class<?> type, final Class<?>... parameterTypes) {
        return ReflectAccess.optionalPublicConstructor(type, parameterTypes);
    }

    /** Finds and opens a field declared by {@code type} or any of its superclasses.
     * @param type target class
     * @param name field name
     * @return the opened field, or {@code null} if absent
     */
    public static Field findField(final Class<?> type, final String name) {
        return ReflectAccess.findField(type, name);
    }

    /** Reads the value of field {@code name} on {@code target}, tolerating failures.
     * @param target receiver instance
     * @param name field name
     * @return the field value, or {@code null} on failure
     */
    public static Object readField(final Object target, final String name) {
        return HostHandleInvoker.readField(target, name);
    }

    /** Finds and opens a method declared by {@code type}, any superclass, or any implemented interface.
     * @param type target class
     * @param name method name
     * @param parameterTypes exact parameter types
     * @return the opened method, or {@code null} if absent
     */
    public static Method findMethod(final Class<?> type, final String name, final Class<?>... parameterTypes) {
        return ReflectAccess.findMethod(type, name, parameterTypes);
    }

    /** Invokes a zero-argument method named {@code methodName} on {@code target} via a cached
     * {@link MethodHandle}, tolerating failures.
     * @param target the receiver; {@code null} yields {@code null}
     * @param methodName the zero-argument method name; {@code null} yields {@code null}
     * @return the invocation result, or {@code null} on failure
     */
    public static Object tryInvokeZeroArg(final Object target, final String methodName) {
        return HostHandleInvoker.tryInvokeZeroArg(target, methodName);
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

    /** Resolved host member: a receiver-first {@link MethodHandle} plus its cached array spreader.
     */
    public static final class BoundMember {

        private final MethodHandle handle;
        private final MethodHandle spreader;

        private BoundMember(final MethodHandle handle) {
            this.handle = handle;
            this.spreader = MethodHandles.spreadInvoker(handle.type(), 1);
        }

        /** Wraps a resolved handle, adding a synthetic receiver slot when the member has no receiver.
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

        /** @return the underlying receiver-first {@link MethodHandle} */
        public MethodHandle handle() {
            return handle;
        }

        /** Invokes the member on {@code receiver} with the supplied arguments.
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

    /** Reads a static field (declared on {@code owner} or inherited public) using a cached getter handle.
     * @param owner the class declaring or inheriting the static field
     * @param name the field name
     * @return the field value
     * @throws ReflectiveOperationException if the field is missing or cannot be read
     */
    public static Object readStaticField(final Class<?> owner, final String name) throws ReflectiveOperationException {
        return HostHandleInvoker.readStaticField(owner, name);
    }

    /** Attempts to read a static field using a cached getter handle, returning
     * {@link Optional#empty()} when missing, inaccessible, or {@code null}.
     * @param owner the class declaring or inheriting the static field
     * @param name the field name
     * @return the non-null field value, or {@link Optional#empty()}
     */
    public static Optional<Object> optionalReadStaticField(final Class<?> owner, final String name) {
        return HostHandleInvoker.optionalReadStaticField(owner, name);
    }

    /** Returns the cached zero-argument public member named {@code name}.
     * @param owner target class
     * @param name member name
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> zeroArgMember(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).zeroArgMember(name);
    }

    /** Returns the cached member matching an exact parameter signature.
     * @param owner target class
     * @param name member name
     * @param parameterTypes exact parameter types ({@code null} means no parameters)
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> exactMember(
            final Class<?> owner, final String name, final Class<?>[] parameterTypes) {
        return HostHandleTypeCache.forType(owner).exactMember(name, parameterTypes);
    }

    /** Returns the cached single-argument member using {@link Match#LENIENT}.
     * @param owner target class
     * @param name member name
     * @param argument live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> singleArgMember(
            final Class<?> owner, final String name, final Object argument) {
        return HostHandleTypeCache.forType(owner).singleArgMember(name, argument == null ? null : argument.getClass());
    }

    /** Returns the cached dual-argument member using {@link Match#LENIENT}.
     * @param owner target class
     * @param name member name
     * @param first first live argument (may be {@code null})
     * @param second second live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> twoArgMember(
            final Class<?> owner, final String name, final Object first, final Object second) {
        return HostHandleTypeCache.forType(owner)
                .twoArgMember(name, first == null ? null : first.getClass(), second == null ? null : second.getClass());
    }

    /** Returns the cached member matched against the supplied live arguments.
     * @param owner target class
     * @param name member name
     * @param match search order
     * @param args live arguments
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> matchingMember(
            final Class<?> owner, final String name, final Match match, final Object[] args) {
        return HostHandleTypeCache.matchingMember(owner, name, match, args);
    }

    /** Returns the cached single-argument setter accepted for a declared argument type.
     * @param owner target class
     * @param name setter name
     * @param argumentType declared argument type
     * @param nullArgument whether the live argument is {@code null}
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> nullableSetter(
            final Class<?> owner, final String name, final Class<?> argumentType, final boolean nullArgument) {
        return HostHandleTypeCache.forType(owner).nullableSetter(name, argumentType, nullArgument);
    }

    /** Returns every declared member of the given arity in {@code getDeclaredMethods()} order.
     * @param owner target class
     * @param name member name
     * @param parameterCount required parameter count
     * @return the cached candidate members, empty when the class declares none
     */
    public static List<BoundMember> declaredCandidates(
            final Class<?> owner, final String name, final int parameterCount) {
        return HostHandleTypeCache.forType(owner).declaredCandidates(name, parameterCount);
    }

    /** Returns the cached instance field reader walking {@code owner} and its superclasses.
     * @param owner target class
     * @param name field name
     * @return the cached field reader, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> fieldReader(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).fieldReader(name);
    }

    /** Returns the cached zero-argument declared constructor, including non-public constructors.
     * @param owner class to instantiate
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> zeroArgConstructor(final Class<?> owner) {
        return HostHandleTypeCache.forType(owner).zeroArgConstructor();
    }

    /** Returns the cached single-argument declared constructor accepted for the supplied argument.
     * @param owner class to instantiate
     * @param argument live constructor argument (may be {@code null})
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<BoundMember> singleArgConstructor(final Class<?> owner, final Object argument) {
        return HostHandleTypeCache.forType(owner).singleArgConstructor(argument);
    }

    /** Returns the first enum parameter type of any public method named {@code name}.
     * @param owner target class
     * @param name method name
     * @return the enum parameter type, or {@link Optional#empty()} when no such method carries one
     */
    public static Optional<Class<?>> enumParameterType(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).enumParameterType(name);
    }

    /** @return number of cold metadata scans performed on cache misses */
    public static long coldResolutionCount() {
        return HostHandleTypeCache.coldResolutionCount();
    }

    /** Resolves and caches a public method handle on {@code owner}.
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

    /** Resolves and caches an optional public method handle on {@code owner}.
     * @param owner the target class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        return HostHandleTypeCache.forType(owner).method(name, parameterTypes);
    }

    /** Resolves and caches a declared method handle on the exact {@code owner} class.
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

    /** Resolves and caches an optional declared method handle on the exact {@code owner} class.
     * @param owner the declaring class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        return HostHandleTypeCache.forType(owner).declaredMethod(name, parameterTypes);
    }

    /** Resolves and caches a declared method handle walking {@code owner} and its superclasses.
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

    /** Resolves and caches an optional declared method handle walking {@code owner} and its superclasses.
     * @param owner the starting class
     * @param name the method name
     * @param parameterTypes the exact parameter types
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredMethodUp(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        return HostHandleTypeCache.forType(owner).declaredMethodUp(name, parameterTypes);
    }

    /** Resolves and caches a public constructor handle on {@code owner}.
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

    /** Resolves and caches an optional public constructor handle on {@code owner}.
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalConstructor(final Class<?> owner, final Class<?>... parameterTypes) {
        return HostHandleTypeCache.forType(owner).constructor(parameterTypes);
    }

    /** Resolves and caches a constructor handle declared on {@code owner}, including non-public constructors.
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle
     * @throws NoSuchMethodException if no matching declared constructor exists or it cannot be unreflected
     */
    public static MethodHandle declaredConstructor(final Class<?> owner, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalDeclaredConstructor(owner, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + ".<init>"));
    }

    /** Resolves and caches an optional constructor handle declared on {@code owner}.
     * @param owner the class to instantiate
     * @param parameterTypes the exact constructor parameter types
     * @return the cached constructor handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredConstructor(
            final Class<?> owner, final Class<?>... parameterTypes) {
        return HostHandleTypeCache.forType(owner).declaredConstructor(parameterTypes);
    }

    /** Resolves and caches a getter handle for a public static field on {@code owner}.
     * @param owner the declaring or inheriting class
     * @param name the field name
     * @return the cached static field getter handle
     * @throws NoSuchFieldException if no matching public field exists
     */
    public static MethodHandle staticFieldGetter(final Class<?> owner, final String name) throws NoSuchFieldException {
        return optionalStaticFieldGetter(owner, name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    /** Resolves and caches an optional getter handle for a public static field on {@code owner}.
     * @param owner the declaring or inheriting class
     * @param name the field name
     * @return the cached static field getter handle, or {@link Optional#empty()} when absent
     */
    public static Optional<MethodHandle> optionalStaticFieldGetter(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).staticFieldGetter(name);
    }

    /** Resolves and caches a getter handle for a declared field on the exact {@code owner} class.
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

    /** Resolves and caches an optional getter handle for a declared field on the exact {@code owner} class.
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field getter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldGetter(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).declaredFieldGetter(name);
    }

    /** Resolves and caches a setter handle for a declared field on the exact {@code owner} class.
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

    /** Resolves and caches an optional setter handle for a declared field on the exact {@code owner} class.
     * @param owner the declaring class
     * @param name the field name
     * @return the cached field setter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldSetter(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).declaredFieldSetter(name);
    }

    /** Resolves and caches a getter handle for a declared field walking {@code owner} and its superclasses.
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

    /** Resolves and caches an optional getter handle for a declared field walking {@code owner} and its superclasses.
     * @param owner the starting class
     * @param name the field name
     * @return the cached field getter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldGetterUp(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).declaredFieldGetterUp(name);
    }

    /** Resolves and caches a setter handle for a declared field walking {@code owner} and its superclasses.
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

    /** Resolves and caches an optional setter handle for a declared field walking {@code owner} and its superclasses.
     * @param owner the starting class
     * @param name the field name
     * @return the cached field setter handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> optionalDeclaredFieldSetterUp(final Class<?> owner, final String name) {
        return HostHandleTypeCache.forType(owner).declaredFieldSetterUp(name);
    }

    /** Resolves and caches a zero-argument declared method on {@code owner} whose return type binary
     * name equals {@code returnTypeName}.
     * @param owner the declaring class
     * @param returnTypeName the expected binary return type name
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> declaredZeroArgByReturnTypeName(
            final Class<?> owner, final String returnTypeName) {
        return HostHandleTypeCache.forType(owner).declaredZeroArgByReturnTypeName(returnTypeName);
    }

    /** Resolves and caches the first public method on {@code owner} matching {@code name} and {@code arity}.
     * @param owner the target class
     * @param name the method name
     * @param arity the parameter count
     * @return the cached method handle, or {@link Optional#empty()} when absent or inaccessible
     */
    public static Optional<MethodHandle> publicMethodByNameAndArity(
            final Class<?> owner, final String name, final int arity) {
        return HostHandleTypeCache.forType(owner).publicMethodByNameAndArity(name, arity);
    }

    /** Invokes a zero-argument handle.
     * @param handle the method handle to invoke
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke0(final MethodHandle handle) throws ReflectiveOperationException {
        return HostHandleInvoker.invoke0(handle);
    }

    /** Invokes a one-argument handle.
     * @param handle the method handle to invoke
     * @param arg0 the first argument (receiver for instance members)
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke1(final MethodHandle handle, final Object arg0) throws ReflectiveOperationException {
        return HostHandleInvoker.invoke1(handle, arg0);
    }

    /** Invokes a two-argument handle.
     * @param handle the method handle to invoke
     * @param arg0 the first argument
     * @param arg1 the second argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        return HostHandleInvoker.invoke2(handle, arg0, arg1);
    }

    /** Invokes a three-argument handle.
     * @param handle the method handle to invoke
     * @param arg0 the first argument
     * @param arg1 the second argument
     * @param arg2 the third argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke3(final MethodHandle handle, final Object arg0, final Object arg1, final Object arg2)
            throws ReflectiveOperationException {
        return HostHandleInvoker.invoke3(handle, arg0, arg1, arg2);
    }

    /** Invokes an {@code (Object, float)} handle without boxing the primitive {@code float}.
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param value the primitive float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjFloat(final MethodHandle handle, final Object receiver, final float value)
            throws ReflectiveOperationException {
        return HostHandleInvoker.invokeObjFloat(handle, receiver, value);
    }

    /** Invokes an {@code (Object, boolean)} handle without boxing the primitive {@code boolean}.
     * @param handle the method handle to invoke
     * @param receiver the receiver object
     * @param value the primitive boolean argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeObjBool(final MethodHandle handle, final Object receiver, final boolean value)
            throws ReflectiveOperationException {
        return HostHandleInvoker.invokeObjBool(handle, receiver, value);
    }

    /** Invokes an {@code (Object, Object, float)} handle without boxing the primitive {@code float}.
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
        return HostHandleInvoker.invokeObjObjFloat(handle, receiver, arg1, arg2);
    }

    /** Invokes an {@code (Object, Object, boolean)} handle without boxing the primitive {@code boolean}.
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
        return HostHandleInvoker.invokeObjObjBool(handle, receiver, arg1, arg2);
    }

    /** Invokes a {@code (float, float)} handle without boxing either argument.
     * @param handle the method handle to invoke
     * @param arg0 the first float argument
     * @param arg1 the second float argument
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invokeFloat2(final MethodHandle handle, final float arg0, final float arg1)
            throws ReflectiveOperationException {
        return HostHandleInvoker.invokeFloat2(handle, arg0, arg1);
    }

    /** Invokes a {@code (float, float, float, float)} handle without boxing any argument.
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
        return HostHandleInvoker.invokeFloat4(handle, arg0, arg1, arg2, arg3);
    }

    /** Invokes a handle with an arbitrary argument array.
     * @param handle the method handle to invoke
     * @param args the invocation arguments
     * @return the invocation result
     * @throws ReflectiveOperationException wrapping any non-fatal target throwable
     */
    public static Object invoke(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        return HostHandleInvoker.invoke(handle, args);
    }
}
