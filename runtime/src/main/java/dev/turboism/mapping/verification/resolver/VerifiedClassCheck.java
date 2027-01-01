package dev.turboism.mapping.verification.resolver;

import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.reflect.Proxy;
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

    VerifiedClassCheck(final StaticSelector selector, final Class<?> targetClass, final ClassLoader hostClassLoader) {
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

    /**
     * Creates a host-classloader no-op proxy implementing this verified host interface.
     *
     * <p>Void methods do nothing, primitive methods return their default zero/{@code false} value,
     * and reference methods return {@code null}.</p>
     *
     * @return host-classloader proxy implementing the verified interface
     * @throws VerifiedAccessException if this check is closed or does not resolve to an interface
     */
    public Object createNoOpProxy() {
        final Class<?> resolved = targetClass;
        final ClassLoader loader = hostClassLoader;
        if (resolved == null || loader == null) {
            throw closedFailure();
        }
        if (!resolved.isInterface()) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host class selector is not an interface.",
                    null);
        }
        return Proxy.newProxyInstance(loader, new Class<?>[] {resolved}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "VerifiedNoOpProxy[" + alias + ']';
                    default -> null;
                };
            }
            return defaultReturnValue(method.getReturnType());
        });
    }

    private static Object defaultReturnValue(final Class<?> returnType) {
        if (returnType == boolean.class) {
            return Boolean.FALSE;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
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
