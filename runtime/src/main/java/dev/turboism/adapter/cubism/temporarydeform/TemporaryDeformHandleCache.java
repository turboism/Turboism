package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal package-private {@link MethodHandle} and host-class cache for temporary-deform adapters.
 *
 * <p>Member handles are stored per host {@link Class} via {@link ClassValue} so unloaded host
 * classloaders are never retained. Optional member lookups cache {@link Optional#empty()} so
 * fallback probes never repeat reflective scans.</p>
 */
final class TemporaryDeformHandleCache {

    private static final ClassValue<TypeCache> TYPES = new ClassValue<>() {
        @Override
        protected TypeCache computeValue(final Class<?> type) {
            return new TypeCache(type);
        }
    };

    private TemporaryDeformHandleCache() {}

    static MethodHandle method(final Class<?> owner, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return optionalMethod(owner, name, parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + "." + name));
    }

    static Optional<MethodHandle> optionalMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        return TYPES.get(owner).method(name, parameterTypes);
    }

    static MethodHandle constructor(final Class<?> owner, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        return TYPES.get(owner)
                .constructor(parameterTypes)
                .orElseThrow(() -> new NoSuchMethodException(owner.getName() + ".<init>"));
    }

    static MethodHandle staticFieldGetter(final Class<?> owner, final String name) throws NoSuchFieldException {
        return TYPES.get(owner)
                .staticFieldGetter(name)
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
    }

    static Optional<MethodHandle> declaredZeroArgByReturnTypeName(final Class<?> owner, final String returnTypeName) {
        return TYPES.get(owner).declaredZeroArgByReturnTypeName(returnTypeName);
    }

    static Optional<MethodHandle> publicMethodByNameAndArity(final Class<?> owner, final String name, final int arity) {
        return TYPES.get(owner).publicMethodByNameAndArity(name, arity);
    }

    static Object invoke0(final MethodHandle handle) throws ReflectiveOperationException {
        try {
            return handle.invoke();
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke1(final MethodHandle handle, final Object arg0) throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke2(final MethodHandle handle, final Object arg0, final Object arg1)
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

    static Object invokeFloat2(final MethodHandle handle, final float arg0, final float arg1)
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

    static Object invokeFloat4(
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

    static Object invoke(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    /** Per-adapter host class lookup cache scoped to one {@link ClassLoader}. */
    static final class ClassCache {
        private final ClassLoader loader;
        private final ConcurrentHashMap<String, Optional<Class<?>>> uninitialized = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<Class<?>>> initialized = new ConcurrentHashMap<>();

        ClassCache(final ClassLoader loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
        }

        Class<?> load(final String name) throws ClassNotFoundException {
            return load(name, false);
        }

        Class<?> load(final String name, final boolean initialize) throws ClassNotFoundException {
            final Optional<Class<?>> resolved = optionalLoad(name, initialize);
            if (resolved.isPresent()) {
                return resolved.get();
            }
            throw new ClassNotFoundException(name);
        }

        Optional<Class<?>> optionalLoad(final String name, final boolean initialize) {
            final ConcurrentHashMap<String, Optional<Class<?>>> map = initialize ? initialized : uninitialized;
            return map.computeIfAbsent(name, key -> {
                try {
                    return Optional.of(Class.forName(key, initialize, loader));
                } catch (ClassNotFoundException missing) {
                    return Optional.empty();
                }
            });
        }
    }

    private static final class TypeCache {
        private final Class<?> owner;
        private final ConcurrentHashMap<MethodKey, Optional<MethodHandle>> methods = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<ParamKey, Optional<MethodHandle>> constructors = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> staticFields = new ConcurrentHashMap<>();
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
                    return Optional.of(unreflectMethod(owner.getMethod(k.name, k.parameterTypes)));
                } catch (ReflectiveOperationException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> constructor(final Class<?>[] parameterTypes) {
            final ParamKey key = new ParamKey(parameterTypes.length == 0 ? EMPTY_TYPES : parameterTypes.clone());
            return constructors.computeIfAbsent(key, k -> {
                try {
                    return Optional.of(unreflectConstructor(owner.getConstructor(k.parameterTypes)));
                } catch (ReflectiveOperationException missing) {
                    return Optional.empty();
                }
            });
        }

        private Optional<MethodHandle> staticFieldGetter(final String name) {
            return staticFields.computeIfAbsent(name, fieldName -> {
                try {
                    return Optional.of(unreflectField(owner.getField(fieldName)));
                } catch (ReflectiveOperationException missing) {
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
                            candidate.setAccessible(true);
                            return Optional.of(MethodHandles.lookup().unreflect(candidate));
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
                        } catch (IllegalAccessException ignored) {
                            return Optional.empty();
                        }
                    }
                }
                return Optional.empty();
            });
        }

        private static MethodHandle unreflectMethod(final Method method) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflect(method);
            } catch (IllegalAccessException nonPublicOwner) {
                method.setAccessible(true);
                return MethodHandles.lookup().unreflect(method);
            }
        }

        private static MethodHandle unreflectConstructor(final Constructor<?> ctor) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflectConstructor(ctor);
            } catch (IllegalAccessException nonPublicOwner) {
                ctor.setAccessible(true);
                return MethodHandles.lookup().unreflectConstructor(ctor);
            }
        }

        private static MethodHandle unreflectField(final Field field) throws IllegalAccessException {
            try {
                return MethodHandles.publicLookup().unreflectGetter(field);
            } catch (IllegalAccessException nonPublicOwner) {
                field.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(field);
            }
        }
    }

    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];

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
