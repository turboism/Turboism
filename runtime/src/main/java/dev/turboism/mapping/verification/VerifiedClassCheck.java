package dev.turboism.mapping.verification;

import java.util.Objects;

/**
 * Pre-resolved host class check guarded by one verified class selector and its attested
 * {@code hostClassLoader}.
 *
 * <p>Exposes no {@link Class} object and can be closed to release its defining-class and
 * classloader references.</p>
 */
public final class VerifiedClassCheck implements AutoCloseable {

    private static final String CLOSED_MESSAGE = "Verified class check is closed.";

    private final String alias;
    private volatile Class<?> targetClass;
    private volatile ClassLoader hostClassLoader;

    VerifiedClassCheck(
            final StaticSelector selector, final Class<?> targetClass, final ClassLoader hostClassLoader) {
        this.alias = Objects.requireNonNull(selector, "selector").alias();
        this.targetClass = Objects.requireNonNull(targetClass, "targetClass");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
    }

    /**
     * Checks whether {@code value} is an instance of the verified host class.
     *
     * @param value candidate object (may be {@code null})
     * @return {@code true} only when {@code value} is non-null and an instance of the verified class
     * @throws VerifiedAccessException if this check has been closed
     */
    public boolean isInstance(final Object value) {
        final Class<?> resolved = targetClass;
        if (resolved == null) {
            throw closedFailure();
        }
        return value != null && resolved.isInstance(value);
    }

    /**
     * Checks whether {@code value}'s runtime class is exactly the verified host class loaded by
     * the attested {@code hostClassLoader}.
     *
     * @param value candidate object (may be {@code null})
     * @return {@code true} only when {@code value} has exact runtime class equality with the
     *     verified host class on the attested classloader
     * @throws VerifiedAccessException if this check has been closed
     */
    public boolean isExactInstance(final Object value) {
        final Class<?> resolved = targetClass;
        final ClassLoader loader = hostClassLoader;
        if (resolved == null || loader == null) {
            throw closedFailure();
        }
        if (value == null) {
            return false;
        }
        final Class<?> valueClass = value.getClass();
        return valueClass == resolved && valueClass.getClassLoader() == loader;
    }

    /** @return whether {@link #close()} has released the underlying class and classloader references */
    public boolean isClosed() {
        return targetClass == null;
    }

    @Override
    public synchronized void close() {
        targetClass = null;
        hostClassLoader = null;
    }

    private VerifiedAccessException closedFailure() {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, CLOSED_MESSAGE, null);
    }
}
