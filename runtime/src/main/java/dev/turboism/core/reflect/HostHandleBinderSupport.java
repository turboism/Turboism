package dev.turboism.core.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;

/** Internal lookup, unreflection, and cache-key helpers for {@link HostHandleBinder}. */
final class HostHandleBinderSupport {

    private HostHandleBinderSupport() {}

    static MethodHandle unreflectMethod(final Method method) throws IllegalAccessException {
        Objects.requireNonNull(method, "method");
        try {
            return MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup())
                    .unreflect(method);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflect(ReflectAccess.open(method));
        }
    }

    static MethodHandle unreflectGetter(final Field field) throws IllegalAccessException {
        Objects.requireNonNull(field, "field");
        try {
            return MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectGetter(field);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflectGetter(ReflectAccess.open(field));
        }
    }

    static MethodHandle unreflectSetter(final Field field) throws IllegalAccessException {
        Objects.requireNonNull(field, "field");
        try {
            return MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectSetter(field);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflectSetter(ReflectAccess.open(field));
        }
    }

    static MethodHandle unreflectConstructor(final Constructor<?> constructor) throws IllegalAccessException {
        Objects.requireNonNull(constructor, "constructor");
        try {
            return MethodHandles.privateLookupIn(constructor.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectConstructor(constructor);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            if (Modifier.isPublic(constructor.getModifiers())
                    && Modifier.isPublic(constructor.getDeclaringClass().getModifiers())) {
                try {
                    return MethodHandles.publicLookup().unreflectConstructor(constructor);
                } catch (final IllegalAccessException ignoredPublic) {
                    // Fall through to opened lookup.
                }
            }
            return MethodHandles.lookup().unreflectConstructor(ReflectAccess.open(constructor));
        }
    }

    static Field findDeclaredFieldUp(final Class<?> owner, final String name) {
        for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException absent) {
                // Continue walking superclasses.
            }
        }
        return null;
    }

    static MethodHandle unreflectPublicMethod(final Class<?> owner, final String name, final Class<?>[] parameterTypes)
            throws ReflectiveOperationException {
        final Method publicTarget = findPubliclyAccessibleMethod(owner, name, parameterTypes);
        if (publicTarget != null) {
            return MethodHandles.publicLookup().unreflect(publicTarget);
        }
        return unreflectTableMethod(owner.getMethod(name, parameterTypes));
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

    static MethodHandle unreflectTableMethod(final Method method) throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflect(method);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!method.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflect(method);
        }
    }

    static MethodHandle unreflectTableConstructor(final Constructor<?> ctor) throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflectConstructor(ctor);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!ctor.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflectConstructor(ctor);
        }
    }

    static MethodHandle unreflectTableFieldGetter(final Field field) throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflectGetter(field);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!field.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflectGetter(field);
        }
    }

    static MethodHandle unreflectTableFieldSetter(final Field field) throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflectSetter(field);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!field.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflectSetter(field);
        }
    }

    static final class MethodKey {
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

    static final class ParamKey {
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

    record ArityKey(String name, int arity) {}

    record SingleArgKey(String name, Class<?> argumentType) {}

    record PairArgKey(String name, Class<?> firstType, Class<?> secondType) {}

    record SetterKey(String name, Class<?> argumentType, boolean nullArgument) {}
}
