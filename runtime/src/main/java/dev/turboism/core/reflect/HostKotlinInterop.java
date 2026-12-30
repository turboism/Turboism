package dev.turboism.core.reflect;

import java.util.Optional;

/**
 * Resolves the Kotlin interop singletons and standard-library reflection helpers the host expects.
 *
 * <p>Cubism is a Kotlin application, so host callbacks and undo entries expose Kotlin standard
 * library types such as {@code kotlin.Unit}, {@code kotlin.reflect.KCallable}, and
 * {@code kotlin.reflect.KProperty1}. Those types ship outside the plugin class path and outside
 * {@code Live2D_Cubism.jar}, so every call site resolves them through the host class loader and
 * fails closed when unavailable.</p>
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
        try {
            return resolve(hostClassLoader);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Kotlin Unit is unavailable for " + contextLabel, failure);
        }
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
        try {
            return resolve(hostClassLoader);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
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
        try {
            final Class<?> kCallableClass = Class.forName(K_CALLABLE_CLASS, false, hostClassLoader);
            if (!kCallableClass.isInstance(callable)) {
                return Optional.empty();
            }
            final Object rawName = kCallableClass.getMethod(K_CALLABLE_GET_NAME).invoke(callable);
            return rawName instanceof String name ? Optional.of(name) : Optional.empty();
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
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
        try {
            final Class<?> kProperty1Class = Class.forName(K_PROPERTY1_CLASS, false, hostClassLoader);
            if (!kProperty1Class.isInstance(property)) {
                return PropertyRead.failed();
            }
            final Object value =
                    kProperty1Class.getMethod(K_PROPERTY1_GET, Object.class).invoke(property, receiver);
            return PropertyRead.succeeded(value);
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
            return PropertyRead.failed();
        }
    }

    private static Object resolve(final ClassLoader hostClassLoader) throws ReflectiveOperationException {
        return Class.forName(UNIT_CLASS, false, hostClassLoader)
                .getField(INSTANCE_FIELD)
                .get(null);
    }
}
