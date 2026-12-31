package dev.turboism.validation.shared.reflect;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * Controlled single-source reflection helper for validation probes.
 *
 * <p>Centralizes {@code Class.forName}, reflective member lookup, field reads/writes, method
 * invocation, and constructor instantiation so validation probes avoid repeating raw reflection
 * boilerplate across probe directories.
 */
public final class ProbeReflect {

    private ProbeReflect() {}

    public static Class<?> loadClass(final String name) throws ClassNotFoundException {
        Objects.requireNonNull(name, "name");
        return Class.forName(name);
    }

    public static Class<?> loadClass(final String name, final boolean initialize, final ClassLoader loader)
            throws ClassNotFoundException {
        Objects.requireNonNull(name, "name");
        return Class.forName(name, initialize, loader);
    }

    public static Class<?> findClassOrNull(final String name, final ClassLoader loader) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return loader == null ? Class.forName(name) : Class.forName(name, false, loader);
        } catch (final ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    public static Method declaredMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        final Method method = type.getDeclaredMethod(name, parameterTypes);
        method.setAccessible(true);
        return method;
    }

    public static Method publicMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        final Method method = type.getMethod(name, parameterTypes);
        method.setAccessible(true);
        return method;
    }

    public static Method findMethodInHierarchy(
            final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                final Method method = current.getDeclaredMethod(name, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (final NoSuchMethodException ignored) {
                // Continue walking superclass chain.
            }
        }
        final Method method = type.getMethod(name, parameterTypes);
        method.setAccessible(true);
        return method;
    }

    public static Method[] declaredMethods(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getDeclaredMethods();
    }

    public static Method[] publicMethods(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getMethods();
    }

    public static Object invoke(final Method method, final Object target, final Object... args)
            throws IllegalAccessException, InvocationTargetException {
        Objects.requireNonNull(method, "method");
        if (!method.canAccess(target)) {
            method.setAccessible(true);
        }
        return method.invoke(target, args);
    }

    public static Object call(
            final Object target,
            final String methodName,
            final Class<?>[] parameterTypes,
            final Object... args)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, "target");
        final Method method = findMethodInHierarchy(target.getClass(), methodName, parameterTypes);
        return method.invoke(target, args);
    }

    public static Object call(final Object target, final String methodName)
            throws ReflectiveOperationException {
        return call(target, methodName, new Class<?>[0]);
    }

    public static Object callPublic(
            final Object target,
            final String methodName,
            final Class<?>[] parameterTypes,
            final Object... args)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, "target");
        final Method method = publicMethod(target.getClass(), methodName, parameterTypes);
        return method.invoke(target, args);
    }

    public static Object callPublic(final Object target, final String methodName)
            throws ReflectiveOperationException {
        return callPublic(target, methodName, new Class<?>[0]);
    }

    public static Object callStatic(
            final Class<?> type,
            final String methodName,
            final Class<?>[] parameterTypes,
            final Object... args)
            throws ReflectiveOperationException {
        final Method method = findMethodInHierarchy(type, methodName, parameterTypes);
        return method.invoke(null, args);
    }

    public static Object callStatic(final Class<?> type, final String methodName)
            throws ReflectiveOperationException {
        return callStatic(type, methodName, new Class<?>[0]);
    }

    public static Field declaredField(final Class<?> type, final String name)
            throws NoSuchFieldException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        final Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    public static Field publicField(final Class<?> type, final String name)
            throws NoSuchFieldException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        final Field field = type.getField(name);
        field.setAccessible(true);
        return field;
    }

    public static Field findFieldInHierarchy(final Class<?> type, final String name)
            throws NoSuchFieldException {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                final Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (final NoSuchFieldException ignored) {
                // Continue walking superclass chain.
            }
        }
        final Field field = type.getField(name);
        field.setAccessible(true);
        return field;
    }

    public static Field[] declaredFields(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getDeclaredFields();
    }

    public static Field[] publicFields(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getFields();
    }

    public static Object getField(final Object target, final String fieldName)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, "target");
        return findFieldInHierarchy(target.getClass(), fieldName).get(target);
    }

    public static void setField(final Object target, final String fieldName, final Object value)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, "target");
        findFieldInHierarchy(target.getClass(), fieldName).set(target, value);
    }

    public static Object getStaticField(final Class<?> type, final String fieldName)
            throws ReflectiveOperationException {
        return findFieldInHierarchy(type, fieldName).get(null);
    }

    public static void setStaticField(final Class<?> type, final String fieldName, final Object value)
            throws ReflectiveOperationException {
        findFieldInHierarchy(type, fieldName).set(null, value);
    }

    public static <T> Constructor<T> declaredConstructor(
            final Class<T> type, final Class<?>... parameterTypes) throws NoSuchMethodException {
        Objects.requireNonNull(type, "type");
        final Constructor<T> ctor = type.getDeclaredConstructor(parameterTypes);
        ctor.setAccessible(true);
        return ctor;
    }

    public static <T> Constructor<T> publicConstructor(
            final Class<T> type, final Class<?>... parameterTypes) throws NoSuchMethodException {
        Objects.requireNonNull(type, "type");
        final Constructor<T> ctor = type.getConstructor(parameterTypes);
        ctor.setAccessible(true);
        return ctor;
    }

    public static Constructor<?>[] declaredConstructors(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getDeclaredConstructors();
    }

    public static Constructor<?>[] publicConstructors(final Class<?> type) {
        Objects.requireNonNull(type, "type");
        return type.getConstructors();
    }

    public static <T> T construct(final Constructor<T> ctor, final Object... args)
            throws InstantiationException, IllegalAccessException, InvocationTargetException {
        Objects.requireNonNull(ctor, "ctor");
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

    public static <T> T newInstance(
            final Class<T> type, final Class<?>[] parameterTypes, final Object... args)
            throws ReflectiveOperationException {
        final Constructor<T> ctor = declaredConstructor(type, parameterTypes);
        return ctor.newInstance(args);
    }

    public static <T> T newInstance(final Class<T> type) throws ReflectiveOperationException {
        return newInstance(type, new Class<?>[0]);
    }

    public static java.util.Properties systemProperties() {
        return System.getProperties();
    }
}
