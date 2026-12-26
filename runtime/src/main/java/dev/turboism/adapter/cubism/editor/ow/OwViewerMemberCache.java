package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.ReflectHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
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
 * {@link ClassValue}-backed host member dispatch cache shared by every {@code OWViewer} bridge.
 *
 * <p>Each reflective entry point of {@link OwViewerSessionKernel}, {@link NativeOwWindowController},
 * {@link NativeExpressionPoseBridge}, and the four Original Workflow asset bridges resolves a host
 * member exactly once per (target class, member, argument shape) triple and then reuses the cached
 * {@link MethodHandle}. Misses are cached as {@link Optional#empty()}, so absent optional members
 * never repeat {@code getMethods()}, {@code getDeclaredMethods()}, {@code getDeclaredConstructors()},
 * or field scans. Entries live on the host {@link Class} through {@link ClassValue} and are collected
 * with the host class loader: no timers, no polling threads, and no manual eviction.</p>
 *
 * <p>Search rules stay one-for-one with the reflective helpers they replace instead of inventing a
 * new dispatch order: {@link Match#PUBLIC} keeps the {@code getMethods()} scope, {@link Match#DECLARED}
 * keeps the declared superclass walk, and {@link Match#LENIENT} keeps the legacy kernel rule where a
 * {@code null} argument matches any overload of the requested arity. Cache keys carry the argument
 * types (with {@code null} marking a {@code null} argument) so overloads addressed through
 * {@code null} arguments never collide with a different overload of the same name.</p>
 */
final class OwViewerMemberCache {

    private static final Class<?>[] NO_TYPES = new Class<?>[0];

    private static final Object[] NO_ARGS = new Object[0];

    private static final AtomicLong COLD_RESOLUTIONS = new AtomicLong();

    private static final ClassValue<TypeCache> TYPES = new ClassValue<>() {
        @Override
        protected TypeCache computeValue(final Class<?> type) {
            return new TypeCache(type);
        }
    };

    private OwViewerMemberCache() {}

    /** Search order used when a bridge addresses a host member by name instead of an exact signature. */
    enum Match {

        /** Public members in {@code getMethods()} order; a {@code null} argument matches reference parameters only. */
        PUBLIC,

        /** Declared members walking superclasses; a {@code null} argument matches reference parameters only. */
        DECLARED,

        /** Declared members walking superclasses; a {@code null} argument matches any parameter. */
        LENIENT
    }

    /**
     * Returns the cached zero-argument public member named {@code name}.
     *
     * @param owner target class
     * @param name member name
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> zeroArgMember(final Class<?> owner, final String name) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner")).zeroArgMember(name);
    }

    /**
     * Returns the cached member matching an exact parameter signature, preferring public members and
     * falling back to the declared superclass walk.
     *
     * @param owner target class
     * @param name member name
     * @param parameterTypes exact parameter types ({@code null} means no parameters)
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> exactMember(final Class<?> owner, final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner"))
                .exactMember(name, parameterTypes == null ? NO_TYPES : parameterTypes);
    }

    /**
     * Returns the cached single-argument member using the legacy kernel {@link Match#LENIENT} rule.
     *
     * @param owner target class
     * @param name member name
     * @param argument live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> singleArgMember(final Class<?> owner, final String name, final Object argument) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner"))
                .singleArgMember(name, argument == null ? null : argument.getClass());
    }

    /**
     * Returns the cached dual-argument member using the legacy kernel {@link Match#LENIENT} rule.
     *
     * @param owner target class
     * @param name member name
     * @param first first live argument (may be {@code null})
     * @param second second live argument (may be {@code null})
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> twoArgMember(
            final Class<?> owner, final String name, final Object first, final Object second) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner"))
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
    static Optional<HostMember> matchingMember(
            final Class<?> owner, final String name, final Match match, final Object[] args) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(match, "match");
        final Object[] arguments = args == null ? NO_ARGS : args;
        final Class<?>[] argumentTypes = new Class<?>[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            argumentTypes[index] = arguments[index] == null ? null : arguments[index].getClass();
        }
        return TYPES.get(Objects.requireNonNull(owner, "owner")).matchingMember(name, match, argumentTypes);
    }

    /**
     * Returns the cached single-argument setter accepted for a declared argument type, preserving the
     * historical nullable-setter rule where a {@code null} value typed {@code Object} matches any
     * reference parameter.
     *
     * @param owner target class
     * @param name setter name
     * @param argumentType declared argument type
     * @param nullArgument whether the live argument is {@code null}
     * @return the cached member, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> nullableSetter(
            final Class<?> owner, final String name, final Class<?> argumentType, final boolean nullArgument) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(argumentType, "argumentType");
        return TYPES.get(Objects.requireNonNull(owner, "owner")).nullableSetter(name, argumentType, nullArgument);
    }

    /**
     * Returns every declared member of the given arity in {@code getDeclaredMethods()} order.
     *
     * @param owner target class
     * @param name member name
     * @param parameterCount required parameter count
     * @return the cached candidate members, empty when the class declares none
     */
    static List<HostMember> declaredCandidates(final Class<?> owner, final String name, final int parameterCount) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner")).declaredCandidates(name, parameterCount);
    }

    /**
     * Returns the cached instance field reader walking {@code owner} and its superclasses.
     *
     * @param owner target class
     * @param name field name
     * @return the cached field reader, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> fieldReader(final Class<?> owner, final String name) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner")).fieldReader(name);
    }

    /**
     * Returns the cached zero-argument declared constructor, including non-public constructors.
     *
     * @param owner class to instantiate
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> zeroArgConstructor(final Class<?> owner) {
        return TYPES.get(Objects.requireNonNull(owner, "owner")).zeroArgConstructor();
    }

    /**
     * Returns the cached single-argument declared constructor accepted for the supplied argument.
     *
     * @param owner class to instantiate
     * @param argument live constructor argument (may be {@code null})
     * @return the cached constructor, or {@link Optional#empty()} when absent or inaccessible
     */
    static Optional<HostMember> singleArgConstructor(final Class<?> owner, final Object argument) {
        return TYPES.get(Objects.requireNonNull(owner, "owner")).singleArgConstructor(argument);
    }

    /**
     * Returns the first enum parameter type of any public method named {@code name}.
     *
     * @param owner target class
     * @param name method name
     * @return the enum parameter type, or {@link Optional#empty()} when no such method carries one
     */
    static Optional<Class<?>> enumParameterType(final Class<?> owner, final String name) {
        Objects.requireNonNull(name, "name");
        return TYPES.get(Objects.requireNonNull(owner, "owner")).enumParameterType(name);
    }

    /**
     * Returns how many cold member resolutions ran in this JVM, for steady-state regression tests.
     *
     * @return number of metadata scans performed on cache misses
     */
    static long coldResolutionCount() {
        return COLD_RESOLUTIONS.get();
    }

    /**
     * Resolved host member: a receiver-first {@link MethodHandle} plus its cached array spreader.
     *
     * <p>Instance members already carry their receiver. Static members and constructors get one
     * synthetic leading slot, so every call site invokes a member the same way and can pass
     * {@code null} when the member has no receiver.</p>
     */
    static final class HostMember {

        private final MethodHandle handle;
        private final MethodHandle spreader;

        private HostMember(final MethodHandle handle) {
            this.handle = handle;
            this.spreader = MethodHandles.spreadInvoker(handle.type(), 1);
        }

        /**
         * Wraps a resolved handle, adding a synthetic receiver slot when the member has no receiver.
         *
         * @param handle resolved member handle
         * @param parameterCount declared parameter count of the member
         * @return the receiver-first member
         */
        static HostMember of(final MethodHandle handle, final int parameterCount) {
            return handle.type().parameterCount() == parameterCount
                    ? new HostMember(MethodHandles.dropArguments(handle, 0, Object.class))
                    : new HostMember(handle);
        }

        /**
         * Invokes the member on {@code receiver} with the supplied arguments.
         *
         * @param receiver live receiver, or {@code null} for static members and constructors
         * @param args member arguments
         * @return the invocation result
         * @throws InvocationTargetException wrapping any non-fatal throwable raised by the member
         */
        Object invoke(final Object receiver, final Object... args) throws InvocationTargetException {
            try {
                return spreader.invoke(handle, receiver, args == null ? NO_ARGS : args);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }
    }

    private static final class TypeCache {

        private final Class<?> owner;
        private final ConcurrentHashMap<String, Optional<HostMember>> zeroArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<HostMember>> exactMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<SingleArgKey, Optional<HostMember>> singleArgMembers =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<PairArgKey, Optional<HostMember>> twoArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<HostMember>> matchedMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<SetterKey, Optional<HostMember>> nullableSetters = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<ArityKey, List<HostMember>> candidateLists = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<HostMember>> fieldReaders = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<MemberKey, Optional<HostMember>> constructors = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<Class<?>>> enumParameters = new ConcurrentHashMap<>();

        private TypeCache(final Class<?> owner) {
            this.owner = owner;
        }

        private Optional<HostMember> zeroArgMember(final String name) {
            return zeroArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return ReflectHandles.optionalMethod(owner, member).map(handle -> HostMember.of(handle, 0));
            });
        }

        private Optional<HostMember> exactMember(final String name, final Class<?>[] parameterTypes) {
            return exactMembers.computeIfAbsent(new MemberKey(name, Match.LENIENT, parameterTypes), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return ReflectHandles.optionalMethod(owner, key.name, key.types)
                        .or(() -> ReflectHandles.optionalDeclaredMethodUp(owner, key.name, key.types))
                        .map(handle -> HostMember.of(handle, key.types.length));
            });
        }

        private Optional<HostMember> singleArgMember(final String name, final Class<?> argumentType) {
            return singleArgMembers.computeIfAbsent(new SingleArgKey(name, argumentType), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return declaredMatch(key.name, Match.LENIENT, new Class<?>[] {key.argumentType});
            });
        }

        private Optional<HostMember> twoArgMember(
                final String name, final Class<?> firstType, final Class<?> secondType) {
            return twoArgMembers.computeIfAbsent(new PairArgKey(name, firstType, secondType), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return declaredMatch(key.name, Match.LENIENT, new Class<?>[] {key.firstType, key.secondType});
            });
        }

        private Optional<HostMember> matchingMember(
                final String name, final Match match, final Class<?>[] argumentTypes) {
            return matchedMembers.computeIfAbsent(new MemberKey(name, match, argumentTypes), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return key.match == Match.PUBLIC
                        ? publicMatch(key.name, key.match, key.types)
                        : declaredMatch(key.name, key.match, key.types);
            });
        }

        private Optional<HostMember> nullableSetter(
                final String name, final Class<?> argumentType, final boolean nullArgument) {
            return nullableSetters.computeIfAbsent(new SetterKey(name, argumentType, nullArgument), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                for (final Method candidate : owner.getMethods()) {
                    if (!candidate.getName().equals(key.name) || candidate.getParameterCount() != 1) {
                        continue;
                    }
                    final Class<?> parameter = candidate.getParameterTypes()[0];
                    if ((key.nullArgument && key.argumentType == Object.class && !parameter.isPrimitive())
                            || parameter.isAssignableFrom(key.argumentType)) {
                        return resolve(owner, candidate);
                    }
                }
                return Optional.empty();
            });
        }

        private List<HostMember> declaredCandidates(final String name, final int parameterCount) {
            return candidateLists.computeIfAbsent(new ArityKey(name, parameterCount), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                final List<HostMember> members = new ArrayList<>();
                for (final Method candidate : owner.getDeclaredMethods()) {
                    if (candidate.getName().equals(key.name())
                            && candidate.getParameterCount() == key.parameterCount()) {
                        resolve(owner, candidate).ifPresent(members::add);
                    }
                }
                return List.copyOf(members);
            });
        }

        private Optional<HostMember> fieldReader(final String name) {
            return fieldReaders.computeIfAbsent(name, fieldName -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return ReflectHandles.optionalDeclaredFieldGetterUp(owner, fieldName)
                        .map(handle -> HostMember.of(handle, 0));
            });
        }

        private Optional<HostMember> zeroArgConstructor() {
            return constructors.computeIfAbsent(new MemberKey("", Match.LENIENT, NO_TYPES), key -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return ReflectHandles.optionalDeclaredConstructor(owner).map(handle -> HostMember.of(handle, 0));
            });
        }

        private Optional<HostMember> singleArgConstructor(final Object argument) {
            final MemberKey key =
                    new MemberKey("", Match.LENIENT, new Class<?>[] {argument == null ? null : argument.getClass()});
            return constructors.computeIfAbsent(key, resolved -> {
                COLD_RESOLUTIONS.incrementAndGet();
                final Class<?> argumentType = resolved.types[0];
                for (final Constructor<?> candidate : owner.getDeclaredConstructors()) {
                    if (candidate.getParameterCount() != 1) {
                        continue;
                    }
                    if (argumentType != null && !isAssignable(candidate.getParameterTypes()[0], argumentType)) {
                        continue;
                    }
                    return ReflectHandles.optionalDeclaredConstructor(owner, candidate.getParameterTypes())
                            .map(handle -> HostMember.of(handle, 1));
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

        private Optional<HostMember> publicMatch(final String name, final Match match, final Class<?>[] argumentTypes) {
            for (final Method candidate : owner.getMethods()) {
                if (matches(candidate, name, match, argumentTypes)) {
                    return resolve(owner, candidate);
                }
            }
            return Optional.empty();
        }

        private Optional<HostMember> declaredMatch(
                final String name, final Match match, final Class<?>[] argumentTypes) {
            for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                for (final Method candidate : current.getDeclaredMethods()) {
                    if (matches(candidate, name, match, argumentTypes)) {
                        return resolve(owner, candidate);
                    }
                }
            }
            return Optional.empty();
        }
    }

    private static Optional<HostMember> resolve(final Class<?> owner, final Method candidate) {
        final Class<?>[] parameterTypes = candidate.getParameterTypes();
        final Optional<MethodHandle> handle = Modifier.isPublic(candidate.getModifiers())
                ? ReflectHandles.optionalMethod(owner, candidate.getName(), parameterTypes)
                : ReflectHandles.optionalDeclaredMethodUp(owner, candidate.getName(), parameterTypes);
        return handle.map(found -> HostMember.of(found, parameterTypes.length));
    }

    private static boolean matches(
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
        return parameterType == double.class && argumentType == Double.class;
    }

    private static final class MemberKey {

        private final String name;
        private final Match match;
        private final Class<?>[] types;
        private final int hash;

        private MemberKey(final String name, final Match match, final Class<?>[] types) {
            this.name = name;
            this.match = match;
            this.types = types.length == 0 ? NO_TYPES : types.clone();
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

    private record ArityKey(String name, int parameterCount) {}

    private record SingleArgKey(String name, Class<?> argumentType) {}

    private record PairArgKey(String name, Class<?> firstType, Class<?> secondType) {}

    private record SetterKey(String name, Class<?> argumentType, boolean nullArgument) {}
}
