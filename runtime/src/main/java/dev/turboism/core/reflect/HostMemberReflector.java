package dev.turboism.core.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;

/** Hierarchy member lookup and {@link MethodHandle} unreflection helpers for {@code dev.turboism.core.reflect}.
 *
 * <p>Companion facade to {@link HostHandleBinder} for discovered reflective member lookup across class hierarchies,
 * overload enumeration, and private-lookup unreflection.</p>
 */
public final class HostMemberReflector {

    private HostMemberReflector() {}

    /** Finds and opens a field declared on {@code type} or any of its superclasses.
     * @param type target class
     * @param name field name
     * @return the opened field
     * @throws NoSuchFieldException if the field does not exist in the hierarchy
     */
    public static Field declaredFieldUp(final Class<?> type, final String name) throws NoSuchFieldException {
        return ReflectAccess.open(MethodHandleCache.declaredFieldUp(type, name));
    }

    /** Finds and opens a method declared on {@code type} or any of its superclasses.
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

    /** Returns all public methods on {@code type} matching {@code name} and {@code arity}.
     * @param type target class
     * @param name method name
     * @param arity expected parameter count
     * @return immutable list of matching public methods
     */
    public static List<Method> overloads(final Class<?> type, final String name, final int arity) {
        return MethodHandleCache.overloads(type, name, arity);
    }

    /** Returns all declared methods on {@code type} and its superclasses matching {@code name} and {@code arity}.
     * @param type target class
     * @param name method name
     * @param arity expected parameter count
     * @return immutable list of matching declared methods
     */
    public static List<Method> declaredOverloads(final Class<?> type, final String name, final int arity) {
        return MethodHandleCache.declaredOverloads(type, name, arity);
    }

    /** Unreflects a discovered {@link Method} via {@link MethodHandles#privateLookupIn} with fallback to
     * {@link ReflectAccess#open(AccessibleObject)} and caller lookup.
     * @param method discovered method
     * @return unreflected method handle
     * @throws IllegalAccessException if the method cannot be unreflected
     */
    public static MethodHandle unreflectMethod(final Method method) throws IllegalAccessException {
        Objects.requireNonNull(method, "method");
        try {
            return MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup())
                    .unreflect(method);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflect(ReflectAccess.open(method));
        }
    }

    /** Unreflects a getter for a discovered {@link Field} via {@link MethodHandles#privateLookupIn} with fallback to
     * {@link ReflectAccess#open(AccessibleObject)} and caller lookup.
     * @param field discovered field
     * @return unreflected getter handle
     * @throws IllegalAccessException if the field getter cannot be unreflected
     */
    public static MethodHandle unreflectGetter(final Field field) throws IllegalAccessException {
        Objects.requireNonNull(field, "field");
        try {
            return MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectGetter(field);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflectGetter(ReflectAccess.open(field));
        }
    }

    /** Unreflects a setter for a discovered {@link Field} via {@link MethodHandles#privateLookupIn} with fallback to
     * {@link ReflectAccess#open(AccessibleObject)} and caller lookup.
     * @param field discovered field
     * @return unreflected setter handle
     * @throws IllegalAccessException if the field setter cannot be unreflected
     */
    public static MethodHandle unreflectSetter(final Field field) throws IllegalAccessException {
        Objects.requireNonNull(field, "field");
        try {
            return MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup())
                    .unreflectSetter(field);
        } catch (final IllegalAccessException | RuntimeException ignored) {
            return MethodHandles.lookup().unreflectSetter(ReflectAccess.open(field));
        }
    }

    /** Unreflects a discovered {@link Constructor} via {@link MethodHandles#privateLookupIn} with fallback to public
     * lookup or {@link ReflectAccess#open(AccessibleObject)} and caller lookup.
     * @param constructor discovered constructor
     * @return unreflected constructor handle
     * @throws IllegalAccessException if the constructor cannot be unreflected
     */
    public static MethodHandle unreflectConstructor(final Constructor<?> constructor) throws IllegalAccessException {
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
}
