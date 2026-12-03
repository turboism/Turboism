package dev.turboism.core.reflect;

/**
 * Resolves the Kotlin interop singletons the host callbacks expect.
 *
 * <p>Cubism is a Kotlin application, so a Java callback that replaces a host listener must return
 * {@code kotlin.Unit}. That type ships inside the host artifact and never on the plugin class
 * path, so every call site resolves it through the host class loader. This helper keeps the type
 * name and the singleton field name in one place.</p>
 */
public final class HostKotlinInterop {

    /** Binary name of the Kotlin Unit type a void host callback returns. */
    private static final String UNIT_CLASS = "kotlin.Unit";

    /** Field naming the singleton Unit instance of that type. */
    private static final String INSTANCE_FIELD = "INSTANCE";

    private HostKotlinInterop() {}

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

    private static Object resolve(final ClassLoader hostClassLoader) throws ReflectiveOperationException {
        return Class.forName(UNIT_CLASS, false, hostClassLoader)
                .getField(INSTANCE_FIELD)
                .get(null);
    }
}
