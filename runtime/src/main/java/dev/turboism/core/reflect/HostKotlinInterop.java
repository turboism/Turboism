package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

/**
 * Resolves the Kotlin interop singletons and standard-library reflection helpers the host expects.
 *
 * <p>Cubism is a Kotlin application, so host callbacks and undo entries expose Kotlin standard
 * library types such as {@code kotlin.Unit}, {@code kotlin.reflect.KCallable}, and
 * {@code kotlin.reflect.KProperty1}. Those types ship outside the plugin class path and outside
 * {@code Live2D_Cubism.jar}, so every call site resolves them through the host class loader and
 * fails closed when unavailable. Resolved bindings and negative lookups are cached per
 * {@link ClassLoader} via {@link ReflectCaches#perClassLoader}.</p>
 */
public final class HostKotlinInterop {

    /** Binary name of the Kotlin Unit type a void host callback returns. */
    private static final String UNIT_CLASS = "kotlin.Unit";

    /** Field naming the singleton Unit instance of that type. */
    private static final String INSTANCE_FIELD = "INSTANCE";

    /** Binary name of Kotlin's {@code KCallable} reflection interface. */
    private static final String K_CALLABLE_CLASS = "kotlin.reflect.KCallable";

    /** Binary name of Kotlin's {@code KProperty1} reflection interface. */
    private static final String K_PROPERTY1_CLASS = "kotlin.reflect.KProperty1";

    /** Method name on {@code kotlin.reflect.KCallable} returning the Kotlin property name. */
    private static final String K_CALLABLE_GET_NAME = "getName";

    /** Method name on {@code kotlin.reflect.KProperty1} reading the property value from a receiver. */
    private static final String K_PROPERTY1_GET = "get";

    /** Adapted exact call signature for {@code KCallable.getName()}. */
    private static final MethodType GET_NAME_TYPE = MethodType.methodType(Object.class, Object.class);

    /** Adapted exact call signature for {@code KProperty1.get(Object)}. */
    private static final MethodType READ_PROPERTY_TYPE =
            MethodType.methodType(Object.class, Object.class, Object.class);

    private static final ReflectCaches.PerClassLoaderCache<UnitBinding> UNIT_CACHE =
            ReflectCaches.perClassLoader(HostKotlinInterop::resolveUnit);

    private static final ReflectCaches.PerClassLoaderCache<KCallableBinding> K_CALLABLE_CACHE =
            ReflectCaches.perClassLoader(HostKotlinInterop::resolveKCallable);

    private static final ReflectCaches.PerClassLoaderCache<KProperty1Binding> K_PROPERTY1_CACHE =
            ReflectCaches.perClassLoader(HostKotlinInterop::resolveKProperty1);

    private HostKotlinInterop() {}

    /**
     * Outcome of reading a Kotlin {@code KProperty1} value against a host receiver.
     *
     * @param succeeded whether the Kotlin reflection lookup and getter invocation completed normally
     * @param value the value returned by {@code KProperty1.get(receiver)}, which may legitimately be
     *     {@code null} when {@code succeeded} is {@code true}
     */
    public record PropertyRead(boolean succeeded, Object value) {

        /**
         * Creates a successful property read carrying the returned value.
         *
         * @param value the value returned by the Kotlin property getter, possibly {@code null}
         * @return a successful {@link PropertyRead}
         */
        public static PropertyRead succeeded(final Object value) {
            return new PropertyRead(true, value);
        }

        /**
         * Creates a failed property read indicating that Kotlin reflection or invocation failed closed.
         *
         * @return a failed {@link PropertyRead}
         */
        public static PropertyRead failed() {
            return new PropertyRead(false, null);
        }
    }

    /**
     * Returns the host Kotlin Unit singleton for a callback that cannot run without it.
     *
     * @param hostClassLoader the class loader of the admitted host artifact
     * @param contextLabel the callback the value returns to, named in the failure message
     * @return the singleton {@code kotlin.Unit} instance
     * @throws IllegalStateException when the host artifact does not expose Kotlin Unit
     */
    public static Object kotlinUnit(final ClassLoader hostClassLoader, final String contextLabel) {
        final UnitBinding binding = UNIT_CACHE.get(hostClassLoader);
        if (binding.failure() != null) {
            throw new IllegalStateException("Kotlin Unit is unavailable for " + contextLabel, binding.failure());
        }
        return binding.instance();
    }

    /**
     * Returns the host Kotlin Unit singleton, or {@code null} when the host does not expose it.
     *
     * <p>Use it for a callback whose surface stays usable without the value; the caller then
     * degrades that callback instead of failing the whole surface.</p>
     *
     * @param hostClassLoader the class loader of the admitted host artifact
     * @return the singleton {@code kotlin.Unit} instance, or {@code null} when it is unavailable
     */
    public static Object kotlinUnitOrNull(final ClassLoader hostClassLoader) {
        final UnitBinding binding = UNIT_CACHE.get(hostClassLoader);
        return binding.failure() != null ? null : binding.instance();
    }

    /**
     * Reads {@code kotlin.reflect.KCallable.getName()} from a host Kotlin property reference using
     * the host class loader.
     *
     * @param hostClassLoader the class loader of the admitted host artifact
     * @param callable the host {@code KCallable} (for example a {@code KMutableProperty1})
     * @return the Kotlin property name, or {@link Optional#empty()} when unavailable or invalid
     */
    public static Optional<String> propertyName(final ClassLoader hostClassLoader, final Object callable) {
        if (hostClassLoader == null || callable == null) {
            return Optional.empty();
        }
        final KCallableBinding binding = K_CALLABLE_CACHE.get(hostClassLoader);
        if (!binding.isAvailable() || !binding.kCallableClass().isInstance(callable)) {
            return Optional.empty();
        }
        try {
            final Object rawName = binding.getNameHandle().invokeExact(callable);
            return rawName instanceof String name ? Optional.of(name) : Optional.empty();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Reads {@code kotlin.reflect.KProperty1.get(receiver)} from a host Kotlin property reference
     * using the host class loader.
     *
     * @param hostClassLoader the class loader of the admitted host artifact
     * @param property the host {@code KProperty1} (compatible with {@code KMutableProperty1})
     * @param receiver the target host object to read the live property value from
     * @return {@link PropertyRead#succeeded(Object)} with the live value, or
     *     {@link PropertyRead#failed()} when reflection is unavailable or invocation fails
     */
    public static PropertyRead readProperty(
            final ClassLoader hostClassLoader, final Object property, final Object receiver) {
        if (hostClassLoader == null || property == null) {
            return PropertyRead.failed();
        }
        final KProperty1Binding binding = K_PROPERTY1_CACHE.get(hostClassLoader);
        if (!binding.isAvailable() || !binding.kProperty1Class().isInstance(property)) {
            return PropertyRead.failed();
        }
        try {
            final Object value = binding.getHandle().invokeExact(property, receiver);
            return PropertyRead.succeeded(value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return PropertyRead.failed();
        }
    }

    private static UnitBinding resolveUnit(final ClassLoader hostClassLoader) {
        try {
            final Object instance = Class.forName(UNIT_CLASS, false, hostClassLoader)
                    .getField(INSTANCE_FIELD)
                    .get(null);
            return new UnitBinding(instance, null);
        } catch (ReflectiveOperationException | LinkageError failure) {
            return new UnitBinding(null, failure);
        }
    }

    private static KCallableBinding resolveKCallable(final ClassLoader hostClassLoader) {
        try {
            final Class<?> kCallableClass = Class.forName(K_CALLABLE_CLASS, false, hostClassLoader);
            final Method getNameMethod = kCallableClass.getMethod(K_CALLABLE_GET_NAME);
            if (Modifier.isStatic(getNameMethod.getModifiers())) {
                return KCallableBinding.UNAVAILABLE;
            }
            final MethodHandle handle = unreflectPublic(getNameMethod).asType(GET_NAME_TYPE);
            return new KCallableBinding(kCallableClass, handle);
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
            return KCallableBinding.UNAVAILABLE;
        }
    }

    private static KProperty1Binding resolveKProperty1(final ClassLoader hostClassLoader) {
        try {
            final Class<?> kProperty1Class = Class.forName(K_PROPERTY1_CLASS, false, hostClassLoader);
            final Method getMethod = kProperty1Class.getMethod(K_PROPERTY1_GET, Object.class);
            if (Modifier.isStatic(getMethod.getModifiers())) {
                return KProperty1Binding.UNAVAILABLE;
            }
            final MethodHandle handle = unreflectPublic(getMethod).asType(READ_PROPERTY_TYPE);
            return new KProperty1Binding(kProperty1Class, handle);
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
            return KProperty1Binding.UNAVAILABLE;
        }
    }

    private static MethodHandle unreflectPublic(final Method method) throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflect(method);
        } catch (IllegalAccessException | RuntimeException ignored) {
            return HostMemberReflector.unreflectMethod(method);
        }
    }

    private record UnitBinding(Object instance, Throwable failure) {}

    private record KCallableBinding(Class<?> kCallableClass, MethodHandle getNameHandle) {
        private static final KCallableBinding UNAVAILABLE = new KCallableBinding(null, null);

        private boolean isAvailable() {
            return kCallableClass != null && getNameHandle != null;
        }
    }

    private record KProperty1Binding(Class<?> kProperty1Class, MethodHandle getHandle) {
        private static final KProperty1Binding UNAVAILABLE = new KProperty1Binding(null, null);

        private boolean isAvailable() {
            return kProperty1Class != null && getHandle != null;
        }
    }
}
