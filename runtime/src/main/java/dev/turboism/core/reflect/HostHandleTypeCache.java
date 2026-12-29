package dev.turboism.core.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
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
 * Package-private {@link ClassValue}-backed negative-cached member handle resolver for
 * {@link HostHandleBinder}.
 */
final class HostHandleTypeCache {

    static final Class<?>[] EMPTY_TYPES = new Class<?>[0];
    private static final AtomicLong COLD_RESOLUTIONS = new AtomicLong();

    private static final ClassValue<HostHandleTypeCache> TYPES = new ClassValue<>() {
        @Override
        protected HostHandleTypeCache computeValue(final Class<?> type) {
            return new HostHandleTypeCache(type);
        }
    };

    private final Class<?> owner;
    private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> declaredMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> declaredMethodsUp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ParamKey, Optional<MethodHandle>> constructors = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ParamKey, Optional<MethodHandle>> declaredConstructors = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> staticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldGetters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldSetters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldGettersUp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredFieldSettersUp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<MethodHandle>> zeroArgByReturn = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ArityKey, Optional<MethodHandle>> byNameAndArity = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<HostHandleBinder.BoundMember>> zeroArgMembers =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MemberKey, Optional<HostHandleBinder.BoundMember>> exactMembers =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<SingleArgKey, Optional<HostHandleBinder.BoundMember>> singleArgMembers =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<PairArgKey, Optional<HostHandleBinder.BoundMember>> twoArgMembers =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MemberKey, Optional<HostHandleBinder.BoundMember>> matchedMembers =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<SetterKey, Optional<HostHandleBinder.BoundMember>> nullableSetters =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ArityKey, List<HostHandleBinder.BoundMember>> candidateLists =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<HostHandleBinder.BoundMember>> fieldReaders =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MemberKey, Optional<HostHandleBinder.BoundMember>> boundConstructors =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<Class<?>>> enumParameters = new ConcurrentHashMap<>();

    private HostHandleTypeCache(final Class<?> owner) {
        this.owner = owner;
    }

    static HostHandleTypeCache forType(final Class<?> owner) {
        return TYPES.get(Objects.requireNonNull(owner, "owner"));
    }

    static long coldResolutionCount() {
        return COLD_RESOLUTIONS.get();
    }

    static Optional<HostHandleBinder.BoundMember> matchingMember(
            final Class<?> owner, final String name, final HostHandleBinder.Match match, final Object[] args) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(match, "match");
        final Object[] arguments = args == null ? new Object[0] : args;
        final Class<?>[] argumentTypes = new Class<?>[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            argumentTypes[index] = arguments[index] == null ? null : arguments[index].getClass();
        }
        return forType(owner).matchingMember(name, match, argumentTypes);
    }

    Optional<HostHandleBinder.BoundMember> zeroArgMember(final String name) {
        Objects.requireNonNull(name, "name");
        return zeroArgMembers.computeIfAbsent(name, member -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return method(member, EMPTY_TYPES).map(handle -> HostHandleBinder.BoundMember.of(handle, 0));
        });
    }

    Optional<HostHandleBinder.BoundMember> exactMember(final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(name, "name");
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        return exactMembers.computeIfAbsent(new MemberKey(name, HostHandleBinder.Match.LENIENT, types), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return method(key.name, key.types)
                    .or(() -> declaredMethodUp(key.name, key.types))
                    .map(handle -> HostHandleBinder.BoundMember.of(handle, key.types.length));
        });
    }

    Optional<HostHandleBinder.BoundMember> singleArgMember(final String name, final Class<?> argumentType) {
        Objects.requireNonNull(name, "name");
        return singleArgMembers.computeIfAbsent(new SingleArgKey(name, argumentType), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return declaredMatch(key.name, HostHandleBinder.Match.LENIENT, new Class<?>[] {key.argumentType});
        });
    }

    Optional<HostHandleBinder.BoundMember> twoArgMember(
            final String name, final Class<?> firstType, final Class<?> secondType) {
        Objects.requireNonNull(name, "name");
        return twoArgMembers.computeIfAbsent(new PairArgKey(name, firstType, secondType), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return declaredMatch(
                    key.name, HostHandleBinder.Match.LENIENT, new Class<?>[] {key.firstType, key.secondType});
        });
    }

    Optional<HostHandleBinder.BoundMember> matchingMember(
            final String name, final HostHandleBinder.Match match, final Class<?>[] argumentTypes) {
        return matchedMembers.computeIfAbsent(new MemberKey(name, match, argumentTypes), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return key.match == HostHandleBinder.Match.PUBLIC
                    ? publicMatch(key.name, key.match, key.types)
                    : declaredMatch(key.name, key.match, key.types);
        });
    }

    Optional<HostHandleBinder.BoundMember> nullableSetter(
            final String name, final Class<?> argumentType, final boolean nullArgument) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(argumentType, "argumentType");
        return nullableSetters.computeIfAbsent(new SetterKey(name, argumentType, nullArgument), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            for (final Method candidate : owner.getMethods()) {
                if (!candidate.getName().equals(key.name) || candidate.getParameterCount() != 1) {
                    continue;
                }
                final Class<?> parameter = candidate.getParameterTypes()[0];
                if ((key.nullArgument && key.argumentType == Object.class && !parameter.isPrimitive())
                        || parameter.isAssignableFrom(key.argumentType)) {
                    return resolveBound(candidate);
                }
            }
            return Optional.empty();
        });
    }

    List<HostHandleBinder.BoundMember> declaredCandidates(final String name, final int parameterCount) {
        Objects.requireNonNull(name, "name");
        return candidateLists.computeIfAbsent(new ArityKey(name, parameterCount), key -> {
            COLD_RESOLUTIONS.incrementAndGet();
            final List<HostHandleBinder.BoundMember> members = new ArrayList<>();
            for (final Method candidate : owner.getDeclaredMethods()) {
                if (candidate.getName().equals(key.name()) && candidate.getParameterCount() == key.arity()) {
                    resolveBound(candidate).ifPresent(members::add);
                }
            }
            return List.copyOf(members);
        });
    }

    Optional<HostHandleBinder.BoundMember> fieldReader(final String name) {
        Objects.requireNonNull(name, "name");
        return fieldReaders.computeIfAbsent(name, fieldName -> {
            COLD_RESOLUTIONS.incrementAndGet();
            return declaredFieldGetterUp(fieldName).map(handle -> HostHandleBinder.BoundMember.of(handle, 0));
        });
    }

    Optional<HostHandleBinder.BoundMember> zeroArgConstructor() {
        return boundConstructors.computeIfAbsent(
                new MemberKey("", HostHandleBinder.Match.LENIENT, EMPTY_TYPES), key -> {
                    COLD_RESOLUTIONS.incrementAndGet();
                    return declaredConstructor(EMPTY_TYPES).map(handle -> HostHandleBinder.BoundMember.of(handle, 0));
                });
    }

    Optional<HostHandleBinder.BoundMember> singleArgConstructor(final Object argument) {
        final MemberKey key = new MemberKey(
                "", HostHandleBinder.Match.LENIENT, new Class<?>[] {argument == null ? null : argument.getClass()});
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
                return declaredConstructor(candidate.getParameterTypes())
                        .map(handle -> HostHandleBinder.BoundMember.of(handle, 1));
            }
            return Optional.empty();
        });
    }

    Optional<Class<?>> enumParameterType(final String name) {
        Objects.requireNonNull(name, "name");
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

    private Optional<HostHandleBinder.BoundMember> publicMatch(
            final String name, final HostHandleBinder.Match match, final Class<?>[] argumentTypes) {
        for (final Method candidate : owner.getMethods()) {
            if (matchesCandidate(candidate, name, match, argumentTypes)) {
                return resolveBound(candidate);
            }
        }
        return Optional.empty();
    }

    private Optional<HostHandleBinder.BoundMember> declaredMatch(
            final String name, final HostHandleBinder.Match match, final Class<?>[] argumentTypes) {
        for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
            for (final Method candidate : current.getDeclaredMethods()) {
                if (matchesCandidate(candidate, name, match, argumentTypes)) {
                    return resolveBound(candidate);
                }
            }
        }
        return Optional.empty();
    }

    private Optional<HostHandleBinder.BoundMember> resolveBound(final Method candidate) {
        final Class<?>[] parameterTypes = candidate.getParameterTypes();
        final Optional<MethodHandle> handle = Modifier.isPublic(candidate.getModifiers())
                ? method(candidate.getName(), parameterTypes)
                : declaredMethodUp(candidate.getName(), parameterTypes);
        return handle.map(found -> HostHandleBinder.BoundMember.of(found, parameterTypes.length));
    }

    static boolean matchesCandidate(
            final Method candidate,
            final String name,
            final HostHandleBinder.Match match,
            final Class<?>[] argumentTypes) {
        if (!candidate.getName().equals(name) || candidate.getParameterCount() != argumentTypes.length) {
            return false;
        }
        final Class<?>[] parameterTypes = candidate.getParameterTypes();
        for (int index = 0; index < parameterTypes.length; index++) {
            final Class<?> argumentType = argumentTypes[index];
            if (argumentType == null) {
                if (match != HostHandleBinder.Match.LENIENT && parameterTypes[index].isPrimitive()) {
                    return false;
                }
            } else if (!isAssignable(parameterTypes[index], argumentType)) {
                return false;
            }
        }
        return true;
    }

    static boolean isAssignable(final Class<?> parameterType, final Class<?> argumentType) {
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

    Optional<MethodHandle> method(final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(name, "name");
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        final MethodKey key = new MethodKey(name, types.length == 0 ? EMPTY_TYPES : types.clone());
        return methods.computeIfAbsent(key, k -> {
            try {
                return Optional.of(unreflectPublicMethod(owner, k.name, k.parameterTypes));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredMethod(final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(name, "name");
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        final MethodKey key = new MethodKey(name, types.length == 0 ? EMPTY_TYPES : types.clone());
        return declaredMethods.computeIfAbsent(key, k -> {
            try {
                return Optional.of(unreflectMethod(owner.getDeclaredMethod(k.name, k.parameterTypes)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredMethodUp(final String name, final Class<?>[] parameterTypes) {
        Objects.requireNonNull(name, "name");
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        final MethodKey key = new MethodKey(name, types.length == 0 ? EMPTY_TYPES : types.clone());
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

    Optional<MethodHandle> constructor(final Class<?>[] parameterTypes) {
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        final ParamKey key = new ParamKey(types.length == 0 ? EMPTY_TYPES : types.clone());
        return constructors.computeIfAbsent(key, k -> {
            try {
                return Optional.of(unreflectConstructor(owner.getConstructor(k.parameterTypes)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredConstructor(final Class<?>[] parameterTypes) {
        final Class<?>[] types = parameterTypes == null ? EMPTY_TYPES : parameterTypes;
        final ParamKey key = new ParamKey(types.length == 0 ? EMPTY_TYPES : types.clone());
        return declaredConstructors.computeIfAbsent(key, k -> {
            try {
                return Optional.of(unreflectConstructor(owner.getDeclaredConstructor(k.parameterTypes)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> staticFieldGetter(final String name) {
        Objects.requireNonNull(name, "name");
        return staticFields.computeIfAbsent(name, fieldName -> {
            try {
                return Optional.of(unreflectFieldGetter(owner.getField(fieldName)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredFieldGetter(final String name) {
        Objects.requireNonNull(name, "name");
        return declaredFieldGetters.computeIfAbsent(name, fieldName -> {
            try {
                return Optional.of(unreflectFieldGetter(owner.getDeclaredField(fieldName)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredFieldSetter(final String name) {
        Objects.requireNonNull(name, "name");
        return declaredFieldSetters.computeIfAbsent(name, fieldName -> {
            try {
                return Optional.of(unreflectFieldSetter(owner.getDeclaredField(fieldName)));
            } catch (ReflectiveOperationException | RuntimeException missing) {
                return Optional.empty();
            }
        });
    }

    Optional<MethodHandle> declaredFieldGetterUp(final String name) {
        Objects.requireNonNull(name, "name");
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

    Optional<MethodHandle> declaredFieldSetterUp(final String name) {
        Objects.requireNonNull(name, "name");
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

    Optional<MethodHandle> declaredZeroArgByReturnTypeName(final String returnTypeName) {
        Objects.requireNonNull(returnTypeName, "returnTypeName");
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

    Optional<MethodHandle> publicMethodByNameAndArity(final String name, final int arity) {
        Objects.requireNonNull(name, "name");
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

    private static final class MemberKey {
        private final String name;
        private final HostHandleBinder.Match match;
        private final Class<?>[] types;
        private final int hash;

        private MemberKey(final String name, final HostHandleBinder.Match match, final Class<?>[] types) {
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

    private record SingleArgKey(String name, Class<?> argumentType) {}

    private record PairArgKey(String name, Class<?> firstType, Class<?> secondType) {}

    private record SetterKey(String name, Class<?> argumentType, boolean nullArgument) {}
}
