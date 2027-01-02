package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;

/**
 * Pre-resolved host constructor guarded by one verified selector.
 *
 * <p>The call site exposes no reflection object and can be closed to release its defining-class
 * reference. Construction failures remain sanitized and fail closed.</p>
 */
public final class VerifiedConstructorCallSite implements AutoCloseable {

    private static final String INVOCATION_FAILURE_MESSAGE = "Verified host constructor execution failed safely.";
    private static final Object[] NO_ARGUMENTS = new Object[0];
    private static final int ARITY_ZERO = 0;
    private static final int ARITY_ONE = 1;
    private static final int ARITY_TWO = 2;
    private static final int ARITY_THREE = 3;
    private static final int ARITY_FOUR = 4;

    private final String alias;
    private final String resolutionFailureMessage;
    private final String inaccessibleMessage;
    private final int parameterCount;
    private volatile Constructor<?> constructor;
    private volatile MethodHandle constructorHandle;

    VerifiedConstructorCallSite(final StaticSelector selector, final Constructor<?> constructor) {
        this(
                selector,
                constructor,
                "Verified constructor call-site invocation could not be resolved safely.",
                "Verified host constructor is not accessible.");
    }

    private VerifiedConstructorCallSite(
            final StaticSelector selector,
            final Constructor<?> constructor,
            final String resolutionFailureMessage,
            final String inaccessibleMessage) {
        this.alias = Objects.requireNonNull(selector, "selector").alias();
        this.constructor = Objects.requireNonNull(constructor, "constructor");
        this.parameterCount = constructor.getParameterCount();
        this.resolutionFailureMessage = Objects.requireNonNull(resolutionFailureMessage, "resolutionFailureMessage");
        this.inaccessibleMessage = Objects.requireNonNull(inaccessibleMessage, "inaccessibleMessage");
    }

    /**
     * Binds a constructor call site that keeps the resolver's established diagnostic messages.
     *
     * @param selector the verified constructor selector
     * @param constructor the exactly resolved host constructor
     * @return a constructor call site using resolver-facing failure messages
     */
    static VerifiedConstructorCallSite forResolver(final StaticSelector selector, final Constructor<?> constructor) {
        return new VerifiedConstructorCallSite(
                selector,
                constructor,
                "Verified host constructor resolution failed safely.",
                "Verified host constructor is not accessible.");
    }

    /**
     * Invokes the verified zero-argument constructor without allocating an argument array.
     *
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity does not match, or the
     *     constructor throws
     */
    public Object construct() {
        final MethodHandle handle = prepareSpecialized(ARITY_ZERO);
        try {
            return handle.invokeExact();
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified single-argument constructor without allocating an argument array.
     *
     * @param arg0 first argument matching the verified descriptor
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity or argument type does not
     *     match, or the constructor throws
     */
    public Object construct(final Object arg0) {
        final MethodHandle handle = prepareSpecialized(ARITY_ONE);
        try {
            return handle.invokeExact(arg0);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified two-argument constructor without allocating an argument array.
     *
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity or argument types do not
     *     match, or the constructor throws
     */
    public Object construct(final Object arg0, final Object arg1) {
        final MethodHandle handle = prepareSpecialized(ARITY_TWO);
        try {
            return handle.invokeExact(arg0, arg1);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified three-argument constructor without allocating an argument array.
     *
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity or argument types do not
     *     match, or the constructor throws
     */
    public Object construct(final Object arg0, final Object arg1, final Object arg2) {
        final MethodHandle handle = prepareSpecialized(ARITY_THREE);
        try {
            return handle.invokeExact(arg0, arg1, arg2);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified four-argument constructor without allocating an argument array.
     *
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @param arg3 fourth argument matching the verified descriptor
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity or argument types do not
     *     match, or the constructor throws
     */
    public Object construct(final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        final MethodHandle handle = prepareSpecialized(ARITY_FOUR);
        try {
            return handle.invokeExact(arg0, arg1, arg2, arg3);
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Invokes the verified constructor.
     *
     * @param arguments arguments matching the verified descriptor; a {@code null} array is treated
     *     as no arguments
     * @return the constructed host instance
     * @throws VerifiedAccessException if the site is closed, the arity or argument types do not
     *     match, or the constructor throws
     */
    public Object construct(final Object... arguments) {
        final Constructor<?> resolved = constructor;
        if (resolved == null) {
            throw resolutionFailure("Verified constructor call site is closed.");
        }
        final Object[] invocationArguments = arguments == null ? NO_ARGUMENTS : arguments;
        if (invocationArguments.length != parameterCount) {
            throw resolutionFailure(resolutionFailureMessage);
        }
        final MethodHandle handle = invocationHandle(resolved);
        try {
            return switch (parameterCount) {
                case ARITY_ZERO -> handle.invokeExact();
                case ARITY_ONE -> handle.invokeExact(invocationArguments[0]);
                case ARITY_TWO -> handle.invokeExact(invocationArguments[0], invocationArguments[1]);
                case ARITY_THREE ->
                    handle.invokeExact(invocationArguments[0], invocationArguments[1], invocationArguments[2]);
                case ARITY_FOUR ->
                    handle.invokeExact(
                            invocationArguments[0],
                            invocationArguments[1],
                            invocationArguments[2],
                            invocationArguments[3]);
                default -> handle.invokeExact(invocationArguments);
            };
        } catch (InvocationTargetException exception) {
            throw handleInvocationTargetException(exception);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * @return whether {@link #close()} has released the underlying reflection object; a closed site
     *     rejects every further construction rather than re-resolving
     */
    public boolean isClosed() {
        return constructor == null;
    }

    @Override
    public synchronized void close() {
        constructor = null;
        constructorHandle = null;
    }

    private MethodHandle prepareSpecialized(final int expectedArity) {
        final Constructor<?> resolved = constructor;
        if (resolved == null) {
            throw resolutionFailure("Verified constructor call site is closed.");
        }
        if (parameterCount != expectedArity) {
            throw resolutionFailure(resolutionFailureMessage);
        }
        return invocationHandle(resolved);
    }

    private MethodHandle invocationHandle(final Constructor<?> resolved) {
        MethodHandle handle = constructorHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (constructor == null) {
                throw resolutionFailure("Verified constructor call site is closed.");
            }
            handle = constructorHandle;
            if (handle == null) {
                handle = createInvocationHandle(resolved);
                constructorHandle = handle;
            }
            return handle;
        }
    }

    private MethodHandle createInvocationHandle(final Constructor<?> resolved) {
        final Constructor<?> targetConstructor =
                prepareAccessibleConstructor(alias, resolved, inaccessibleMessage, resolutionFailureMessage);
        try {
            final MethodHandle unreflected = MethodHandles.lookup().unreflectConstructor(targetConstructor);
            final MethodHandle guarded = MethodHandles.catchException(
                    unreflected,
                    Throwable.class,
                    VerifiedMethodCallSite.hostFailureWrapperFor(
                            unreflected.type().returnType()));
            if (parameterCount <= VerifiedMethodCallSite.SPECIALIZED_MAX_ARITY) {
                return guarded.asType(MethodType.genericMethodType(parameterCount));
            }
            return guarded.asSpreader(Object[].class, parameterCount)
                    .asType(MethodType.methodType(Object.class, Object[].class));
        } catch (IllegalAccessException | LinkageError | RuntimeException failure) {
            throw resolutionFailure(resolutionFailureMessage);
        }
    }

    /**
     * Validates and prepares a resolved constructor for reflective invocation.
     *
     * @param alias selector alias for diagnostics
     * @param resolved resolved constructor
     * @param inaccessibleMessage sanitized message if the constructor cannot be made accessible
     * @param resolutionFailureMessage sanitized message if the declaring class is abstract
     * @return an accessible constructor ready for invocation
     */
    public static Constructor<?> prepareAccessibleConstructor(
            final String alias,
            final Constructor<?> resolved,
            final String inaccessibleMessage,
            final String resolutionFailureMessage) {
        if (Modifier.isAbstract(resolved.getDeclaringClass().getModifiers())) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, resolutionFailureMessage, null);
        }
        try {
            Constructor<?> targetConstructor = resolved;
            if (!targetConstructor.canAccess(null)) {
                final int constructorModifiers = targetConstructor.getModifiers();
                final boolean packagePrivateConstructor = !Modifier.isPublic(constructorModifiers)
                        && !Modifier.isProtected(constructorModifiers)
                        && !Modifier.isPrivate(constructorModifiers);
                if (!packagePrivateConstructor) {
                    throw new VerifiedAccessException(
                            alias, VerifiedAccessException.FailureKind.RESOLUTION, inaccessibleMessage, null);
                }
                targetConstructor = freshDeclaredConstructorCopy(targetConstructor);
                if (targetConstructor == null || !targetConstructor.trySetAccessible()) {
                    throw new VerifiedAccessException(
                            alias, VerifiedAccessException.FailureKind.RESOLUTION, inaccessibleMessage, null);
                }
            }
            return targetConstructor;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (LinkageError | RuntimeException failure) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, resolutionFailureMessage, null);
        }
    }

    private static Constructor<?> freshDeclaredConstructorCopy(final Constructor<?> resolved) {
        final Class<?>[] expectedTypes = resolved.getParameterTypes();
        for (final Constructor<?> candidate : HostHandleBinder.declaredConstructors(resolved.getDeclaringClass())) {
            if (candidate.getParameterCount() == expectedTypes.length
                    && Arrays.equals(candidate.getParameterTypes(), expectedTypes)) {
                return candidate;
            }
        }
        return null;
    }

    private VerifiedAccessException handleInvocationTargetException(final InvocationTargetException exception) {
        final Throwable failure = exception.getCause();
        FatalErrors.rethrowIfFatal(failure);
        return VerifiedAccessException.invocationFailure(alias, INVOCATION_FAILURE_MESSAGE, failure);
    }

    private VerifiedAccessException resolutionFailure(final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }
}
