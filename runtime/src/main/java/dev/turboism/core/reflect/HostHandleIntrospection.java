package dev.turboism.core.reflect;

import dev.turboism.core.reflect.HostHandles.HostField;
import dev.turboism.core.reflect.HostHandles.HostMemberRefused;
import dev.turboism.core.reflect.HostHandles.LookupFactory;
import dev.turboism.core.reflect.HostHandles.Refusal;
import dev.turboism.core.reflect.HostHandles.ResolvedMethod;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Package-private member discovery, unreflection, and introspection backing {@link HostHandles}.
 */
final class HostHandleIntrospection {

    @FunctionalInterface
    interface Unreflector {
        MethodHandle open(MethodHandles.Lookup lookup) throws IllegalAccessException;
    }

    private HostHandleIntrospection() {}

    static void requireMethod(final Class<?> owner, final String name, final String descriptor)
            throws ReflectiveOperationException {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        final Method member;
        try {
            member = findMethod(owner, name, descriptor);
        } catch (final HostMemberRefused refused) {
            if (refused.reason() == Refusal.MEMBER_ABSENT) {
                throw new NoSuchMethodException(declaration(owner, name, descriptor));
            }
            throw refused;
        }
        open(member, LookupFactory.PRIVATE, lookup -> lookup.unreflect(member), declaration(member));
    }

    static boolean isPublicVirtual(final Class<?> owner, final String name, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        final int arity = arity(descriptor);
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (Modifier.isPublic(candidate.getModifiers())
                    && !Modifier.isStatic(candidate.getModifiers())
                    && isAccessiblePublic(candidate.getDeclaringClass())
                    && descriptor(candidate).equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasPublicVirtualMethod(final Class<?> owner, final String name, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        final int arity = arity(descriptor);
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (Modifier.isPublic(candidate.getModifiers())
                    && !Modifier.isStatic(candidate.getModifiers())
                    && descriptor(candidate).equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    static MethodHandle optionalSingleNoArgVirtualByReturn(
            final Class<?> owner, final Class<?> returnType, final MethodType shape) throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(returnType, "returnType");
        Objects.requireNonNull(shape, "shape");
        Method match = null;
        for (final Method candidate : owner.getDeclaredMethods()) {
            if (!Modifier.isStatic(candidate.getModifiers())
                    && !candidate.isSynthetic()
                    && !candidate.isBridge()
                    && candidate.getParameterCount() == 0
                    && candidate.getReturnType() == returnType) {
                if (match != null) {
                    return null;
                }
                match = candidate;
            }
        }
        if (match == null) {
            return null;
        }
        return HostHandles.virtual(match, shape);
    }

    static boolean isAbstractVirtual(final Class<?> owner, final String name, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        final int arity = arity(descriptor);
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (Modifier.isPublic(candidate.getModifiers())
                    && !Modifier.isStatic(candidate.getModifiers())
                    && descriptor(candidate).equals(descriptor)) {
                return Modifier.isAbstract(candidate.getModifiers());
            }
        }
        return false;
    }

    static boolean hasDeclaredMethod(final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        final int arity = parameterTypes == null ? 0 : parameterTypes.length;
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, arity)) {
            if (Arrays.equals(candidate.getParameterTypes(), parameterTypes)) {
                return true;
            }
        }
        return false;
    }

    static void resolveDeclaredMetadata(final Class<?> owner) {
        Objects.requireNonNull(owner, "owner");
        final var unusedFields = owner.getDeclaredFields();
        final var unusedMethods = owner.getDeclaredMethods();
        final var unusedConstructors = owner.getDeclaredConstructors();
        if (unusedFields == null || unusedMethods == null || unusedConstructors == null) {
            throw new IllegalStateException("metadata unavailable for " + owner.getName());
        }
    }

    static boolean hasDeclaredMethod(
            final Class<?> owner,
            final String name,
            final Class<?> returnType,
            final int requiredModifiers,
            final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(returnType, "returnType");
        try {
            final Method method = owner.getDeclaredMethod(name, parameterTypes);
            return method.getReturnType() == returnType
                    && (method.getModifiers() & requiredModifiers) == requiredModifiers;
        } catch (final NoSuchMethodException absent) {
            return false;
        }
    }

    static boolean hasDeclaredField(
            final Class<?> owner, final String name, final Class<?> fieldType, final int requiredModifiers) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(fieldType, "fieldType");
        try {
            final Field field = owner.getDeclaredField(name);
            return field.getType() == fieldType && (field.getModifiers() & requiredModifiers) == requiredModifiers;
        } catch (final NoSuchFieldException absent) {
            return false;
        }
    }

    static boolean hasDeclaredConstructor(final Class<?> owner, final Class<?>... parameterTypes) {
        Objects.requireNonNull(owner, "owner");
        try {
            return owner.getDeclaredConstructor(parameterTypes) != null;
        } catch (final NoSuchMethodException absent) {
            return false;
        }
    }

    static boolean hasPublicDeclaredConstructor(final Class<?> owner, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(descriptor, "descriptor");
        for (final Constructor<?> ctor : owner.getDeclaredConstructors()) {
            if (Modifier.isPublic(ctor.getModifiers())
                    && MethodType.methodType(void.class, ctor.getParameterTypes())
                            .descriptorString()
                            .equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    static boolean isPublicConstructor(final Class<?> owner, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(descriptor, "descriptor");
        if (!isAccessiblePublic(owner)) {
            return false;
        }
        for (final Constructor<?> ctor : owner.getConstructors()) {
            if (Modifier.isPublic(ctor.getModifiers())
                    && MethodType.methodType(void.class, ctor.getParameterTypes())
                            .descriptorString()
                            .equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    static ResolvedMethod resolveZeroArgReference(
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape,
            final boolean requireStatic,
            final boolean excludeList)
            throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(shape, "shape");
        try {
            final Method exact = findMethod(owner, name, descriptor);
            final String decl = declaration(owner, name, descriptor);
            final MethodHandle handle = adapt(
                    open(exact, LookupFactory.PRIVATE, lookup -> lookup.unreflect(exact), decl), shape, decl);
            return new ResolvedMethod(handle, exact.getReturnType());
        } catch (final HostMemberRefused refused) {
            if (refused.reason() != Refusal.MEMBER_ABSENT) {
                throw refused;
            }
        }
        final Method fallback = findZeroArgReferenceMethod(owner, name, requireStatic, excludeList);
        if (fallback == null) {
            throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration(owner, name, descriptor), null);
        }
        return new ResolvedMethod(HostHandles.virtual(fallback, shape), fallback.getReturnType());
    }

    static MethodHandle publicDeclaredConstructor(
            final Class<?> owner, final MethodType shape, final Class<?>... parameterTypes)
            throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(shape, "shape");
        final Class<?>[] params = parameterTypes == null ? new Class<?>[0] : parameterTypes;
        final String descriptor = MethodType.methodType(void.class, params).descriptorString();
        final String decl = owner.getName() + ".<init>" + descriptor;
        final Constructor<?> ctor;
        try {
            ctor = owner.getDeclaredConstructor(params);
        } catch (final NoSuchMethodException absent) {
            throw new HostMemberRefused(Refusal.MEMBER_ABSENT, decl, absent);
        }
        if (!Modifier.isPublic(ctor.getModifiers())) {
            throw new HostMemberRefused(Refusal.MEMBER_ABSENT, decl, null);
        }
        return HostHandles.construct(ctor, shape);
    }

    static MethodHandle turboismInjectedStatic(
            final Class<?> owner, final String name, final MethodType shape) throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(shape, "shape");
        if (!name.startsWith("turboism$")) {
            throw new IllegalArgumentException("Expected turboism$ synthetic method name, got: " + name);
        }
        return bindMethod(LookupFactory.PRIVATE, owner, name, shape.descriptorString(), shape);
    }

    static MethodHandle turboismInjectedVirtual(
            final Class<?> owner, final String name, final MethodType shape) throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(shape, "shape");
        if (!name.startsWith("turboism$")) {
            throw new IllegalArgumentException("Expected turboism$ synthetic method name, got: " + name);
        }
        if (shape.parameterCount() < 1) {
            throw new IllegalArgumentException("Virtual shape must carry a receiver parameter: " + shape);
        }
        final String descriptor = shape.dropParameterTypes(0, 1).descriptorString();
        return bindMethod(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    static MethodHandle enumValueOf(
            final Class<?> enumType, final String customFactoryName, final MethodType shape)
            throws HostMemberRefused {
        Objects.requireNonNull(enumType, "enumType");
        Objects.requireNonNull(shape, "shape");
        final String descriptor = "(Ljava/lang/String;)" + enumType.descriptorString();
        if (!enumType.isEnum()) {
            throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration(enumType, "valueOf", descriptor), null);
        }
        if (customFactoryName != null) {
            try {
                return bindMethod(LookupFactory.PRIVATE, enumType, customFactoryName, descriptor, shape);
            } catch (final HostMemberRefused refused) {
                if (refused.reason() != Refusal.MEMBER_ABSENT) {
                    throw refused;
                }
            }
        }
        return bindMethod(LookupFactory.PRIVATE, enumType, "valueOf", descriptor, shape);
    }

    static List<HostField> declaredStaticFields(final Class<?> owner) {
        Objects.requireNonNull(owner, "owner");
        final Field[] declared = owner.getDeclaredFields();
        final List<HostField> result = new ArrayList<>();
        for (final Field candidate : declared) {
            if (Modifier.isStatic(candidate.getModifiers())) {
                result.add(HostHandles.field(candidate));
            }
        }
        return Collections.unmodifiableList(result);
    }

    static List<HostField> declaredInstanceFields(final Class<?> owner) {
        Objects.requireNonNull(owner, "owner");
        final Field[] declared = owner.getDeclaredFields();
        final List<HostField> result = new ArrayList<>(declared.length);
        for (final Field candidate : declared) {
            if (!Modifier.isStatic(candidate.getModifiers())) {
                result.add(HostHandles.field(candidate));
            }
        }
        return Collections.unmodifiableList(result);
    }

    static List<HostField> declaredInstanceFieldsUp(final Class<?> owner) {
        Objects.requireNonNull(owner, "owner");
        final List<HostField> result = new ArrayList<>();
        for (Class<?> current = owner; current != null && current != Object.class; current = current.getSuperclass()) {
            for (final Field candidate : current.getDeclaredFields()) {
                if (!Modifier.isStatic(candidate.getModifiers())) {
                    result.add(HostHandles.field(candidate));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    static HostField createField(final Field declared, final MethodType fieldRead, final MethodType fieldWrite) {
        Objects.requireNonNull(declared, "declared");
        final Class<?> owner = declared.getDeclaringClass();
        final String name = declared.getName();
        final boolean onInstance = !Modifier.isStatic(declared.getModifiers());
        final Class<?> type = declared.getType();
        MethodHandle getter = null;
        MethodHandle setter = null;
        try {
            final MethodHandles.Lookup lookup = LookupFactory.PRIVATE.lookup(owner);
            getter = adaptField(
                    onInstance ? lookup.findGetter(owner, name, type) : lookup.findStaticGetter(owner, name, type),
                    onInstance,
                    fieldRead);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError refused) {
            // A closed module keeps the reflective read below rather than losing the bridge.
        }
        try {
            final MethodHandles.Lookup lookup = LookupFactory.PRIVATE.lookup(owner);
            setter = adaptField(
                    onInstance ? lookup.findSetter(owner, name, type) : lookup.findStaticSetter(owner, name, type),
                    onInstance,
                    fieldWrite);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError refused) {
            // A final or unopened field keeps the reflective write path (which fails loudly).
        }
        return new HostField(declared, getter, setter);
    }

    private static MethodHandle adaptField(final MethodHandle raw, final boolean onInstance, final MethodType shape) {
        return (onInstance ? raw : MethodHandles.dropArguments(raw, 0, Object.class)).asType(shape);
    }

    static MethodHandle bindMethod(
            final LookupFactory lookups,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape)
            throws HostMemberRefused {
        final Method member = findMethod(owner, name, descriptor);
        final String decl = declaration(owner, name, descriptor);
        return adapt(open(member, lookups, lookup -> lookup.unreflect(member), decl), shape, decl);
    }

    static Method findMethod(final Class<?> owner, final String name, final String descriptor)
            throws HostMemberRefused {
        final int arity = arity(descriptor);
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, arity)) {
            if (descriptor(candidate).equals(descriptor)) {
                return candidate;
            }
        }
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (descriptor(candidate).equals(descriptor)) {
                return candidate;
            }
        }
        throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration(owner, name, descriptor), null);
    }

    static Field findField(final Class<?> owner, final String name, final String descriptor)
            throws HostMemberRefused {
        Class<?> current = owner;
        while (current != null) {
            final Field candidate;
            try {
                candidate = MethodHandleCache.declaredFieldUp(current, name);
            } catch (NoSuchFieldException absent) {
                break;
            }
            if (candidate.getType().descriptorString().equals(descriptor)) {
                return candidate;
            }
            current = candidate.getDeclaringClass().getSuperclass();
        }
        try {
            final Field candidate = owner.getField(name);
            if (candidate.getType().descriptorString().equals(descriptor)) {
                return candidate;
            }
        } catch (NoSuchFieldException absent) {
            // fall through to the refusal below
        }
        throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration(owner, name, descriptor), null);
    }

    static MethodHandle open(
            final Member member, final LookupFactory lookups, final Unreflector unreflector, final String decl)
            throws HostMemberRefused {
        Objects.requireNonNull(lookups, "lookups");
        try {
            return unreflector.open(lookups.lookup(member.getDeclaringClass()));
        } catch (IllegalAccessException refused) {
            if (publiclyOpen(member)) {
                try {
                    return unreflector.open(MethodHandles.publicLookup());
                } catch (IllegalAccessException alsoRefused) {
                    refused.addSuppressed(alsoRefused);
                }
            }
            throw new HostMemberRefused(Refusal.MODULE_CLOSED, decl, refused);
        }
    }

    static boolean publiclyOpen(final Member member) {
        return Modifier.isPublic(member.getModifiers())
                && Modifier.isPublic(member.getDeclaringClass().getModifiers());
    }

    static MethodHandle adapt(final MethodHandle handle, final MethodType shape, final String decl)
            throws HostMemberRefused {
        Objects.requireNonNull(shape, "shape");
        try {
            return handle.asType(shape);
        } catch (WrongMethodTypeException mismatch) {
            throw new HostMemberRefused(Refusal.SHAPE_MISMATCH, decl, mismatch);
        }
    }

    static String descriptor(final Method method) {
        return MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                .descriptorString();
    }

    static String declaration(final Class<?> owner, final String name, final String descriptor) {
        return owner.getName() + "." + name + descriptor;
    }

    static String declaration(final Method method) {
        return method.getDeclaringClass().getName() + "." + method.getName() + descriptor(method);
    }

    static int arity(final String descriptor) {
        int parameters = 0;
        int index = 1;
        while (index < descriptor.length() && descriptor.charAt(index) != ')') {
            while (index < descriptor.length() && descriptor.charAt(index) == '[') {
                index++;
            }
            if (index >= descriptor.length()) {
                break;
            }
            if (descriptor.charAt(index) == 'L') {
                final int end = descriptor.indexOf(';', index);
                if (end < 0) {
                    break;
                }
                index = end + 1;
            } else {
                index++;
            }
            parameters++;
        }
        return parameters;
    }

    private static boolean isAccessiblePublic(final Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getEnclosingClass()) {
            if (!Modifier.isPublic(current.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    private static Method findZeroArgReferenceMethod(
            final Class<?> owner, final String name, final boolean requireStatic, final boolean excludeList) {
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, 0)) {
            if (matchesZeroArgReference(candidate, requireStatic, excludeList)) {
                return candidate;
            }
        }
        for (final Method candidate : MethodHandleCache.overloads(owner, name, 0)) {
            if (matchesZeroArgReference(candidate, requireStatic, excludeList)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean matchesZeroArgReference(
            final Method candidate, final boolean requireStatic, final boolean excludeList) {
        if (Modifier.isStatic(candidate.getModifiers()) != requireStatic) {
            return false;
        }
        final Class<?> returnType = candidate.getReturnType();
        if (returnType.isPrimitive() || returnType == void.class) {
            return false;
        }
        return !excludeList || !returnType.equals(List.class);
    }
}
