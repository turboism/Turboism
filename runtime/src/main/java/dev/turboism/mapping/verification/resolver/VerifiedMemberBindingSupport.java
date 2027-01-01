package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Per-resolver reflection lookup and MethodHandle binding cache for verified host members.
 *
 * <p>Caches are strictly scoped to one {@link VerifiedMemberResolver} instance so provider
 * replacement releases all cached host classes and handles.</p>
 */
final class VerifiedMemberBindingSupport {

    private final ClassLoader hostClassLoader;
    private final ConcurrentMap<String, VerifiedMethodCallSite> invocationCallSites = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Field> invocationFields = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, MethodHandle> fieldGetters = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, FieldWriteBinding> fieldWriters = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, VerifiedConstructorCallSite> constructorCallSites = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Class<?>> ownerClasses = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> ownerBinaryNames = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, MethodType> descriptorTypes = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, List<Method>> declaredMethodsByOwner = new ConcurrentHashMap<>();

    VerifiedMemberBindingSupport(final ClassLoader hostClassLoader) {
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
    }

    VerifiedMethodCallSite bindResolved(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveInvocationOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            final Method method = declaredMethodFor(owner, selector, type);
            if (!method.getDeclaringClass().equals(owner)
                    || !method.getReturnType().equals(type.returnType())
                    || !matchesAccess(method, selector)) {
                throw resolutionFailure(
                        selector.alias(), "Verified host selector no longer matches its runtime member.");
            }
            return new VerifiedMethodCallSite(selector, method);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException | IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector binding failed safely.");
        }
    }

    Method resolveInvocationMethod(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveInvocationOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            final Method method = declaredMethodFor(owner, selector, type);
            if (!method.getDeclaringClass().equals(owner)
                    || !method.getReturnType().equals(type.returnType())
                    || !matchesAccess(method, selector)) {
                throw resolutionFailure(
                        selector.alias(), "Verified host selector no longer matches its runtime member.");
            }
            return method;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException | IllegalArgumentException | LinkageError | SecurityException failure) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    /** Resolves full JVM identity, including covariant returns and compiler bridges. */
    private Method declaredMethodFor(final Class<?> owner, final StaticSelector selector, final MethodType type)
            throws NoSuchMethodException {
        final java.util.List<Method> declared =
                declaredMethodsByOwner.computeIfAbsent(owner, key -> java.util.List.of(key.getDeclaredMethods()));
        final int expectedCount = type.parameterCount();
        final Class<?> expectedReturn = type.returnType();
        final String expectedName = selector.memberName();
        for (int i = 0, size = declared.size(); i < size; i++) {
            final Method method = declared.get(i);
            if (method.getParameterCount() == expectedCount
                    && method.getName().equals(expectedName)
                    && method.getReturnType().equals(expectedReturn)
                    && parametersMatch(method.getParameterTypes(), type)) {
                return method;
            }
        }
        throw new NoSuchMethodException("no declared member matches the verified descriptor");
    }

    private static boolean parametersMatch(final Class<?>[] actual, final MethodType expected) {
        for (int i = 0; i < actual.length; i++) {
            if (!actual[i].equals(expected.parameterType(i))) {
                return false;
            }
        }
        return true;
    }

    MethodType resolveDescriptor(final String descriptor) {
        final MethodType cached = descriptorTypes.get(descriptor);
        if (cached != null) {
            return cached;
        }
        return descriptorTypes.computeIfAbsent(
                descriptor, value -> MethodType.fromMethodDescriptorString(value, hostClassLoader));
    }

    Field resolveField(final StaticSelector selector) {
        final Field cached = invocationFields.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        return invocationFields.computeIfAbsent(selector.alias(), ignored -> resolveFieldUncached(selector));
    }

    MethodHandle resolveStaticFieldGetter(final StaticSelector selector) {
        final MethodHandle cached = fieldGetters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        if (!field.canAccess(null) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle handle =
                    MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(Object.class));
            final MethodHandle existing = fieldGetters.putIfAbsent(selector.alias(), handle);
            return existing != null ? existing : handle;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    MethodHandle resolveInstanceFieldGetter(final StaticSelector selector, final Object target) {
        final MethodHandle cached = fieldGetters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        if (!field.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
        if (!field.canAccess(target) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle handle = MethodHandles.lookup()
                    .unreflectGetter(field)
                    .asType(MethodType.methodType(Object.class, Object.class));
            final MethodHandle existing = fieldGetters.putIfAbsent(selector.alias(), handle);
            return existing != null ? existing : handle;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    FieldWriteBinding resolveInstanceFieldWriter(final StaticSelector selector, final Object target) {
        final FieldWriteBinding cached = fieldWriters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        final Class<?> owner = field.getDeclaringClass();
        if (!owner.isInstance(target)) {
            throw resolutionFailure(selector.alias(), "Verified instance field target type does not match.");
        }
        if (Modifier.isFinal(field.getModifiers())) {
            throw resolutionFailure(selector.alias(), "Verified host field is final.");
        }
        if (!field.canAccess(target) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle setter = MethodHandles.lookup()
                    .unreflectSetter(field)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            final FieldWriteBinding created =
                    new FieldWriteBinding(owner, field, field.getType().isPrimitive(), setter);
            final FieldWriteBinding existing = fieldWriters.putIfAbsent(selector.alias(), created);
            return existing != null ? existing : created;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    record FieldWriteBinding(Class<?> owner, Field field, boolean primitiveField, MethodHandle setter) {}

    private Field resolveFieldUncached(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveOwnerClass(selector);
            final Class<?> fieldType =
                    resolveDescriptor("()" + selector.descriptor()).returnType();
            Field field = null;
            for (final Field candidate : HostHandleBinder.declaredFields(owner)) {
                if (candidate.getName().equals(selector.memberName())) {
                    field = candidate;
                    break;
                }
            }
            if (field == null) {
                throw new NoSuchFieldException(selector.memberName());
            }
            if (!field.getDeclaringClass().equals(owner)
                    || !field.getType().equals(fieldType)
                    || !matchesAccess(field.getModifiers(), selector)) {
                throw resolutionFailure(selector.alias(), "Verified host field no longer matches.");
            }
            return field;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchFieldException | IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    VerifiedConstructorCallSite resolveConstructorCallSite(final StaticSelector selector) {
        final VerifiedConstructorCallSite cached = constructorCallSites.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        return constructorCallSites.computeIfAbsent(
                selector.alias(),
                ignored -> VerifiedConstructorCallSite.forResolver(selector, resolveConstructor(selector)));
    }

    Constructor<?> resolveConstructor(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            if (!type.returnType().equals(void.class)) {
                throw resolutionFailure(selector.alias(), "Verified constructor descriptor must return void.");
            }
            Constructor<?> constructor = null;
            final int expectedCount = type.parameterCount();
            for (final Constructor<?> candidate : HostHandleBinder.declaredConstructors(owner)) {
                if (candidate.getParameterCount() == expectedCount
                        && parametersMatch(candidate.getParameterTypes(), type)) {
                    constructor = candidate;
                    break;
                }
            }
            if (constructor == null) {
                throw new NoSuchMethodException("<init>");
            }
            if (!constructor.getDeclaringClass().equals(owner)
                    || !matchesAccess(constructor.getModifiers(), selector)) {
                throw resolutionFailure(selector.alias(), "Verified host constructor no longer matches.");
            }
            return VerifiedConstructorCallSite.prepareAccessibleConstructor(
                    selector.alias(),
                    constructor,
                    "Verified host constructor is not accessible.",
                    "Verified host constructor resolution failed safely.");
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException | IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host constructor resolution failed safely.");
        }
    }

    String ownerBinaryName(final StaticSelector selector) {
        return ownerBinaryNames.computeIfAbsent(selector.ownerInternalName(), name -> name.replace('/', '.'));
    }

    private Class<?> resolveInvocationOwnerClass(final StaticSelector selector) {
        final String ownerInternalName = selector.ownerInternalName();
        final Class<?> cached = ownerClasses.get(ownerInternalName);
        if (cached != null) {
            return cached;
        }
        try {
            final Class<?> owner = HostClassCache.load(hostClassLoader, ownerBinaryName(selector), false);
            final ClassLoader ownerLoader = owner.getClassLoader();
            if (ownerLoader == hostClassLoader) {
                ownerClasses.putIfAbsent(ownerInternalName, owner);
                return owner;
            }
            if (ownerLoader == null) {
                return owner;
            }
            throw resolutionFailure(selector.alias(), "Verified host classloader attestation no longer matches.");
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (ClassNotFoundException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    Class<?> resolveOwnerClass(final StaticSelector selector) {
        final Class<?> cached = ownerClasses.get(selector.ownerInternalName());
        if (cached != null) {
            return cached;
        }
        return ownerClasses.computeIfAbsent(
                selector.ownerInternalName(), ignored -> resolveOwnerClassUncached(selector));
    }

    private Class<?> resolveOwnerClassUncached(final StaticSelector selector) {
        try {
            final Class<?> owner = HostClassCache.load(hostClassLoader, ownerBinaryName(selector), false);
            if (owner.getClassLoader() != hostClassLoader) {
                throw resolutionFailure(selector.alias(), "Verified host classloader attestation no longer matches.");
            }
            return owner;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (ClassNotFoundException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host class resolution failed safely.");
        }
    }

    VerifiedMethodCallSite resolveInvocationCallSite(final StaticSelector selector) {
        final VerifiedMethodCallSite cached = invocationCallSites.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        try {
            return invocationCallSites.computeIfAbsent(
                    selector.alias(),
                    ignored -> VerifiedMethodCallSite.forResolver(selector, resolveInvocationMethod(selector)));
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    static VerifiedAccessException resolutionFailure(final String alias, final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }

    private static boolean matchesAccess(final Method method, final StaticSelector selector) {
        return matchesAccess(method.getModifiers(), selector);
    }

    static boolean matchesAccess(final int modifiers, final StaticSelector selector) {
        return (!requires(selector, StaticSelector.ACCESS_PUBLIC) || Modifier.isPublic(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_PRIVATE) || Modifier.isPrivate(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_PROTECTED) || Modifier.isProtected(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_STATIC) || Modifier.isStatic(modifiers))
                && (!forbids(selector, StaticSelector.ACCESS_STATIC) || !Modifier.isStatic(modifiers));
    }

    private static boolean requires(final StaticSelector selector, final int flag) {
        return (selector.requiredAccessFlags() & flag) == flag;
    }

    private static boolean forbids(final StaticSelector selector, final int flag) {
        return (selector.forbiddenAccessFlags() & flag) == flag;
    }
}
